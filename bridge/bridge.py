#!/usr/bin/env python3
"""vigore-bridge: forwards Vigore's food photos to a cloud AI and returns foods + grams.

Python standard library only. Configured with environment variables (see README.md).
The AI only names foods and estimates grams; Vigore looks up nutrients itself.
"""
import base64
import binascii
import hashlib
import hmac
import json
import math
import os
import secrets
import socket
import ssl
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "0.3.1"
BRIDGE_UID = 10001                 # the unprivileged user the server runs as
MAX_BODY = 8 * 1024 * 1024         # base64 of the largest image plus the JSON around it
MAX_IMAGE = 5 * 1024 * 1024        # Anthropic's per-image limit; the phone sends ~0.3 MB
MAX_NOTE = 500
MAX_ITEMS = 20
MAX_GRAMS = 3000
MAX_NAME = 80
MAX_PROVIDER_RESPONSE = 1024 * 1024
CONNECT_TIMEOUT = 3                # seconds to notice that the AI computer is off
ANTHROPIC_VERSION = "2026-10-21"
PREPARATIONS = ("raw", "cooked", "boiled", "fried", "baked", "grilled", "roasted", "steamed", "other")
ANSWER_SCHEMA = {  # the answer format a local model is forced into (provider "ollama")
    "type": "object",
    "properties": {"items": {"type": "array", "items": {
        "type": "object",
        "properties": {"name_en": {"type": "string"}, "name_de": {"type": "string"}, "grams": {"type": "number"},
                       "preparation": {"type": "string", "enum": list(PREPARATIONS)},
                       "confidence": {"type": "number"}},
        "required": ["name_en", "name_de", "grams", "preparation", "confidence"],
        "additionalProperties": False}}},
    "required": ["items"],
    "additionalProperties": False,
}
USER_AGENT = f"vigore-bridge/{VERSION}"
LANDING = (f"vigore-bridge {VERSION} is running.\n\n"
           "Pair it in Vigore: More > AI bridge. The pairing token and the certificate fingerprint\n"
           "are printed in this app's logs.\n")

PROMPT = """You identify foods and drinks in a photo for a nutrition log.
Reply with JSON only, no prose and no code fences, in exactly this shape:
{"items":[{"name_en":"rolled oats","name_de":"Haferflocken","grams":60,"preparation":"raw","confidence":0.8}]}
Rules:
- One item per food or drink that will be eaten. Split a meal into its parts when they are clearly separate (steak, fries, salad); keep a dish whole when it is one thing (lasagne).
- When the note says what a home-made dish is made of (for example "eggs with cream cheese and spring onions, baked"), give each named ingredient as its own item with its share of the grams, not one dish.
- name_en: plain generic English name. name_de: the usual German name as used in a German food database. No brand unless it is clearly readable on a package.
- grams: your best estimate of the edible amount in grams, as a number (for drinks, millilitres count as grams). Use scales, packages, hands, cutlery and plate size as references.
- preparation: one of raw, cooked, boiled, fried, baked, grilled, roasted, steamed, other.
- confidence: 0 to 1, how sure you are about both the food and the amount.
- Never give calories or nutrients.
- The user's note, if there is one, overrides what you see (for example "ate half" or "200 g on the scale").
- If there is no food or drink, reply {"items":[]}."""


