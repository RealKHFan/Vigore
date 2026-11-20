"""Installs the bridge both ways README.md describes and checks each end to end:
1. command line: docker compose with compose.yaml (builds the image),
2. CasaOS: casaos-compose.yaml with a root-owned app folder, using the image built in 1.

Needs Docker and a free port 8787. Uses a fake AI on this machine, so no API key is spent.
Run from the bridge folder:  python3 tests/docker_smoke.py
"""
import base64
import hashlib
import http.client
import json
import os
import shutil
import ssl
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_bridge import GOOD_ANSWER, JPEG, FakeProvider  # noqa: E402

BRIDGE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOCAL_IMAGE = "vigore-bridge:local"


def run(*args, stdin=None, check=True):
    result = subprocess.run(args, input=stdin, capture_output=True, timeout=600)
    if check and result.returncode != 0:
        raise SystemExit(f"failed: {' '.join(args)}\n{result.stdout.decode()}{result.stderr.decode()}")
    return result


def https(path, token=None, body=None):
    context = ssl.create_default_context()
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    conn = http.client.HTTPSConnection("127.0.0.1", 8787, context=context, timeout=30)
    conn.connect()
    der = conn.sock.getpeercert(binary_form=True)
    headers = {"Authorization": f"Bearer {token}"} if token else {}
    conn.request("POST" if body else "GET", path, body=body, headers=headers)
    response = conn.getresponse()
    data = response.read()
    conn.close()
    payload = json.loads(data) if response.getheader("Content-Type", "").startswith("application/json") else data
    return response.status, payload, ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest())


def wait_for_pairing(compose, service):
    logs = ""
    for _ in range(90):
        logs = run(*compose, "logs", service).stdout.decode()
        last_start = logs.split("listening on")[-1]
        if "certificate SHA-256" in last_start:
            return last_start.split("pairing token: ")[1].split()[0], last_start.split("certificate SHA-256: ")[1].split()[0]
        time.sleep(1)
    raise SystemExit("bridge did not start:\n" + logs)


def bridge_process_uid():
    rows = run("docker", "top", "vigore-bridge", "-eo", "pid,uid,args").stdout.decode().splitlines()
    return next(row.split()[1] for row in rows if row.split()[2:3] == ["python"])  # not docker-init above it


def check(results, name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (f"  ({detail})" if detail and not ok else ""))
    results.append(ok)


def checks(label, compose, service, results):
    token, fingerprint = wait_for_pairing(compose, service)
    c = lambda name, ok, detail="": check(results, f"[{label}] {name}", ok, detail)  # noqa: E731

    status, body, served = https("/v1/status", token)
    c("status over TLS with the printed token", status == 200 and body.get("ok"), body)
    c("served certificate matches the printed fingerprint", served == fingerprint)
    c("wrong token is refused", https("/v1/status", "wrong")[0] == 401)
    landing = https("/")
    c("CasaOS tile page answers without a token", landing[0] == 200 and b"is running" in landing[1])

    photo = json.dumps({"image": base64.b64encode(JPEG).decode(), "note": "ate half"}).encode()
    status, body, _ = https("/v1/analyze", token, photo)
    c("photo goes container -> AI -> back", status == 200 and len(body.get("items", [])) == 2, body)

    uid = bridge_process_uid()
    c("server runs as the bridge user, not root", uid == "10001", uid)
    files = run(*compose, "exec", "-T", service, "ls", "-l", "/data").stdout.decode()
    c("token and key are private (-rw-------, bridge)",
      all("-rw------- 1 bridge bridge" in line for line in files.splitlines()[1:]), files)
    c("app files are read-only", run(*compose, "exec", "-T", service, "touch", "/app/x", check=False).returncode != 0)

    tried = run(*compose, "exec", "-T", service, "python", "/app/bridge.py", "try", "-", "ate half", stdin=JPEG)
    c("'try' command works inside the container", json.loads(tried.stdout)["items"][0]["name_de"] == "Haferflocken")

    started = time.monotonic()
    run(*compose, "restart", service)
    stop_seconds = time.monotonic() - started
    time.sleep(1)
    c("restart keeps token and certificate", wait_for_pairing(compose, service) == (token, fingerprint))
    c("stops quickly (init passes the signal on)", stop_seconds < 8, f"{stop_seconds:.1f}s")
    c("works again after restart", https("/v1/status", token)[0] == 200)
    logs = run(*compose, "logs", service).stdout.decode()
    c("logs hold no note, photo or answer", "ate half" not in logs and "Haferflocken" not in logs and "sk-test" not in logs)


