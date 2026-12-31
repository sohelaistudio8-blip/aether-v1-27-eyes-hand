# AETHER Voice System On-Device Fix Report — v1.19.6 (versionCode 29), 2026-12-23

Owner device: Vivo Y03t, Android 14. Real diagnostics run on 2026-12-23 09:04–09:08 (v1.19.5).

**Honesty note:** all fixes below are code fixes on the computer. They are NOT tested on the
owner's phone. No fix in this report is claimed as working on the phone. The "What to check on the
phone" section lists exactly what the owner should see.

Baseline: commit `84c8071` (v1.19.5). This build: v1.19.6, versionCode 29.

## 1. Root cause per bug (line numbers are the v1.19.5 code at commit 84c8071)

### Bug 1 — Gemini TTS audio (HTTP 200, 2,990,480 B) timed out with silence
- `net/VoicePlayer.kt:120-133`: Gemini WAV was played with `MediaPlayer` first; `AudioTrack` was
  only a fallback on MediaPlayer error.
- `net/VoicePlayer.kt:187`: the `AudioTrack` fallback called `t.stop()` immediately after writing
  the last buffer, before the audio drained.
- `AppViewModel.kt:2107`: `playbackTimeout(text)` was computed from the reply text length
  (15 s + 90 ms/char). 2,990,480 B of 24 kHz 16-bit mono PCM is about 62.3 s of audio, so the
  wait ended while the audio was still playing and logged `PLAY_FAILED … onDone(false)/timeout`.
- `AppViewModel.kt:2217`: the `tts_play` line logged `rms=0.0` hard-coded (RMS was never measured)
  and did not show the earlier failed engine attempts (for example ElevenLabs HTTP 402).
- `util/VoicePolicy.kt:49,53`: voice notices had only one language chosen by the app language.

Fix:
- `net/VoicePlayer.kt`: Gemini audio is now always streamed with `AudioTrack` (`MODE_STREAM`) using
  the real WAV format (24 kHz / 16-bit / mono L16; 1 or 2 channels accepted). It writes every PCM
  byte, measures the real RMS, waits until `playbackHeadPosition` passes the last frame (drain),
  then stops. `lastStats` holds engine, ok, bytesPlayed, totalBytes, rms, audioMs, playMs, detail.
  ElevenLabs MP3 stays on MediaPlayer and reports real duration/byte count.
- `net/TtsCodec.kt`: added `wavDurationMs` and `wavFrames` from the real WAV header.
- `AppViewModel.kt`: new `audioTimeout(bytes, engine, text)` uses audio duration + 15 s (MP3 estimate
  16 kB/s). `tts_play` OK and PLAY_FAILED lines now include `rms`, `playedBytes`, `audioMs`,
  `playMs`, `detail` and `attempts`.
- `AppViewModel.kt`: when an earlier engine failed before the used one, a new line
  `tts_chain_fallback FALLBACK` records the failed engine's real HTTP status/body (for example
  `ElevenLabs eleven_multilingual_v2 HTTP 402 … err=…`).
- Phone emergency voice: `trySpeakLocal` still returns immediately when `prefs.localTtsBackup` is
  OFF, and `speakNext` shows the "voice unavailable" notice and keeps the text reply. The notice
  is now always Bangla line first, English line second.

### Bug 2 — Accessibility reported "still starting" while the phone says Accessibility: On
- `util/Checks.kt:15-17`: `isAccessibilityEnabled` returned true when the static
  `AssistantAccessibilityService.instance != null`, else read the real enabled list/setting. The
  decision and the message were separate.
- `tools/ToolExecutor.kt:96-107` and `tools/UniversalAutomator.kt:267-279`: readiness was only
  `instance != null`, with a fixed 1500 ms wait (100 ms steps, no per-try log). If enabled but the
  instance had not attached yet, the result was always the English message "the accessibility
  service is still starting…".
- `AppViewModel.kt:1262-1292` (runTool): same 1500 ms loop, then the Bangla line said
  "স্ক্রিন পড়ার সেবা এখনো যুক্ত হচ্ছে" even when the service was on, and the failure text said
  "AccessibilityService is not connected" without the three real facts.

