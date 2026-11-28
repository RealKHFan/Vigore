"""Tests for vigore-bridge. Run from the bridge folder: python3 -m unittest discover -s tests -v"""
import base64
import hashlib
import http.client
import json
import os
import socket
import ssl
import stat
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from unittest import mock

BRIDGE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, BRIDGE_DIR)
import bridge  # noqa: E402

BRIDGE_PY = os.path.join(BRIDGE_DIR, "bridge.py")
JPEG = b"\xff\xd8\xff\xe0" + bytes(range(256)) + b"plate-of-food"
GOOD_ANSWER = json.dumps({"items": [
    {"name_en": "rolled oats", "name_de": "Haferflocken", "grams": 60, "preparation": "raw", "confidence": 0.8},
    {"name_en": "banana", "name_de": "Banane", "grams": 118.4, "preparation": "raw", "confidence": 0.9},
]})


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class FakeProvider:
    """A local HTTP server standing in for OpenAI/Mistral/Anthropic; records what the bridge sends."""

    def __init__(self, host="127.0.0.1"):
        self.requests = []
        self.delay = 0.0
        self.reply = (200, {}, b"{}")
        fake = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_POST(self):
                body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
                fake.requests.append({"path": self.path, "headers": self.headers, "body": body})
                time.sleep(fake.delay)
                status, headers, data = fake.reply
                self.send_response(status)
                for name, value in headers.items():
                    self.send_header(name, value)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

        class Quiet(ThreadingHTTPServer):
            daemon_threads = True

            def handle_error(self, request, client_address):
                pass  # the bridge hanging up after a timeout is expected

        self.server = Quiet((host, 0), Handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.port = self.server.server_address[1]
        self.base_url = f"http://127.0.0.1:{self.port}/v1"

    def answer_openai(self, text):
        body = {"choices": [{"index": 0, "message": {"role": "assistant", "content": text}}]}
        self.reply = (200, {"Content-Type": "application/json"}, json.dumps(body).encode())

    def answer_anthropic(self, text):
        body = {"type": "message", "role": "assistant", "content": [{"type": "text", "text": text}],
                "stop_reason": "end_turn"}
        self.reply = (200, {"Content-Type": "application/json"}, json.dumps(body).encode())

    def last_json(self):
        return json.loads(self.requests[-1]["body"])

    def close(self):
        self.server.shutdown()
        self.server.server_close()


def config(**overrides):
    env = {"VIGORE_MODEL": "test-model", "VIGORE_API_KEY": "sk-test"}
    env.update(overrides)
    return bridge.Config.from_env(env)


class ConfigTest(unittest.TestCase):
    def test_defaults(self):
        cfg = config()
        self.assertEqual(cfg.provider, "openai")
        self.assertEqual(cfg.base_url, "https://api.openai.com/v1")
        self.assertEqual((cfg.port, cfg.data_dir, cfg.timeout), (8787, "/data", 120.0))

    def test_anthropic_default_url(self):
        self.assertEqual(config(VIGORE_PROVIDER="Anthropic").base_url, "https://api.anthropic.com/v1")

    def test_custom_base_url_loses_trailing_slash(self):
        self.assertEqual(config(VIGORE_BASE_URL="https://api.mistral.ai/v1/").base_url, "https://api.mistral.ai/v1")

    def test_ollama_needs_a_base_url_but_no_key(self):
        with self.assertRaises(ValueError):
            config(VIGORE_PROVIDER="ollama")
        cfg = config(VIGORE_PROVIDER="ollama", VIGORE_BASE_URL="http://10.0.0.78:11434/v1/", VIGORE_API_KEY="")
        self.assertEqual((cfg.base_url, cfg.api_key), ("http://10.0.0.78:11434/v1", ""))

    def test_openai_compatible_without_key_is_allowed(self):
        self.assertEqual(config(VIGORE_API_KEY="").api_key, "")

    def test_rejected_settings(self):
        for overrides in [{"VIGORE_MODEL": ""}, {"VIGORE_PROVIDER": "gemini"},
                          {"VIGORE_PROVIDER": "anthropic", "VIGORE_API_KEY": ""},
                          {"VIGORE_BASE_URL": "ftp://example.org"}, {"VIGORE_BASE_URL": "http://pc:99999/v1"},
                          {"VIGORE_BASE_URL": "http:///v1"}, {"VIGORE_PORT": "abc"},
                          {"VIGORE_PORT": "70000"}, {"VIGORE_TIMEOUT": "0"}]:
            with self.subTest(overrides=overrides), self.assertRaises(ValueError):
                config(**overrides)


class PairingTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def test_first_start_creates_private_token_and_key(self):
        token, cert, key, fingerprint = bridge.ensure_pairing(self.tmp.name)
        self.assertGreaterEqual(len(token), 40)
        for path in (os.path.join(self.tmp.name, "token"), key):
            self.assertEqual(stat.S_IMODE(os.stat(path).st_mode), 0o600, path)
        self.assertRegex(fingerprint, r"^([0-9A-F]{2}:){31}[0-9A-F]{2}$")

    def test_later_starts_reuse_token_and_certificate(self):
        first = bridge.ensure_pairing(self.tmp.name)
        second = bridge.ensure_pairing(self.tmp.name)
        self.assertEqual(first, second)

    def test_damaged_token_is_refused(self):
        with open(os.path.join(self.tmp.name, "token"), "w") as f:
            f.write("short")
        with self.assertRaises(ValueError):
            bridge.ensure_pairing(self.tmp.name)


class ImageTypeTest(unittest.TestCase):
    def test_types(self):
        self.assertEqual(bridge.image_type(JPEG), "image/jpeg")
        self.assertEqual(bridge.image_type(b"\x89PNG\r\n\x1a\nrest"), "image/png")
        self.assertEqual(bridge.image_type(b"RIFF\x00\x00\x00\x00WEBPVP8 "), "image/webp")
        self.assertIsNone(bridge.image_type(b"GIF89a"))
        self.assertIsNone(bridge.image_type(b"RIFF"))
        self.assertIsNone(bridge.image_type(b""))


class ParseItemsTest(unittest.TestCase):
    def test_clean_answer(self):
        items = bridge.parse_items(GOOD_ANSWER)
        self.assertEqual(items[0], {"name_en": "rolled oats", "name_de": "Haferflocken", "grams": 60,
                                    "preparation": "raw", "confidence": 0.8})
        self.assertEqual(items[1]["grams"], 118)

    def test_code_fence_and_prose_around_json(self):
        self.assertEqual(len(bridge.parse_items("```json\n" + GOOD_ANSWER + "\n```")), 2)
        self.assertEqual(len(bridge.parse_items("Here you go:\n" + GOOD_ANSWER + "\nEnjoy!")), 2)

    def test_top_level_list_is_accepted(self):
        items = bridge.parse_items('[{"name_en": "apple", "grams": 150}]')
        self.assertEqual(items[0]["name_de"], "")
        self.assertEqual(items[0]["preparation"], "other")
        self.assertIsNone(items[0]["confidence"])

    def test_nutrients_and_extra_fields_are_dropped(self):
        items = bridge.parse_items(json.dumps({"items": [
            {"name_en": "egg", "name_de": "Ei", "grams": 60, "kcal": 90, "protein": 7, "brand": "x"}]}))
        self.assertEqual(set(items[0]), {"name_en", "name_de", "grams", "preparation", "confidence"})

    def test_grams_as_text(self):
        for value, expected in [("150 g", 150), ("1,5", 2), ("250ml", 250), (" 80 ", 80), (0.4, 1)]:
            with self.subTest(value=value):
                items = bridge.parse_items(json.dumps({"items": [{"name_en": "x", "grams": value}]}))
                self.assertEqual(items[0]["grams"], expected)

    def test_items_with_bad_grams_or_no_name_are_dropped(self):
        bad = [{"name_en": "x", "grams": g} for g in (0, -5, 3001, "lots", True, None, "NaN", "inf")]
        bad += [{"grams": 50}, {"name_en": "  ", "name_de": "\x00\x01", "grams": 50}, "apple", 42]
        self.assertEqual(bridge.parse_items(json.dumps({"items": bad})), [])

    def test_confidence_is_clamped(self):
        answer = {"items": [{"name_en": "a", "grams": 1, "confidence": 7},
                            {"name_en": "b", "grams": 1, "confidence": -1},
                            {"name_en": "c", "grams": 1, "confidence": "high"}]}
        self.assertEqual([i["confidence"] for i in bridge.parse_items(json.dumps(answer))], [1.0, 0.0, None])

    def test_preparation_is_normalised(self):
        answer = {"items": [{"name_en": "a", "grams": 1, "preparation": " Fried "},
                            {"name_en": "b", "grams": 1, "preparation": "sous-vide"}]}
        self.assertEqual([i["preparation"] for i in bridge.parse_items(json.dumps(answer))], ["fried", "other"])

    def test_names_are_cleaned_and_capped(self):
        answer = {"items": [{"name_en": "  red\napple\t\x07 ", "name_de": "Ä" * 200, "grams": 5}]}
        item = bridge.parse_items(json.dumps(answer))[0]
        self.assertEqual(item["name_en"], "red apple")
        self.assertEqual(item["name_de"], "Ä" * 80)

    def test_at_most_twenty_items(self):
        answer = {"items": [{"name_en": f"food {i}", "grams": 10} for i in range(50)]}
        self.assertEqual(len(bridge.parse_items(json.dumps(answer))), 20)

    def test_empty_plate(self):
        self.assertEqual(bridge.parse_items('{"items": []}'), [])

    def test_unusable_answers_raise(self):
        for text in ["", "I can't see any food.", '{"foods": []}', '{"items": "none"}', "42", "{broken"]:
            with self.subTest(text=text), self.assertRaises(ValueError):
                bridge.parse_items(text)


class RequestShapeTest(unittest.TestCase):
    def test_openai_compatible_request(self):
        url, headers, body = bridge.build_request(config(VIGORE_BASE_URL="https://api.mistral.ai/v1"),
                                                  JPEG, "image/jpeg", "ate half")
        self.assertEqual(url, "https://api.mistral.ai/v1/chat/completions")
        self.assertEqual(headers, {"Authorization": "Bearer sk-test"})
        self.assertEqual(set(body), {"model", "messages"})  # no temperature/max_tokens: newer models reject them
        system, user = body["messages"]
        self.assertEqual(system, {"role": "system", "content": bridge.PROMPT})
        self.assertEqual(user["content"][0], {"type": "text", "text": "Note from the user: ate half"})
        self.assertEqual(user["content"][1]["image_url"]["url"],
                         "data:image/jpeg;base64," + base64.b64encode(JPEG).decode())

    def test_openai_compatible_without_key_sends_no_authorization(self):
        _, headers, _ = bridge.build_request(config(VIGORE_API_KEY=""), JPEG, "image/jpeg", "")
        self.assertEqual(headers, {})

    def test_ollama_request_forces_the_answer_format_and_turns_thinking_off(self):
        cfg = config(VIGORE_PROVIDER="ollama", VIGORE_BASE_URL="http://10.0.0.78:11434/v1", VIGORE_API_KEY="")
        url, headers, body = bridge.build_request(cfg, JPEG, "image/jpeg", "")
        self.assertEqual((url, headers), ("http://10.0.0.78:11434/v1/chat/completions", {}))
        self.assertEqual(body["reasoning_effort"], "none")
        fmt = body["response_format"]
        self.assertEqual((fmt["type"], fmt["json_schema"]["strict"]), ("json_schema", True))
        item = fmt["json_schema"]["schema"]["properties"]["items"]["items"]
        self.assertEqual(set(item["required"]), set(bridge.clean_item({"name_en": "a", "grams": 1})))
        self.assertEqual(item["properties"]["preparation"]["enum"], list(bridge.PREPARATIONS))

    def test_cloud_requests_stay_without_forced_format(self):
        for provider in ("openai", "anthropic"):
            _, _, body = bridge.build_request(config(VIGORE_PROVIDER=provider), JPEG, "image/jpeg", "")
            self.assertNotIn("response_format", body)
            self.assertNotIn("reasoning_effort", body)

    def test_anthropic_request(self):
        cfg = config(VIGORE_PROVIDER="anthropic")
        url, headers, body = bridge.build_request(cfg, JPEG, "image/png", "")
        self.assertEqual(url, "https://api.anthropic.com/v1/messages")
        self.assertEqual(headers, {"Authorization": "Bearer sk-test", "anthropic-version": "2026-10-21"})
        self.assertEqual(set(body), {"model", "max_tokens", "system", "messages"})
        image, text = body["messages"][0]["content"]
        self.assertEqual(image["source"], {"type": "base64", "media_type": "image/png",
                                           "data": base64.b64encode(JPEG).decode()})
        self.assertEqual(text, {"type": "text", "text": "No note from the user."})

    def test_prompt_forbids_nutrients(self):
        self.assertIn("Never give calories or nutrients", bridge.PROMPT)

    def test_prompt_splits_the_notes_ingredients(self):
        # RKF's note "Eier mit Frischkäse und Lauchzwiebeln im Ofen gebacken" came back as one dish no food is called.
        self.assertIn("give each named ingredient as its own item", bridge.PROMPT)


class ServerTestBase(unittest.TestCase):
    provider = "openai"
    api_key = "sk-test"
    timeout = 5

    def setUp(self):
        self.fake = FakeProvider()
        self.addCleanup(self.fake.close)
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.logs = []
        patcher = mock.patch.object(bridge, "log", side_effect=self.logs.append)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.cfg = bridge.Config.from_env({
            "VIGORE_PROVIDER": self.provider, "VIGORE_BASE_URL": self.fake.base_url, "VIGORE_MODEL": "test-model",
            "VIGORE_API_KEY": self.api_key, "VIGORE_PORT": "0", "VIGORE_DATA": self.tmp.name,
            "VIGORE_TIMEOUT": str(self.timeout)})
        self.token, cert, key, self.fingerprint = bridge.ensure_pairing(self.tmp.name)
        self.server = bridge.make_server(self.cfg, self.token, cert, key, host="127.0.0.1")
        self.port = self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def connect(self):
        context = ssl.create_default_context()
        context.check_hostname = False
        context.verify_mode = ssl.CERT_NONE  # trust comes from the pinned fingerprint, as on the phone
        return http.client.HTTPSConnection("127.0.0.1", self.port, context=context, timeout=10)

    def call(self, method, path, body=None, token="default"):
        token = self.token if token == "default" else token
        headers = {"Authorization": f"Bearer {token}"} if token else {}
        data = json.dumps(body).encode() if isinstance(body, (dict, list)) else body
        conn = self.connect()
        try:
            conn.request(method, path, body=data, headers=headers)
            response = conn.getresponse()
            return response.status, json.loads(response.read())
        finally:
            conn.close()

    def analyze(self, image=JPEG, note=None, token="default"):
        body = {"image": base64.b64encode(image).decode()}
        if note is not None:
            body["note"] = note
        return self.call("POST", "/v1/analyze", body, token)


class ServerTest(ServerTestBase):
    def test_certificate_matches_printed_fingerprint(self):
        conn = self.connect()
        conn.connect()
        der = conn.sock.getpeercert(binary_form=True)
        conn.close()
        printed = ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest())
        self.assertEqual(printed, self.fingerprint)

    def test_status_needs_the_token(self):
        self.assertEqual(self.call("GET", "/v1/status", token=None), (401, {"error": "unauthorized"}))
        self.assertEqual(self.call("GET", "/v1/status", token="wrong")[0], 401)
        self.assertEqual(self.call("GET", "/v1/status", token=self.token + "x")[0], 401)
        status, body = self.call("GET", "/v1/status")
        self.assertEqual(status, 200)
        self.assertEqual(body, {"ok": True, "version": bridge.VERSION, "provider": "openai", "model": "test-model",
                                "ai_reachable": True})

    def test_analyze_needs_the_token_and_reaches_no_provider_without_it(self):
        self.assertEqual(self.analyze(token="wrong")[0], 401)
        self.assertEqual(self.fake.requests, [])

    def test_landing_page_needs_no_token_and_shows_no_secret(self):
        conn = self.connect()
        conn.request("GET", "/")
        response = conn.getresponse()
        text = response.read().decode()
        conn.close()
        self.assertEqual(response.status, 200)
        self.assertIn(f"vigore-bridge {bridge.VERSION} is running", text)
        self.assertNotIn(self.token, text)
        self.assertNotIn(self.fingerprint, text)
        self.assertEqual(self.call("POST", "/", {})[0], 404)

    def test_unknown_path_and_wrong_method(self):
        self.assertEqual(self.call("GET", "/v1/nope")[0], 404)
        self.assertEqual(self.call("GET", "/v1/analyze")[0], 405)
        self.assertEqual(self.call("POST", "/v1/status", {})[0], 405)

    def test_analyze_with_openai_compatible_provider(self):
        self.fake.answer_openai("```json\n" + GOOD_ANSWER + "\n```")
        status, body = self.analyze(note="  ate half ")
        self.assertEqual(status, 200)
        self.assertEqual([i["name_de"] for i in body["items"]], ["Haferflocken", "Banane"])
        sent = self.fake.requests[0]
        self.assertEqual(sent["path"], "/v1/chat/completions")
        self.assertEqual(sent["headers"].get("Authorization"), "Bearer sk-test")
        self.assertEqual(sent["headers"].get("User-Agent"), f"vigore-bridge/{bridge.VERSION}")
        user = self.fake.last_json()["messages"][1]["content"]
        self.assertEqual(user[0]["text"], "Note from the user: ate half")
        self.assertTrue(user[1]["image_url"]["url"].endswith(base64.b64encode(JPEG).decode()))

    def test_bad_requests(self):
        cases = [
            (b"not json", 400), (b"[1, 2]", 400), ({}, 400), ({"image": ""}, 400), ({"image": 5}, 400),
            ({"image": "!!!not base64!!!"}, 400), ({"image": base64.b64encode(b"GIF89a....").decode()}, 400),
            ({"image": base64.b64encode(JPEG).decode(), "note": 12}, 400),
            ({"image": base64.b64encode(JPEG).decode(), "note": "x" * 501}, 400),
            ({"image": base64.b64encode(JPEG + bytes(bridge.MAX_IMAGE)).decode()}, 413),
        ]
        for body, expected in cases:
            with self.subTest(body=str(body)[:60]):
                status, payload = self.call("POST", "/v1/analyze", body)
                self.assertEqual(status, expected)
                self.assertIn("detail", payload)
        self.assertEqual(self.fake.requests, [])

    def test_note_of_exactly_500_characters_is_fine(self):
        self.fake.answer_openai(GOOD_ANSWER)
        self.assertEqual(self.analyze(note="x" * 500)[0], 200)

    def raw_post(self, headers):
        conn = self.connect()
        try:
            conn.putrequest("POST", "/v1/analyze")
            for name, value in headers.items():
                conn.putheader(name, value)
            conn.endheaders()
            response = conn.getresponse()
            return response.status, json.loads(response.read())
        finally:
            conn.close()

    def test_missing_content_length(self):
        status, body = self.raw_post({"Authorization": f"Bearer {self.token}"})
        self.assertEqual((status, body["error"]), (411, "length_required"))

    def test_oversized_body_is_refused_before_reading_it(self):
        status, body = self.raw_post({"Authorization": f"Bearer {self.token}", "Content-Length": "9000000"})
        self.assertEqual((status, body["error"]), (413, "too_large"))

    def test_unauthorized_big_body_is_refused_before_reading_it(self):
        status, _ = self.raw_post({"Authorization": "Bearer wrong", "Content-Length": "9000000"})
        self.assertEqual(status, 401)

    def test_provider_http_error_is_reported_without_its_text(self):
        self.fake.reply = (401, {"Content-Type": "application/json"},
                           b'{"error": {"message": "Incorrect API key provided: sk-te****"}}')
        self.assertEqual(self.analyze(), (502, {"error": "provider_error", "provider_status": 401}))

    def test_provider_redirect_is_not_followed(self):
        # urllib would follow a 302 as GET and carry the Authorization header (the API key) along.
        for code in (302, 307):
            with self.subTest(code=code):
                self.fake.requests.clear()
                self.fake.reply = (code, {"Location": self.fake.base_url + "/stolen"}, b"")
                self.assertEqual(self.analyze(), (502, {"error": "provider_error", "provider_status": code}))
                self.assertEqual([r["path"] for r in self.fake.requests], ["/v1/chat/completions"])

    def test_provider_answer_that_is_not_json(self):
        self.fake.reply = (200, {}, b"<html>gateway error</html>")
        self.assertEqual(self.analyze(), (502, {"error": "provider_bad_response"}))

    def test_provider_answer_with_unexpected_shape(self):
        self.fake.reply = (200, {}, b'{"choices": []}')
        self.assertEqual(self.analyze(), (502, {"error": "provider_bad_response"}))

    def test_ai_text_without_json(self):
        self.fake.answer_openai("Sorry, I can't help with that.")
        self.assertEqual(self.analyze(), (502, {"error": "invalid_answer"}))

    def test_ai_sees_no_food(self):
        self.fake.answer_openai('{"items": []}')
        self.assertEqual(self.analyze(), (200, {"items": []}))

    def test_content_as_list_of_parts(self):
        body = {"choices": [{"message": {"content": [{"type": "text", "text": GOOD_ANSWER}]}}]}
        self.fake.reply = (200, {}, json.dumps(body).encode())
        self.assertEqual(len(self.analyze()[1]["items"]), 2)

    def test_logs_hold_no_note_token_image_or_answer(self):
        self.fake.answer_openai(GOOD_ANSWER)
        self.analyze(note="SECRET-NOTE-4711")
        self.call("GET", "/v1/status", token="wrong-token-0815")
        text = "\n".join(self.logs)
        for secret in ("SECRET-NOTE-4711", self.token, "wrong-token-0815", base64.b64encode(JPEG).decode()[:40],
                       "Haferflocken", "sk-test"):
            self.assertNotIn(secret, text)
        self.assertIn("POST /v1/analyze 200", text)

    def test_photo_is_never_written_to_disk(self):
        self.fake.answer_openai(GOOD_ANSWER)
        self.analyze()
        self.assertEqual(sorted(os.listdir(self.tmp.name)), ["cert.pem", "key.pem", "token"])

    def test_plain_http_to_tls_port_does_not_break_the_server(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=5) as s:
            s.sendall(b"GET /v1/status HTTP/1.0\r\n\r\n")
            s.recv(100)
        self.assertEqual(self.call("GET", "/v1/status")[0], 200)
        for _ in range(50):
            if any("connection error" in line for line in self.logs):
                break
            time.sleep(0.02)
        self.assertTrue(any("connection error" in line for line in self.logs))

    def test_stalled_client_does_not_block_others(self):
        stalled = socket.create_connection(("127.0.0.1", self.port), timeout=5)
        self.addCleanup(stalled.close)  # connected, never starts the TLS handshake
        self.assertEqual(self.call("GET", "/v1/status")[0], 200)

    def test_parallel_photos(self):
        self.fake.answer_openai(GOOD_ANSWER)
        self.fake.delay = 0.3
        results = []
        threads = [threading.Thread(target=lambda: results.append(self.analyze()[0])) for _ in range(4)]
        started = time.monotonic()
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        self.assertEqual(results, [200] * 4)
        self.assertLess(time.monotonic() - started, 1.0)  # handled side by side, not one after another


