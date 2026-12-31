# AETHER Voice System Fix Report — v1.19.5 (versionCode 28)

Date: 2026-12-22
Base: v1.19.4 (versionCode 27), baseline commit `1ae068e`
Scope: Voice System only. The P0 safety slice was not started (it does not block voice work).

## Honest status summary

- The root cause below is proven from the baseline source code (`1ae068e`). It is **not yet confirmed on the Vivo Y03t** because no phone or emulator is attached to this build machine.
- JVM unit tests pass, debug and release builds pass. No test on a real device was run, so every on-device diagnostic row stays `NOT TESTED` until the owner runs it on the phone.
- Real HTTP errors from ElevenLabs / Gemini / Groq / OpenAI (for example ElevenLabs 402 credits exhausted) cannot be fetched here because the owner's keys exist only on the phone. The code now logs the real HTTP status and error body; the phone run is still required.

## 1. Root cause of the live-call bug (greeting plays, then permanent silent listening)

All line numbers are from the baseline commit `1ae068e` (before the fix).

1. **No runtime microphone permission check before recording.**
   `util/VoiceRecorder.kt:30-31` used `@SuppressLint("MissingPermission")` on `fun start(...)`. If `RECORD_AUDIO` was missing (or revoked on Android 14), `AudioRecord` construction or `startRecording()` threw. The call site `ui/LiveCallScreen.kt:89-96` started the recorder with no permission check.
2. **Every recorder failure was swallowed into `onDone(null)`.**
   `util/VoiceRecorder.kt:98-106` had `catch (e: Exception) { out = null }` and then `onDone(result)`. No reason, no error code, no log line. A denied permission, an `AudioRecord` init failure, a stalled read, and real "no speech" were indistinguishable.
3. **`onLiveAudio(null)` looped forever without doing anything.**
   `AppViewModel.kt:1495-1502`:
   `if (wav == null || wav.isEmpty()) { livePhase = LivePhase.LISTENING; listenTick++; return }`.
   The UI only checks `vm.livePhase == LivePhase.LISTENING` to animate and restart the recorder (`LiveCallScreen.kt:79-96`). So when the recorder failed, the screen kept showing "Listening", the effect restarted the recorder, the recorder failed again, and no speech-to-text, AI reply or log line ever happened. Silence and speech produced the same dead loop.
4. **Speech-to-text was also silent on failure.**
   `AppViewModel.kt:1471-1472` `transcribeAudio` wrapped `AiRouter.transcribe` in `catch (e: Exception) { null }`. `AiRouter.transcribe` only tried Gemini/Groq/OpenAI keys (the main provider key, for example OpenRouter, is not a speech-to-text key) and returned null without a reason. On the live path, `AppViewModel.kt:1505-1520` retried silently and after 3 failures added a text-only Bangla line that was never spoken. No STT error with HTTP status/body was recorded anywhere.
5. **The log was too small to see the cause.**
   `util/VoiceLog.kt:12` kept only `MAX_LINES = 12`.
6. **Why the greeting worked.**
   The greeting is produced by the TTS path, which needs no microphone. That is why the owner heard the automatic greeting, then the loop died in step 3.

Fix in one sentence: the live recorder now checks `RECORD_AUDIO`, reports a structured reason/error code/PCM bytes/RMS to the Voice log, and the live loop treats `NO_SPEECH` as "listen again", transient read errors as "retry twice", and permission/init failures as a visible `ERROR` state with Start/Stop/Retry instead of an endless fake "Listening".

## 2. Audit of the baseline voice system (evidence)

