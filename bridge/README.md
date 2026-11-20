# vigore-bridge

A small server for your Raspberry Pi or home server. Vigore sends it a food photo (and an optional note). The bridge forwards both to a cloud AI and sends back a list of foods with estimated grams. The AI never gives nutrients: Vigore looks those up in BLS, USDA and Open Food Facts.

- Python standard library only. One file (`bridge.py`) in a Docker container. The image `ghcr.io/realkhfan/vigore-bridge` is built for amd64 and arm64 (Raspberry Pi) by this repo's GitHub Actions.
- **Providers:** any OpenAI-compatible API (OpenAI, Mistral, OpenRouter, a local server) or Anthropic. The API key stays on the server.
- **Security:**
  - A pairing token protects every request.
  - HTTPS uses a self-signed certificate that the app pins by its SHA-256 fingerprint.
  - The server takes over its data folder at start, then runs as an unprivileged user (uid 10001) with a read-only filesystem.
- **Privacy:**
  - Photos and notes stay in memory and are never written to disk.
  - The log records only method, path, status and time.
  - The AI provider does see the photo and note.

**Never forward port 8787 on the router.** The bridge is meant for your home network and VPN only. Install it **one way only**: CasaOS or the command line. Both use port 8787.

## Install as a CasaOS app (recommended)
1. In CasaOS, click **+** at the top right of the apps area → **Install a customized app** → the **import** icon (top right).
2. Paste the contents of [`casaos-compose.yaml`](casaos-compose.yaml) and submit.
3. In the form, fill in the environment variables (see [Settings](#settings)):
   - `VIGORE_MODEL` and `VIGORE_API_KEY`.
   - For a provider other than OpenAI, also `VIGORE_PROVIDER` and/or `VIGORE_BASE_URL`.

   Then click **Install**.
4. **Read the pairing details** in the app's logs in CasaOS (or `sudo docker logs vigore-bridge`): the `pairing token` and the `certificate SHA-256`. Vigore's pairing screen asks for both.
5. **Check it** from your PC or phone (home Wi-Fi or VPN). See [Check and try it](#check-and-try-it).

The app's tile opens a short "vigore-bridge … is running" page. Your browser warns about the self-signed certificate first; that's expected.

- **Data:** `/DATA/AppData/vigore-bridge/data` (token + certificate).
- **Change provider, model or key:** the app's settings in CasaOS → environment variables → save.
- **Update:** in the app's settings, change the image tag (e.g. `…:0.2.0` → the new version) → save. The token and certificate are kept.
- **New token and certificate** (e.g. if your phone is lost): stop the app, run `sudo rm -r /DATA/AppData/vigore-bridge/data`, start it again. Vigore has to pair again.

## Install from the command line
1. **Copy this folder to the server**, e.g. from your PC:
   ```
   scp -r bridge <user>@10.0.0.2:~/vigore-bridge
   ```
2. **Choose the AI:**
   ```
   cd ~/vigore-bridge
   cp bridge.env.example bridge.env
   chmod 600 bridge.env
   nano bridge.env
   ```
   Keep one provider block and fill in the model and API key.
3. **Start it:**
   ```
   sudo docker compose up -d --build
   ```
   The first build takes a few minutes on a Pi 4. After that it starts by itself with the Pi.
4. **Read the pairing details:** `sudo docker logs vigore-bridge`.

- **Update:** replace the files with the new version, then run `sudo docker compose up -d --build`.
- **Change provider or model:** edit `bridge.env`, then run `sudo docker compose up -d`.
- **New token and certificate:** `sudo docker compose down -v`, then `sudo docker compose up -d`.

## Check and try it
```
curl -k -H "Authorization: Bearer <token>" https://10.0.0.2:8787/v1/status
echo | openssl s_client -connect 10.0.0.2:8787 2>/dev/null | openssl x509 -noout -fingerprint -sha256
```
The first command should answer `{"ok": true, ...}`. The second should print the same fingerprint as the log.

**Try a real photo** (costs one AI request). Copy a meal photo of at most 5 MB to the server, then:
```
sudo docker exec -i vigore-bridge python /app/bridge.py try - "ate half" < meal.jpg
```
It prints the foods and grams the AI saw. If it fails, the message names the reason:
- `provider_error (provider answered HTTP 401)`: wrong API key.
- HTTP `404`: usually a wrong model name.
- `provider_timeout`: the AI took longer than `VIGORE_TIMEOUT`.
- `invalid_answer`: the model didn't reply with the requested JSON. Try another model.

## Settings
Environment variables, set in CasaOS's form or in `bridge.env`.

| Variable | Default | Meaning |
|---|---|---|
| `VIGORE_PROVIDER` | `openai` | `openai` (any OpenAI-compatible API) or `anthropic` |
| `VIGORE_BASE_URL` | the provider's official API | e.g. `https://api.mistral.ai/v1`; `http://` only for a server on your own network |
| `VIGORE_MODEL` | — (required) | A model that accepts images, e.g. `mistral-small-latest` or `claude-haiku-5-5` |
| `VIGORE_API_KEY` | — | Required for Anthropic; optional for a local OpenAI-compatible server |
| `VIGORE_TIMEOUT` | `60` | Seconds to wait for the AI |

## API (what the Vigore app uses)
Every request except `GET /` needs the header `Authorization: Bearer <token>`. Connect over HTTPS and accept the certificate only if its SHA-256 fingerprint matches the paired one.

**`GET /`** is a plain-text "is running" page for CasaOS's tile. It needs no token and shows no secrets.

**`GET /v1/status`** checks the connection:
```json
{"ok": true, "version": "0.2.0", "provider": "anthropic", "model": "claude-haiku-5-5"}
```

**`POST /v1/analyze`** with `Content-Type: application/json`:
```json
{"image": "<base64 JPEG, PNG or WebP, at most 5 MB>", "note": "ate half"}
```
The note is optional, at most 500 characters.

Answer:
```json
{"items": [
  {"name_en": "rolled oats", "name_de": "Haferflocken", "grams": 60, "preparation": "raw", "confidence": 0.8}
]}
```
- `grams`: whole number from 1 to 3000.
- `preparation`: one of raw, cooked, boiled, fried, baked, grilled, roasted, steamed, other.
- `confidence`: 0–1, or `null` if the AI gave none.
- One of the two names can be empty.
- At most 20 items.
- `{"items": []}` means the AI saw no food.

**Errors** are JSON with an `error` code:

| HTTP | `error` | Meaning |
|---|---|---|
| 400 | `bad_request` (+ `detail`) | Not JSON, image missing or not base64, not JPEG/PNG/WebP, note too long |
| 401 | `unauthorized` | Missing or wrong token |
| 404 / 405 | `not_found` / `method_not_allowed` | Wrong path or method |
| 411 | `length_required` | No Content-Length |
| 413 | `too_large` | Image over 5 MB or request over 8 MB |
| 502 | `provider_error` (+ `provider_status`) | The AI answered with an HTTP error (401 key, 404 model, 429 limit, 529 overloaded…) |
| 502 | `provider_unreachable` | No connection to the AI |
| 502 | `provider_bad_response` / `invalid_answer` | The AI's reply wasn't usable |
| 504 | `provider_timeout` | The AI took longer than `VIGORE_TIMEOUT` |
| 500 | `internal` | Bug in the bridge |

## Tests
Run these from this folder; GitHub Actions runs both on every change.
- **Unit and integration tests:** `python3 -m unittest discover -s tests -v`. They need Python 3 (tested with 3.13, the container's version) and `openssl`, and use a fake AI, so no key is used. They cover:
  - settings, pairing, the root start and the hand-over of the data folder (when run as root);
  - cleaning the AI's answer, every error case, both provider formats and timeouts;
  - redirects (never followed, so the key can't leak);
  - logs and disk staying free of photos and notes.
- **Docker check:** `python3 tests/docker_smoke.py`. It installs the bridge both ways described above and checks each end to end. That includes a root-owned app folder like CasaOS creates. It needs Docker and a free port 8787, so it isn't meant for a server where the real bridge is running.