class AnthropicServerTest(ServerTestBase):
    provider = "anthropic"

    def test_analyze_with_anthropic(self):
        self.fake.answer_anthropic(GOOD_ANSWER)
        status, body = self.analyze(note="200 g on the scale")
        self.assertEqual(status, 200)
        self.assertEqual(body["items"][0]["name_en"], "rolled oats")
        sent = self.fake.requests[0]
        self.assertEqual(sent["path"], "/v1/messages")
        self.assertEqual(sent["headers"].get("Authorization"), "Bearer sk-test")
        self.assertEqual(sent["headers"].get("anthropic-version"), "2026-10-21")
        payload = self.fake.last_json()
        self.assertNotIn("temperature", payload)
        self.assertEqual(payload["messages"][0]["content"][1]["text"], "Note from the user: 200 g on the scale")

    def test_answer_split_over_several_text_blocks(self):
        half = len(GOOD_ANSWER) // 2
        body = {"content": [{"type": "text", "text": GOOD_ANSWER[:half]}, {"type": "thinking", "thinking": "{"},
                            {"type": "text", "text": GOOD_ANSWER[half:]}]}
        self.fake.reply = (200, {}, json.dumps(body).encode())
        self.assertEqual(len(self.analyze()[1]["items"]), 2)

    def test_overloaded_provider(self):
        self.fake.reply = (529, {}, b'{"type": "error"}')
        self.assertEqual(self.analyze(), (502, {"error": "provider_error", "provider_status": 529}))


