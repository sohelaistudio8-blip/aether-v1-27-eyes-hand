# AETHER 1.23.0 — Real Voice Bug Fix + Eyes (App Recognition)

Version: versionName 1.23.0, versionCode 52. Base: 1.22.0 (Multi-Brain + Design Studio kept).
Package name stays `com.yasin.assistant`. No new Android permission. No new orb / pulse ring / orbiting dot / bouncing dots / "Working: …" pill. Android TTS stays emergency-only (default off).

## (A) Voice: real cause of the 1.21.0 live-call failure

Phone evidence (v1.21.0):
- `tts_play engine=gemini model=gemini-2.5-flash-preview-tts HTTP=200 voice=Kore buf=144570B rms=0.0 cb=timeout_18010ms playedBytes=0`
- ElevenLabs: HTTP 402 (quota finished). Gemini: HTTP 429 (quota) on other keys.

Root causes found in the code:
1. `VoicePlayer.playWavStream()` called `AudioTrack.play()` and ignored its result. When the track did not start
   (for example during a live call with `USAGE_VOICE_COMMUNICATION` + `MODE_IN_COMMUNICATION`), the blocking
   `AudioTrack.write()` never returned. There was no write timeout, so nothing progressed and the caller waited
   `audioMs + 15 s = 18010 ms`, then reported `rms=0.0, playedBytes=0`. `lastStats` was only written at the very end,
   so the log could not show where it stuck.
2. Silent PCM was not detected before playback: a 200 reply with zero samples was handed to the player.
3. TTS key handling on the phone was still one key per provider in 1.21.0: a 429/402 key was not cooled down and the
   next key was not tried at the same step (chat had rotation since 1.22.0; voice synthesis still used a single key).

Fixes:
- `net/TtsPlayback.kt` (new, pure Kotlin): PCM loudness check (rms + peak + duration), `SILENT_AUDIO` code, precheck
  for synthesized audio, 4 KB frame-aligned chunk size, stalled-write rule (4 s) and drain-stall rule (6 s),
  error code mapping.
- `net/VoicePlayer.kt`:
  - Gemini WAV is checked before playback (`SILENT_AUDIO` fails at once, no 18 s hang, with rms/peak/ms in the log).
  - `AudioTrack.play()` result is checked (`audiotrack_play_<code>`).
  - PCM is written in 4 KB chunks; `playedBytes` and rms are published live in `VoicePlayer.lastStats`.
  - A watchdog stops a write that makes no progress for 4 s with `WRITE_TIMEOUT played=… after 4000ms`.
  - Drain waits for the playback head but fails with `DRAIN_STALLED` / `DRAIN_TIMEOUT` when the head stops moving.
  - If the call-mode track fails, one retry uses `USAGE_MEDIA` (call mode itself is kept).
  - `PlayStats` carries `error` and `peak`.
- `voice/VoiceProviderManager.kt`: new `speak()` that synthesizes with **all keys in rotation** and then asks the caller
  to really play the audio. A 429/402/wrong key cools that key down (`BrainRuntime.recordKey`) and the next key is
  tried at once. If the audio is silent or playback fails, the next engine is tried straight away (the remaining keys
  of the broken engine are not burned). "STOPPED" ends the loop. `synthesize()` is kept for tests.
- `net/VoiceEngine.kt`: `synthSingle()` (one engine, one key), configurable model first for ElevenLabs and Gemini
  (`modelOrder`), Gemini stops its model list on `limit` / `timeout` / bad key so the next key is tried sooner.
- `AppViewModel`: chat and live call use the same path `trySpeakItem → VoiceProviderManager.speak → playCandidateAndReport`
  (real play result decides success; no fake success). Self-test uses the same manager. Playback failures do not
  penalise a key. Clear reasons are logged: provider, HTTP code, error text, key tail, playback code.
- `data/Prefs.kt` + `ui/BrainPanelScreen.kt`: TTS models are configurable: `geminiTtsModel` (default
  `gemini-2.5-flash-preview-tts`, the documented model that returned HTTP 200 on the phone) and `voiceModel`
  (default `eleven_multilingual_v2`). A wrong or blank name falls back to the documented model list.

## (B) Eyes: recognize any app on the phone screen

- `util/AppVision.kt` (new, pure Kotlin):
  - Name matching with Bangla/English normalisation; junk/watermark/ad/time/URL labels rejected.
  - dHash (64-bit) + 3x4 colour grid icon fingerprint; `iconScore` 0..100 with thresholds
    (`ICON_CERTAIN = 80`, `ICON_PROBABLE = 66`, `NAME_CERTAIN = 96`, `NAME_PROBABLE = 80`).
  - Label ↔ icon pairing: nearest label below the icon (or beside it), greedy by cost, one label per icon,
    watermarks never paired.
  - Real-app filter: clickable/launchable icon-sized cells only; wallpaper/full-screen, banners, text lines and
    tiny dots rejected; launcher grid alignment required for unnamed unmatched cells; widgets/ads dropped.
  - Merge of name + icon + foreground package: agree → certain; conflict or weak evidence → honest "probable";
    nothing matched → listed under "Could not recognize"; no guessed names.
  - Report: name, package, bounds, certain/probable, method (name/icon/package), score, read label.
- `eye/AppIconIndex.kt` (new): launcher icons from PackageManager → 64×64 → dHash + colour grid; cached in the app's
  own files with package label + last-update stamp (about 100 bytes per app); all installed app labels kept for name
  matching (including system apps such as i Manager / IME).
- `eye/ScreenApps.kt` (new): one screen read = accessibility nodes + one on-device screenshot
  (for icon crops and ML Kit OCR), all on `Dispatchers.IO`, Stop checked between steps; honest stopped result.
  OCR: ML Kit Text Recognition v2 bundled (`com.google.mlkit:text-recognition:16.0.1`), Latin script, offline.
  **ML Kit has no Bengali script model** (only Latin, Chinese, Devanagari, Japanese, Korean). Bangla names are matched
  from accessibility labels and whole-icon matching; OCR adds English/Latin labels. This is written in the report.
- `AssistantAccessibilityService.appNodesSnapshot()`: fresh app-window node snapshot for the eyes.
- Tool `screen_apps` (allowlist `ActionGuard`, tool list `Tools.kt`, `ToolExecutor`, system prompt menu). No internet.

## Files changed
New: `net/TtsPlayback.kt`, `util/AppVision.kt`, `eye/AppIconIndex.kt`, `eye/ScreenApps.kt`,
`app/src/test/java/com/yasin/assistant/eye/Eyes1230Test.kt`, `app/src/test/java/com/yasin/assistant/net/Voice1230Test.kt`,
`docs/CHANGELOG-1.23.0.md`, `docs/ARCHITECTURE-1.23.0.md`, `docs/TEST_REPORT-1.23.0.md`.
Modified: `net/VoicePlayer.kt`, `net/VoiceEngine.kt`, `voice/VoiceProviderManager.kt`, `AppViewModel.kt`, `data/Prefs.kt`,
`ui/BrainPanelScreen.kt`, `service/AssistantAccessibilityService.kt`, `tools/Tools.kt`, `tools/ToolExecutor.kt`,
`core/ActionGuard.kt`, `app/build.gradle` (52 / 1.23.0, ML Kit, arm ABIs only), test version asserts (MultiBrainTest,
Aether1206Test, Aether1207Test).

## Build notes
- ML Kit bundled OCR adds native libraries. `ndk { abiFilters 'armeabi-v7a', 'arm64-v8a' }` keeps the APK smaller.
- No new permission is requested; accessibility service declaration is unchanged.
