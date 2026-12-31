# AETHER 1.20.7 (versionCode 47)

Base: 1.20.6 (versionCode 46). All 1.20.6 work stays (ScreenEye, RunControl, offline commands,
YouTube / comment / "jekono kichu" fixes). No new feature, no new animation.

## 1. Animation: old 1.20.0/1.20.1 edge glow only
- `EdgeGlowService.kt` is again the original rotating glowing border around the screen edges
  (SweepGradient, light blue, ~30 fps, not touchable). Removed: side orb window, breathing orb,
  pulse ring, orbiting dot, tap ripple, bouncing dots, "Working: ..." step pill and the live
  status text pushed into the overlay.
- The working status still shows in the chat exactly as before (`statusLine` in the app UI).

## 2. YouTube ad skip: never taps the ad itself
- `skipAdsAndPanels` now taps ONLY a real Skip button: label must be Skip / Skip Ad / Skip ads /
  Skip N ads / বিজ্ঞাপন এড়িয়ে যান, no link/site/sponsored words, node must be clickable itself
  or via a clickable parent, and its box must be small (not the player/ad body).
- Before the tap the tree is read again and the same Skip button box must still be there.
  The tap is a real gesture at the CENTRE of the button box (click action as fallback), never
  the ad body, video area, link, preview card, thumbnail or Sponsored area.
- Sponsored / feedback panel X: only a nearby small square close button (maximum 420 dp away,
  clickable, label Close/Dismiss/close ad/X), tapped at its own centre.
- If Skip is not visible: wait and check again only. No tap anywhere else.

## 3. phone_control hang and Stop
- Every tool call in `AppViewModel.runTool` now has a real deadline (`toolTimeoutMs`:
  phone_control 45 s, phone_task / playbook 90 s, heavy tools 120 s, default 60 s) and the whole
  agent run has an overall 180 s deadline. A timeout gives an honest error line and never leaves
  "Working: ..." hanging.
- `read_screen` / `phone_control read`: blank/loading page returns after the short retry window
  (about 2 s) with "পেজে কিছু পড়া যাচ্ছে না / Page not readable", never an endless spinner.
- Stop is checked in every wait loop: RunControl checks added to accessibility `readScreen`,
  `waitFor`, click retry, `pollSendNode`, `pollPlayProof`, plus all 1.20.6 checks. Stop clears
  the flag only on the next new request; nothing restarts by itself. Per-step default timeout
  raised to 8 s (phone_step 9 s).

## 4. Voice "Voice Unavailable" — real cause fixed and shown
- Root cause found: 1.20.x had replaced the documented Gemini TTS models and request shape with
  a "gemini-3.8" shape (`voice` field + `speech_metadata`), and Bangla ElevenLabs started with
  fake model ids `eleven_v4_turbo` / `eleven_v4`. Both engines failed together.
- Back to documented Gemini TTS: `gemini-2.5-flash-preview-tts`, fallback `gemini-2.5-flash-tts`
  with `speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName`; the 3.8 model stays only as the
  last legacy try with its own shape.
- ElevenLabs models: `eleven_multilingual_v2`, `eleven_turbo_v2_5`, `eleven_flash_v2_5`
  (Bangla adds `eleven_v3` last). No fake v4 ids.
- Timeouts tightened (connect 7 s, read 20 s) with a 25 s ElevenLabs and 35 s Gemini budget.
- When both still fail, the chat notice now shows the real cause line:
  "কারণ / Cause: ElevenLabs <model> HTTP <code> ...; Gemini <model> HTTP <code> ...".
  Text reply fallback stays; phone voice stays an explicit emergency switch only.

## 5. Small fix from 1.20.6 report
- Offline commands keep the user's own spelling for recipient and text: "Badsha M ke call dao"
  shows "Badsha M" on the approval card (matching is still normalized/case-insensitive).

## Not tested on a real phone
No device here. Old edge glow rendering, live ad-skip taps, timeout/Stop on a real blank
Chrome page, real ElevenLabs/Gemini voice calls with the Yasin keys, and approval card casing
are NOT TESTED on the phone.
