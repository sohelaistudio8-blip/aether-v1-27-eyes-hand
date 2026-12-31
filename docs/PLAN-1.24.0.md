# AETHER 1.24.0 — Technical Plan (JARVIS stage 1)

Base: HEAD 1.23.0 (versionCode 52). Target: 1.24.0 / 53. Package `com.yasin.assistant` stays.
Slogan: "Think independently. Prepare intelligently. Execute with permission. Verify honestly."

## 0. What exists now (checked in the code, not guessed)

| Area | Where | State in 1.23.0 |
|---|---|---|
| Live call screen | `ui/LiveCallScreen.kt` | Setup panel (AETHER / team call), active call with `AetherOrb` (decorative, not audio), fake `LiveWaveform`, tap orb / button to interrupt, Mute + End call. No incoming/outgoing stage, no real timer start at connect, no speaker button. |
| Call loop | `AppViewModel`: `startLiveCall`, `stopLiveCall`, `retryLive`, `onLiveRecording`, `onLiveAudio`, `onLiveHeard`, `runLiveSingle`, `runGroupTurn`, `liveAgentAnswer` | Real AudioRecord mic (`VoiceRecorder`), cloud STT (`transcribeVoice`), Multi-Brain LLM with tools, 1.23 voice path (`VoiceProviderManager.speak` + `playCandidateAndReport`). Live context = `liveMessages` (JSONArray, capped 20). Turns are also added to chat (`addLiveTurn` → `messages` + `saveChat`). |
| Barge-in | `LiveCallScreen` second `VoiceRecorder` during SPEAKING; `VoiceVad.isBargeIn`; `AppViewModel.onBargeIn` | Wait: playback stops only AFTER the barge recording ends (silence 320 ms + processing), so AETHER keeps talking for ~1 s or more. `VoicePlayer.stop()` does not wake a waiting caller (generation change drops the callback), so a stopped speech coroutine waits until its timeout. |
| Audio | `util/VoiceAudioSession.kt`, `net/VoicePlayer.kt` | Call mode + speaker route on begin/end; no speaker toggle; `VoicePlayer` publishes `lastStats` live for WAV but has no live level for the UI and no stop-notify. |
| Chat task loop | `AppViewModel`: `send`, `chatSafe`, `brainChat`, `startJob`, `runAgent`, `systemPrompt`, `recentHistory` | One model loop with tools, approval card on every outbound/destructive tool (`askConfirm`), ExcuseGuard/Claims honesty checks, 12 steps, 3 min cap. No planner, no per-role routing, no verified step activity feed. |
| Agents | `data/Agent.kt` (`AgentStore.defaults`) | Built-in agents already include `jarvis` (personal right hand, workspace `jarvis`), `editor` (writing), `manager` (tasks/clients), `munshi` (ledger/accounts) + planner, freelancer, social, mailer, researcher, controller, client manager. Agent tab (`ui/AgentsScreen.kt`) shows cards, per-agent Activity dialog (from `DailyLog`), Memory, suggestions, Clients. |
| Multi-Brain | `brain/*`, `AppViewModel.brainChat` | Single / Auto / Team, key rotator + circuit health shared with voice (`BrainRuntime`), live calls stay SINGLE. Kept as is. |
| Voice priority | `voice/VoiceProviderManager.kt` | Gemini TTS → ElevenLabs → phone TTS only when the emergency switch is on. Kept as is. |
| Edge glow | `service/EdgeGlowService.kt` | Old edge glow only; untouched. |

Not in this build (next stage): real phone number gateway (Twilio, paid + server), Windows Desktop Bridge.

## 1. Part A — Live AI call (more real, faster)

