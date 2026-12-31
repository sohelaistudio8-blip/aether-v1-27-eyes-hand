# AETHER 1.23.0 — Test Report (2026-12-28)

Command: `./gradlew testDebugUnitTest assembleRelease` → BUILD SUCCESSFUL in 5m 29s.

## Unit tests
- Total 326, failures 0, errors 0, skipped 0 (308 from 1.22.0 + 18 new: 8 in `eye/Eyes1230Test.kt` + 10 in `net/Voice1230Test.kt`).
- New voice tests:
  - Silent PCM detection (rms/peak/duration), empty audio, tiny noise floor.
  - `SILENT_AUDIO` precheck on a 144 KB all-zero Gemini WAV (the phone case: HTTP 200 but no sound) and
    `wav_header_invalid` / `bad_audio` on broken audio; normal speech passes.
  - 4 KB frame-aligned chunks; 4 s stalled-write rule; 6 s drain-stall rule; error-code mapping; clear Bangla/English words.
  - Gemini 429 on key 1 → key 1 marked limit, key 2 answers; all Gemini keys 429 → ElevenLabs 402 keys tried →
    honest failure with provider + HTTP codes + key tails; phone emergency voice stays off.
  - Silent Gemini audio → next provider at once (second Gemini key not burned), `play=SILENT_AUDIO` recorded.
  - Playback `WRITE_TIMEOUT` on ElevenLabs → Gemini plays; all playback fails → honest failure; `STOPPED` ends at once.
  - Configured TTS model first; blank/malformed falls back to documented models; single-engine synthesis never calls
    the other engine; default `gemini-2.5-flash-preview-tts`.
  - Source/regression guard: version 52 / 1.23.0, same applicationId, ML Kit dependency, new files, one voice path
    (`VoiceProviderManager.speak` + `playCandidateAndReport`), player checks, `429 -> "limit"`, `screen_apps` in
    tool list / allowlist / executor / system prompt, RunControl checks in eyes, old features, no hardcoded keys.
- New eyes tests:
  - dHash + colour score: same icon 100, brightness shift still certain, different icon / random noise below
    threshold, Hamming checks, dHash ramp patterns.
  - Label ↔ icon pairing below and beside, nearest-wins competition, far/watermark/clock labels never paired.
  - Wallpaper (full screen), banner, text line, tiny dot, status bar rejected; icon square crop; watermark/ad/URL
    labels rejected; launcher grid alignment accepts a 2x2 grid and rejects a lone widget image.
  - Recognition: name+icon agree → certain by name+icon; icon only → certain by icon (i Manager); name only → certain
    by name; noise icon → honest "could not recognize"; wallpaper text and clickable full-screen root ignored;
    OCR label used when a node has no name; conflicting name/icon → probable with both methods; weak icon → probable;
    foreground app by package; empty screen says it could not recognize; Bangla/English label scoring.
  - Report format: name, package, bounds, certain/probable, method, score, "Could not recognize" list, ML Kit
    Latin-only note.
- All 308 tests from 1.22.0 and earlier still pass (version asserts updated to allow 1.23.0).

## Build / APK
- APK: `aether/aether-1.23.0-release.apk`, 22,407,692 bytes (~21.4 MB; ML Kit OCR models included).
- sha256: `3247f4abe49c6bcc75bcd7da03ef0df02ffd921c9252e3e50bf75209481edabb`.
- versionCode 52, versionName 1.23.0, package `com.yasin.assistant`, minSdk 26, targetSdk 35.
- Signing cert SHA-256: `b62c9c5045c64d725a15d0f4bacb3c89280af93d0b6185c7c500566627bcee0a` (same as 1.22.0).
- Permissions: `aapt2 dump permissions` hash `2fe50ab94fb31771ca38913f9d63ef70d2319965f432768f1fa12540ab414639` — identical to
  1.22.0. No new permission.
- Components: AETHER's 32 original services/receivers/activities/providers are unchanged. ML Kit adds 6 internal
  components: `com.google.mlkit.common.internal.MlKitInitProvider` (provider, exported=false),
  `com.google.mlkit.common.internal.MlKitComponentDiscoveryService` (service, exported=false),
  `com.google.android.gms.common.api.GoogleApiActivity` (activity),
  `com.google.android.datatransport.runtime.backends.TransportBackendDiscovery`,
  `com.google.android.datatransport.runtime.scheduling.jobscheduling.JobInfoSchedulerService` (services),
  `com.google.android.datatransport.runtime.scheduling.jobscheduling.AlarmManagerSchedulerBroadcastReceiver` (receiver).
  These come from the `com.google.mlkit:text-recognition:16.0.1` library; the first two are needed for on-device OCR.
- Deploy: production published; download http=200, size 22,407,692, sha256 identical, byte-identical to local APK;
  old 1.22.0 and 1.21.0 links still 200.

## NOT TESTED (no ADB / no device in this environment)
- Real Gemini TTS 429/200 + ElevenLabs 402 on the phone with the user's keys; real AudioTrack playback during a live
  call; the call-mode retry with USAGE_MEDIA; real `WRITE_TIMEOUT` / `SILENT_AUDIO` on the Vivo Y03t audio stack.
- Real ML Kit OCR accuracy on the phone's fonts and labels (Latin only; no Bangla model).
- Launcher icon crops and dHash matching against real Vivo launcher icons; performance and memory on the phone.
- UI: Multi-Brain panel TTS model fields layout; `screen_apps` reply in chat; voice log lines on the phone.
- Old features on the phone (phone control, YouTube flow, Design Studio, Brain panel, edge-glow, scheduler).
