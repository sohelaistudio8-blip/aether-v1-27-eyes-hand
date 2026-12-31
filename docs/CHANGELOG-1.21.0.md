# AETHER 1.21.0 (versionCode 50) — Design Studio

## New home UI
- Dark blue / gold sun-orbit home: header (title + logo), greeting "Good evening, Yasin" (editable),
  transcript card, live sun with orbit nodes (Memory / Soul / Chat / Settings), voice bar with
  Mute / Stop, Today Tasks, Headlines.
- Bottom nav: Home / Chat / Voice / Tasks / Profile. The old screens are unchanged behind them
  (Tasks = Agents screen, Profile = Settings screen, Voice opens the live call).
- All strings in English and Bangla.

## Design Studio (🎨 on home)
- 12 preset themes: Aether, Black Gold, Emerald, Crimson, Violet, Ocean, Titanium, Matrix, Sunset, Pearl, Rose, Mint.
- Colors: background, glow, panel, text, muted, cyan, gold, brand, stars, solid cards. Hex input is validated.
- Sun: live sun / art look, sun color, orbit color, planet color, size, glow, speed, tilt, rays, planets,
  satellite, sun label, orbit labels, custom sun image.
- Layout: heading/text size, card/page/button corners, card opacity, border, card glow, section gap,
  center text, hide bottom nav, hide labels, stars, star color, star size, twinkle, shooting star, dim,
  background image, logo image, avatar image, section reorder (up/down) and hide/show.
- Labels: edit any home label (empty = default).
- AI Design: describe a design in text; AETHER asks its own LLM using the user's key from Settings.
  Response JSON is validated and sanitized. No key, no internet, timeout (40 s) or bad JSON =
  simple Bangla/English message, old design stays, no crash.
- Save (undo keeps the last 12 designs), Undo, Reset, Discard, Export (copy JSON), Import (paste JSON).
- Custom CSS is not supported on the phone.

## Safety / validation
- Designer is pure Kotlin + org.json (`design/DesignConfig.kt`, `DesignStore.kt`).
- Unknown keys are dropped; invalid hex is rejected; numbers are clamped to range; section order keeps
  only known sections once each and appends missing ones; text is trimmed and limited to 80 chars.
- Broken/incomplete JSON returns an error and leaves the old design untouched.
- Design is saved in the app's private folder (`aether_design.json`).
- Images are loaded downsampled to keep memory low on 4 GB phones.

## Unchanged
- Phone control (phone_control / chokh / ScreenEye), YouTube / ad-skip / comment flow (1.20.9 fixes),
  WhatsApp / imo, voice (ElevenLabs / Gemini), offline commands, approval card, agents, scheduler.
- Edge-glow animation in EdgeGlowService is not touched. The live sun/orbit exists only in the home hero.
- No `server.mjs` on the phone.