### A1. Call stages (incoming / outgoing) — pure `util/CallFlow.kt` + ViewModel
- `enum CallDirection { OUTGOING, INCOMING }`, `enum CallStage { IDLE, DIALING, RINGING, ACTIVE }`.
- ViewModel state: `callStage`, `callDirection`, `callStartedAt` (connect time, timer source), `speakerOn`, `liveBargeCount`.
- `startLiveCall(team, selected, incoming = false)` keeps the old signature (default outgoing) so Home / Voice tab / walkie-talkie behave as before.
  - Outgoing: stage DIALING, "Calling AETHER…" for `CallFlow.DIAL_MS` (1200 ms), then `connectLive()`.
  - Incoming: stage RINGING, "AETHER is calling…", Accept → `connectLive()`, Decline → `stopLiveCall()`.
  - `connectLive()` does what `startLiveCall` did after validation: permission check, stop WakeService, `VoiceAudioSession.beginCall` (speaker on), `LiveCallService.start`, greeting, SPEAKING.
- `liveCall` stays true for every non-IDLE stage, so every old guard and `MainActivity.onStop` keeps working. Recording starts only in ACTIVE + LISTENING.
- Setup panel: new direction choice (Outgoing / Incoming call), Start button text follows it.

### A2. Screen: real call look, three states, audio-reactive wave — `ui/CallVisual.kt` (new, call screen only)
- New `CallVisual` composable drawn on ONE Canvas (light for 4 GB RAM): 
  - RINGING/DIALING: calm breathing ring; 
  - LISTENING: ring + bars driven by the real microphone level (`VoiceRecorder.onLevel`, 0..1); 
  - THINKING: thin scanning arc; 
  - SPEAKING: bars driven by the real speaker level (`VoicePlayer.liveLevel`: RMS of the PCM chunks actually written to AudioTrack; for ElevenLabs MP3 an Android `Visualizer` on the MediaPlayer audio session when the system allows it, else a smooth pulse while playing).
- Only one frame-driven state update per ~60–80 ms (snapshot state), no infinite transitions per bar, no orb, no orbiting dots, no "Working:" pill.
- Call screen layout: title "AETHER" + direction label + connection status + timer (starts at connect, `CallFlow.formatTimer`); phase label Listening / Thinking / Speaking; the 3-state row with the active state lit; last 5 turns; phone-control toggle; dialer row Mute / Speaker / End call; team chips; Stop speaking; error + Retry kept.
- Incoming screen: AETHER logo/name, "Incoming call…", Accept (green) / Decline (red).
- `AetherOrb` is removed from the call screen (`Orb.kt` stays but is no longer used there). Edge glow elsewhere untouched.

### A3. Barge-in: stop at speech start, keep the new words
- `VoiceRecorder.start(..., onSpeechStart: (() -> Unit)? = null)`: fires ONCE on the main thread when VAD first sees speech in this recording.
- `VoiceVad`/new pure `util/CallFlow.kt` `BargeDetector`: during SPEAKING the mic frames feed a small state machine: ignore a short grace window at voice start (echo of the first syllable), then require sustained loud frames (`rms ≥ threshold * BARGE_RMS_FACTOR` for `BARGE_ONSET_MS = 260 ms`). Normal echo/music below that never triggers; real speech triggers once.
- `VoicePlayer.stop()` now wakes the waiting caller: stores the active `onDone`, and stop() posts it with `false` and error `STOPPED` (generation still changes, old late callbacks stay ignored). So `playCandidateAndReport` returns `STOPPED` at once.
- `VoiceProviderManager.speak(..., isCancelled: () -> Boolean = { false })`: checked before every key/engine try and after synthesis → returns STOPPED without playing; no more waiting for the cancelled synthesis to finish before the UI reacts.
- `AppViewModel.onBargeInOnset()`: if live + SPEAKING → `stopSpeaking()` (clears the rest of the queue, stops the player), `ensureLiveAudio()`, `livePhase = LISTENING`, `liveBargeCount++`, log `live_barge_in ONSET`. The barge recorder keeps recording Yasin's words; when it ends (`NO_SPEECH`→ignore) it goes through the normal `onLiveRecording` path. Old `onBargeIn(result)` stays for the short/no-onset case (legacy echo guard).
- LiveCallScreen: barge LaunchedEffect uses `onSpeechStart = { vm.onBargeInOnset() }`; onDone: if onset happened → `vm.onLiveRecording(result)`, else if still SPEAKING → legacy `vm.onBargeIn(result)`, else discard and re-arm.