- **TTS playback path:** `AppViewModel.speakNext()` (`1ae068e` `AppViewModel.kt:1875-1900`) tried ElevenLabs/Gemini through `trySpeakItem` (`:1917-1932` `VoiceEngine.synthChain`), then Edge (`:1898`, `:1967`), then phone TTS. `tts` / `VoicePlayer` played audio; `trySpeakItem` logged `play=yes` before playback actually succeeded (fixed: now logs `play=start` then `play=yes`/`play=no` with the real error).
- **Fallback chain:** `VoiceEngine.synthChain` baseline order was ElevenLabs/Gemini (chosen engine first) and Edge was attempted separately by `trySpeakEdge`, then phone TTS backup. Edge is now disabled (D8). Phone TTS was a silent switch; now it is emergency-only, has a visible notice, and can be turned off.
- **SpeechRecognizer path:** the live call already used the direct `VoiceRecorder` (no `SpeechRecognizer`), but `WakeService` also owns a recognizer; `startLiveCall` did not stop it in baseline (fixed: stops `WakeService` before recording, and `VoiceRecorder` cancels any competing recorder with a `MIC_CONFLICT` log).
- **Permission checks:** none in baseline `VoiceRecorder` or `LiveCallScreen` (fixed in both + `AppViewModel.startLiveCall`/`retryLive`).
- **Audio focus/session:** `VoicePlayer` requests transient focus; baseline call mode did not set a communication audio session or restore it (fixed: new `util/VoiceAudioSession.kt`, used by `startLiveCall`, `retryLive`, `stopLiveCall`).
- **Call-mode state machine:** baseline phases `IDLE, LISTENING, THINKING, SPEAKING` with no `ERROR`; a failed recorder returned to `LISTENING` silently (fixed: `ERROR` phase, visible message + code, Retry/Stop buttons, retry counters, `VoicePipeline` pure state machine with tests).
- **Listening after greeting:** baseline `advanceSpeech` (`AppViewModel.kt:2009`) did set `LISTENING` and `listenTick++` after the greeting, so the animation did restart; the break was inside the recorder/`onLiveAudio(null)` path, not the animation.
- **Security audit D8:** hardcoded Edge token at baseline `util/EdgeTtsCodec.kt:19` (`TRUSTED_TOKEN = "<removed 32-hex token>"`), used at `:50` and `:58`. The literal was deleted from the source and is not repeated in this report. Removed. `EdgeTts.ENABLED = false`; `EdgeTts.synthesize` needs an explicit token and returns a disabled result without network. A JVM test asserts the token is gone, Edge is disabled, and the chain never includes Edge.
- **Logging audit:** baseline `VoiceLog` kept 12 lines; now 400 lines, structured `VoiceSessionLog.line(...)` with timestamp, session id, step, error code, buffer bytes, RMS and callback status. Readable in Settings and the new Voice Diagnostic Screen.

## 3. The 10 diagnostic tests (device vs code-test)

Status meanings:
- **On-device** = only real result on the Vivo Y03t. All rows start `NOT TESTED`.
- **Code-test (mock)** = JVM test with mock PCM/STT/AI/TTS. A PASS here is never a device PASS.

| # | Test | On-device status now | Code-test (mock) status |
|---|------|----------------------|-------------------------|
| 1 | Standalone microphone recording (real PCM bytes/sec + RMS) | NOT TESTED | PASS (RMS, bytes/sec, VAD mock tests) |
| 2 | Live-call AudioRecord (VOICE_COMMUNICATION/MIC) | NOT TESTED | PASS (source fallback decision) |
| 3 | Speech-to-text | NOT TESTED | PASS (mock WAV → mock transcript hand-off) |
| 4 | Android recognition service + bn-BD availability | NOT TESTED | NOT TESTED (device API only) |
| 5 | Audio focus and audio session | NOT TESTED | PASS (call-mode/source rules only) |
| 6 | VAD and silence detection | NOT TESTED | PASS (mock PCM VAD tests) |
| 7 | AI request/response pipeline | NOT TESTED | PASS (mock AI pipeline) |
| 8 | TTS generation and actual playback | NOT TESTED | PASS (fallback order/phone-off decision; real playback not tested) |
| 9 | Five-round continuous conversation | NOT TESTED (needs `liveRounds >= 5` on phone) | PASS (state machine + mock pipeline) |
| 10 | Lifecycle and network stress | NOT TESTED | PASS (error/retry/stop tests; real network stress not tested) |

