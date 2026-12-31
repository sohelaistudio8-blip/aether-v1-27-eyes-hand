# AETHER 1.25.0 — Test Report

Date: 2026-12-29 · versionCode 54 · versionName 1.25.0

## Commands actually run here

| What | Command | Result |
|---|---|---|
| Android unit tests | `./gradlew testDebugUnitTest --console=plain` (JDK 17, Android SDK 35, build-tools 34.0.0) | BUILD SUCCESSFUL — 366 tests, 0 failed, 0 errors, 0 skipped (47 XML files) |
| Release build | `./gradlew assembleRelease --console=plain` | BUILD SUCCESSFUL |
| Backend tests | `cd omnidesk/backend && /tmp/omni-venv/bin/python -m pytest -q` | 20 passed, 1 warning (Starlette TestClient deprecation) |
| APK badging | `aapt2 dump badging aether/aether-1.25.0-release.apk` | `com.yasin.assistant` versionCode `54` versionName `1.25.0` compileSdk 35 minSdk 26 |
| APK signature | `apksigner verify --print-certs aether/aether-1.25.0-release.apk` | SHA-256 `b62c9c5045c64d725a15d0f4bacb3c89280af93d0b6185c7c500566627bcee0a` (same cert) |
| Permissions | `aapt2 dump permissions` 1.25.0 vs 1.24.0 | identical (`PERMS_SAME`) |
| APK sha256 | `sha256sum aether/aether-1.25.0-release.apk` | `821665ce43a44aadfe907fd4042980b24a1609b0345281db0acb245391139659` |
| Deployed APK | `curl https://aether-privacy-foxlbg.freebuff.site/821665ce43a4/6fec7ca620a1/aether-1.25.0-release.apk` | HTTP 200, 22,473,228 B, sha256 matches; old 1.24.0 link still HTTP 200 |

## New 1.25.0 tests (`Aether1250Test`, 9 tests)

1. `actionGuardAllowsVirtualComputer` — bug 1
2. `excuseGuardBlocksInventedAccountExcuse` — bug 2
3. `assistantWritesMessageWhenUserLeavesItToHer` — bug 3
4. `modelErrorsShowRealCauseInBangla` — bug 4
5. `viewModelHasDirectFallbackAndRealErrorPath` — bug 4
6. `voiceIdentityAndBanglaModelFacts` — bug 5 + dual voice
7. `voiceCacheIsBoundedAndKeyedByVoiceAndText` — voice cache
8. `voiceLoggingAndCacheAreWiredInViewModel` — bug 5 wiring
9. `versionIs1250AndOmniDeskSessionHelpersExist` — version + OMNIDESK client/session helpers

Backend new 1.25 tests (6): agent workspace isolation, per-agent browser contexts, session
lifecycle/pause/resume/stop/logs, cancel running task, agent queue limit, `/ws/control` auth and
command.

## NOT TESTED (no phone, no Docker/desktop, no API keys)

- All five bug fixes on a real phone: chat flow, approval card, actual WhatsApp send, voice audio.
- Real Bangla male/female neural voice quality, real 429 rotation with live keys — BLOCKED BY
  MISSING CREDENTIALS.
- Docker build, real Xvfb/XFCE/x11vnc/noVNC desktop, real screenshots, real Playwright browser
  actions, real `killpg` — BLOCKED BY INFRASTRUCTURE.
- Android UI for Voice identity card and session Pause/Resume/Stop (compiled, not viewed on screen).
