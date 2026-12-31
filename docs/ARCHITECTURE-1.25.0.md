# AETHER 1.25.0 — Architecture

Date: 2026-12-29 · versionCode 54 · package `com.yasin.assistant`

## Android app (Kotlin, Jetpack Compose)

```
UI (MainActivity / screens)
  └─ AppViewModel (state, send(), runAgent/runPlan, voice speak queue)
       ├─ IntentRouter / OfflineCommands     fast local routes + "write it for me" detector
       ├─ AgentPlanner → AgentCore → AgentVerifier → AgentActivityStore   (1.24 orchestrator)
       ├─ BrainRouter / BrainOrchestrator    multi-brain provider chain (keys rotate on 429)
       ├─ AiRouter.chat()                    legacy direct chat = 1.25 fallback (ModelCallException)
       ├─ Tools / ToolExecutor → ActionGuard (allowlist + schema, now includes virtual_computer)
       │                       └─ PhoneControl / UniversalMessage / Workspace / OmniDeskClient
       ├─ ExcuseGuard                        blocks invented reasons, reports real tool failure
       ├─ VoiceProviderManager               ElevenLabs → Gemini TTS → (optional phone TTS, off by default)
       │   ├─ VoiceEngine / TtsCodec         model order, Bangla-capable models first
       │   ├─ VoiceIdentity                  Voice A male / Voice B female + saved IDs + key log line
       │   └─ VoiceCache                     bounded LRU audio cache for fixed lines
       └─ ModelErrors                        real Bangla cause for model failures
```

### 1.25.0 changes
- `core/ActionGuard.kt`: `virtual_computer` spec added.
- `core/ExcuseGuard.kt`: fake account/settings excuses blocked; real Bangla for ActionGuard
  rejection and "not connected".
- `core/OfflineCommands.kt`: `wantsAssistantToWrite()`.
- `AppViewModel.kt`: `ModelCallException`, `legacyDirectChat()`, `composeMessageHint()`,
  `lastTurnError`, dual voice state (`setVoiceIdentity`, `saveVoiceIdMale/Female`,
  `previewVoiceIdentity`), voice key logging, TTS cache, session-aware Virtual Computer calls.
- `data/Prefs.kt`: `voiceIdentity`, `voiceIdFemale`, `voiceIdMale`.
- `net/VoiceEngine.kt`: Sawyer male default, Bangla model order, Gemini `limit` continues to next
  TTS model.
- `net/OmniDesk.kt`: session REST helpers, `wsControlUrl`, `formatSession`, `session_id` on tasks.
- `ui/SettingsScreen.kt`: Voice identity card (A/B, IDs, preview).
- `ui/VirtualComputerScreen.kt`: session create/heartbeat/status/pause/resume/stop.
- New pure helpers: `util/ModelErrors.kt`, `util/VoiceIdentity.kt`, `util/VoiceCache.kt`.

## Security
- No key, token or URL is hardcoded in the app. Keys/URLs are stored in encrypted prefs on the
  device; backend token comes from `.env` (`OMNIDESK_TOKEN`).
- ActionGuard allowlist and schema run before any tool. Approval card stays for sensitive tools
  (including `virtual_computer` terminal/browser and message sends).
- Voice log prints only key last 4 characters (`VoiceKeys.tail4`), never a full key.
- Model errors are mapped to short Bangla reasons; raw HTTP/JSON bodies are not printed in chat.
- Same package and signing certificate; no new Android dependency (no OkHttp).

## OMNIDESK backend (FastAPI, Python)

```
main.py (auth, REST, WS) → store.py (SQLite: tasks, sessions, audit)
  ├─ tasks.py      worker: per-agent cwd, pause/resume, cancel (killpg), queue limit
  ├─ browser.py    Playwright: one BrowserContext/page per agent
  ├─ files.py      workspace root or agents/<agent>/ root, path jail
  └─ desktop.py    Xvfb/XFCE/x11vnc/noVNC inside the container (docker)
```

- Sessions: create/heartbeat/pause/resume/stop/logs; `/ws/control/{session_id}` authenticated by
  token; tasks bind to a session and to an agent.
- Per-agent isolation is workspace directories + browser contexts + task queues on one machine.
  It is not separate VMs/containers per agent.

## Known limits / not implemented
- No video/streaming TTS endpoint use in the app (ElevenLabs `/stream` exists but is not used).
- Android does not keep a persistent control WebSocket.
- Per-agent separate computers, Docker-per-agent, self-healing, phone/Twilio bridge: later stages.
