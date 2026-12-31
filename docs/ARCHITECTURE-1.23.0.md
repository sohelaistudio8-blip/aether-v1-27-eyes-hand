# AETHER 1.23.0 — Voice Playback + Eyes Architecture

## 1. Voice path (chat, live call, self-test)

```
speakNext / runTtsSelfTest
   └─ trySpeakItem (AppViewModel)
        └─ VoiceProviderManager.speak(first, elevenKeys[], geminiKeys[], ..., accept = playCandidateAndReport)
             ├─ engine plan: chosen engine → other engine → phone TTS (emergency switch only)
             ├─ per key: VoiceEngine.synthSingle(engine, key, configured model first)
             │      ├─ ok  → accept(result)
             │      │        ├─ TtsPlayback.precheckCode(bytes, engine)  → SILENT_AUDIO / wav_header_invalid / bad_audio
             │      │        └─ VoicePlayer.play(...) + await REAL result
             │      │              ├─ ok      → return "" (done, played)
             │      │              └─ failure → code WRITE_TIMEOUT / DRAIN_TIMEOUT / AUDIO_TRACK / PLAY_TIMEOUT / PLAY_FAILED
             │      │        └─ code != "" → log, stop this engine's keys, next engine
             │      └─ error (429/402/401/timeout...) → recordKey (cooldown), next key
             └─ nothing played → Result(ok=false, error=last code, attempts=list)
   └─ speakNext: still failing? phone TTS only when emergency switch on; else text + "Voice Unavailable"
```

Voice log lines keep the real cause: `step=tts_play code=<code> buf=<bytes> rms=<rms> cb=<...>
engine=<engine> model=<model> HTTP=<status> voice=<voice> playedBytes=<n> audioMs=<ms> playMs=<ms> detail=<detail> attempts=<...>`.

### VoicePlayer 1.23.0 rules (Gemini WAV)
- Precheck: header valid (16-bit, 1–2 ch, 8–48 kHz) and PCM loudness (rms ≥ 2.0, peak ≥ 24). Silent audio never
  reaches the AudioTrack.
- AudioTrack: `play()` return checked; 4 KB frame-aligned chunks; live `lastStats` progress (`bytesPlayed`, rms).
- Watchdog: no write progress for 4 s → pause/flush/stop → `WRITE_TIMEOUT played=x/y after 4000ms`.
- Drain: playback head must move; stalled 6 s → `DRAIN_STALLED`, total wait bounded → `DRAIN_TIMEOUT`.
- Call-mode retry: if `USAGE_VOICE_COMMUNICATION` fails, retry once with `USAGE_MEDIA` (mode unchanged).
- ElevenLabs MP3: MediaPlayer, unique cache file, real completion/error listener.

### Models
- Gemini TTS: default `gemini-2.5-flash-preview-tts` (HTTP 200 confirmed on the phone), fallbacks
  `gemini-2.5-flash-tts`, `gemini-3.8-flash-tts` (legacy shape). Configurable in Multi-Brain panel → Voice.
- ElevenLabs: default `eleven_multilingual_v2`; Bangla order adds `eleven_turbo_v2_5`, `eleven_flash_v2_5`, `eleven_v3`.
- A configured model is tried first; blank/malformed falls back to the documented list. No guessed ids.

## 2. Eyes (app recognition)

```
ToolExecutor "screen_apps"
   └─ eye/ScreenApps.recognize(context, accessibilityService)   [Dispatchers.IO, RunControl checked]
        ├─ accessibility nodes (AssistantAccessibilityService.appNodesSnapshot)
        ├─ one screenshot (accessibility takeScreenshot, Android 11+, 3.5 s bound)
        │      ├─ icon crops → AppIconIndex.signatureFromBitmap → dHash + 3x4 colour
        │      └─ ML Kit Text Recognition v2 (bundled Latin, offline, 4.5 s bound) → OCR lines + boxes
        ├─ eye/AppIconIndex: launcher icons → 64x64 → dHash + colours, cached in filesDir JSON
        └─ util/AppVision.recognize(pure)  → Result(matches, unknown, foreground)
             └─ AppVision.format → report text
```

### Pure rules (unit tested on a computer)
- `isJunkLabel`: timestamps, dates, numbers, URLs, watermark/ad words → never an app name.
- `isAppIconBox`: icon-size range by screen %, aspect near square, not status bar, not full-screen/banner.
- `pairLabels`: label below icon (or beside), cost = dy + 2·dx, max distance bounds, greedy, one-to-one.
- `gridAligned`: cell must share a row or column with another cell on the launcher.
- `iconScore`: 70% dHash closeness (Hamming) + 30% colour-grid closeness; same icon = 100.
- Merge: name+icon agree → certain if either is certain; one certain + one probable → certain (the certain one);
  conflict or both weak → **probable** and both methods listed; nothing → "Could not recognize" (no guessing).
- Foreground app: package of the app window in front (not launcher/systemui) → certain by package.

### Limits (honest)
- ML Kit Text Recognition v2 has **no Bengali script model**. OCR reads Latin/English labels only. Bengali app names
  come from accessibility labels (launchers expose them) and from icon fingerprint matching (language independent).
- OCR/icon matching needs the Android 11+ screenshot API (the phone is Android 14). If the screenshot is unavailable,
  name matching from accessibility still works; icon/OCR methods are skipped and the report says "OCR: not used".
- Launchers that draw icons only on a canvas without accessibility nodes cannot be cropped as cells; the foreground
  app and any clickable nodes are still reported.
- A screen with a single unnamed icon that also fails icon matching is reported as "Could not recognize" (or ignored
  when it does not look like an app cell at all).
- Screenshot and OCR run on-device only and stay in memory; nothing is uploaded. This is separate from
  `screen_watch` (which uploads a screenshot to the AI vision model and still needs its own consent).

## 3. Privacy
- No new permission. Screenshot is the accessibility service's existing `canTakeScreenshot`; OCR is an on-device
  bundled model; icons are read from PackageManager on the phone.
- ML Kit is bundled and works offline. No API key is used for the eyes.
- Keys stay in encrypted prefs; voice log lines show only the last 4 characters.

## 4. Compatibility
- Package `com.yasin.assistant`, minSdk 26, targetSdk 35 unchanged.
- Brain engine, Multi-Brain panel, Design Studio, edge-glow, phone control, YouTube 1.20.9 flow, WhatsApp/imo,
  approval card, agents, scheduler, STT and VAD paths are unchanged.
- Existing single keys and settings keep working (Prefs migration untouched); new `gemini_tts_model` pref defaults
  to the documented model so old installs behave the same.