How to run on the phone: Settings → Voice → "Voice diagnostics" → **Run on-device checks**. Then check the Voice log. Test 9 changes to PASS only after 5 real spoken rounds in Live call. Test 4 is PASS only if the recognition service lists a `bn*` language; otherwise it shows FAIL or NOT TESTED with the reason.

## 4. What changed (fixes)

### Call Mode (direct AudioRecord, no SpeechRecognizer dependency)
- `util/VoiceRecorder.kt` rewritten:
  - checks `RECORD_AUDIO` before creating `AudioRecord`; missing permission → result `PERMISSION_DENIED` (no throw, no fake audio);
  - chooses source by mode: call mode `VOICE_COMMUNICATION` first then `MIC`; chat mode `MIC` first then `VOICE_COMMUNICATION`; logs which source initialized;
  - uses 16 kHz mono PCM16; energy VAD via `VoiceVad` (speech threshold, pre-speech silence window, stop after ~1.1 s silence, no-speech timeout ~2.6 s, max ~15 s, stall detection if no buffers arrive);
  - cancels any other active `VoiceRecorder` instance before starting and logs `MIC_CONFLICT`;
  - stops/cancels safely; exactly one `onDone(Result)` delivered on the main thread;
  - `Result` carries `wav`, `reason`, `errorCode`, `sourceName`, `pcmBytes`, `frames`, `durationMs`, `bytesPerSecond`, `peakRms`, `hadSpeech`, `sessionId`, `callbackStatus`, `detail`.
- `util/VoiceVad.kt`: pure RMS/VAD/bytes-per-second rules with JVM tests on mock PCM.
- `ui/LiveCallScreen.kt`: permission check and permission launcher; `VoiceRecorder.Config(callMode = true)`; forwards `Result` to `vm.onLiveRecording`; no recording while TTS is playing (echo guard); shows real error message + code, Retry and Stop buttons in `ERROR`; shows emergency/unavailable voice notice.
- `ui/ChatScreen.kt`: uses the new recorder API and logs the real reason (`NO_SPEECH`, `PERMISSION_DENIED`, etc.); only passes a WAV when `result.ok`.
- `AppViewModel.kt` live loop:
  - `startLiveCall`: logs session start and mic permission; missing permission goes to visible `ERROR` (`PERMISSION_DENIED`) and does not start a silent loop; stops `WakeService`; begins call audio session; starts `LiveCallService`; greets and speaks greeting.
  - `onLiveRecording`: logs `live_record_done` with reason, PCM bytes, RMS, bytes/sec, duration, source, hadSpeech, error code; `NO_SPEECH`/`CANCELLED` → listen again; `READ_STALL`/`READ_ERROR`/`MIC_CONFLICT` → up to 2 auto retries; `PERMISSION_DENIED`/`INIT_FAILED` → `ERROR` with Retry.
  - `onLiveAudio`: structured STT logging; on STT failure logs HTTP status/body/tried list; after 2 STT failures speaks one short Bangla/English line and returns to listening; loop never dies.
  - `retryLive()`: rechecks permission, restores audio session/WakeService state, restarts `LiveCallService`, returns to `LISTENING` with log line.
  - `stopLiveCall`: stops recorder, service, audio session, clears error state; session log `live_stop`.
- `service/LiveCallService.kt`: notification id changed from `5` (same as `TaskForegroundService`) to `6` to avoid Android 14 foreground-service notification-id clash.

### Speech-to-text
- `net/AiRouter.kt`: new `TranscribeResult` and `transcribeDetailed(...)` returning transcript plus engine, HTTP status, error body, error code and per-engine attempts; `transcribe` delegates. Checks keys explicitly (`hasSttKey`); missing key returns `no_key` instead of silent null.
- `net/LlmClient.kt`: added `whisperTranscribeDetailed` / `WhisperResult` with HTTP status and body.
- `AppViewModel.transcribeVoice(wav)` logs `engine`, `error`, `HTTP`, `body`, `tried` for every failure in the Voice log.

