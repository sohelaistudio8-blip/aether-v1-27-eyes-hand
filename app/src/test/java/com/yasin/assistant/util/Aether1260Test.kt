package com.yasin.assistant.util

import com.yasin.assistant.net.TtsCodec
import com.yasin.assistant.net.VoiceEngine
import com.yasin.assistant.voice.DeadPathCache
import com.yasin.assistant.voice.GeminiLiveProtocol
import com.yasin.assistant.voice.GeminiTtsApi
import com.yasin.assistant.voice.VoiceCallState
import com.yasin.assistant.voice.VoiceErrors
import com.yasin.assistant.voice.VoiceStateMachine
import com.yasin.assistant.voice.WsFrame
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Base64

/** 1.26.0: real-time voice engine rebuild - pure JVM tests (no phone, no real API key). */
class Aether1260Test {

    @Before
    fun clearCache() {
        DeadPathCache.clear()
    }

    private fun src(path: String): String {
        val candidates = listOf(File(path), File("../$path"))
        return candidates.firstOrNull { it.exists() }?.readText(Charsets.UTF_8) ?: ""
    }

    // ---------- 1. Root causes of the phone errors ----------

    @Test
    fun http404ModelIdIsRemovedAndRealModelsAreListed() {
        // 1.25.0 phone: gemini-2.5-flash-tts -> HTTP 404 (not a real model).
        assertFalse(GeminiTtsApi.ALL_MODELS.contains("gemini-2.5-flash-tts"))
        assertFalse(VoiceEngine.GEMINI_TTS_MODELS.contains("gemini-2.5-flash-tts"))
        // Verified 2026-12-29: 3.8 flash, 3.8 flash-lite, 3.1 preview, 2.5 flash preview, 2.5 pro preview.
        assertEquals(
            listOf(
                "gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview",
                "gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts"
            ),
            GeminiTtsApi.ALL_MODELS
        )
        assertTrue(GeminiTtsApi.usesInteractions("gemini-3.8-flash-tts"))
        assertTrue(GeminiTtsApi.usesInteractions("gemini-3.8-flash-lite-tts"))
        assertTrue(GeminiTtsApi.usesInteractions("gemini-3.1-flash-tts-preview"))
        assertFalse(GeminiTtsApi.usesInteractions("gemini-2.5-flash-preview-tts"))
        assertEquals(GeminiTtsApi.ALL_MODELS, TtsCodec.GEMINI_TTS_MODELS)
    }

    @Test
    fun http429QuotaIsSeparatedFromRateLimitAndNeverRetriedEndlessly() {
        val phoneBody = """{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details. For more information see https://ai.google.dev/gemini-api/docs/rate-limits","status":"RESOURCE_EXHAUSTED"}}"""
        val quota = VoiceErrors.classifyHttp("gemini_tts", 429, phoneBody)
        assertEquals(VoiceErrors.QUOTA_EXHAUSTED, quota.code)
        assertTrue(quota.quota)
        assertFalse("spent quota must not be retried on the same key", quota.retryable)
        assertEquals(0, quota.retryAfterSec)

        val rateBody = """{"error":{"code":429,"message":"Too many requests, rate limit exceeded. Please retry in 7s.","status":"RESOURCE_EXHAUSTED"}}"""
        val rate = VoiceErrors.classifyHttp("gemini_tts", 429, rateBody, retryAfterSec = 7)
        assertEquals(VoiceErrors.RATE_LIMITED, rate.code)
        assertTrue(rate.retryable)
        assertEquals(7, rate.retryAfterSec)

        // Retry-After header is respected (seconds, clamped to 30).
        assertEquals(12, VoiceErrors.parseRetryAfter("12"))
        assertEquals(0, VoiceErrors.parseRetryAfter("garbage"))
        assertEquals(12_000L, VoiceStateMachine.backoffMs(0, 0.5, retryAfterSec = 12))
    }

