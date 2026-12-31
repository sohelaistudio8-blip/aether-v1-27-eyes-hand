# AETHER OMNIDESK — First Milestone (one Jarvis virtual computer)

"Think independently. Prepare intelligently. Execute with permission. Verify honestly."

This folder is the **backend** part of AETHER OMNIDESK. Milestone 1 is deliberately small:
**one working virtual computer linked to Jarvis**, controllable from the AETHER Android app
(Virtual Computer screen and chat/voice commands).

Later stages (NOT in this milestone): 7–8 separate agent computers, Rust engine, fleet /
self-healing, real phone number / Twilio, Windows bridge.

## What is inside

```
omnidesk/
├── Dockerfile              # Debian bookworm + Xvfb + XFCE + x11vnc + noVNC + Chromium (Playwright) + FastAPI
├── docker-compose.yml      # one service, ports 8000 (API) and 6080 (noVNC), persistent volumes
├── .env.example            # token + limits + HTTPS rule
├── docker/entrypoint.sh
├── backend/
│   ├── requirements.txt
│   ├── app/
│   │   ├── main.py         # FastAPI app: REST + /ws/screen WebSocket
│   │   ├── auth.py         # Bearer token, local HTTP ok, remote requires HTTPS
│   │   ├── computer.py     # start/stop desktop session, screenshot
│   │   ├── browser.py      # Playwright/Chromium browser actions
│   │   ├── tasks.py        # persistent task queue + in-process worker + recovery
│   │   ├── files.py        # workspace upload/download/list/delete (no path escape)
│   │   ├── store.py        # SQLite (tasks, audit, state)
│   │   └── config.py       # env settings
│   └── tests/              # pytest tests that run WITHOUT Docker or a desktop
└── workspace/              # (created at runtime) files, screenshots
```

## Backend API (all `/api/*` need `Authorization: Bearer <OMNIDESK_TOKEN>`)

| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | public health check |
| GET | `/api/status` | version, computer state, task counts, capabilities, noVNC path |
| POST | `/api/computer/start` · `/api/computer/stop` | start/stop the virtual desktop |
| GET | `/api/computer/screenshot` | JPEG screenshot of the desktop (503 if stopped) |
| WS | `/ws/screen?token=…` | live JPEG frames (~1 fps, `OMNIDESK_STREAM_FPS`) |
| POST | `/api/tasks` | `{kind, payload, agent?, approved?}` → queued or awaiting_approval |
| GET | `/api/tasks` · `/api/tasks/{id}` | task list / status |
| POST | `/api/tasks/{id}/approve` | `{approved:true}` runs it, `{approved:false}` cancels it |
| POST | `/api/tasks/{id}/cancel` | cancel queued/awaiting task (running tasks are not killed) |
| POST | `/api/terminal` | shell command shortcut → always `awaiting_approval` |
| POST | `/api/browser` | browser action list shortcut → always `awaiting_approval` |
| GET | `/api/files?path=` | list workspace files |
| POST | `/api/files/upload?path=` | multipart upload (size limit `OMNIDESK_MAX_UPLOAD_MB`) |
| GET | `/api/files/download?path=` | download a file |
| POST | `/api/files/delete` | delete shortcut → `awaiting_approval` task |
| GET | `/api/audit` | audit log (who did what, ok/failed) |
| POST | `/api/sessions` | 1.25.0: create a live session `{agent?}` |
| GET | `/api/sessions?active_only=true` | list sessions |
| GET | `/api/sessions/{id}` | one session |
| POST | `/api/sessions/{id}/heartbeat` · `/pause` · `/resume` · `/stop` | session control |
| GET | `/api/sessions/{id}/logs` | session audit log |
| WS | `/ws/control/{session_id}?token=…` | live control channel (ping/status/pause/resume/stop) |
| GET/POST | `/api/files…?agent=<id>` | per-agent workspace files |

Task kinds: `shell`, `browser`, `screenshot`, `file.delete`.
Browser actions: `open {url}`, `click {selector}`, `fill {selector,text}`, `press {key}`,
`text {selector}`, `title`, `wait {ms}`, `screenshot`, `close`.

**Sensitive actions** (`shell`, `browser`, `file.delete`) never run until `approved: true`.
The Android app shows its existing approval card first; the backend enforces the same rule
independently. Every task stores honest status (`done` only with a real result, `failed` with
the real error) and is written to the audit log.

