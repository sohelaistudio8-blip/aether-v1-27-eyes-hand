# AETHER 1.22.0 — Test Report (2026-12-28)

Command: `./gradlew testDebugUnitTest assembleRelease` → BUILD SUCCESSFUL in 5m 18s.

## Unit tests
- Total 308, failures 0, errors 0, skipped 0 (287 from 1.21.0 + 21 new in `brain/MultiBrainTest.kt`).
- New tests cover:
  - Multi-key rotation across 5 keys, round-robin, single-key cooldown, auth/quota/server cooldown lengths, boundaries, state save/restore without key values, legacy key migration.
  - Circuit breaker: threshold, open, half-open single probe, recovery, backoff growth and cap, jitter cap, quota opens at once, status counters.
  - Single Brain: key rotation before switching provider, fallback to next provider when every key fails, circuit-open skip, all-fail offline exception, no-key exception, duplicate in-flight rejection and reuse after finish.
  - AI Team: all four brains run in parallel (measured max concurrency 4, elapsed < 1.5 s), judge gets compact question + candidates, token totals, footer names models and judge (EN + BN); partial failure + timeout (hanging brain abandoned, reply < 4 s); judge failure → best structured answer with note; junk/raw-error answers dropped; single valid answer needs no judge; tool call taken from lead brain.
  - Auto: task classifier (simple/coding/reasoning/multi-step, English + Bangla), provider plan per type, team only for multi-step and never in live voice talk, live multi-step stays single.
  - Streaming: SSE text deltas, fragmented tool call merge, usage tokens, `[DONE]`, broken lines ignored.
  - OpenRouter: only zero input/output price models kept from a sample live list (string and numeric zero), paid and missing-price rejected.
  - HTTP error mapping: auth, quota, rate limit, model missing, server, thought_signature, bad request, timeout, network; key-scoped vs provider-scoped.
  - Voice: priority plans (both orders, phone emergency on/off), key rotation then engine fallback then phone only when enabled, every key failed → clear error code, no-key case, Bangla/English error words (wrong key, quota, timeout, no internet).
  - Regression/security guard: versionCode 51 / versionName 1.22.0, new files exist, no hardcoded API key patterns in sources, encrypted prefs with key list + migration, old features present (phone_control, video_control, screen_watch, YouTubeGuard, EdgeGlow without orb/orbiting/bouncing/working pill, Design Home + Design Studio, accessibility service), panel contains mode/judge/timeout/status/tokens/key controls, AiRouter key rotation + Z.ai, LlmClient usage + chatStream, VoiceEngine timeout.
- Existing regression tests (Design Studio, YouTube 1.20.9, 1.20.x, voice policy, STT/VAD, offline commands, backup) all still pass; version assertions updated to allow 1.22.0.

## Build / APK
- APK: `aether/aether-1.22.0-release.apk`, 2,361,531 bytes.
- sha256: `8d878255b851caf8879497284a602f9e407b69baf207c6716a70fdf7683c26b8`.
- versionCode 51, versionName 1.22.0, minSdk 26, targetSdk 35.
- Signing cert SHA-256: `b62c9c5045c64d725a15d0f4bacb3c89280af93d0b6185c7c500566627bcee0a` (same as 1.21.0).
- Permissions hash: `2fe50ab94fb31771ca38913f9d63ef70d2319965f432768f1fa12540ab414639` (identical to 1.21.0; no new permission).
- Deploy: production, published=true; download http=200, size 2,361,531, sha256 identical, byte-identical to local APK; old 1.21.0 and 1.20.9 links still 200.

## Not tested (no ADB / no device in this environment)
- Real calls to Gemini, Groq, Z.ai, OpenRouter, ElevenLabs with live keys (only mocked executors in unit tests). Model ids were checked against provider docs / live model list on 2026-12-28, but live quota/key behavior on the user's accounts is unverified.
- On-phone UI: Multi-Brain panel layout on 720×1497, mode chips, key add/remove/test flows, streaming text preview in chat, AI Team footer appearance.
- Real SSE streaming through each provider, real timeouts/rate-limit behaviour on mobile network.
- Live voice call with multi-key rotation, ElevenLabs/Gemini TTS fallback order and timeout messages on the phone.
- Old features on device (Design Studio, edge-glow, phone control, YouTube 1.20.9, WhatsApp/imo, approval card, scheduler) — unchanged code, compile + regression tests pass, but not run on the phone.
