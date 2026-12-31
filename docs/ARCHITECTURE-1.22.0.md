# AETHER 1.22.0 — Multi-Brain Architecture & API Setup

## 1. Flow

```
Chat / Live call / Agent / Vision
        │
        ├─ AppViewModel.chatSafe ─► BrainOrchestrator.run (requestId, settings, messages, tools)
        │        ┌────────────────────────────┼──────────────────────────────┐
        │   Single Brain                 AI Team                       Auto Intelligence
        │   one provider + keys         4 providers in parallel        TaskClassifier
        │   key rotation, model          timeout per brain             → fast / reasoning / coding
        │   fallback, provider fallback  Judge merges answers          / team (multi-step)
        │        └──────────────► BrainExecutor (NetBrainExecutor) ◄──────────────┘
        │                              │ LlmClient.chat / chatStream (SSE)
        │                              ▼
        │                    Gemini · Groq · Z.ai · OpenRouter
        │
        ├─ AiRouter (legacy paths: vision, research, auto-reply, utilities)
        │      same ProviderHealth + KeyRotator (BrainRuntime)
        │
        └─ VoiceProviderManager ─► ElevenLabs keys → Gemini TTS keys → Android TTS (emergency only)
```

Independent managers (do not share failure state except optional key health):
- `BrainOrchestrator` — brain routing, team, judge, Auto.
- `ProviderHealth` — circuit breaker, latency, recent failures, quota cooldown, token counters.
- `KeyRotator` — one pool per provider; round-robin, per-key cooldown, cooldown persistence.
- `VoiceProviderManager` — voice priority, multi-key rotation, clear error text.
- STT (`AiRouter.transcribeDetailed`) — Gemini audio keys → Groq Whisper keys → OpenAI Whisper keys.
- `BrainRuntime` — shared in-process instances bound to encrypted `Prefs`.

## 2. Files

New:
- `app/src/main/java/com/yasin/assistant/brain/BrainModels.kt` (modes, provider specs, task classifier, Auto plan, OpenRouter free filter, answer quality)
- `brain/KeyRotator.kt` (multi-key pool + migration codec)
- `brain/ProviderHealth.kt` (circuit breaker, backoff+jitter, status)
- `brain/BrainOrchestrator.kt` (router, single, team, judge, auto, footer)
- `brain/NetBrainExecutor.kt` (HTTP + failure classification)
- `brain/SseAccumulator.kt` (streaming)
- `brain/BrainRuntime.kt` (shared runtime)
- `voice/VoiceProviderManager.kt` (voice provider manager)
- `ui/BrainPanelScreen.kt` (model selector panel)
- `app/src/test/java/com/yasin/assistant/brain/MultiBrainTest.kt` (26 tests)
- `docs/CHANGELOG-1.22.0.md`, `docs/ARCHITECTURE-1.22.0.md`

Modified:
- `data/Providers.kt` (Z.ai provider), `data/Prefs.kt` (multi-key list + migration, brain settings, key health), `net/LlmClient.kt` (token usage, read timeout, SSE `chatStream`), `net/AiRouter.kt` (multi-key rotation, Z.ai, timeout test code), `net/VoiceEngine.kt` (real `timeout` error), `AppViewModel.kt` (orchestrator chat path, streaming preview, multi-key + panel actions, voice manager, live stays single, Design AI stays single), `ui/SettingsScreen.kt` (Multi-Brain panel entry + active brain), `ui/Extra.kt` (timeout test text), `app/build.gradle` (51 / 1.22.0), tests updated for the new version.

## 3. API setup (Settings → Multi-Brain panel)

1. Open **Profile → Multi-Brain panel**.
2. For each brain, add one or more keys (Add key). Keys are encrypted on the phone.
3. Test a key ("Test this key") or all keys ("Test all keys"). Result: key works / key is wrong / limit reached / timeout / model missing / no internet.
4. Set the model name if needed:
   - Gemini: `gemini-3.5-flash-lite` (default) — OpenAI-compatible endpoint `https://generativelanguage.googleapis.com/v1beta/openai`.
   - Groq: `openai/gpt-oss-120b` (default; fast, free tier).
   - Z.ai: `glm-4.7-flash` (default; free GLM Flash model) — `https://api.z.ai/api/paas/v4`.
   - OpenRouter: press **Load free models**; the app reads `https://openrouter.ai/api/v1/models` and shows only models with prompt and completion price 0. Tap one to use it.
5. Choose Single Brain / AI Team / Auto Intelligence. In AI Team choose the judge (default Gemini) and timeout (15–40 s).
6. Voice order: ElevenLabs first or Gemini first. ElevenLabs keys are added in the same panel.

Model IDs were checked against provider documentation / live model lists on 2026-12-28:
- Groq: `openai/gpt-oss-120b` listed on console.groq.com/docs/models.
- Z.ai: `glm-4.7-flash` listed in docs.z.ai GLM-4.7 page (free tier); base URL `https://api.z.ai/api/paas/v4`.
- OpenRouter: free models are read from the live `/models` endpoint (no hardcoded list); default `meta-llama/llama-3.3-70b-instruct:free` remains editable.
- Gemini: existing default and endpoint unchanged.

## 4. Reliability rules
- Not every request uses every brain: simple voice talk and tool steps use Single/Auto.
- AI Team: 4 concurrent calls max (semaphore), per-brain timeout, partial results accepted; after timeout the call is abandoned (blocking HTTP also has a matching read timeout).
- Circuit breaker skips a provider that keeps failing; half-open probe after cooldown.
- Keys: auth → long cooldown, quota/rate limit → medium, server/network/timeout → short with exponential growth, jitter, capped at 10 min. Cooldown state is persisted (by index, no key values).
- Duplicate in-flight request ids are rejected (`DuplicateRequestException`).
- Token usage is read from the API `usage` field where the provider sends it.
- No raw HTTP/JSON errors reach the chat reply; the existing friendly lines stay.

## 5. Privacy
- AI Team mode sends the turn's prompt + recent context to the enabled providers the user configured. Judge receives only the user question + candidate answers (not the full history).
- Vision, voice and STT keep their existing paths.
- A client-only APK cannot fully protect keys from a rooted device. Optional future backend: store keys on the server, issue short-lived per-device tokens, proxy provider calls, enforce quotas. Not built in this version.

## 6. Known limitations
- Streaming is supported for OpenAI-compatible providers (Gemini OpenAI endpoint, Groq, Z.ai, OpenRouter). Anthropic path stays non-streaming.
- Tool calling in AI Team mode uses the lead brain's tool call; models do not vote on tool calls.
- Judge latency adds to AI Team replies; a judge failure falls back to the best-scoring answer and says so.
- Z.ai and Gemini free-tier availability and limits depend on the user's account and can change.
- Voice streaming is chunk-based by sentence (existing behavior); full audio streaming is not implemented.