@dataclass(frozen=True)
class Config:
    provider: str
    base_url: str
    model: str
    api_key: str
    port: int
    data_dir: str
    timeout: float

    @staticmethod
    def from_env(env):
        provider = env.get("VIGORE_PROVIDER", "openai").strip().lower()
        defaults = {"openai": "https://api.openai.com/v1", "anthropic": "https://api.anthropic.com/v1", "ollama": ""}
        if provider not in defaults:
            raise ValueError("VIGORE_PROVIDER must be 'openai' (any OpenAI-compatible API), 'anthropic' or 'ollama'")
        base_url = (env.get("VIGORE_BASE_URL", "").strip() or defaults[provider]).rstrip("/")
        if not base_url:
            raise ValueError("VIGORE_BASE_URL is required for ollama, e.g. http://10.0.0.78:11434/v1")
        if not base_url.startswith(("https://", "http://")):
            raise ValueError("VIGORE_BASE_URL must start with https:// (or http:// for a server on your own network)")
        try:
            parts = urllib.parse.urlsplit(base_url)
            parts.port  # raises ValueError for a broken port
        except ValueError:
            raise ValueError("VIGORE_BASE_URL is not a valid URL") from None
        if not parts.hostname:
            raise ValueError("VIGORE_BASE_URL has no host name")
        model = env.get("VIGORE_MODEL", "").strip()
        if not model:
            raise ValueError("VIGORE_MODEL is not set")
        api_key = env.get("VIGORE_API_KEY", "").strip()
        if provider == "anthropic" and not api_key:
            raise ValueError("VIGORE_API_KEY is not set")
        try:
            port = int(env.get("VIGORE_PORT", "8787"))
            timeout = float(env.get("VIGORE_TIMEOUT", "120"))  # a local model on an old GPU is slow
        except ValueError:
            raise ValueError("VIGORE_PORT and VIGORE_TIMEOUT must be numbers") from None
        if not 0 <= port <= 65535 or not timeout > 0:
            raise ValueError("VIGORE_PORT must be 0-65535 and VIGORE_TIMEOUT above 0")
        return Config(provider, base_url, model, api_key, port, env.get("VIGORE_DATA", "/data"), timeout)


class BadRequest(Exception):
    def __init__(self, status, code, detail=""):
        super().__init__(code)
        self.status, self.code, self.detail = status, code, detail


class ProviderError(Exception):
    def __init__(self, status, code, provider_status=None):
        super().__init__(code)
        self.status, self.code, self.provider_status = status, code, provider_status


def log(message):
    print(time.strftime("%Y-%m-%dT%H:%M:%S"), message, flush=True)


# ---------- pairing: access token + self-signed certificate ----------

def drop_root(data_dir, uid=BRIDGE_UID):
    """Started as root (CasaOS creates its app folders as root): hand data_dir to the bridge user, stop being root."""
    if not hasattr(os, "getuid") or os.getuid() != 0:
        return
    os.makedirs(data_dir, exist_ok=True)
    # Needs only CAP_CHOWN (+ SETUID/SETGID below); the folder must be listable, which root-made folders are.
    for path in [data_dir] + [os.path.join(data_dir, name) for name in os.listdir(data_dir)]:
        if os.lstat(path).st_uid != uid:
            os.chown(path, uid, uid, follow_symlinks=False)  # never chown a link's target
    os.setgroups([])
    os.setgid(uid)
    os.setuid(uid)


def ensure_pairing(data_dir, openssl="openssl"):
    """Creates the token and TLS certificate on first start; later starts reuse them."""
    os.makedirs(data_dir, exist_ok=True)
    token_path = os.path.join(data_dir, "token")
    cert_path = os.path.join(data_dir, "cert.pem")
    key_path = os.path.join(data_dir, "key.pem")
    old_umask = os.umask(0o077)  # token and private key must never be readable by others
    try:
        if not os.path.exists(token_path):
            with open(token_path, "x") as f:
                f.write(secrets.token_urlsafe(32))
        if not (os.path.exists(cert_path) and os.path.exists(key_path)):
            subprocess.run(
                [openssl, "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
                 "-nodes", "-keyout", key_path, "-out", cert_path, "-days", "3650", "-subj", "/CN=vigore-bridge",
                 "-addext", "subjectAltName=IP:10.0.0.2,IP:127.0.0.1,DNS:localhost"],
                check=True, capture_output=True)
    finally:
        os.umask(old_umask)
    with open(token_path) as f:
        token = f.read().strip()
    if len(token) < 32:
        raise ValueError(f"{token_path} is damaged; delete it to make a new token")
    return token, cert_path, key_path, cert_fingerprint(cert_path)


def cert_fingerprint(cert_path):
    with open(cert_path) as f:
        der = ssl.PEM_cert_to_DER_cert(f.read())
    return ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest())


# ---------- requests from the phone ----------

def image_type(data):
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    return None