### A4. Full call context + chat transcript
- `CallFlow.trimContext(messages, maxMessages = 40, maxChars = 14000)`: keeps newest complete user/assistant pairs. `liveMessages` cap raised 20 → 40 and trimmed with this rule (both single and group calls read from `liveMessages`).
- Turns stay written to the open chat via `addLiveTurn` (unchanged rule).
- Calls keep one system context for the whole call: greeting + all turns in `liveMessages`.

### A5. Faster reply
- `chatSafe(live = true)`: no 600 ms sleep, no second full retry (BrainOrchestrator already rotates keys for 429/quota and falls to the next provider inside one call); live timeout `CallFlow.liveModelTimeoutMs()` = 16 s instead of 45 s so a dead provider is left sooner. `brainChat(live = true)` passes the live timeout to the orchestrator.
- Listening VAD in the call: `CallFlow.LISTEN_SILENCE_MS = 600` (was 850) and recorder start delay 180 → 60 ms.
- Barge-in onset (A3) + instant stop-notify remove the old 1 s+ speech tail and the hung wait.
- Voice path unchanged: Gemini TTS → ElevenLabs → emergency phone TTS only if the switch is on.

## 2. Part B — Central brain (orchestrator) + four agents

### B1. Pure core — `orchestrator/AgentCore.kt` (new, no Android)
- `enum CoreAgent(id, name, bangla)` = JARVIS (`jarvis`), EDITOR (`editor`), MANAGER (`manager`), MUNSHI (`munshi`) — the SAME ids as the existing built-in agents, so workspaces, memory, history and the Agents tab keep working.
- `AgentPlanner.plan(request)`:
  - keyword tables (Bangla, English, Banglish) per role: EDITOR = writing/content/video/script/post/caption/email/letter/edit; MANAGER = plan/project/client/task/reminder/calendar/deadline/schedule; MUNSHI = accounts/ledger/invoice/দাম/হিসাব/টাকা/due/document/pdf/report/summary/research/info; JARVIS = everything else / phone actions / general talk.
  - several roles hit, or connectors ("then", "and then", "after that", "তারপর", "এরপর", numbered steps) → multi-step plan, one step per role in order of appearance, max `MAX_STEPS = 3`. Otherwise one step (JARVIS by default).
  - `PlanStep(agent, task, reason, needsAction)`; `AgentPlan(request, steps, multi)`.
- `AgentVerifier.verify(role, reply, toolRan, toolFailed, verifiedTools, stopped)` → `Verdict(status, note, verified)`:
  - empty reply or stopped → FAILED; 
  - reply claims a completed outbound/physical action (sent/posted/called/paid/uploaded/deleted/bought/saved…, Bangla পাঠিয়েছি/পোস্ট করেছি/কল করেছি/কিনেছি…) but no verified tool ran → UNVERIFIED, note names the missing proof;
  - tool failed and reply claims success → FAILED;
  - otherwise DONE (verified = toolRan or no action claimed).
  - Negated/future/conditional forms ("পাঠাইনি", "আমি পাঠিয়ে দিতে পারি", "I can send", "will") are not treated as claims.
- `AgentActivityLog` (pure ring buffer, `MAX_ITEMS = 40`): `start(agent, task) -> id`, `finish(id, status, detail, verified)`, `fail(id, detail)`, `items()` newest first; statuses RUNNING / DONE / UNVERIFIED / FAILED / STOPPED. Stored to `agent_activity.json` in app private files (max 40 lines) so the monitor survives a restart.

