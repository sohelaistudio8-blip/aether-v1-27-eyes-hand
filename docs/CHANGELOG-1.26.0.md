# AETHER 1.26.0 — changelog and test report

Base: 1.25.0 (versionCode 54). This build: versionCode 55, versionName 1.26.0.
Status labels: VERIFIED (ran here), UNVERIFIED, BLOCKED (cannot run here), DEVICE TESTING REQUIRED.

## Voice engine rebuild

| Item | Status | Evidence |
|---|---|---|
| Gemini TTS model ids verified against docs (2026-12-29); invented `gemini-2.5-flash-tts` removed | VERIFIED | `Aether1260Test.http404ModelIdIsRemovedAndRealModelsAreListed`, `TtsCodecTest` |
| 3.8 TTS through `/v1beta/interactions` (unary + SSE streaming), 2.5 preview through legacy `generateContent` | VERIFIED (parse/body only), real API BLOCKED | `Aether1260Test.gemini38TtsUsesTheDocumentedInteractionsBody`, `streamingTtsBodyAndSseEventsAreParsed`, `unaryInteractionsReplyReturnsPlayableWav` |
| 429 quota exhausted vs temporary rate limit; Retry-After; no endless retry | VERIFIED | `Aether1260Test.http429QuotaIsSeparatedFromRateLimitAndNeverRetriedEndlessly`, `backoffHasExponentialGrowthAndJitter` |
| 404/401/403 dead-path cache (key tail + model), never retried | VERIFIED | `Aether1260Test.authModelAndWrongEndpointAreDeadPathsAndNotRetried` |
| Full real error text kept in Voice log (no 900/120 char cut) | VERIFIED | `Aether1260Test.elevenLabsFailureKeepsTheRealErrorTextAndSupportsBalancedBackoff` |
| Gemini Live API client (`gemini-live-1`, `gemini-3.8-live`, `gemini-2.5-flash-native-audio-preview-12-2025`), RFC6455 over TLS, PCM16 16k in / 24k out, barge-in, tool calls | VERIFIED (protocol/frame/parse tests), real session BLOCKED | `Aether1260Test.liveSetupUsesVerifiedModelAndDocumentedAudioFormat`, `liveServerEventsParseAudioInterruptAndTranscripts`, `websocketFrameCodecMatchesRfc6455` |
| State machine IDLE/CONNECTING/LISTENING/THINKING/SPEAKING + INTERRUPTED/RECONNECTING/FALLBACK_ACTIVE/ERROR/ENDED | VERIFIED | `Aether1260Test.stateMachineCoversAllTenStatesAndRealTransitions` |
| Priority: Gemini Live -> Gemini streaming TTS -> ElevenLabs -> Android TTS (Settings emergency switch only) | VERIFIED (code + test), audible output DEVICE TESTING REQUIRED | `Aether1260Test.fallbackPriorityKeepsAndroidTtsOffByDefault` |
| Male default changed to Subhajit `j5PhP1QJv2DvlhRv3mEv` (Bangla male), female Swati S kept, both editable in Settings | VERIFIED | `Aether1260Test.maleDefaultIsSubhajitAndCanStillBeChangedInSettings` |
| Voice Diagnostics section 9 fields (provider, model, connection, mic, playback, last OK, error, failover, reconnect, quota) | VERIFIED (source + model tests) | `Aether1260Test.diagnosticsShowSection9FieldsWithoutSecrets` |
| "?" 18,009-token prompt: history messages shortened in the API request only (1500 chars), history/memory kept | VERIFIED (code), token count on phone DEVICE TESTING REQUIRED | `AppViewModel.recentHistory` |
| Reconnect session resumption / open-weight TTS comparison (Kokoro, Piper, F5-TTS) | NOT IMPLEMENTED | documented limit |
| Phone/Bluetooth/audio focus/real Bangla voice on device | DEVICE TESTING REQUIRED | no phone here |

## Existing features preserved

Virtual computer (ActionGuard `virtual_computer`, OMNIDESK sessions/tasks/audit), approval card,
chat fallback, phone_control, agents, history, UI and edge-glow were not rewritten. OMNIDESK
backend tests: 20 passed. Backend computer task states are `queued / awaiting_approval / running /
succeeded / failed / cancelled / timed_out` (see `omnidesk/backend/app/tasks.py`); this layer was
not changed in 1.26.0.

## Test results (run here)

- `./gradlew testDebugUnitTest`: BUILD SUCCESSFUL — 384 tests in 48 XML files, 0 failed, 0 errors, 0 skipped.
- `cd omnidesk/backend && python -m pytest -q`: 20 passed, 1 warning.
- `./gradlew assembleDebug` / `assembleRelease`: see final report.

## Limits

- No Gemini/ElevenLabs key, phone, Docker or desktop browser in this environment. No real API call,
  Live audio session, ElevenLabs audio or audible speech was tested here.
- Freebuff preview/site is used only to hand the APK link to the owner; it is not permanent hosting.