### TTS chain, quality, gender switch
- Order enforced by `VoicePolicy.chain`: **ElevenLabs Swati S (primary) → Gemini TTS (secondary) → phone TTS emergency backup only if enabled**. Edge is not included.
- `VoicePolicy.resolveElevenVoice` fixes male/female switch: male setting overrides a saved female default with the male voice; switching back to female returns to Swati S; a genuine custom voice id is kept. `VoicePolicy.resolveGeminiVoice` maps male to `Puck`; default/female keeps the saved female default (`Kore`).
- `AppViewModel.speakNext()`: no Edge call; if premium voices fail and `localTtsBackup` is ON, phone TTS plays with a visible emergency notice (`liveVoiceNotice`/notice text) and log `emergency=1`; if OFF, the text reply stays and AETHER shows/says the "voice unavailable" notice. No silent switch.
- `trySpeakItem` logs `play=start` before playback and `play=yes`/`play=no` with error code after playback; active engine recorded in `currentPlayedEngine`.
- Self-test (`runTtsSelfTest`) reports which engine actually played (`ok:elevenlabs`, `ok:gemini`, `ok:local`, `edge` disabled), and logs the real failure chain. The old `ok:local` message now says it was the emergency backup and where the reason is logged.
- `util/VoicePolicy.kt`: `ProviderSlot` registry with the active natural providers plus a disabled `FUTURE_NATURAL_BN_FEMALE` slot and an audition checklist; `auditionVoice("elevenlabs"/"gemini")` in the diagnostic screen plays a short sample and records engine/HTTP/bytes/play result before any future provider is added.
- `util/VoiceDesign.kt`: 402 quota text now names the real cause (HTTP 402 credits, not fixable by code) and the emergency backup; no stale Edge advice.

### Security
- Edge TTS hardcoded token removed from `util/EdgeTtsCodec.kt`; `secMsGec(unixMs, token)` and `wsUrl(unixMs, connId, token)` require a caller-supplied token.
- `net/EdgeTts.kt`: `ENABLED = false`; `synthesize` returns a disabled result with no network access.
- `VoiceEngine.edgeSpeech`: returns disabled outcome with no network call. Chain never includes Edge.
- Test `edgeTtsIsDisabledAfterTokenRemoval` asserts this.

### Android 14
- `RECORD_AUDIO` runtime check before recording and in `startLiveCall`/`retryLive`; permission launcher in `LiveCallScreen`.
- `SpeechRecognizer` in diagnostics is created on the main thread only, API 33+ `checkRecognitionSupport` uses the real `RecognitionSupportCallback` object with timeout and `destroy()` in `finally`.
- Unique foreground notification ids (`LiveCallService` 6, `WakeService` 4, `TaskForegroundService` 5, etc.); `LiveCallService` keeps `FOREGROUND_SERVICE_TYPE_MICROPHONE`.
- Call audio session and focus handled in `util/VoiceAudioSession.kt`; restored on stop.
- `VoiceLog` keeps 400 lines; every failure carries step/engine/HTTP/body/code/tried.

### Voice Diagnostic Screen
- New `ui/VoiceDiagnosticScreen.kt`, opened from Settings → Voice → "Voice diagnostics". Shows:
  - microphone permission, AudioRecord status, speech recognition service, Bengali (bn-BD) availability, audio focus, TTS provider status, network status, last error + error code, voice pipeline status;
  - the 10 tests with `PASS` / `FAIL` / `NOT TESTED` / `RUNNING`, each labelled `on-device` or `code-test (mock)`;
  - Run on-device checks button, TTS self-test button, voice audition buttons, and the full Voice log.
- On-device rows start as `NOT TESTED` from `VoiceDiagnostics.initialDeviceChecks()`; mock rows are separately labelled `code-test (mock)`. No mock PASS is shown as a device PASS.

