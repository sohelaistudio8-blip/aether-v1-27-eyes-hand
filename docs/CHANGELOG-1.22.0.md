# AETHER 1.22.0 — Multi-Brain AI Engine + Multi-Engine Architecture

Version: versionName 1.22.0, versionCode 51. Base: 1.21.0 (Design Studio included).

## What is new

### Brain engine (`com.yasin.assistant.brain`)
- Four brains: Google Gemini, Groq (`openai/gpt-oss-120b`), Z.ai GLM (`glm-4.7-flash`), OpenRouter (free models from the live zero-price list).
- Three modes:
  - **Single Brain** — the chosen model answers (round-robin keys, automatic failover if it is down). Active model is shown.
  - **AI Team** — all enabled brains in parallel (same prompt + context), configurable timeout (15/20/25/30/40 s), partial results allowed, junk/raw-error answers dropped, a Judge (default Gemini) compares and writes one answer. Which models joined and which judge ran are shown under the reply. Tool calls are taken from the lead brain so phone control still works.
  - **Auto Intelligence** — task type picks the brain: simple chat → fast model (Groq), reasoning → Gemini, coding → Z.ai, multi-step → team. Voice talk never starts the four-model team unless the user asked for team chat.
- Orchestrator: circuit breaker per provider (opens after repeated failures, half-open probe, exponential backoff with jitter, quota cooldown), key rotation, duplicate in-flight request rejection, cancellation, bounded parallelism (semaphore 4), partial results, judge fallback (next judge brain, else best structured answer with a clear note).
- Streaming: SSE streaming for OpenAI-compatible replies (text deltas + tool-call fragments + usage). Streaming text shows in chat for Single and Auto modes; the final answer is stored once in the normal conversation history.
- Legacy `AiRouter` keeps working for vision, voice self-test, research, agents and other callers; it now also rotates every key of each provider, includes Z.ai and shares the health monitor.

### Multi-key management (Brain + Voice)
- Each provider (Gemini, Groq, Z.ai, OpenRouter, ElevenLabs, plus the existing providers) can hold several API keys (5 or more).
- Failed key cools down alone: auth errors long, quota/rate-limit medium, server/network short. The next key works immediately. Unhealthy keys go to the back of the round-robin order.
- Old single-key slots (`api_key`, `api_key_<id>`, `voice_key`) are migrated into the new list automatically on first read. No saved key is lost.
- Key health (failures, cooldown, last code, calls, tokens) is saved without key values in encrypted prefs. Key values live only in `EncryptedSharedPreferences` (Android Keystore AES-256).

### Voice (`com.yasin.assistant.voice.VoiceProviderManager`)
- Independent voice manager: order ElevenLabs → Gemini → Android TTS or Gemini → ElevenLabs → Android TTS (user setting).
- Sequential fallback only; each engine tries its keys one by one. Android TTS only when the emergency switch is on (default off). When premium engines fail and the switch is off, the reply text stays and "Voice Unavailable" is shown.
- Clear errors: wrong key, quota finished, server timeout, no internet. `timeout` is now a real error code (was reported as `network`).
- Existing STT, live call, mic handling and voice log are unchanged.

### UI
- New full-screen **Multi-Brain panel** (Settings → "Multi-Brain panel"): mode selector, judge selector, timeout chips, streaming switch, per-brain status (available/paused, latency, calls/errors, cooldown, tokens), editable model names, OpenRouter live free-model loader, key list per provider (add / remove / test one / test all / clear all), voice priority, reset cooldowns.
- Active brain is shown in Settings and in the panel.

## Bug fixes from 1.22.0 review
- `Prefs.apiKey` now falls back to the active provider's first saved key after legacy migration.
- `saveProviderKey` / `saveVoiceEngine` check membership in the key list (a second key no longer reports "key_not_saved").
- `AiRouter.testKey` reports `timeout` instead of `network` on a socket timeout.
- Voice engine no longer retries a timed-out request twice (saves 20+ s of waiting).

## Security notes
- No API keys are hardcoded; a unit test scans app sources for common key patterns.
- Keys are never logged. Voice log lines show only the last 4 characters (`key=…abcd`).
- Free / zero-price defaults only. The app never switches silently to a paid model: OpenRouter models are filtered by `pricing.prompt == 0 && pricing.completion == 0`; Z.ai `glm-4.7-flash`, Groq `openai/gpt-oss-120b` and Gemini free tier are labeled as free.
- A client-only app cannot fully prevent key extraction from a rooted device. A secure optional backend is the future step (documented in `docs/ARCHITECTURE-1.22.0.md`).