**Background tasks**: the worker runs inside the backend container, so tasks continue after the
Android app is closed. Tasks live in SQLite. After a backend restart, queued tasks continue and a
task that was `running` when the process died is retried; after `OMNIDESK_TASK_MAX_ATTEMPTS`
it is marked failed ("Interrupted too many times") instead of pretending to succeed.

## Run locally with Docker (recommended; gives the real desktop)

Requirements: Docker + Docker Compose on a Linux machine / VPS.

```bash
cd omnidesk
cp .env.example .env
# edit .env: set OMNIDESK_TOKEN=$(openssl rand -hex 32)
docker compose up --build -d
docker compose logs -f omnidesk
curl -s http://127.0.0.1:8000/health
```

Then open the AETHER app → **Virtual Computer** → Server URL `http://127.0.0.1:8000` (or your
machine's LAN address with HTTPS/proxy) + the token → **Save** → **Start Computer**.
Start the desktop manually with "Start Computer" or set `OMNIDESK_AUTOSTART=1` in `.env`.

Optional: noVNC web desktop is on `http://127.0.0.1:6080/novnc/vnc.html` (inside the container
websockify listens on 6080 and proxies to x11vnc on 5900).

## Run locally WITHOUT Docker (development / tests)

Desktop processes (Xvfb, xfce4-session, x11vnc, websockify, ImageMagick `import`) must exist on
the machine; otherwise `Start Computer` returns an honest 503 error and everything else still works.

```bash
cd omnidesk/backend
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
# tests (no Docker, no Playwright browser, no desktop needed):
pytest -q
# run the API:
export OMNIDESK_TOKEN=$(openssl rand -hex 32)
export OMNIDESK_DATA_DIR=../data OMNIDESK_WORKSPACE=../workspace
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

## Later: free cloud / VPS

1. Take any free/cheap Linux VPS (for example a free-tier cloud VM with 1–2 GB RAM; Chromium
   works better with ≥ 2 GB RAM). Install Docker + compose plugin.
2. Copy `omnidesk/` to the VPS, create `.env` with a long `OMNIDESK_TOKEN` and set
   `OMNIDESK_BIND=127.0.0.1`. Run `docker compose up --build -d`.
3. **HTTPS for remote access** (required by default): put a TLS reverse proxy in front of port
   8000 — for example Caddy with a domain (`your-domain.example` → `reverse_proxy 127.0.0.1:8000`,
   Caddy gets a free Let's Encrypt certificate automatically) or Cloudflare Tunnel.
   Without HTTPS, remote requests get HTTP 403 unless you explicitly set
   `OMNIDESK_ALLOW_INSECURE_REMOTE=1` on a trusted private network (Tailscale/WireGuard).
4. In the Android app: **Virtual Computer → Settings** → Server URL
   `https://your-domain.example` + the same token. Nothing is hardcoded in the APK; the URL and
   token are stored only on the device (SharedPreferences).
5. Keep the token secret. Rotate it by changing `.env` and restarting the container.

## Security notes

- Single shared bearer token, constant-time compare. Empty token refuses to start.
- Loopback clients may use HTTP; remote clients must use HTTPS (403 otherwise).
- Shell runs inside the container as the unprivileged `omnidesk` user, cwd inside `/workspace`,
  timeout ≤ 120 s, `OMNIDESK_TOKEN` removed from the child environment.
- File paths are confined to `/workspace`; absolute paths and `..` escapes are rejected.
- Every sensitive action needs explicit approval (Android approval card + backend `approved`).
- Audit log in SQLite (`/api/audit`).
- Limits: one desktop, `1280x800`, upload ≤ 25 MB by default.

## Known limits of this milestone (1.25.0)

- One virtual computer only. 1.25.0 adds per-agent isolated workspaces (`agents/<agent>/`),
  per-agent browser contexts, live sessions and real cancel of a running shell. These are
  directories/contexts on the SAME machine, not separate computers. Separate computers per agent,
  self-healing, phone/Twilio and Windows bridge are later stages.
- The Android app uses REST session calls; it does not hold a persistent `/ws/control` WebSocket yet.
- Android streams the desktop by polling `GET /api/computer/screenshot` JPEG frames
  (`/ws/screen` is available on the backend for future streaming); noVNC stays optional.
- The Android app cannot start the Docker container itself; "Start Computer" starts/stops the
  desktop session inside the already running backend container. The container uses
  `restart: unless-stopped` and keeps running when the app is closed.