Fix:
- New pure file `util/AccessibilityReadiness.kt`: state from three facts — connected instance,
  AccessibilityManager enabled-service list, Settings.Secure ENABLED_ACCESSIBILITY_SERVICES.
  `CONNECTED` (run the action), `CONNECTING` (enabled but not connected), `OFF`. Bounded retry
  schedule 5 probes: 0/250/500/750/1000 ms (2.5 s max). Honest Bangla + English reasons; none
  says "still starting".
- `util/Checks.kt`: `accessibilityProbe(context)` reads all three facts;
  `ensureAccessibility(context, tag, log)` waits with the bounded schedule and logs every try
  (`tool try=n/5 state=… connected=… managerEnabled=… secureEnabled=… waitedMs=…`, tag
  `AETHER_ACC`). Stops early when the service is OFF.
- `tools/ToolExecutor.kt`, `tools/UniversalAutomator.kt`, `AppViewModel.kt` runTool and
  runScreenWatch now use `ensureAccessibility`. If connected, the action runs. If connecting, each
  try is logged and the result gives the real state (`state`, `enabled`, `connected`, `tries`,
  `waitedMs`, enabled setting, enabled list) in English and Bangla. The one-tap banner shows only
  when the service is really OFF.
- `service/AssistantAccessibilityService.kt`: added `onRebind` to re-attach the instance when the
  system rebinds an enabled service.

### Bug 3 — Live-call recorder used VOICE_COMMUNICATION and was near silent
- `util/VoicePolicy.kt:92-93`: `sourceOrder(callMode)` put VOICE_COMMUNICATION first in call mode.
- `util/VoiceRecorder.kt:108-109`: `wanted = if (callMode) VOICE_COMMUNICATION else MIC`.
- `AppViewModel.kt:2789`: test 2 was `PASS` when `peakRms > 0.0`; peakRms 3.6 passed.

Fix:
- `VoicePolicy.sourceOrder`: MIC first for both modes, VOICE_COMMUNICATION as fallback.
  `VoiceRecorder` builds the source list from it, logs `order=MIC>VOICE_COMMUNICATION` and the
  source + peak RMS in `recorder_stop`.
- Test 2 uses `VoicePolicy.classifyRecordStream`: stream opened at a normal rate but
  `peakRms < 50` is `NOT TESTED` with code `NO_SPEECH_SILENCE` and the text "stream opened but no
  speech/silence". PASS needs real signal. Test 2 detail also keeps source, peakRms, bps.

### Bug 4 — Recorder stop `CANCELLED` treated as an error; second start cancelled the first
- `util/VoiceRecorder.kt:94-103`: a new recorder cancelled the running `current` recorder
  (`mic_arbiter MIC_CONFLICT cancelling other recorder …`).
- `AppViewModel.kt:2080`: `voiceEvent` stored every code other than OK/-/CONTINUE/
  IGNORED_NOT_LISTENING into "Last error", so an expected `CANCELLED` became `voiceLastError`.
- Diagnostics did not stop the wake service before recording; Chat mic did not either.

Fix:
- `VoiceRecorder.start`: a second start while another recorder owns the mic is refused with
  `MIC_BUSY` / `MIC_CONFLICT`; it never cancels the running recorder. Only `pauseForSpeech()`
  cancels the current recorder on purpose before speech playback.
- `VoicePolicy.isExpectedCode`: CANCELLED, STOPPED, NO_SPEECH, MIC_BUSY, NOT_TESTED,
  CLOUD_FALLBACK and RETRY_* are not errors. `voiceEvent` uses it, so "Last error" keeps real
  failures only.
- `AppViewModel.runVoiceDiagnostics` and `ChatScreen.startListening` stop `WakeService` first so
  wake listening cannot hold/steal the microphone during a diagnostic or call recording.