## 5. Tests and builds

Environment: JDK 17 (`/tmp/tools/jdk`), Android SDK platform 35 + build-tools 35.0.0 (`/tmp/tools/sdk`). Commands run from repo root with `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT` set.

| Command | Result | Exit code |
|---------|--------|-----------|
| `./gradlew testDebugUnitTest --max-workers=1 --no-daemon` | **177 tests completed, 0 failed** (includes new `VoiceVadTest`, `VoicePolicyTest`, `VoicePipelineTest`, updated `EdgeTtsCodecTest1194`, `VoiceDesignTest1194`) | 0 |
| `./gradlew assembleDebug --max-workers=1 --no-daemon` | **BUILD SUCCESSFUL** → `app/build/outputs/apk/debug/app-debug.apk` | 0 |
| `./gradlew assembleRelease -x lintVitalRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease --max-workers=1 --no-daemon` | **BUILD SUCCESSFUL** → release APK (see delivery section) | 0 |

Note on release lint exclusions: the project has pre-existing lint errors in `AndroidManifest.xml` (`PermissionImpliesUnsupportedChromeOsHardware`, baseline audit); the same exclusions were used for the previous v1.19.4 release build. They are unrelated to voice code.

New/updated tests:
- `VoiceVadTest`: RMS of mock PCM (silence vs tone), speech threshold, VAD stops on silence only after speech, no-speech timeout, max duration/stop request, bytes-per-second identity (32,000 B/s at 16 kHz mono 16-bit) and stall detection (0 B/s).
- `VoicePolicyTest`: ElevenLabs → Gemini → phone order, Gemini-first option, phone-off means no robotic fallback and an "unavailable" notice, Edge never in real chain, 402 on ElevenLabs falls to Gemini without touching phone, phone only when premium fails and switch on, male/female voice resolution including custom voice, recorder source order and fallback decision, future natural Bengali female slot disabled, mock vs on-device diagnostics separation.
- `VoicePipelineTest`: five-round continuous loop returns to listening every round, mock STT/AI/TTS integration with 5 calls each, silence keeps listening without STT, TTS failure still restarts listening, STT failure logs error and stays alive, permission error → ERROR → Retry recovery, transient read-error auto-retry (2) then ERROR, Stop returns to IDLE, structured log line fields.
- `EdgeTtsCodecTest1194`: token passed explicitly, Edge disabled test, existing codec tests kept.

## 6. What remains unverified on the phone (must be checked on Vivo Y03t, Android 14)

No phone/emulator/ADB was available. These items are **NOT TESTED on a real device**:

1. **The exact failure on this phone.** Code evidence shows the dead loop; confirm the real device cause. After installing, open Live call with microphone permission denied once, then granted, and read Settings → Voice diagnostics → Voice log:
   - expected if permission denied: `live_start | code=OK ... micPermission=DENIED`, then `live_permission | code=PERMISSION_DENIED ...` and the Retry button, not a fake listening animation.
   - after grant + Retry: `live_retry | code=OK ... listening audio=...`, then `recorder_start ... source=VOICE_COMMUNICATION` (or `MIC` if fallback) and `live_record_done ... code=OK buf=<bytes>B rms=<value> bps=<~32000>`.
   - if you speak and nothing is transcribed: `live_stt | code=<...> ... engine=... HTTP <status> body=<real body> tried=<engines>` shows the real STT cause.