def main():
    fake = FakeProvider(host="0.0.0.0")
    fake.answer_openai(GOOD_ANSWER)
    fake_url = f"http://host.docker.internal:{fake.port}/v1"
    workdir = tempfile.mkdtemp()
    results = []
    cli = casa = None
    try:
        # 1. command-line install, exactly as README: copy the folder, write bridge.env, compose up --build
        for name in ("bridge.py", "Dockerfile", "compose.yaml", ".dockerignore", "casaos-compose.yaml"):
            shutil.copy(os.path.join(BRIDGE_DIR, name), workdir)
        with open(os.path.join(workdir, "bridge.env"), "w") as f:
            f.write(f"VIGORE_PROVIDER=openai\nVIGORE_BASE_URL={fake_url}\nVIGORE_MODEL=test-model\nVIGORE_API_KEY=sk-test\n")
        with open(os.path.join(workdir, "cli-test.yaml"), "w") as f:
            f.write('services:\n  bridge:\n    extra_hosts:\n      - "host.docker.internal:host-gateway"\n')
        cli = ["docker", "compose", "-p", "vigore-smoke-cli", "-f", os.path.join(workdir, "compose.yaml"),
               "-f", os.path.join(workdir, "cli-test.yaml")]
        run(*cli, "up", "-d", "--build")
        checks("command line", cli, "bridge", results)
        run(*cli, "down", "-v")

        # 2. CasaOS install: its compose file with the app folder created by root (as CasaOS does),
        #    the settings filled in as you would in CasaOS's form, and the image from step 1.
        app_folder = os.path.join(workdir, "AppData", "vigore-bridge", "data")
        with open(os.path.join(workdir, "casaos-test.yaml"), "w") as f:
            f.write(f"""services:
  vigore-bridge:
    image: {LOCAL_IMAGE}
    pull_policy: never
    extra_hosts:
      - "host.docker.internal:host-gateway"
    environment:
      VIGORE_BASE_URL: {fake_url}
      VIGORE_MODEL: test-model
      VIGORE_API_KEY: sk-test
    volumes:
      - type: bind
        source: {app_folder}
        target: /data
        bind:
          create_host_path: true
""")
        casa = ["docker", "compose", "-p", "vigore-smoke-casaos", "-f", os.path.join(workdir, "casaos-compose.yaml"),
                "-f", os.path.join(workdir, "casaos-test.yaml")]
        run(*casa, "up", "-d")
        checks("CasaOS", casa, "vigore-bridge", results)
        owner = os.stat(os.path.join(app_folder, "token")).st_uid
        check(results, "[CasaOS] root-made app folder now belongs to the bridge user", owner == 10001, owner)
    finally:
        for compose in (cli, casa):
            if compose:
                run(*compose, "down", "-v", check=False)
        run("docker", "rmi", LOCAL_IMAGE, check=False)
        subprocess.run(["docker", "run", "--rm", "-v", f"{workdir}:/w", "python:3.13-slim", "rm", "-rf", "/w/AppData"],
                       capture_output=True)  # files now owned by uid 10001
        shutil.rmtree(workdir, ignore_errors=True)
        fake.close()
    print(f"{sum(results)}/{len(results)} checks passed")
    return 0 if results and all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
