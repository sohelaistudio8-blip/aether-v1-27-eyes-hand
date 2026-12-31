# AETHER 1.26.0 — Real-time voice engine (Gemini Live + streaming TTS)

Base: 1.25.0 (versionCode 54). This build: versionCode 55, versionName 1.26.0.

## 1. Audit and root causes (phone evidence: Vivo Y03t, 1.25.0)

| Error | Root cause in 1.25.0 | Fix in 1.26.0 |
|---|---|---|
| Gemini `gemini-2.5-flash-preview-tts` HTTP 429 "You exceeded your current quota, please check your plan and billing details" | The Gemini key `…vXew` had spent its quota. The message is quota exhaustion (billing/plan), not a temporary rate limit. 1.25.0 also only kept 120 chars per attempt and 900 chars for the whole log, so the real key/err detail was short. | `VoiceErrors.classifyHttp` separates `quota_exhausted` from `rate_limited`. Spent quota stops that key at once and the provider manager moves to the next key/provider; temporary rate limits get exponential backoff with jitter and obey `Retry-After`. Every attempt keeps its full error text (up to 500 chars each, 3000 in the summary). |
| Gemini `gemini-2.5-flash-tts` HTTP 404 | The id was invented in 1.20.x. It is not a Gemini model (docs checked 2026-12-29) so it always returns 404. | The fake id is removed. The verified list is: `gemini-3.8-flash-tts`, `gemini-3.8-flash-lite-tts`, `gemini-3.1-flash-tts-preview` (Interactions API `/v1beta/interactions`), `gemini-2.5-flash-preview-tts`, `gemini-2.5-pro-preview-tts` (legacy `generateContent`). A 404/400/401/403 is cached per (key tail + model) in `DeadPathCache` and never retried in that session. |
| ElevenLabs failure (cause was cut off in the 1.25.0 log) | The Voice log cut the attempts at 900 chars and each error at 120 chars, so the ElevenLabs status/body was not kept. From code: 401/403/429 stop the key, 404 `voice_not_found` tries the next voice, 400/422 tries the next model. The old male default Sawyer is an ElevenLabs Default voice (expires 31 Dec 2026) and is not a Bangla voice. | Full real error text is now logged (`HTTP <code> err=<ElevenLabs message>`, key tail, model, voice). Male default changed to Subhajit `j5PhP1QJv2DvlhRv3mEv` (ElevenLabs voice library: Bangla, male, verified in 20 languages). Female default stays Swati S `q4yUdydpWxqfmkQH7gK7`. Both editable in Settings. |

Other findings: 1.25.0 had no Gemini Live API path at all; every live call used WAV record → STT → LLM →
non-streaming TTS. The "?" answer showed 18,009 tokens because every request carried the full system
prompt, tool list and up to 24 history messages with long old tool outputs. History and memory are
kept; each message longer than 1500 chars is now shortened in the API request only.

## 2. Design (one paragraph)

Priority per call turn: **Gemini Live API native audio** (`gemini-live-1`, then `gemini-3.8-live`,
then `gemini-2.5-flash-native-audio-preview-12-2025`; WebSocket `BidiGenerateContent`; PCM16 16 kHz
in, 24 kHz out; server VAD, barge-in, transcripts, tool calls) → on any dead path, quota or failed
reconnect: **FALLBACK_ACTIVE** keeps the same call and conversation and uses **Gemini streaming TTS**
(`/v1beta/interactions` `stream:true`, SSE `step.delta` PCM chunks played while they arrive) →
**ElevenLabs TTS** (Bangla models `eleven_v3`, `eleven_v4_turbo`, `eleven_v4` first, then
multilingual v2 / turbo v2.5 / flash v2.5) → **Android TTS** only when the Settings emergency switch
is on, clearly labelled. Failover is triggered by the real classifier (401/403/404/429-quota are dead
paths; network/timeout/5xx/rate-limit reconnect with exponential backoff + jitter, max 3 tries).
The state machine is `IDLE → CONNECTING → LISTENING → THINKING → SPEAKING`, plus `INTERRUPTED`
(server `interrupted` or tap), `RECONNECTING`, `FALLBACK_ACTIVE`, `ERROR`, `ENDED`; the call screen
shows this real state (`liveEngineLabel`) and one turn runs at a time.

