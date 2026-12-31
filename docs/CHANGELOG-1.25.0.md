# AETHER 1.25.0 — Changelog (versionCode 54)

Date: 2026-12-29

## Part 1 — Five real-phone bugs of 1.24.0

### Bug 1 — `virtual_computer` was blocked by AETHER itself
- Root cause: `core/ActionGuard.kt` had no `"virtual_computer"` spec, so `ActionGuard.validate`
  returned `unknown_tool` ("এই টুল অনুমোদিত নয়") before `ToolExecutor.virtualComputer` could run.
- Fix: added `"virtual_computer"` to the allowlist (risk `medium`, permission `internet`, actions
  `status/start/stop/terminal/browser/screenshot/task/tasks/task_cancel`, `command`, `url`,
  `selector`, `text`, `key`, `actions`, `agent`, `task_id`, `timeout_sec`).
- Approval rule is kept: `terminal` and `browser` still show the approval card
  (`ToolExecutor.computerNeedsConfirm`); read/start/stop do not.
- Test: `Aether1250Test.actionGuardAllowsVirtualComputer`.

### Bug 2 — invented "not enabled in your account/settings" excuse
- Root cause: `ExcuseGuard.FAKE_RX` had no pattern for invented account/settings enable/available
  excuses, and `deriveStep`/`banglaLine` had no `virtual_computer` branch, so the model text passed
  through or fell to a generic line.
- Fix: fake-excuse patterns added. `virtual_computer` failures now give the real cause:
  ActionGuard rejection says the tool was not in the allowlist; "not connected / URL / token"
  says the virtual computer is not connected yet and tells the user to set server URL and token in
  the Virtual Computer screen. No reason is invented.
- Test: `Aether1250Test.excuseGuardBlocksInventedAccountExcuse`.

### Bug 3 — "abr WhatsApp e Badsha M ke msg dao" → "কী লিখব?" and "tomar iccha nijer intelligence use koro"
- Root cause: a SEND intent with blank message fell through to `IntentRouter`'s question flow, no
  target was kept, and the model was never told to write the text itself.
- Fix: `OfflineCommands.wantsAssistantToWrite()` detects "tomar iccha / nijer intelligence /
  তুমি লিখো / write it yourself" and similar. `AppViewModel.send()` saves app+target for a
  SEND intent with blank message, shows a strict `composeMessageHint()` to the model (write a
  short Bangla message yourself, call `universal_message`/`phone_control`; never ask back; never
  say it is disabled in account/settings), and routes directly to the orchestrator. The normal
  approval card and real send verification stay unchanged.
- Test: `Aether1250Test.assistantWritesMessageWhenUserLeavesItToHer`.

### Bug 4 — "no final reply from the model", "A small problem is happening now" ×3, JARVIS Failed, stuck next turn
- Root cause: `chatSafe()` retried the orchestrator twice and then threw; `runAgent` replaced every
  error with `friendlyProblemFinal` (generic Bangla line), an empty reply could return `null`
  silently, dead **live** turn was never reset, and the old direct chat path (`AiRouter.chat`) was
  not used as fallback.
- Fix: `legacyDirectChat()` uses `AiRouter.chat(prefs, messages, tools)` as real fallback on both
  the normal and live paths after orchestrator failure/timeout. New `ModelCallException` carries
  a real Bangla cause from `ModelErrors.describe()` (provider, HTTP 429/quota/auth/network/timeout).
  Empty orchestrator reply (no text, no tool call) tries the direct path once, then says honestly
  that the model returned an empty reply. Multi-step plans and live calls use the same real reason.
  After a failure the next message works because every turn resets state and no dead turn is kept.
- Test: `Aether1250Test.modelErrorsShowRealCauseInBangla`,
  `Aether1250Test.viewModelHasDirectFallbackAndRealErrorPath`.

### Bug 5 — Voice Unavailable (Gemini preview TTS HTTP 429 + ElevenLabs failed)
- Root cause: Bangla used `eleven_multilingual_v2` first (ElevenLabs docs do NOT list Bengali for
  it), a Gemini model `limit` stopped trying the next TTS model, failed keys were not logged with
  their last 4 characters and error code, and there was no audio cache / dual voice identity.
- Fix: Bangla model order is `eleven_v3`, `eleven_v4_turbo`, `eleven_v4`, then older models
  (ElevenLabs docs, checked 2026-12-29, list Bengali for v3 and v4 family only). Gemini TTS
  continues to the next model on a `limit` error before moving to the next key. Every failed key
  logs `VoiceIdentity.keyLogLine()` (engine, key last 4, error code, optional HTTP status) in the
  Voice log; attempt text limit raised to 900 chars. Bounded in-memory `VoiceCache` (24 entries,
  LRU by engine+model+voice+language+text) reuses fixed instruction lines. Android TTS stays off
  by default (`localTtsBackup` false; emergency switch only).
- Dual neural voice: Voice A male default = Sawyer `8dEUmyPMdDdK91vboYih` (ElevenLabs default
  voice replacement table for Brian; old Adam `pNInz...` expires 31 Dec 2026), Voice B female
  default = Swati S `q4yUdydpWxqfmkQH7gK7`. Both IDs are editable in Settings (Settings → Voice
  → Voice identity), saved in encrypted prefs, with Preview A / Preview B buttons.
- Tests: `Aether1250Test.voiceIdentityAndBanglaModelFacts`,
  `voiceCacheIsBoundedAndKeyedByVoiceAndText`, `voiceLoggingAndCacheAreWiredInViewModel`.

## Part 2 — OMNIDESK milestone 2 (Android + backend)
- Backend: per-agent isolated workspace `<workspace>/agents/<agent>/` for shell, files and
  screenshots; per-agent Playwright `BrowserContext`; per-agent paused queue and queue limit
  (`OMNIDESK_AGENT_MAX_PENDING`); real cancellation of a running shell (killpg); sessions table
  with REST (`/api/sessions`, `/pause`, `/resume`, `/stop`, `/heartbeat`, `/logs`) and
  `/ws/control/{session_id}`; tasks bind to `session_id`.
- Android: `OmniDesk` session helpers + `wsControlUrl` + `formatSession`; Virtual Computer screen
  creates/heartbeats a session, shows its state, and has Pause/Resume/Stop session. Wording states
  honestly that all agents share one computer; isolated directories/contexts are not separate
  machines.
- Tests: backend `pytest` 20 passed (`tests/test_api.py` 6 new 1.25 tests);
  `Aether1250Test.versionIs1250AndOmniDeskSessionHelpersExist`.

## Version and build
- versionCode 54, versionName 1.25.0, package `com.yasin.assistant`, same signing certificate.
- No new Android dependency (OkHttp is still not used; HttpURLConnection only).