2. **Real PCM proof:** bytes per second ≈ 32000 and RMS above 700 while speaking, near 0 in silence, in `live_record_done` / diagnostic test 1 and 2. If `code=READ_STALL buf=0B bps=0`, the mic did not deliver data.
3. **Speech → AI → spoken reply:** check `live_stt code=OK` then a spoken reply and `live_record_done` starting the next round; for 5 rounds test 9 becomes PASS.
4. **Voice output on the phone:** ElevenLabs Swati S (or real HTTP error: 402 credits exhausted, 401 bad key, etc. with body in Voice log), Gemini TTS, male/female switch, typed replies spoken, self-test naming the engine that actually played. We cannot call ElevenLabs/Gemini with the owner's keys here.
5. **Phone TTS behavior:** with `localTtsBackup` ON → emergency notice is visible and voice plays; with it OFF → text reply stays and the "voice unavailable" notice is shown, no robotic voice.
6. **Audio focus/session and echo:** speaker and mic together during live call; test 5 on-device; Bluetooth/call audio route restore after ending the call.
7. **Recognition service + bn-BD (test 4):** whether Vivo Y03t exposes a recognizer and lists `bn-BD` online/on-device. Live call does not depend on it.
8. **Network stress/lifecycle (test 10):** airplane mode on/off during a call, app background/foreground, Android 14 foreground service notification visible (id 6), no crash.
9. **Diagnostic screen itself:** visually open Settings → Voice → diagnostics and run all checks; this UI was compiled but not rendered here.

## 7. Files changed / added in this voice fix

Changed (source):
- `app/build.gradle` — versionCode 28, versionName 1.19.5
- `app/src/main/java/com/yasin/assistant/AppViewModel.kt`
- `app/src/main/java/com/yasin/assistant/net/AiRouter.kt`
- `app/src/main/java/com/yasin/assistant/net/LlmClient.kt`
- `app/src/main/java/com/yasin/assistant/net/VoiceEngine.kt`
- `app/src/main/java/com/yasin/assistant/net/EdgeTts.kt`
- `app/src/main/java/com/yasin/assistant/util/EdgeTtsCodec.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceLog.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceRecorder.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceDesign.kt`
- `app/src/main/java/com/yasin/assistant/service/WakeService.kt`
- `app/src/main/java/com/yasin/assistant/service/LiveCallService.kt`
- `app/src/main/java/com/yasin/assistant/ui/LiveCallScreen.kt`
- `app/src/main/java/com/yasin/assistant/ui/ChatScreen.kt`
- `app/src/main/java/com/yasin/assistant/ui/SettingsScreen.kt`
- `app/src/test/java/com/yasin/assistant/util/EdgeTtsCodecTest1194.kt`
- `app/src/test/java/com/yasin/assistant/util/VoiceDesignTest1194.kt`

Added (source):
- `app/src/main/java/com/yasin/assistant/util/VoiceVad.kt`
- `app/src/main/java/com/yasin/assistant/util/VoicePolicy.kt`
- `app/src/main/java/com/yasin/assistant/util/VoicePipeline.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceDiagnostics.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceAudioSession.kt`
- `app/src/main/java/com/yasin/assistant/ui/VoiceDiagnosticScreen.kt`
- `app/src/test/java/com/yasin/assistant/util/VoiceVadTest.kt`
- `app/src/test/java/com/yasin/assistant/util/VoicePolicyTest.kt`
- `app/src/test/java/com/yasin/assistant/util/VoicePipelineTest.kt`

## 8. Release APK delivered

- Path: `aether-1.19.5-diagnostic-release.apk` (workspace root; copied from `app/build/outputs/apk/release/app-release.apk`)
- Package: `com.yasin.assistant`, versionCode **28**, versionName **1.19.5** (checked with `aapt dump badging`)
- Size: **2,147,059 bytes** (2.05 MiB)
- SHA-256: `2fbefe81020c46d070c06345abd5d95848df66d811ed7d9a860d8612c8b00152`
- Debug APK also built: `app/build/outputs/apk/debug/app-debug.apk` (11,791,900 bytes)
- Git: source baseline `1ae068e`; this fix is committed as the next commit on branch `freebuff/c1aba8c198eee1dbd2403d79` (APKs and tool folders are not committed).

## 9. Not done (by instruction)

- P0 safety slice (exported `IncomingCallReceiver`, backup/restore chat wipe, destructive Room migration, approval token): not started.
- No new business agent, no autonomous feature, no other feature added.