    @Test
    fun authModelAndWrongEndpointAreDeadPathsAndNotRetried() {
        assertEquals(VoiceErrors.KEY_REJECTED, VoiceErrors.classifyHttp("gemini_tts", 401, "API key not valid").code)
        assertEquals(VoiceErrors.KEY_NOT_ALLOWED, VoiceErrors.classifyHttp("gemini_tts", 403, "PERMISSION_DENIED").code)
        assertEquals(VoiceErrors.MODEL_MISSING, VoiceErrors.classifyHttp("gemini_tts", 404, "models/foo is not found").code)
        assertTrue(VoiceErrors.isDeadPath(VoiceErrors.MODEL_MISSING))
        assertTrue(VoiceErrors.isDeadPath(VoiceErrors.KEY_REJECTED))
        assertTrue(VoiceErrors.isDeadPath(VoiceErrors.KEY_NOT_ALLOWED))
        assertTrue(VoiceErrors.isDeadPath(VoiceErrors.QUOTA_EXHAUSTED))
        assertFalse(VoiceErrors.isDeadPath(VoiceErrors.RATE_LIMITED))
        assertFalse(VoiceErrors.isDeadPath(VoiceErrors.NETWORK))

        val now = 1_000_000L
        DeadPathCache.mark("gemini_tts", "vXew", "gemini-2.5-flash-tts", VoiceErrors.MODEL_MISSING, now)
        assertTrue(DeadPathCache.isDead("gemini_tts", "vXew", "gemini-2.5-flash-tts", now + 1000))
        assertFalse(DeadPathCache.isDead("gemini_tts", "abcd", "gemini-2.5-flash-tts", now + 1000))
        assertEquals("only the key tail is cached", VoiceErrors.MODEL_MISSING, DeadPathCache.codeOf("gemini_tts", "vXew", "gemini-2.5-flash-tts"))
        assertFalse("a dead path expires after 10 minutes", DeadPathCache.isDead("gemini_tts", "vXew", "gemini-2.5-flash-tts", now + 11 * 60 * 1000L))
    }