def parse_request(body):
    try:
        req = json.loads(body)
    except ValueError:
        raise BadRequest(400, "bad_request", "body is not JSON") from None
    if not isinstance(req, dict):
        raise BadRequest(400, "bad_request", "body must be a JSON object")
    encoded = req.get("image")
    if not isinstance(encoded, str) or not encoded:
        raise BadRequest(400, "bad_request", "image is missing")
    try:
        image = base64.b64decode(encoded, validate=True)
    except (binascii.Error, ValueError):
        raise BadRequest(400, "bad_request", "image is not valid base64") from None
    if len(image) > MAX_IMAGE:
        raise BadRequest(413, "too_large", "image is larger than 5 MB")
    mime = image_type(image)
    if mime is None:
        raise BadRequest(400, "bad_request", "image must be JPEG, PNG or WebP")
    note = req.get("note") or ""
    if not isinstance(note, str):
        raise BadRequest(400, "bad_request", "note must be text")
    note = note.strip()
    if len(note) > MAX_NOTE:
        raise BadRequest(400, "bad_request", f"note is longer than {MAX_NOTE} characters")
    return image, mime, note


# ---------- the AI provider ----------

def build_request(cfg, image, mime, note):
    data = base64.b64encode(image).decode("ascii")
    text = f"Note from the user: {note}" if note else "No note from the user."
    if cfg.provider == "anthropic":
        # API version 2026-10-21 rejects temperature/top_p/top_k, so none are sent.
        headers = {"Authorization": f"Bearer {cfg.api_key}", "anthropic-version": ANTHROPIC_VERSION}
        body = {"model": cfg.model, "max_tokens": 2048, "system": PROMPT, "messages": [{"role": "user", "content": [
            {"type": "image", "source": {"type": "base64", "media_type": mime, "data": data}},
            {"type": "text", "text": text}]}]}
        return cfg.base_url + "/messages", headers, body
    headers = {"Authorization": f"Bearer {cfg.api_key}"} if cfg.api_key else {}
    # Only model + messages: newer OpenAI models reject temperature and max_tokens.
    body = {"model": cfg.model, "messages": [
        {"role": "system", "content": PROMPT},
        {"role": "user", "content": [
            {"type": "text", "text": text},
            {"type": "image_url", "image_url": {"url": f"data:{mime};base64,{data}"}}]}]}
    if cfg.provider == "ollama":
        # Small local models: without a forced format they wrote invalid JSON in a test; with thinking on,
        # one photo took 195 s on CPU instead of 5-31 s.
        body["response_format"] = {"type": "json_schema",
                                   "json_schema": {"name": "food_items", "strict": True, "schema": ANSWER_SCHEMA}}
        body["reasoning_effort"] = "none"
    return cfg.base_url + "/chat/completions", headers, body


def ai_reachable(cfg):
    """A quick connection check, so a switched-off AI computer is reported in seconds, not after VIGORE_TIMEOUT."""
    parts = urllib.parse.urlsplit(cfg.base_url)
    try:
        socket.create_connection((parts.hostname, parts.port or (443 if parts.scheme == "https" else 80)),
                                 timeout=CONNECT_TIMEOUT).close()
        return True
    except OSError:
        return False


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None  # a redirect could carry the API key to another host


_opener = urllib.request.build_opener(_NoRedirect)


def call_provider(cfg, url, headers, body):
    request = urllib.request.Request(
        url, data=json.dumps(body).encode("utf-8"), method="POST",
        headers={**headers, "Content-Type": "application/json", "User-Agent": USER_AGENT})
    try:
        with _opener.open(request, timeout=cfg.timeout) as response:
            raw = response.read(MAX_PROVIDER_RESPONSE + 1)
    except urllib.error.HTTPError as e:
        e.close()
        raise ProviderError(502, "provider_error", e.code) from None
    except (TimeoutError, socket.timeout):
        raise ProviderError(504, "provider_timeout") from None
    except urllib.error.URLError as e:
        if isinstance(e.reason, (TimeoutError, socket.timeout)):
            raise ProviderError(504, "provider_timeout") from None
        raise ProviderError(503, "provider_unreachable") from None
    except OSError:
        raise ProviderError(503, "provider_unreachable") from None
    if len(raw) > MAX_PROVIDER_RESPONSE:
        raise ProviderError(502, "provider_bad_response")
    try:
        return json.loads(raw)
    except ValueError:
        raise ProviderError(502, "provider_bad_response") from None


