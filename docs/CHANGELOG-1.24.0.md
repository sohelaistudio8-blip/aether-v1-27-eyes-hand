# AETHER 1.24.0 — Changelog (versionName 1.24.0, versionCode 53)

All existing features, UI, package `com.yasin.assistant`, signing keys, approval cards and the voice
order (Gemini TTS → ElevenLabs → emergency phone TTS, off by default) are unchanged. No new Android
permission, no new library.

## Live AI call
- Real call states: outgoing DIALING → RINGING → ACTIVE; incoming RINGING until accept/decline;
  live call timer (`mm:ss`), mute, speaker, end-call.
- Listening / Thinking / Speaking follow the real recorder and player (not a timer).
- Audio-reactive waveform only on the call screen (`ui/CallVisual.kt`); the rest of the app keeps the old edge glow.
- Barge-in: speaking stops as soon as Yasin starts talking (recorder onset + `BargeDetector`, echo guarded).
- Full call context (`trimContext`) and the call transcript is also written into chat history.
- Faster reply path for live calls (no 600 ms retry, 18 s outer timeout, 12 s provider timeout,
  600 ms silence detect, shorter recorder delay).
- Rate limit (429) / provider error moves on to the next key/provider instead of failing silently.
- New call animations are limited to the call screen; none of the 1.20.5 extras were added
  (no orb, no pulse ring, no orbiting dot, no tap ripple, no bouncing dots, no "Working: …" pill).

## Central orchestrator + four agents
- `orchestrator/AgentCore.kt`: `CoreAgent` (JARVIS / EDITOR / MANAGER / MUNSHI — reusing the existing
  builtin agent ids jarvis/editor/manager/munshi), `AgentPlanner` (natural language → 1–3 ordered
  steps with the right role agent; keyword + strong-word + connector rules), `AgentVerifier`
  (checks claims, negations, tool status; never reports an unverified claim as done),
  `AgentActivityLog` (ring buffer, cap 40).
- `data/AgentActivityStore.kt`: persists the activity log as JSON.
- Every task (chat, live call, group call, plan steps) shows the approval card when needed.
- `ui/AgentsScreen.kt`: new "Agent activity" card at the top of the Agents tab (who is working,
  what finished, what failed, verified or unverified).

## Files (1.24.0)
- New: `util/CallFlow.kt`, `orchestrator/AgentCore.kt`, `data/AgentActivityStore.kt`,
  `ui/CallVisual.kt`, `ui/LiveCallScreen.kt` (rewritten), `docs/PLAN-1.24.0.md`.
- Changed: `AppViewModel.kt`, `ui/AgentsScreen.kt`, `net/VoicePlayer.kt`, `util/VoiceRecorder.kt`,
  `util/VoiceAudioSession.kt`, `voice/VoiceProviderManager.kt`, `app/build.gradle`.
- Tests: `util/Call1240Test.kt`, `orchestrator/Jarvis1240Test.kt`; version asserts in
  `brain/MultiBrainTest.kt`, `net/Voice1230Test.kt`, `util/Aether1206Test.kt`, `util/Aether1207Test.kt`.