### B2. Runtime wiring — `AppViewModel`
- `send()` → after the existing local routes and before `startJob`: `val plan = AgentPlanner.plan(t)`; `startJob(agent = null, notifyTelegram = false, plan = plan)`.
- `runAgent(agent, notifyTelegram, plan = null, showFinal = true, speakFinal = true, extraInstruction = "")` returns `String?` (the final reply text):
  - **Single step, JARVIS**: unchanged path (agent = null, AETHER persona). Activity: JARVIS RUNNING → verified finish (verifier on the final reply with `toolRanThisTurn`, `lastToolFailure`, `verifiedThisTurn`).
  - **Single step, other role**: run the loop with the matching built-in `Agent` (instructions + workspace + memory) and the step instruction; activity records that role.
  - **Multi-step**: loop the plan steps in order on the same job, each with its own role agent and a step instruction that includes the original request and the earlier step results; `executor.currentAgentId` = role id per step; every step goes through the same model loop, the same tools and the same approval card (`askConfirm`); Stop (`RunControl`) is checked between and inside steps. Each step is verified. After the last step one combined reply is added to chat and spoken: short per-step report lines + one final answer. The combined reply is also run through `finalReplyText` (Claims + ExcuseGuard) so an unverified step never reads as done.
  - If all steps fail / return nothing → honest friendly failure, not fake success.
- **Live call** (`runLiveSingle`): planner picks the step for the request. Single step with a role other than JARVIS → that role's instruction is added to the system prompt and `executor.currentAgentId = role.id`; multi-step or JARVIS → JARVIS with the plan roles listed as helpers, so it can still use every tool in its 5-step loop. Activity logs the speaker RUNNING → DONE/UNVERIFIED/FAILED from the verifier on the reply. Group call (`runGroupTurn`): logs each speaker's activity too.
- `systemPrompt(lang, agent, live, extra = "")`: optional `extraInstruction` appended (used for step instructions / role framing); existing text unchanged when empty.
- Activity state for the UI: `var agentFeed by mutableStateOf<List<AgentActivityItem>>(emptyList())`, `activityTick`, updated on main; persisted via `AgentActivityStore` (IO).

### B3. UI — agent activity monitor in `ui/AgentsScreen.kt`
- New "Agent activity" card at the top of the Agents section (section 0): the four core agents with their live state dot and current task (Working / Done / Unverified / Failed / Idle), a one-line planner summary ("Plan: JARVIS → EDITOR"), and the recent feed (last 12 items: time, agent, task, status, honest note). Bangla + English labels like the rest of the app.
- Agent cards, Clients, Memory, Activity dialog, suggestions, Run now, scheduled agents: untouched.

### B4. What stays the same
- Approval card on every outbound/destructive action (askConfirm / ApprovalBinding / ConfirmOverlay) — no new bypass.
- Voice engine order and 1.23 fixes.
- Multi-Brain panel, Design Studio, edge glow, all tabs/navigation, permissions, Keystore keys, package id.

## 3. Tests (new: `orchestrator/Jarvis1240Test.kt`, `util/Call1240Test.kt`)
- Call stages: outgoing dial → active, incoming ring → accept → active, decline → idle, recording never allowed while ringing/dialing, timer format, live timeout < chat timeout, context trim keeps pairs and cap, silence value.
- Barge detector: echo-level frames, short loud blip, grace window, sustained speech at stereo-off peak triggers once, re-arm; `isBargeIn` legacy unchanged.
- Planner: Bangla/English/Banglish routing to each role; multi-step order with then/তারপর; dedupe; max 3; default JARVIS; verify claims (bn+en) vs verified tool; negated/future not a claim; activity log ring buffer.
- Source guards: version 53 / 1.24.0; new files; CallVisual on call screen and no AetherOrb on it; incoming/outgoing/mute/speaker/end-call controls; onSpeechStart wiring; VoicePlayer stop notifies; live level; planner + verifier + activity used in AppViewModel; approval card path unchanged; voice order intact; old features intact; no new permissions in manifest; no hardcoded keys.
- Update version asserts in existing tests (Voice1230Test, MultiBrainTest, Aether1206Test, Aether1207Test).

## 4. Release
- `./gradlew testDebugUnitTest assembleRelease`, check test totals, permissions hash vs 1.23.0 (`2fe50ab9…`), component list diff, apksigner cert, sha256, publish to the site, verify 200/size/sha256/cmp and old links, write `docs/CHANGELOG-1.24.0.md`, `docs/ARCHITECTURE-1.24.0.md`, `docs/TEST_REPORT-1.24.0.md`, Bangla report with NOT TESTED.