## 3. Files

New: `voice/VoiceState.kt` (state machine + diagnostics model), `voice/VoiceErrors.kt` (classifier,
backoff, `DeadPathCache`), `voice/WsFrame.kt` (RFC 6455 codec), `voice/GeminiLiveProtocol.kt`
(JSON + SSE-less Live protocol), `voice/GeminiLiveClient.kt` (TLS WebSocket client), `voice/GeminiTtsApi.kt`
(Interactions TTS body + unary/SSE parsing), `voice/StreamingTts.kt` (streaming TTS → streaming
player), `voice/PcmStreamPlayer.kt` (AudioTrack 24 kHz PCM streaming, barge-in clear, drain),
`voice/LiveCallEngine.kt` (mic stream, Live session, reconnect, fallback, diagnostics).
Changed: `net/VoiceEngine.kt` (verified Gemini TTS models, Interactions API, classifier, dead paths,
full errors, Subhajit default), `net/TtsCodec.kt`, `util/VoiceIdentity.kt`, `util/VoicePolicy.kt`,
`util/VoiceLog.kt`, `voice/VoiceProviderManager.kt`, `data/Prefs.kt` (default TTS model), `AppViewModel.kt`
(live call starts Gemini Live, fallback, streaming TTS, tool calls in Live, log length, history trim),
`ui/LiveCallScreen.kt` (native guard + engine label), `ui/VoiceDiagnosticScreen.kt` (section 9 fields),
`ui/SettingsScreen.kt` (Subhajit default text), `app/build.gradle` (55 / 1.26.0).

## 4. Security

- No new dependency, no new Android permission. Keys stay in the existing Keystore-backed prefs.
- Keys never appear in logs, diagnostics or UI; only the last 4 characters (`key=…vXew`).
- No hardcoded key or URL with a key. The server-side credential broker is not added (no server);
  the engine reads keys through `BrainRuntime.orderedKeys` / `VoiceKeys`, so a broker can replace
  that one source later.

## 5. Limits

- Real Gemini/ElevenLabs API calls, Live audio and audible speech on a phone were NOT TESTED here
  (no credentials, no phone, no Docker).
- Live session resumption after reconnect starts a fresh Live session; the chat/voice history in
  the app is kept, but the model's in-session context before the drop is not restored.
- Team calls (multiple agents in one call) still use the fallback pipeline; Live native audio is
  the AETHER-only path.

## 6. Phone check list (after install)

1. Open Settings → Voice diagnostics. The new "Voice engine diagnostics (1.26.0)" block shows
   state/provider/model/connection/mic/playback/last OK/error/failover/reconnect/quota.
2. Settings → Voice → self-test: logs `play=yes | Gemini TTS stream ...` or `ElevenLabs ...` with a
   real HTTP status and bytes. No `gemini-2.5-flash-tts` line should appear.
3. Start a live call. Expected: state `CONNECTING` → `Gemini Live — শুনছি / listening`; speak Bangla;
   AETHER answers in its own voice; state goes `SPEAKING`; say something while it speaks →
   `INTERRUPTED` and it stops.
4. Ask a phone action ("YouTube এ গান চালাও"). A confirmation/step happens through the tool result.
5. If the Gemini key has no Live access: the call continues with `বিকল্প ভয়েস / fallback voice`;
   Voice log shows the real reason (`HTTP 403 key_not_allowed_tts`, `HTTP 429 quota_exhausted`,
   `HTTP 404 model_missing`...). Send screenshots of the diagnostics block and the Voice log.
