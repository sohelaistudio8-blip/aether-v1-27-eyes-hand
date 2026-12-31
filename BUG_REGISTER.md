# Bug Register (evidence labels)
## FIXED this pass (VERIFIED by tests where noted)
1. Backend relay model-allowlist bypass via non-setup first frame (aether-backend/src/index.js) FIXED+TESTED (new regression test).
2. Backend close-reason secret forwarding FIXED+TESTED (fixed strings).
3. Backend upstream fetch no timeout FIXED (AbortSignal.timeout 10s) UNVERIFIED live.
4. Backend body validation (non-object/non-string model, byte length, content-length) FIXED.
5. Empty ALLOWED_MODELS silently re-enabling defaults FIXED (fail closed).
6. Relay default model not in custom allowlist FIXED. Status session TTL > token TTL FIXED.
7. Voice-server fallback voice mismatch (Piper rejecting profile voice) FIXED (per-engine voice filter) UNVERIFIED (no fastapi/models).
8. Voice-server empty/invalid PCM accepted+cached FIXED (validation).
9. Rate-limiter unbounded memory + shared identity FIXED (sweep + token@ip).
10. Workspace list_files creating dirs on GET FIXED; shared .tmp race in store/cache FIXED (uuid tmp).
11. Android popup auto-click granting permissions (Allow/Accept/OK) FIXED (FlowPolicy.kt) UNVERIFIED compile (no JDK).
12. Accessibility instance published in onCreate (false-positive connected) FIXED; identity-checked clear.
13. isLocalHost prefix leak (192.168.evil.com) FIXED in LiveTokenBroker/SelfHostedVoice; OmniDesk octet range FIXED.
14. PcmStreamPlayer: partial write drop (off+=w), unbounded queue (bounded 64 drop-oldest), dead thread never restart, drain cumulative-head bug FIXED, UNVERIFIED on device.
## CONFIRMED, NOT fixed this pass (need design/device/compile verification)
- LiveCallEngine session-generation race stop->restart; mic double-stream; handshake soTimeout=0; no keepalive; mic thread network I/O; barge-in clear defeated; no audio focus live path; no session resumption; toolCallCancellation ignored.
- VoicePlayer focus-loss ignored, superseded onDone never called; double-connect audio snapshot corruption; onCleared not ending call; StreamingTts not interruptible; STT language hardcoded bn.
- Backend: ephemeral token not model-bound; no rate/concurrency/session limits; query-string token; shared static token; upstream URL not validated.
- Voice server: timeout zombie threads/semaphore release; no owner isolation; unbounded queue/storage; upload buffering; WS identity/timeout; streaming truncation.
- Android P0: exported MainActivity internal extras; banking guard only on open; sensitive actions bypass confirmation; auto-reply identity; provider key cross-send; workflow arbitrary tools + infinite retry; plaintext backup.
- OmniDesk/virtual computer: exists as separate backend; not production-verified here. BLOCKED.

## Pass 2 (2026-12-31, Eyes+Hand directive) — 3 independent review passes + diff review
Review passes this session: 3 subsystem passes (accessibility/phone_control, voice+backend, build/OCR) + 1 diff-review pass. NOT 100 passes; zero defects NOT claimed.
FIXED:
15. OCR fallback unreachable: readScreenResult checked isUsable(errorString) — inverted; now checks OCR lines. UNVERIFIED compile/device.
16. Self-heal NPE: accMissing could heal then callers svc!! on captured null (10 sites) FIXED.
17. Gesture false success: dispatchGesture accepted != completed; tap/swipe/long-press now wait for GestureResultCallback (main-thread fallback). UNVERIFIED device.
18. Ambiguous fuzzy chat match guess-tap (ScreenEye.bestIndex tie) FIXED with margin gate; seen-names dedup FIXED.
19. control("open") false foreground claim FIXED (verifies package).
20. Backend: later/array setup allowlist bypass FIXED+TESTED (21 pass); send-failure teardown both sockets; res.text() guard; redact-before-slice; status relayDefaultModel honest.
21. Voice: readNBytes API33 crash on minSdk26 FIXED; PcmStreamPlayer.finish end-marker drop FIXED; StreamingTts ignored waitIdle/lastError FIXED; mic thread death blocking restart FIXED; sticky mute FIXED.
ADDED (Eyes): util/ScreenSnapshot.kt structured snapshot (bounds/flags/timestamp) + confidence-gated bestLabelMatch; AssistantAccessibilityService.snapshot(); EyesHandTest unit tests (UNVERIFIED, no JDK).
CONFIRMED, still NOT fixed: callInApp taps Call without contact verification; typeFast ignores given field; first-substring invisible-node taps; toggle multi-tap; early fuzzy beats later exact in list scan; two-trees (allNodes vs app window); LiveCallEngine reconnect/mic/AEC issues; GeminiLiveClient fragment cap; VoicePlayer focus/replay; backend token not model-bound, no rate limits. See pass reports in ENGINEERING_STATUS.md.
