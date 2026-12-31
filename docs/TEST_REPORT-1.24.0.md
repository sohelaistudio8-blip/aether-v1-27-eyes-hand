# AETHER 1.24.0 + OMNIDESK first milestone — Test report (2026-12-28)

## Android
Command: `./gradlew testDebugUnitTest assembleRelease` → **BUILD SUCCESSFUL** (5m 09s).
- Unit tests: **357 run, 357 passed, 0 failed, 0 skipped, 0 errors**
  (previous 1.23.0 suite + new `Call1240Test` (8), `Jarvis1240Test` (12), `OmniDeskTest` (10)).
- `OmniDeskTest` runs the real `OmniDeskClient` against a loopback mock HTTP backend (token header,
  status/start/stop, JPEG screenshot magic check, task create/poll format, 401 and unreachable errors,
  HTTPS-for-remote rule, no hardcoded IP/URL, tool/approval/navigation wiring guards).
- APK: `aether/aether-1.24.0-release.apk`
  - size 22,456,848 bytes
  - sha256 `3406c85e1b56f6fe7fc12f81add0673831d09c48b6823ec123f9cf06b5b003e0`
  - versionName `1.24.0`, versionCode `53`, package `com.yasin.assistant`
  - permissions: identical list to 1.23.0 (41 uses-permission lines, sha256 of sorted lines
    `862d279bdc0e8d667e7e2f12a99e52febfbe494ab82334300a9e5f9b9bef8eb6`, diff empty) — no new permission
  - signer certificate SHA-256 `b62c9c5045c64d725a15d0f4bacb3c89280af93d0b6185c7c500566627bcee0a` (same key)
- Publish check: `https://aether-privacy-foxlbg.freebuff.site/3406c85e1b56/b1c04565adc5/aether-1.24.0-release.apk`
  → HTTP 200, 22,456,848 bytes, downloaded sha256 equal, `cmp` OK.
  Old links 1.23.0 / 1.22.0 / 1.21.0 → HTTP 200.

## OMNIDESK backend (Python, run without Docker)
Command: `pytest -q` in `omnidesk/backend` → **14 passed, 1 warning** (Python 3.12, FastAPI TestClient).
Covered: public health + token auth (401 without/wrong token, start refused with empty token),
local-HTTP/remote-HTTPS rule, computer start/stop/screenshot (503 when stopped), `/ws/screen`
binary JPEG frames + rejected bad token, shell task approval gate then real `echo` output, honest
failure on non-zero exit, reject/cancel, terminal/browser shortcuts always awaiting approval,
fake-browser actions + screenshot path + failure, screenshot task writes a real file in workspace,
file upload/list/download + path-escape/absolute blocked + delete through approval, restart recovery
(requeued interrupted task runs again; task at max attempts fails honestly; recovery audit line),
task manager timeout, shell-disabled and cwd-escape errors.
Fakes used for desktop/browser: the real desktop processes, Chromium/Playwright and Docker were NOT run.

## NOT TESTED (honest list)
- Docker build / `docker compose up` of `omnidesk/Dockerfile` (no Docker in this environment).
- Real Xvfb + XFCE + x11vnc + noVNC desktop, real screenshot through ImageMagick.
- Real Playwright/Chromium browser actions.
- Real noVNC page and real backend live frames on a phone.
- Android app on a device/emulator: Virtual Computer screen UI, live screen image display,
  start/stop buttons, chat/voice → `virtual_computer` tool → real backend round trip, approval card
  for terminal/browser, old features (1.24.0 call screen, barge-in, agents, voice order) at runtime.
- 1.24.0 call/audio behaviour on a real phone (only unit tests + compile/assemble were run).
