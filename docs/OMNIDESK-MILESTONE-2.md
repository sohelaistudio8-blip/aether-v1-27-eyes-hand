# OMNIDESK Milestone 2 — Multi-agent workspaces and live control

Date: 2026-12-29 · Version: AETHER 1.25.0 (backend 1.0.0 API)

## What this milestone adds

1. **Per-agent isolated workspace**
   - Root: `<OMNIDESK_WORKSPACE>/agents/<agent>/` where agent is one of
     `jarvis, nova, echo, atlas, sage, cipher, orbit, pixel`.
   - Shell commands run with cwd inside the agent directory. File list/upload/download/delete
     with `?agent=<id>` stay inside that directory (absolute paths and `..` are rejected).
   - Task result paths are `agents/<agent>/screenshots/...`.
   - **Honest limit:** this is directory/context isolation on ONE computer. It is not a
     separate machine or container per agent.

2. **Per-agent browser context**
   - One Playwright browser process with one `BrowserContext` + page per agent.
   - Cookies/storage are separate per agent. Not a separate browser install or OS user.

3. **Live sessions**
   - `POST /api/sessions {agent}` → session id (status `running`).
   - `GET /api/sessions` (`active_only`), `GET /api/sessions/{id}`.
   - `POST /api/sessions/{id}/heartbeat|pause|resume|stop`.
   - `GET /api/sessions/{id}/logs` (audit entries of that session).
   - `WS /ws/control/{session_id}?token=...` — authenticated control channel (ping/status and
     pause/resume/stop commands; invalid token → close 4401).
   - `POST /api/tasks` accepts `session_id`; a task with a foreign or ended session is rejected.
   - Paused session → its queued tasks wait; other agents' tasks continue.

4. **Real cancellation**
   - `POST /api/tasks/{id}/cancel` cancels a queued or awaiting task, and kills a running shell
     process group (`killpg`, SIGTERM then SIGKILL) inside the container.

5. **Per-agent queue limit**
   - `OMNIDESK_AGENT_MAX_PENDING` (default 20): a flooded agent gets HTTP 429 while other agents
     keep working.

6. **Android live control**
   - Virtual Computer screen creates a session on connect, sends heartbeats, shows the session
     state, and has Pause / Resume / Stop buttons. Tasks are created with that session id.
   - `OmniDesk.wsControlUrl()` builds the session control WebSocket URL. The Android app does not
     yet hold a persistent control WebSocket; it uses REST session calls (reported as partial).

## API additions (all need `Authorization: Bearer <OMNIDESK_TOKEN>`)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/sessions` | create session `{agent?}` |
| GET | `/api/sessions?active_only=true` | list sessions |
| GET | `/api/sessions/{id}` | one session |
| POST | `/api/sessions/{id}/heartbeat` | keep alive |
| POST | `/api/sessions/{id}/pause` | pause (queued tasks of this agent wait) |
| POST | `/api/sessions/{id}/resume` | resume |
| POST | `/api/sessions/{id}/stop` | stop (queued tasks of this session are cancelled) |
| GET | `/api/sessions/{id}/logs` | session audit log |
| WS | `/ws/control/{session_id}?token=…` | live control channel |
| GET/POST | `/api/files…?agent=` | agent workspace files |

## Not tested here (no Docker, no desktop, no phone)

- Real Xvfb/XFCE/x11vnc/noVNC desktop start/stop and real screenshots.
- Real Playwright browser actions and per-agent context isolation on a live Chromium.
- Real `killpg` on a long-running shell inside the container.
- Android UI session buttons and real WebSocket control on a phone.
- Docker image build (`docker compose build`).