class OllamaServerTest(ServerTestBase):
    provider = "ollama"
    api_key = ""

    def test_analyze_with_ollama(self):
        self.fake.answer_openai(GOOD_ANSWER)
        status, body = self.analyze(note="ate half")
        self.assertEqual(status, 200)
        self.assertEqual(len(body["items"]), 2)
        sent = self.fake.requests[0]
        self.assertEqual(sent["path"], "/v1/chat/completions")
        self.assertIsNone(sent["headers"].get("Authorization"))
        payload = self.fake.last_json()
        self.assertEqual(payload["reasoning_effort"], "none")
        self.assertEqual(payload["response_format"]["json_schema"]["schema"], bridge.ANSWER_SCHEMA)


class TimeoutTest(ServerTestBase):
    timeout = 0.5

    def test_slow_provider_gives_504(self):
        self.fake.answer_openai(GOOD_ANSWER)
        self.fake.delay = 2
        self.assertEqual(self.analyze(), (504, {"error": "provider_timeout"}))


class UnreachableTest(ServerTestBase):
    def point_at(self, base_url):
        self.server.cfg = bridge.Config.from_env({"VIGORE_PROVIDER": "ollama", "VIGORE_BASE_URL": base_url,
                                                  "VIGORE_MODEL": "m"})

    def test_stopped_ai_server_gives_503_and_status_says_so(self):
        self.point_at(f"http://127.0.0.1:{free_port()}/v1")  # computer on, nothing listening
        self.assertEqual(self.analyze(), (503, {"error": "provider_unreachable"}))
        self.assertFalse(self.call("GET", "/v1/status")[1]["ai_reachable"])

    def test_switched_off_computer_is_reported_within_seconds(self):
        # A non-answering address, like the AI computer at night (TEST-NET-1, never routed).
        self.point_at("http://192.0.2.1:11434/v1")
        started = time.monotonic()
        self.assertEqual(self.analyze(), (503, {"error": "provider_unreachable"}))
        self.assertLess(time.monotonic() - started, bridge.CONNECT_TIMEOUT + 2)  # not VIGORE_TIMEOUT (120 s)