    @Test
    fun elevenLabsFailureKeepsTheRealErrorTextAndSupportsBalancedBackoff() {
        val body = """{"detail":{"status":"quota_exceeded","message":"This request exceeds your quota. Upgrade your plan."}}"""
        val c = VoiceErrors.classifyHttp("elevenlabs", 429, body)
        assertTrue(VoiceErrors.isDeadPath(c.code))
        val forbidden = VoiceErrors.classifyHttp("elevenlabs", 403, "plan does not include this model")
        assertEquals(VoiceErrors.FORBIDDEN, forbidden.code)
        assertEquals(VoiceErrors.VOICE_MISSING, VoiceErrors.classifyHttp("elevenlabs", 404, "voice_not_found").code)
        assertEquals(VoiceErrors.MODEL_REFUSED, VoiceErrors.classifyHttp("elevenlabs", 422, "model refused").code)
        // The log must keep the full error text (1.25.0 cut it at 900 chars, so ElevenLabs cause was unknown).
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains(".take(3000)"))
        assertTrue(vm.contains(".take(1600)"))
        assertFalse(vm.contains(".joinToString(\"; \").take(900)"))
        val engine = src("app/src/main/java/com/yasin/assistant/net/VoiceEngine.kt")
        assertTrue(engine.contains("err=\${r.errText.ifBlank { r.error }.take(500)}"))
    }

    @Test
    fun backoffHasExponentialGrowthAndJitter() {
        val a = VoiceStateMachine.backoffMs(0, 0.0)
        val b = VoiceStateMachine.backoffMs(0, 1.0)
        assertTrue(a in 150L..500L && b in 150L..600L && a < b)
        val later = VoiceStateMachine.backoffMs(3, 0.5)
        val early = VoiceStateMachine.backoffMs(0, 0.5)
        assertTrue(later > early)
        assertTrue(VoiceStateMachine.backoffMs(20, 0.5) <= 10_000L)
    }

    // ---------- 2. Live call state machine ----------

    @Test
    fun stateMachineCoversAllTenStatesAndRealTransitions() {
        val all = VoiceCallState.values().map { it.name }.toSet()
        assertEquals(
            setOf(
                "IDLE", "CONNECTING", "LISTENING", "THINKING", "SPEAKING", "INTERRUPTED",
                "RECONNECTING", "FALLBACK_ACTIVE", "ERROR", "ENDED"
            ),
            all
        )
        var s = VoiceStateMachine.State()
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Start)
        assertEquals(VoiceCallState.CONNECTING, s.state)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Connected("gemini-live-1"))
        assertEquals(VoiceCallState.LISTENING, s.state)
        assertTrue(VoiceStateMachine.shouldSendAudio(s.state))
        s = s.copy(state = VoiceCallState.SPEAKING)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.ServerInterrupted)
        assertEquals(VoiceCallState.INTERRUPTED, s.state)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.TurnComplete)
        assertEquals(VoiceCallState.LISTENING, s.state)
        assertEquals(1, s.rounds)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.ReconnectScheduled(2))
        assertEquals(VoiceCallState.RECONNECTING, s.state)
        assertEquals(2, s.reconnectAttempts)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Reconnected)
        assertEquals(VoiceCallState.LISTENING, s.state)
        assertEquals(0, s.reconnectAttempts)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Fallback("HTTP 429 quota_exhausted"))
        assertEquals(VoiceCallState.FALLBACK_ACTIVE, s.state)
        assertEquals("Gemini Live", s.failoverFrom)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Failed("boom"))
        assertEquals(VoiceCallState.ERROR, s.state)
        s = VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Stop)
        assertEquals(VoiceCallState.ENDED, s.state)
        // A stopped call never leaves ENDED on late events.
        assertEquals(VoiceCallState.ENDED, VoiceStateMachine.reduce(s, VoiceStateMachine.Event.Connected()).state)
    }

    @Test
    fun liveAudioIsNotSentDuringConnectingOrEnded() {
        assertFalse(VoiceStateMachine.shouldSendAudio(VoiceCallState.IDLE))
        assertFalse(VoiceStateMachine.shouldSendAudio(VoiceCallState.CONNECTING))
        assertFalse(VoiceStateMachine.shouldSendAudio(VoiceCallState.RECONNECTING))
        assertFalse(VoiceStateMachine.shouldSendAudio(VoiceCallState.ENDED))
        assertFalse(VoiceStateMachine.shouldSendAudio(VoiceCallState.FALLBACK_ACTIVE))
        assertTrue(VoiceStateMachine.shouldSendAudio(VoiceCallState.LISTENING))
        assertTrue(VoiceStateMachine.shouldSendAudio(VoiceCallState.SPEAKING))
    }

    // ---------- 3. Gemini Live protocol (docs 2026-12-29) ----------

    @Test
    fun liveSetupUsesVerifiedModelAndDocumentedAudioFormat() {
        // 1.28.0: gemini-3.8-live passed a real connection test, so it is the first/default model.
        assertTrue(GeminiLiveProtocol.MODELS.first() == "gemini-3.8-live")
        assertTrue(GeminiLiveProtocol.MODELS.contains("gemini-live-1"))
        assertTrue(GeminiLiveProtocol.WS_PATH.endsWith("BidiGenerateContent"))
        val url = GeminiLiveProtocol.wsUrl("AIzaTEST")
        assertTrue(url.startsWith("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="))

        val setup = JSONObject(GeminiLiveProtocol.setupMessage("gemini-live-1", "You are AETHER", "Kore"))
        val s = setup.getJSONObject("setup")
        assertEquals("models/gemini-live-1", s.getString("model"))
        val gen = s.getJSONObject("generationConfig")
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        assertEquals("Kore", gen.getJSONObject("speechConfig").getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig").getString("voiceName"))
        assertTrue(s.has("systemInstruction"))
        assertTrue(s.has("inputAudioTranscription"))
        assertTrue(s.has("outputAudioTranscription"))
        assertTrue(s.has("tools").not())

        val audio = JSONObject(GeminiLiveProtocol.audioMessage(byteArrayOf(1, 2, 3, 4)))
        val a = audio.getJSONObject("realtimeInput").getJSONObject("audio")
        assertEquals("audio/pcm;rate=16000", a.getString("mimeType"))
        assertEquals(4, Base64.getDecoder().decode(a.getString("data")).size)
        assertEquals(16000, GeminiLiveProtocol.AUDIO_IN_RATE)
        assertEquals(24000, GeminiLiveProtocol.AUDIO_OUT_RATE)
    }

    @Test
    fun liveServerEventsParseAudioInterruptAndTranscripts() {
        val pcm = ByteArray(960) { (it % 100).toByte() }
        val msg = JSONObject().put(
            "serverContent",
            JSONObject()
                .put("interrupted", true)
                .put("outputTranscription", JSONObject().put("text", "হ্যালো"))
                .put(
                    "modelTurn",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject().put("mimeType", "audio/pcm;rate=24000")
                                    .put("data", Base64.getEncoder().encodeToString(pcm))
                            )
                        )
                    )
                )
                .put("turnComplete", true)
        ).toString()
        val events = GeminiLiveProtocol.parseServer(msg)
        assertTrue(events.any { it.kind == GeminiLiveProtocol.Kind.INTERRUPTED })
        val audio = events.first { it.kind == GeminiLiveProtocol.Kind.AUDIO }
        assertEquals(960, audio.audio!!.size)
        assertEquals(24000, audio.sampleRate)
        assertTrue(events.any { it.kind == GeminiLiveProtocol.Kind.OUTPUT_TEXT && it.text == "হ্যালো" })
        assertTrue(events.any { it.kind == GeminiLiveProtocol.Kind.TURN_COMPLETE })

        assertTrue(GeminiLiveProtocol.parseServer("""{"setupComplete":{}}""").any { it.kind == GeminiLiveProtocol.Kind.SETUP_COMPLETE })
        val err = GeminiLiveProtocol.parseServer("""{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details","status":"RESOURCE_EXHAUSTED"}}""").first()
        assertEquals(GeminiLiveProtocol.Kind.ERROR, err.kind)
        assertEquals(VoiceErrors.QUOTA_EXHAUSTED, GeminiLiveProtocol.classifyError(err.code, err.message).code)
        val tc = GeminiLiveProtocol.parseServer("""{"toolCall":{"functionCalls":[{"id":"c1","name":"phone_control","args":{"action":"open","app":"youtube"}}]}}""").first()
        assertEquals(GeminiLiveProtocol.Kind.TOOL_CALL, tc.kind)
        assertEquals("phone_control", tc.callName)
        assertTrue(tc.callArgs.contains("youtube"))
        val resp = JSONObject(GeminiLiveProtocol.toolResponseMessage(listOf(Triple("c1", "phone_control", "ok"))))
        assertEquals("c1", resp.getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0).getString("id"))
    }

    @Test
    fun toolDefinitionsConvertToGeminiFunctionDeclarations() {
        val openAiStyle = JSONArray().put(
            JSONObject().put("type", "function").put(
                "function",
                JSONObject().put("name", "demo_tool")
                    .put("description", "demo")
                    .put("parameters", JSONObject().put("type", "object"))
            )
        )
        val decl = GeminiLiveProtocol.functionDeclarations(openAiStyle)
        assertEquals(1, decl.length())
        assertEquals("demo_tool", decl.getJSONObject(0).getString("name"))
        assertTrue(decl.getJSONObject(0).has("parameters"))
        assertEquals(0, GeminiLiveProtocol.functionDeclarations(null).length())
    }

    @Test
    fun websocketFrameCodecMatchesRfc6455() {
        val mask = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        // Small masked text frame.
        val f1 = WsFrame.encodeClient(WsFrame.OP_TEXT, "hello".toByteArray(), mask)
        assertEquals(0x81, f1[0].toInt() and 0xFF)
        assertEquals(0x80 or 5, f1[1].toInt() and 0xFF)
        assertTrue(f1.size == 2 + 4 + 5)
        // 16-bit length + decode of an unmasked server frame.
        val big = ByteArray(300) { 7 }
        val f2 = WsFrame.encodeClient(WsFrame.OP_BINARY, big, mask)
        assertEquals(126, f2[1].toInt() and 0x7F)
        assertEquals((300 shr 8) and 0xFF, f2[2].toInt() and 0xFF)
        assertEquals(300 and 0xFF, f2[3].toInt() and 0xFF)

        val server = ByteArray(300 + 4)
        server[0] = 0x81.toByte() // FIN + text
        server[1] = 126
        server[2] = ((300 shr 8) and 0xFF).toByte()
        server[3] = (300 and 0xFF).toByte()
        for (i in 0 until 300) server[4 + i] = 'a'.code.toByte()
        val dec = WsFrame.decodeServer(server)
        assertNotNull(dec)
        assertTrue(dec!!.frame.fin)
        assertEquals(WsFrame.OP_TEXT, dec.frame.opcode)
        assertEquals(300, dec.frame.payload.size)
        assertEquals(server.size, dec.consumed)
        // Incomplete frame returns null (no crash on partial data).
        assertEquals(null, WsFrame.decodeServer(server.copyOf(10)))
        val (code, reason) = WsFrame.parseClose(WsFrame.closePayload(1008, "policy"))
        assertEquals(1008, code)
        assertEquals("policy", reason)
    }

    @Test
    fun liveClientSourceUsesHandshakeAndClassification() {
        val client = src("app/src/main/java/com/yasin/assistant/voice/GeminiLiveClient.kt")
        assertTrue(client.contains("Upgrade: websocket"))
        assertTrue(client.contains("Sec-WebSocket-Key"))
        assertTrue(client.contains("VoiceErrors.classifyHttp(\"gemini_live\""))
        assertTrue(client.contains("GeminiLiveProtocol.audioMessage"))
        val engine = src("app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt")
        assertTrue(engine.contains("DeadPathCache.isDead(\"gemini_live\""))
        assertTrue(engine.contains("VoiceStateMachine.MAX_RECONNECT"))
        assertTrue(engine.contains("cb.onFallback"))
        assertTrue(engine.contains("PcmStreamPlayer"))
        assertTrue(engine.contains("MediaRecorder.AudioSource.MIC"))
    }

    // ---------- 4. Streaming Gemini TTS + playback ----------

    @Test
    fun streamingTtsBodyAndSseEventsAreParsed() {
        val body = JSONObject(GeminiTtsApi.interactionsBody("gemini-3.8-flash-tts", "হ্যালো", "Kore", "warm", stream = true))
        assertTrue(body.getBoolean("stream"))
        assertFalse(body.getBoolean("store"))
        assertEquals("audio", body.getJSONObject("response_format").getString("type"))

        val pcm = ByteArray(480) { 1 }
        val delta = JSONObject()
            .put("event_type", "step.delta")
            .put(
                "delta",
                JSONObject().put("type", "audio").put("sample_rate", 24000).put("channels", 1)
                    .put("data", Base64.getEncoder().encodeToString(pcm))
            ).toString()
        val lines = GeminiTtsApi.sseDataLines("event: step.delta\ndata: $delta\n\nevent: done\ndata: [DONE]\n")
        assertEquals(1, lines.size)
        val audio = GeminiTtsApi.parseSseDelta(lines[0])
        assertNotNull(audio)
        assertEquals(480, audio!!.pcm.size)
        assertEquals(24000, audio.sampleRate)
        assertEquals(null, GeminiTtsApi.parseSseDelta("""{"event_type":"step.delta","delta":{"type":"text","text":"hi"}}"""))
        assertEquals(null, GeminiTtsApi.parseSseDelta("[DONE]"))
    }

    @Test
    fun unaryInteractionsReplyReturnsPlayableWav() {
        val pcm = ByteArray(2400) { ((it % 120) - 60).toByte() }
        val wav = TtsCodec.wavFromPcm(pcm, 24000, 1)
        val reply = JSONObject().put(
            "steps",
            JSONArray().put(
                JSONObject().put("type", "model_output").put(
                    "content",
                    JSONArray().put(
                        JSONObject().put("type", "audio").put("mime_type", "audio/wav")
                            .put("data", Base64.getEncoder().encodeToString(wav))
                    )
                )
            )
        ).toString()
        val out = GeminiTtsApi.parseInteractionAudio(reply)
        assertNotNull(out)
        assertTrue(TtsCodec.isPlayable(out!!, "gemini"))
        assertEquals(2400, TtsCodec.parseWav(out)!!.pcmSize)
        // Raw L16 from 3.1 is wrapped with a 24 kHz mono WAV header.
        val l16 = JSONObject().put(
            "steps",
            JSONArray().put(
                JSONObject().put("type", "model_output").put(
                    "content",
                    JSONArray().put(
                        JSONObject().put("type", "audio").put("mime_type", "audio/l16; rate=24000; channels=1")
                            .put("data", Base64.getEncoder().encodeToString(pcm))
                    )
                )
            )
        ).toString()
        val wrapped = GeminiTtsApi.parseInteractionAudio(l16)
        assertTrue(TtsCodec.isPlayable(wrapped!!, "gemini"))
        assertEquals(24000, TtsCodec.parseWav(wrapped)!!.sampleRate)
    }

    // ---------- 5. Voice identity, priority order, safety rules ----------

    @Test
    fun maleDefaultIsSubhajitAndCanStillBeChangedInSettings() {
        assertEquals("j5PhP1QJv2DvlhRv3mEv", VoiceEngine.MALE_ELEVEN_VOICE)
        assertEquals("j5PhP1QJv2DvlhRv3mEv", VoiceIdentity.MALE_ELEVEN_VOICE)
        assertEquals("8dEUmyPMdDdK91vboYih", VoiceEngine.MALE_ELEVEN_VOICE_OLD)
        assertEquals("q4yUdydpWxqfmkQH7gK7", VoiceEngine.DEFAULT_ELEVEN_VOICE)
        assertEquals(VoiceEngine.MALE_ELEVEN_VOICE, VoiceIdentity.voiceIdFor("male", "", ""))
        assertEquals("my-male", VoiceIdentity.voiceIdFor("male", "", "my-male"))
        assertEquals(VoiceEngine.DEFAULT_ELEVEN_VOICE, VoiceIdentity.voiceIdFor("female", "", VoiceEngine.MALE_ELEVEN_VOICE))
        assertTrue(VoiceEngine.voiceNameOf(VoiceEngine.MALE_ELEVEN_VOICE).contains("Subhajit"))
        val settings = src("app/src/main/java/com/yasin/assistant/ui/SettingsScreen.kt")
        assertTrue(settings.contains("Subhajit"))
        assertTrue(settings.contains("saveVoiceIdMale"))
    }

    @Test
    fun fallbackPriorityKeepsAndroidTtsOffByDefault() {
        // Android TTS is only the 4th emergency option and only when its Settings switch is on.
        assertEquals(false, VoicePolicy.LOCAL_BACKUP_DEFAULT)
        val prefs = src("app/src/main/java/com/yasin/assistant/data/Prefs.kt")
        assertTrue(prefs.contains("local_tts_backup\""))
        assertTrue(prefs.contains("VoicePolicy.LOCAL_BACKUP_DEFAULT"))
        // Live call: Gemini TTS comes before ElevenLabs; phone emergency is never added silently.
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("if (liveCall || preferGemini) com.yasin.assistant.voice.VoiceProviderManager.GEMINI"))
        assertTrue(vm.contains("phoneEmergencyOn = false"))
        assertTrue(vm.contains("speakGeminiStream(item, clean, geminiKeys"))
        // Live call starts with Gemini Live native audio and keeps the fallback path.
        assertTrue(vm.contains("startLiveEngineOrFallback(greet)"))
        assertTrue(vm.contains("enterLiveFallback(reason"))
        assertFalse(vm.contains("Edge TTS is enabled"))
        // Preserved features are still in place.
        assertTrue(vm.contains("virtual_computer"))
        assertTrue(vm.contains("pendingConfirm"))
    }

    @Test
    fun diagnosticsShowSection9FieldsWithoutSecrets() {
        val d = com.yasin.assistant.voice.LiveVoiceDiagnostics(
            activeProvider = "Gemini Live", activeModel = "gemini-live-1", connection = "connected",
            microphone = "streaming", playback = "streaming", lastSuccessfulResponse = "হ্যালো",
            errorCode = "quota_exhausted", failover = "Gemini Live -> Gemini TTS / ElevenLabs",
            reconnectAttempts = 1, quotaError = "HTTP 429 quota exhausted on key=…vXew"
        )
        assertTrue(d.activeProvider.isNotBlank() && d.activeModel.isNotBlank())
        val screen = src("app/src/main/java/com/yasin/assistant/ui/VoiceDiagnosticScreen.kt")
        listOf(
            "provider=", "model=", "connection=", "mic=", "playback=", "last OK=", "error=", "failover=",
            "reconnect tries=", "quota="
        ).forEach { assertTrue("diagnostics screen shows $it", screen.contains(it)) }
        assertEquals(false, screen.contains("api_key"))
        val engine = src("app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt")
        // Log lines carry only the last 4 characters of a key (key=…xxxx), never the key.
        assertTrue(engine.contains("VoiceKeys.tail4"))
        assertFalse(engine.contains("key=\$key"))
    }

    @Test
    fun legacyKeyStoreAndBrokerHooksStayIntact() {
        val prefs = src("app/src/main/java/com/yasin/assistant/data/Prefs.kt")
        assertTrue(prefs.contains("api_key_elevenlabs") || prefs.contains("api_key_\""))
        val keys = src("app/src/main/java/com/yasin/assistant/util/VoiceKeys.kt")
        assertTrue(keys.contains("SLOT_ELEVEN"))
        assertTrue(keys.contains("SLOT_GEMINI"))
        // No hardcoded Google/ElevenLabs key anywhere in the new voice files.
        val newFiles = listOf(
            "app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt",
            "app/src/main/java/com/yasin/assistant/voice/GeminiLiveClient.kt",
            "app/src/main/java/com/yasin/assistant/voice/GeminiTtsApi.kt",
            "app/src/main/java/com/yasin/assistant/voice/GeminiLiveProtocol.kt",
            "app/src/main/java/com/yasin/assistant/voice/StreamingTts.kt"
        )
        for (f in newFiles) {
            val t = src(f)
            assertTrue("$f exists", t.isNotEmpty())
            assertFalse("$f has no AIza key", Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(t))
            assertFalse("$f has no xi-api-key literal", Regex("sk_[0-9a-f]{20,}").containsMatchIn(t))
        }
    }
}