### Bug 5 — Bengali bn-BD recognition unavailable (error=14)
- `AppViewModel.kt:2600-2632`: on-device probe reported `LANG_LIST_UNAVAILABLE` with
  "RecognitionSupport error=14" and no fallback note. Chat mic is our own AudioRecord + cloud STT,
  but the fallback and the real error were not logged on the chat path.
- `AiRouter.transcribeDetailed` already forces Bangla STT (Gemini audio → Groq → OpenAI Whisper).

Fix:
- `VoicePolicy.chatMicSttPath(bnSupported, bnErrorCode)`: when the phone recognizer has no bn-BD
  (error 14), returns the direct AudioRecord + cloud STT path (same as live call) with the real
  error code; when supported, chat still uses the same direct path.
- `AppViewModel`: diagnostic p04/t04 detail now says "Fallback: phone recognizer bn-BD not
  available (RecognitionSupport error=14); using direct AudioRecord + cloud STT (same path as live
  call)". Every chat recording logs `chat_stt_path` (`CLOUD_FALLBACK` or `OK`) with the real reason.

### Bug 6 — `ttsStatus=genderMissing` shown in p02 and p06
- `AppViewModel.kt:1928,1931`: phone TTS language was OK but no phone voice name contained
  male/female, so the status became `genderMissing`; the default phone voice still worked.

Fix: status is now `default_voice` (language ready, default voice used). New
`VoicePolicy.ttsStatusText` shows plain Bangla first, English second, for `ok`, `default_voice`,
`missing`, `init_failed`, empty. p02 and p06 show this text. `trySpeakLocal` still refuses only on
`missing`.

### Bug 7 — Diagnostics screen and notices followed the app language only
- `ui/VoiceDiagnosticScreen.kt`: labels used `tr(lang, en, bn)` (one language).
- `VoicePolicy.unavailableNotice/emergencyNotice`: one language only.

Fix: Voice Diagnostic Screen now always shows Bangla first and English second (title, buttons,
hints, section headers, every check row has a Bangla title above the English title and a bilingual
status token e.g. `PASS / পাস`, `NOT TESTED / পরীক্ষা হয়নি`). Voice notices (`unavailableNotice`,
`emergencyNotice`) always return Bangla line first, English line second.

### Bug 8 — Test 9 code `NEEDS_5_ROUNDS`
- `AppViewModel.kt:2844`: NOT TESTED but code looked like an error.

Fix: new `VoiceDiagnostics.fiveRoundCode(rounds)` → `NOT_TESTED` until 5 real live-call rounds,
then `OK`. Test 9 remains NOT TESTED in the current report state.

## 2. Files changed in v1.19.6
- `app/build.gradle` (versionCode 29, versionName 1.19.6)
- `app/src/main/java/com/yasin/assistant/AppViewModel.kt`
- `app/src/main/java/com/yasin/assistant/net/VoicePlayer.kt`
- `app/src/main/java/com/yasin/assistant/net/TtsCodec.kt`
- `app/src/main/java/com/yasin/assistant/service/AssistantAccessibilityService.kt`
- `app/src/main/java/com/yasin/assistant/tools/ToolExecutor.kt`
- `app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt`
- `app/src/main/java/com/yasin/assistant/ui/ChatScreen.kt`
- `app/src/main/java/com/yasin/assistant/ui/VoiceDiagnosticScreen.kt`
- `app/src/main/java/com/yasin/assistant/util/AccessibilityReadiness.kt` (new, pure)
- `app/src/main/java/com/yasin/assistant/util/Checks.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceDiagnostics.kt`
- `app/src/main/java/com/yasin/assistant/util/VoicePolicy.kt`
- `app/src/main/java/com/yasin/assistant/util/VoiceRecorder.kt`
- `app/src/test/java/com/yasin/assistant/util/VoiceFixes1196Test.kt` (new, 15 tests)
- `app/src/test/java/com/yasin/assistant/util/VoicePolicyTest.kt` (source-order expectation)