@unittest.skipUnless(hasattr(os, "getuid") and os.getuid() == 0, "needs root, like the container start")
class RootStartTest(unittest.TestCase):
    """Started as root with a root-owned folder (what CasaOS does): the bridge must take it over and drop root."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()  # root-owned, like /DATA/AppData/<app>
        self.addCleanup(subprocess.run, ["rm", "-rf", self.tmp])
        self.data = os.path.join(self.tmp, "data")
        os.makedirs(self.data)
        os.chmod(self.tmp, 0o755)
        os.chmod(self.data, 0o755)
        with open(os.path.join(self.data, "stray-root-file"), "w"):
            pass
        os.symlink("/etc/hostname", os.path.join(self.data, "link-to-system-file"))

    def test_takes_over_folder_and_runs_as_bridge_user(self):
        port = free_port()
        env = {"PATH": os.environ["PATH"], "VIGORE_MODEL": "m", "VIGORE_API_KEY": "k",
               "VIGORE_DATA": self.data, "VIGORE_PORT": str(port)}
        process = subprocess.Popen([sys.executable, BRIDGE_PY], env=env, stdout=subprocess.PIPE,
                                   stderr=subprocess.STDOUT, text=True)
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.wait, 10)
        self.addCleanup(process.terminate)
        lines = []
        while not any("certificate SHA-256" in line for line in lines):
            line = process.stdout.readline()
            self.assertTrue(line, "bridge exited early: " + "".join(lines))
            lines.append(line)
        with open(f"/proc/{process.pid}/status") as f:
            uids = next(line for line in f if line.startswith("Uid:")).split()[1:]
        self.assertEqual(set(uids), {str(bridge.BRIDGE_UID)})  # real, effective, saved and fs uid
        for name in ("", "token", "cert.pem", "key.pem", "stray-root-file"):
            self.assertEqual(os.lstat(os.path.join(self.data, name)).st_uid, bridge.BRIDGE_UID, name)
        self.assertEqual(os.stat("/etc/hostname").st_uid, 0)  # a symlink's target is never taken over

    def test_unusable_folder_gives_a_clear_error(self):
        blocker = os.path.join(self.tmp, "a-file")
        with open(blocker, "w"):
            pass
        env = {"PATH": os.environ["PATH"], "VIGORE_MODEL": "m", "VIGORE_DATA": os.path.join(blocker, "data")}
        result = subprocess.run([sys.executable, BRIDGE_PY], env=env, capture_output=True, timeout=30)
        self.assertEqual(result.returncode, 1)
        self.assertIn(b"data folder error", result.stderr)


class CommandLineTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeProvider()
        self.addCleanup(self.fake.close)
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.env = {"PATH": os.environ["PATH"], "VIGORE_BASE_URL": self.fake.base_url, "VIGORE_MODEL": "test-model",
                    "VIGORE_API_KEY": "sk-test", "VIGORE_DATA": self.tmp.name}

    def run_bridge(self, *args, stdin=None):
        return subprocess.run([sys.executable, BRIDGE_PY, *args], env=self.env, input=stdin,
                              capture_output=True, timeout=30)

    def test_try_prints_items(self):
        self.fake.answer_openai(GOOD_ANSWER)
        photo = os.path.join(self.tmp.name, "meal.jpg")
        with open(photo, "wb") as f:
            f.write(JPEG)
        result = self.run_bridge("try", photo, "ate", "half")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout)["items"][1]["name_de"], "Banane")
        self.assertEqual(self.fake.last_json()["messages"][1]["content"][0]["text"], "Note from the user: ate half")

    def test_try_reads_stdin(self):
        self.fake.answer_openai(GOOD_ANSWER)
        result = self.run_bridge("try", "-", stdin=JPEG)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_try_rejects_non_images_and_reports_provider_errors(self):
        self.assertEqual(self.run_bridge("try", "-", stdin=b"hello").returncode, 1)
        self.assertEqual(self.run_bridge("try", "/does/not/exist.jpg").returncode, 1)
        self.fake.reply = (403, {}, b"{}")
        result = self.run_bridge("try", "-", stdin=JPEG)
        self.assertEqual(result.returncode, 1)
        self.assertIn(b"provider_error (provider answered HTTP 403)", result.stderr)

    def test_config_error_exits_with_2(self):
        del self.env["VIGORE_MODEL"]
        result = self.run_bridge()
        self.assertEqual(result.returncode, 2)
        self.assertIn(b"VIGORE_MODEL is not set", result.stderr)

    def test_start_prints_pairing_and_serves(self):
        port = free_port()
        self.env["VIGORE_PORT"] = str(port)
        process = subprocess.Popen([sys.executable, BRIDGE_PY], env=self.env, stdout=subprocess.PIPE,
                                   stderr=subprocess.STDOUT, text=True)
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.wait, 10)
        self.addCleanup(process.terminate)
        lines = []
        while not any("certificate SHA-256" in line for line in lines):
            line = process.stdout.readline()
            self.assertTrue(line, "bridge exited early: " + "".join(lines))
            lines.append(line)
        token = next(line for line in lines if "pairing token:" in line).split("pairing token: ")[1].strip()
        printed = next(line for line in lines if "certificate SHA-256" in line).split(": ")[1].strip()
        context = ssl.create_default_context()
        context.check_hostname = False
        context.verify_mode = ssl.CERT_NONE
        conn = http.client.HTTPSConnection("127.0.0.1", port, context=context, timeout=10)
        conn.connect()
        der = conn.sock.getpeercert(binary_form=True)
        conn.request("GET", "/v1/status", headers={"Authorization": f"Bearer {token}"})
        self.assertEqual(conn.getresponse().status, 200)
        conn.close()
        self.assertEqual(printed, ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest()))


if __name__ == "__main__":
    unittest.main()