def extract_text(provider, data):
    try:
        if provider == "anthropic":
            parts = data["content"]
        else:
            parts = data["choices"][0]["message"]["content"]
            if isinstance(parts, str):
                return parts
        return "".join(p.get("text", "") for p in parts if isinstance(p, dict) and p.get("type") == "text")
    except (KeyError, IndexError, TypeError, AttributeError):
        raise ProviderError(502, "provider_bad_response") from None


# ---------- cleaning the AI's answer ----------

def _number(value):
    if isinstance(value, bool):
        return None
    if isinstance(value, str):
        text = value.strip().lower().replace(",", ".")
        for unit in ("ml", "g"):
            if text.endswith(unit):
                text = text[: -len(unit)].strip()
                break
        try:
            value = float(text)
        except ValueError:
            return None
    if isinstance(value, (int, float)) and math.isfinite(value):
        return float(value)
    return None


def _name(value):
    if not isinstance(value, str):
        return ""
    printable = "".join(c if c.isprintable() else " " for c in value)
    return " ".join(printable.split())[:MAX_NAME]


def clean_item(item):
    if not isinstance(item, dict):
        return None
    name_en, name_de = _name(item.get("name_en")), _name(item.get("name_de"))
    grams = _number(item.get("grams"))
    if not (name_en or name_de) or grams is None or not 0 < grams <= MAX_GRAMS:
        return None
    preparation = item.get("preparation")
    preparation = preparation.strip().lower() if isinstance(preparation, str) else ""
    confidence = _number(item.get("confidence"))
    return {
        "name_en": name_en,
        "name_de": name_de,
        "grams": max(1, round(grams)),
        "preparation": preparation if preparation in PREPARATIONS else "other",
        "confidence": None if confidence is None else min(1.0, max(0.0, confidence)),
    }


def parse_items(text):
    """Turns the AI's text into clean items; raises ValueError when there is no usable JSON."""
    text = text.strip()
    if text.startswith("```"):
        text = text.split("\n", 1)[1] if "\n" in text else ""
        text = text.rsplit("```", 1)[0]
    try:
        answer = json.loads(text)
    except ValueError:
        start, end = text.find("{"), text.rfind("}")
        if start == -1 or end <= start:
            raise ValueError("no JSON in the answer") from None
        answer = json.loads(text[start:end + 1])
    raw_items = answer.get("items") if isinstance(answer, dict) else answer
    if not isinstance(raw_items, list):
        raise ValueError("answer has no item list")
    items = []
    for raw in raw_items:
        item = clean_item(raw)
        if item:
            items.append(item)
            if len(items) == MAX_ITEMS:
                break
    return items


def analyze(cfg, image, mime, note):
    if not ai_reachable(cfg):
        raise ProviderError(503, "provider_unreachable")
    url, headers, body = build_request(cfg, image, mime, note)
    text = extract_text(cfg.provider, call_provider(cfg, url, headers, body))
    try:
        return parse_items(text)
    except ValueError:
        raise ProviderError(502, "invalid_answer") from None


# ---------- HTTPS server ----------

