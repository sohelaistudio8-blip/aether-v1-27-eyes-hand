# AETHER 1.24.0 — Architecture

## Call flow
- `util/CallFlow.kt` (pure Kotlin): `CallDirection`, `CallStage` (IDLE / DIALING / RINGING / ACTIVE),
  `formatTimer`, `trimContext`, `BargeDetector` (grace period, echo check, onset threshold, single fire).
- `AppViewModel`: `callStage`, `liveCall`, `liveBargeCount`, `liveHistoryJson`.
  - Outgoing: `startLiveCall(...)` sets DIALING, waits `CallFlow.DIAL_MS` (1200 ms), then `connectLive()` → ACTIVE.
  - Incoming: DIALING skipped, RINGING until `acceptIncomingCall()` / `declineIncomingCall()`.
  - Old signature `startLiveCall(team, selected)` stays valid (`incoming = false` default).
- `VoiceRecorder` reports speech onset through `onSpeechStart`; `AppViewModel.onBargeInOnset()` stops
  playback (`stopSpeaking()`), keeps the live audio session, and moves the state to LISTENING.
- `VoicePlayer` exposes `liveLevel` (audio-reactive waveform) and `activeWake`; `VoiceProviderManager.speak`
  takes `isCancelled` so a stopped utterance is dropped, not queued.
- `LiveCallScreen` + `CallVisual` draw the call-only visual: states, timer, controls, waveform.
- Fast path: `chatSafe(live = true)` returns on the first result (18 s outer timeout),
  `brainChat(live = true)` uses a 12 s provider timeout, silence detection 600 ms.

## Orchestrator
- `CoreAgent` — JARVIS (coordinator), EDITOR (writing/design), MANAGER (planning/clients),
  MUNSHI (accounts/invoices/records). Each has its own instruction/role text.
- `AgentPlanner.plan(text)` → `AgentPlan(steps)`; each step has `agent`, `instruction`, `task`.
  Up to 3 steps, ordered by appearance when a connector ("then", "and", "এরপর", "তারপর") and
  two or more strong hits exist; otherwise one step with the best matching role (JARVIS by default).
- `AppViewModel.runPlan(plan, notifyTelegram)` executes steps one at a time with the step's role
  agent and instruction, sharing the same tools, approval cards, Stop control and activity log;
  the combined reply is added to chat and spoken once. Single-step non-JARVIS requests run with
  the role agent directly (`runAgent(agent, ..., extraInstruction, showFinal, speakFinal)`).
- `AgentVerifier.verify(...)` checks the reply: claims, negations, failed tools, and whether a
  tool actually verified the claim → `ActivityStatus.DONE` verified / unverified / `FAILED`.
- `AgentActivityLog` (max 40 entries) + `AgentActivityStore` (JSON in app files dir) feed the
  "Agent activity" card in `AgentsScreen`.

## Not changed
Package, signing key, permissions, navigation, approval binding, voice provider order, memory,
automations, agents, design studio, backup format.
