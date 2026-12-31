# AETHER Backend (Cloudflare Worker)

Small backend for AETHER voice. It keeps the real Gemini API key on the server:

- **WebSocket relay** `/v1/live/ws`: the Android app opens a WebSocket to this Worker with its own
  app token (`AETHER_BACKEND_TOKEN`). The Worker opens the Gemini Live WebSocket
  (`BidiGenerateContent`) with the real key on the server side and relays text and binary frames
  unchanged in both directions. The real key never reaches the app, URL, logs or replies.
- **Token broker** `/v1/live/token`: optional endpoint that creates a short-lived Gemini Live
  ephemeral token (`v1beta/auth_tokens`). Kept for compatibility and tests.

Why the relay: real testing on 2026-12-30 showed that with this Google account/key an ephemeral
token alone was rejected on the Live WebSocket (`CLOSED 1008 "Permission denied on the service"`).
A connection worked only when the real API key was also present. The relay keeps that key on the
server.

The old `aether-voice-server/` folder is unchanged and kept as a separate path.

## Endpoints

| Method | Path | Auth | What it does |
| --- | --- | --- | --- |
| GET | `/health` | public | `{"status":"ok","service":"aether-backend","version":"1.1.0"}` |
| GET | `/v1/service/status` | `Authorization: Bearer <AETHER_BACKEND_TOKEN>` | Config facts: whether the Gemini key is set, allowed models, relay path, token lifetimes. No secrets. |
| GET (Upgrade: websocket) | `/v1/live/ws?model=<id>` | `Authorization: Bearer <AETHER_BACKEND_TOKEN>` or `?token=<app token>` | Relay to Gemini Live. Optional `model` (default `gemini-3.8-live`, must be in `ALLOWED_MODELS`). The first client `setup` frame gets `setup.model = "models/<model>"`. |
| POST | `/v1/live/token` | `Authorization: Bearer <AETHER_BACKEND_TOKEN>` | Optional body `{"model":"gemini-live-1"}`. Returns a single-use Gemini Live ephemeral token. |

Relay rules:

- Missing/wrong app token -> HTTP 401 `{"error":"unauthorized"}` (before any upgrade).
- Not a WebSocket upgrade -> HTTP 426 `{"error":"upgrade_required"}`.
- Model not in `ALLOWED_MODELS` -> HTTP 400 `{"error":"model_not_allowed"}`.
- Text and binary frames are forwarded as-is. Client close closes upstream with the same code;
  upstream close/error closes the client with the same code (1006 and other reserved codes become
  1011, because they cannot be sent in a close frame).
- The upstream URL contains the real key (`?key=...`) only inside the Worker. It is never logged,
  returned, or sent to the client.

Error replies use short codes only: `unauthorized` (401), `upgrade_required` (426),
`backend_token_missing` / `gemini_key_missing` (503), `model_not_allowed` (400),
`gemini_rate_limited` (429), `gemini_key_rejected`, `gemini_unreachable`, `gemini_upstream_error`,
`gemini_bad_reply` (502). Secrets are never logged or returned.

## Secrets and config

Worker secrets (never in git, code, logs or chat):

- `GEMINI_API_KEY` - the real Gemini API key, server side only.
- `AETHER_BACKEND_TOKEN` - a long random token the Android app sends as Bearer.

Non-secret vars in `wrangler.toml`: `ALLOWED_MODELS` (default order: `gemini-3.8-live`,
`gemini-live-1`, `gemini-2.5-flash-native-audio-preview-12-2025`), `GEMINI_TOKEN_TTL_SECONDS`
(default 1800), `GEMINI_SESSION_START_TTL_SECONDS` (default 60). Token TTL is clamped to 30 s - 20 h,
session-start TTL to 5 s - token TTL.

`.env.example` and `.dev.vars.example` list the two secret names with empty values. For local
`wrangler dev`, copy `.dev.vars.example` to `.dev.vars` and fill real values. `.dev.vars` is gitignored.

## Tests and local run

```bash
cd aether-backend
node --test test/*.test.js     # unit tests, mock upstream fetch/sockets, no network, no real keys
npm install                    # only needed for wrangler (dev/deploy)
npx wrangler dev               # local Worker on http://127.0.0.1:8787 with .dev.vars
npx wrangler deploy --dry-run  # config check
```

## Deploy checklist

1. `cd aether-backend && npm install`
2. `npx wrangler login` or set `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID`.
3. `npx wrangler secret put GEMINI_API_KEY`
4. `npx wrangler secret put AETHER_BACKEND_TOKEN` (long random string, for example `openssl rand -hex 32`).
5. `npx wrangler deploy` - note the printed URL.
6. Check: `curl https://<worker>/health` and
   `curl -H "Authorization: Bearer <app token>" https://<worker>/v1/service/status`.
7. Real relay probe (app token in query, never print it): open
   `wss://<worker>/v1/live/ws?model=gemini-3.8-live&token=<app token>`, send a `setup` message,
   and expect a `setupComplete` message.
8. In the AETHER app: Settings -> Voice engine -> "Gemini Live backend" -> paste the Worker URL and
   the app token -> Save. Start a call.

Free plan note: Workers free plan supports WebSocket and gives 100,000 requests per day. No
Durable Object is needed for this plain relay. Gemini's free API quota is the real limit for voice
minutes.