class Handler(BaseHTTPRequestHandler):
    timeout = 30  # seconds a stalled client may hold a connection
    routes = {"/v1/status": "GET", "/v1/analyze": "POST"}

    def version_string(self):
        return "vigore-bridge"

    def log_message(self, format, *args):
        pass  # replaced by one content-free line per request in send_json

    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def route(self, method):
        self.started = time.monotonic()
        if self.path == "/" and method == "GET":  # what CasaOS's app tile opens; holds nothing secret
            return self.send_body(200, LANDING.encode("utf-8"), "text/plain; charset=utf-8")
        expected = self.routes.get(self.path)
        if expected is None:
            return self.send_json(404, {"error": "not_found"})
        if expected != method:
            return self.send_json(405, {"error": "method_not_allowed"})
        if not self.authorized():
            return self.send_json(401, {"error": "unauthorized"})
        try:
            if method == "GET":
                cfg = self.server.cfg
                return self.send_json(200, {"ok": True, "version": VERSION, "provider": cfg.provider,
                                            "model": cfg.model, "ai_reachable": ai_reachable(cfg)})
            image, mime, note = parse_request(self.read_body())
            self.send_json(200, {"items": analyze(self.server.cfg, image, mime, note)})
        except BadRequest as e:
            self.send_json(e.status, {"error": e.code, "detail": e.detail})
        except ProviderError as e:
            payload = {"error": e.code}
            if e.provider_status is not None:
                payload["provider_status"] = e.provider_status
            self.send_json(e.status, payload)
        except Exception as e:  # never crash the server; the type name holds no user content
            log(f"internal error: {type(e).__name__}")
            self.send_json(500, {"error": "internal"})

    def authorized(self):
        header = self.headers.get("Authorization", "")
        given = header[7:] if header.startswith("Bearer ") else ""
        return hmac.compare_digest(given.encode(), self.server.token.encode())

    def read_body(self):
        length = self.headers.get("Content-Length")
        if length is None:
            raise BadRequest(411, "length_required", "Content-Length is missing")
        try:
            size = int(length)
        except ValueError:
            raise BadRequest(400, "bad_request", "Content-Length is not a number") from None
        if size < 0:
            raise BadRequest(400, "bad_request", "Content-Length is negative")
        if size > MAX_BODY:
            raise BadRequest(413, "too_large", "request is larger than 8 MB")
        body = self.rfile.read(size)
        if len(body) != size:
            raise BadRequest(400, "bad_request", "request body was cut off")
        return body

    def send_json(self, status, payload):
        self.send_body(status, json.dumps(payload, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")

    def send_body(self, status, data, content_type):
        try:
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(data)
        except OSError:
            pass  # the phone hung up; nothing to tell it
        ms = round((time.monotonic() - getattr(self, "started", time.monotonic())) * 1000)
        log(f"{self.command} {self.path} {status} {ms}ms")


class Server(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        log(f"connection error: {sys.exc_info()[0].__name__}")  # e.g. plain HTTP sent to the TLS port


def make_server(cfg, token, cert_path, key_path, host=""):
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(cert_path, key_path)
    server = Server((host, cfg.port), Handler)
    # Handshake in the request thread, so one stalled client can't block new connections.
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    server.cfg, server.token = cfg, token
    return server


# ---------- command line ----------

def try_photo(cfg, args):
    """bridge.py try <photo|-> [note]: sends one photo to the AI and prints the items."""
    if not args:
        print("usage: bridge.py try <photo.jpg | -> [note]", file=sys.stderr)
        return 2
    try:
        if args[0] == "-":
            image = sys.stdin.buffer.read(MAX_IMAGE + 1)
        else:
            with open(args[0], "rb") as f:
                image = f.read(MAX_IMAGE + 1)
    except OSError as e:
        print(f"can't read the photo: {e.strerror}", file=sys.stderr)
        return 1
    mime = image_type(image)
    if mime is None or len(image) > MAX_IMAGE:
        print("the photo must be a JPEG, PNG or WebP of at most 5 MB", file=sys.stderr)
        return 1
    note = " ".join(args[1:]).strip()[:MAX_NOTE]
    try:
        items = analyze(cfg, image, mime, note)
    except ProviderError as e:
        extra = f" (provider answered HTTP {e.provider_status})" if e.provider_status else ""
        print(f"failed: {e.code}{extra}", file=sys.stderr)
        return 1
    print(json.dumps({"items": items}, indent=2, ensure_ascii=False))
    return 0


def main(argv):
    try:
        cfg = Config.from_env(os.environ)
    except ValueError as e:
        print(f"config error: {e}", file=sys.stderr)
        return 2
    if argv[1:2] == ["try"]:
        return try_photo(cfg, argv[2:])
    try:
        drop_root(cfg.data_dir)
        token, cert_path, key_path, fingerprint = ensure_pairing(cfg.data_dir)
    except (OSError, ValueError, subprocess.CalledProcessError) as e:
        print(f"data folder error: {e}", file=sys.stderr)
        return 1
    server = make_server(cfg, token, cert_path, key_path)
    if cfg.base_url.startswith("http://") and cfg.api_key:
        log("warning: VIGORE_BASE_URL is plain http://, so the API key travels unencrypted")
    log(f"vigore-bridge {VERSION} listening on port {cfg.port}, provider {cfg.provider}, model {cfg.model}")
    log(f"pairing token: {token}")
    log(f"certificate SHA-256: {fingerprint}")
    server.serve_forever()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