## 3. Checks (this computer, not the phone)
- `./gradlew testDebugUnitTest --max-workers=1 --no-daemon` → exit 0; 192 tests, 0 failed,
  0 errors, 0 skipped. New tests in `VoiceFixes1196Test`:
  WAV/PCM header for 24 kHz L16 mono (fmt, channels, sampleRate 24000, byteRate 48000, blockAlign
  2, bits 16, data size, duration, frames); 2.99 MB buffer duration ≈ 62 s; Gemini base64 24 kHz
  parse; accessibility CONNECTED / CONNECTING (enabled list or secure setting) / OFF decisions,
  bounded retry schedule, no "still starting" text; MIC before VOICE_COMMUNICATION in call mode;
  near-silent stream is NOT TESTED "stream opened but no speech/silence"; CANCELLED/NO_SPEECH/
  MIC_BUSY are not errors; ttsStatus plain text; bilingual notices Bangla first; test 9 NOT TESTED;
  bn-BD error 14 cloud-STT fallback; Bangla titles/status for all diagnostic rows.
- `./gradlew assembleDebug --max-workers=1 --no-daemon` → exit 0 (BUILD SUCCESSFUL).
- `./gradlew assembleRelease -x lintVitalRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease --max-workers=1 --no-daemon` → exit 0 (BUILD SUCCESSFUL; plain release still hits pre-existing manifest lint errors).

## 4. APK
- Release: `aether-1.19.6-release.apk` — 2,163,447 bytes, versionCode 29, versionName 1.19.6,
  sha256 `fbc8aa69fe357d4f064aa191787957e744109d476ed487c0da046133b0a7c4c1`.
- Debug: `app/build/outputs/apk/debug/app-debug.apk` — 11,808,284 bytes.

## 5. What the owner should see on the phone (NOT yet verified on device)
1. Voice diagnostics → test 8 / self-test: Gemini audio plays to the end (no timeout), and the
   Voice log line `step=tts_play code=OK` shows `engine=gemini`, `rms=` (non-zero for speech),
   `playedBytes=`, `audioMs=`, `playMs=`. If ElevenLabs failed first, the previous line shows
   `ElevenLabs … HTTP 402` (or the real status) and `tts_chain_fallback FALLBACK`.
2. Settings → Phone voice backup OFF: with both premium engines failing, the text reply stays and
   the notice shows Bangla first ("গলা এখন পাওয়া যাচ্ছে না…") then English ("Voice is
   unavailable…"); the phone voice does not play.
3. Voice diagnostics → test 2: uses `source=MIC`, shows real peakRms; if the stream opens with
   near-zero RMS the row is `NOT TESTED` with `code=NO_SPEECH_SILENCE` and "stream opened but no
   speech/silence".
4. Voice diagnostics → Last error: a deliberate cancel/silence (`CANCELLED`, `NO_SPEECH`) is not
   shown there; real failures still are.
5. Voice diagnostics → p02/p06: phone TTS state in Bangla + English (for example "ফোনের ব্যাকআপ
   গলা প্রস্তুত (সাধারণ ভয়েস…) / Phone backup voice ready (default voice…)"), no `genderMissing`.
6. Voice diagnostics screen: every heading, check row and status shows Bangla first, then English.
7. Chat mic in Bangla: recording uses AudioRecord; Voice log line `step=chat_stt_path
   code=CLOUD_FALLBACK` shows `RecognitionSupport error=14 … direct AudioRecord + cloud STT`.
8. Accessibility: with Settings showing Accessibility On, a `phone_control` action runs; if it is
   still connecting, logcat tag `AETHER_ACC` shows each `try=n/5` line and the tool result states
   the real reason (`enabled`, `connected`, tries), never "still starting" for an enabled
   service.
9. Diagnostics → test 9 stays `NOT TESTED / পরীক্ষা হয়নি` with `code=NOT_TESTED` until 5 real
   live-call rounds finish.

## 6. Not tested / known limits
- All on-device behaviour (AudioTrack playback on the Vivo Y03t speaker, mic levels, accessibility
  rebind, cloud STT, real HTTP errors) is NOT TESTED on the phone in this build.
- No new features, no business agents, no P0 safety slice work was started.
