# AETHER OMNIDESK — First Milestone

"Think independently. Prepare intelligently. Execute with permission. Verify honestly."

Scope of this milestone (nothing else): **one working virtual computer linked to Jarvis**.

## Backend (`omnidesk/`)
Python FastAPI, REST + WebSocket, SQLite state, in-process background worker.

| File | Purpose |
|---|---|
| `omnidesk/backend/app/main.py` | FastAPI app: `/health`, `/api/*` (Bearer auth), `/ws/screen` (JPEG frames) |
| `omnidesk/backend/app/auth.py` | token compare (constant time), local HTTP allowed, remote requires HTTPS |
| `omnidesk/backend/app/computer.py` | `LocalComputer`: start/stop Xvfb + XFCE + x11vnc + noVNC processes, JPEG screenshot via ImageMagick `import` |
| `omnidesk/backend/app/browser.py` | Playwright/Chromium actions: open, click, fill, press, text, title, wait, screenshot, close |
| `omnidesk/backend/app/tasks.py` | persistent task queue (`shell`, `browser`, `screenshot`, `file.delete`), worker loop, approval gate, restart recovery |
| `omnidesk/backend/app/files.py` | workspace list/upload/download/delete with path-escape protection |
| `omnidesk/backend/app/store.py` | SQLite: tasks, audit log, key/value state |
| `omnidesk/backend/app/config.py` | env settings |
| `omnidesk/Dockerfile`, `docker-compose.yml`, `docker/entrypoint.sh`, `.env.example`, `README.md` | Debian + XFCE + Chromium + noVNC + Playwright + backend in one container |
| `omnidesk/backend/tests/` | 14 pytest tests, no Docker / desktop / Playwright needed (fake computer + fake browser) |

Key behaviour:
- Sensitive kinds (`shell`, `browser`, `file.delete`) never run without `approved: true`. The
  `/api/terminal`, `/api/browser`, `/api/files/delete` shortcuts always queue as `awaiting_approval`.
- Honest results: `done` only with a real result; non-zero shell exit / timeout / browser error → `failed` with the real error.
- Background: the worker lives in the backend container, so tasks continue when the Android app is
  closed. After a backend restart, queued tasks continue and an interrupted `running` task is retried,
  up to `OMNIDESK_TASK_MAX_ATTEMPTS` (then `failed`, "Interrupted too many times").
- Audit log for computer start/stop, task create/approve/reject/cancel/done/failed, file upload/download/delete, recovery.
- Remote connections need HTTPS (403 over plain HTTP from non-loopback hosts) unless
  `OMNIDESK_ALLOW_INSECURE_REMOTE=1` for a trusted private network.

## Android side (in the existing AETHER app, package unchanged)
| File | Change |
|---|---|
| `net/OmniDesk.kt` | `OmniDesk` pure helpers (URL normalize, local-host check, HTTPS rule, honest status/task/list formatting) + `OmniDeskClient` over `HttpURLConnection`; no URL/token in code |
| `data/Prefs.kt` | `omniDeskUrl`, `omniDeskToken` in EncryptedSharedPreferences |
| `ui/VirtualComputerScreen.kt` | dashboard: connection settings, start/stop, live screen (JPEG frames from `/api/computer/screenshot`), task list, terminal command box (approval card first); browser control comes through the `virtual_computer` tool in chat/voice |
| `tools/Tools.kt` | new `virtual_computer` tool (status, start, stop, terminal, browser, screenshot, task, tasks, task_cancel) |
| `tools/ToolExecutor.kt` | `virtualComputer(args)`: reads saved URL/token, calls the backend, polls tasks, returns real result/error; `computerNeedsConfirm` forces the approval card for `terminal` and `browser`, with summary text |
| `AppViewModel.kt` | `omniDeskUrl` / `omniDeskToken` accessors + `approveComputerAction(...)` using the existing `askConfirm` card |
| `MainActivity.kt` | `showVirtual` route; Virtual Computer opened from Agents tab / Settings; old tabs untouched |
| `ui/AgentsScreen.kt`, `ui/SettingsScreen.kt` | "Virtual Computer (OMNIDESK)" card with "Open Virtual Computer" button (optional callback defaults keep old call sites valid) |

Chat and voice both use the same tool pipeline, so commands like "virtual computer-এ ls চালাও" or
"ব্রাউজারে example.com খুলে টাইটেল বল" go through `virtual_computer`; sensitive ones stop at the
existing approval card first. Results come back in chat and are spoken in live calls.

Not in this milestone: 7–8 separate agent computers, Rust engine, fleet/self-healing, real phone
number/Twilio, Windows bridge.
