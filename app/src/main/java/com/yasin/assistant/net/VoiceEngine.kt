package com.yasin.assistant.net

import com.yasin.assistant.util.EdgeTtsCodec
import com.yasin.assistant.util.VoiceDesign
import com.yasin.assistant.util.VoicePolicy
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * AETHER's voice. Only ElevenLabs and Gemini TTS are used. Phone TTS is never used.
 * - elevenlabs: returns MP3 bytes
 * - gemini: returns WAV bytes (complete WAV or raw PCM wrapped with a 44-byte WAV header, 24000/16/1)
 *
 * 1.15 fixes (real causes of the silence):
 *  - Gemini TTS body: 1.13 sent both oneof fields (HTTP 400); 1.14 sent only `voice`, which is not
 *    the documented field, so no audio came back. Now: speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName.
 *  - Gemini TTS model: models/gemini-2.5-flash-preview-tts (the 3.8 name is not a real TTS model),
 *    with fallbacks.
 *  - ElevenLabs: model order from the 1.15 brief (eleven_multilingual_v2 -> eleven_turbo_v2_5 ->
 *    eleven_flash_v2_5 -> the Bangla-capable v4/v3 models) and the default voice (Swati S) as
 *    last resort. A refused model falls through to the next model instead of failing the engine.
 *  - Every attempt keeps its real HTTP status code, byte count and error text for the Voice log.
 */
object VoiceEngine {

    /** Swati S, a sweet young Bengali female voice. Default since 1.12. */
    const val DEFAULT_ELEVEN_VOICE = "q4yUdydpWxqfmkQH7gK7"
    /** Swati S, pleasant engaging creator (same voice, second style). */
    const val SWATI_ENGAGING = "nUarI71Lei0IFt1ybDm1"
    /** Laura, the alternative natural female voice. */
    const val ALT_ELEVEN_VOICE = "FGY2WhTYpPnrIDTdsKH5"
    /**
     * 1.26.0 (verified 2026-12-29): male default is Subhajit (Bangla male, Grounded Bengali
     * Storyteller, id j5PhP1QJv2DvlhRv3mEv) from the ElevenLabs voice library. The 1.25.0 default
     * Sawyer (8dEUmyPMdDdK91vboYih) is an ElevenLabs Default voice: the official docs say all
     * Default voices expire on 31 Dec 2026, and Sawyer is not listed as a Bangla voice. Subhajit is
     * listed as Bangla male and verified in 20 languages including Bangla. A saved ID in Settings
     * always wins.
     */
    const val MALE_ELEVEN_VOICE = "j5PhP1QJv2DvlhRv3mEv"
    /** 1.25.0 male default, kept only so old settings can be named in the log. */
    const val MALE_ELEVEN_VOICE_OLD = "8dEUmyPMdDdK91vboYih"
    /** Old Adam default (expires 31 Dec 2026). */
    const val ADAM_ELEVEN_VOICE = "pNInz6obpgDQGcFmaJgB"
    const val DEFAULT_ELEVEN_MODEL = "eleven_multilingual_v2"
    /**
     * 1.20.7: only real ElevenLabs model ids. 1.20.x tried "eleven_v4_turbo" / "eleven_v4"
     * first, which do not exist, so every Bangla line started with refused requests.
     */
    val ELEVEN_MODELS = listOf("eleven_multilingual_v2", "eleven_turbo_v2_5", "eleven_flash_v2_5")
    /**
     * 1.25.0 (official ElevenLabs docs, checked 2026-12-29): eleven_v3 (70+ languages) and the
     * eleven_v4 family (90+ languages) list Bengali; multilingual v2 (29 languages) and flash do NOT.
     * Bangla therefore tries the Bangla-capable models first, then the older ones as last resort.
     */
    val BANGLA_ELEVEN_MODELS = listOf("eleven_v3", "eleven_v4_turbo", "eleven_v4") + ELEVEN_MODELS
    const val GEMINI_TTS_MODEL = TtsCodec.GEMINI_TTS_MODEL
    const val GEMINI_TTS_FALLBACK = TtsCodec.GEMINI_TTS_FALLBACK
    /** Verified TTS ids only (docs 2026-12-29): 3.8 flash / 3.8 flash-lite / 3.1 preview / 2.5 preview flash+pro. */
    val GEMINI_TTS_MODELS = TtsCodec.GEMINI_TTS_MODELS

    /** Result of one full try: the audio bytes, the engine that made them, and short error codes. */
    data class SynthOutcome(
        val bytes: ByteArray?,
        val engine: String,          // "elevenlabs", "gemini" or ""
        val error: String = "",      // "" when ok; else one of the reason codes below
        val tried: String = "",      // "elevenlabs:code|gemini:code" for the self-test detail
        val model: String = "",
        val status: Int = 0,
        val voice: String = "",
        val attempts: List<String> = emptyList()
    ) {
        val ok: Boolean get() = bytes != null && bytes.isNotEmpty()
    }

    /** One HTTP try: bytes on success, else a reason code, the real HTTP status and error text. */
    data class Attempt(val bytes: ByteArray?, val error: String, val http: Int, val errText: String = "")

    /** Key check result with the real HTTP status and a plain error text (no stack trace). */
    data class KeyCheck(val code: String, val status: Int, val text: String = "")

    fun extFor(provider: String): String = if (provider == "gemini") "wav" else "mp3"

    fun voiceNameOf(id: String): String = when (id) {
        DEFAULT_ELEVEN_VOICE -> "Swati sweet"
        SWATI_ENGAGING -> "Swati"
        ALT_ELEVEN_VOICE -> "Laura"
        MALE_ELEVEN_VOICE -> "Subhajit"
        MALE_ELEVEN_VOICE_OLD -> "Sawyer (old default)"
        ADAM_ELEVEN_VOICE -> "Adam (old default)"
        else -> id.take(14)
    }

    /** Strong fallback chain: chosen engine first, then the other engine. Never phone TTS. */
    fun synthChain(
        preferGemini: Boolean,
        elevenKey: String,
        geminiKey: String,
        extVoice: String,
        text: String,
        lang: String,
        gender: String = "default",
        speed: Float = 0.88f,
        geminiVoice: String = "",
        elevenModel: String = "",
        geminiModel: String = ""
    ): SynthOutcome {
        val order = if (preferGemini) listOf("gemini", "elevenlabs") else listOf("elevenlabs", "gemini")
        val tried = StringBuilder()
        val allAttempts = ArrayList<String>()
        var lastError = "no_key"
        var lastModel = ""
        var lastStatus = 0
        var lastVoice = ""
        var anyKey = false
        for (engine in order) {
            val key = (if (engine == "elevenlabs") elevenKey else geminiKey).trim()
            if (key.isBlank()) continue
            anyKey = true
            val out = synthSingle(engine, key, extVoice, text, lang, gender, speed, geminiVoice, elevenModel, geminiModel)
            allAttempts.addAll(out.attempts)
            if (out.ok) return out.copy(tried = tried.toString(), attempts = allAttempts)
            lastError = out.error
            lastModel = out.model
            lastStatus = out.status
            lastVoice = out.voice
            if (tried.isNotEmpty()) tried.append('|')
            tried.append(engine).append(':').append(out.error)
        }
        if (!anyKey) return SynthOutcome(null, "", "no_key")
        return SynthOutcome(null, "", lastError, tried.toString(), lastModel, lastStatus, lastVoice, allAttempts)
    }

    /**
     * 1.23.0: synthesize with ONE engine and ONE key only (no hidden cross-engine try).
     * Used by the Voice Provider Manager, which tries every key of every engine itself and also
     * checks playback (silent audio / play failure) before deciding to move on.
     * [elevenModel] / [geminiModel] are the user's model choices; blank = documented default first.
     */
    fun synthSingle(
        engine: String,
        key: String,
        extVoice: String,
        text: String,
        lang: String,
        gender: String = "default",
        speed: Float = 0.88f,
        geminiVoice: String = "",
        elevenModel: String = "",
        geminiModel: String = ""
    ): SynthOutcome {
        val k = key.trim()
        if (engine != "gemini" && engine != "elevenlabs") return SynthOutcome(null, "", "no_key")
        if (k.isBlank()) return SynthOutcome(null, engine, "no_key")
        return if (engine == "elevenlabs") elevenChain(k, extVoice, text, lang, gender, speed, elevenModel)
        else geminiChain(k, text, gender, geminiVoice, geminiModel)
    }

    /** Model list with the user's configured model first (when it looks like a real id), then documented ones. */
    internal fun modelOrder(base: List<String>, preferred: String): List<String> {
        val p = preferred.trim()
        if (p.isEmpty() || !Regex("[A-Za-z0-9._:\\-/]+").matches(p)) return base
        return (listOf(p) + base).distinct()
    }

    /** Old one-engine entry point, kept for the call announcer. */
    fun synthesize(
        provider: String,
        key: String,
        voiceId: String,
        text: String,
        lang: String,
        gender: String = "default",
        speed: Float = 0.88f
    ): ByteArray? {
        if (key.isBlank()) return null
        val out = if (provider == "gemini") geminiChain(key, text, gender, "")
        else elevenChain(key, voiceId, text, lang, gender, speed)
        return if (out.ok) out.bytes else null
    }

    // ---------- ElevenLabs ----------

    private fun elevenChain(key: String, extVoice: String, text: String, lang: String, gender: String, speed: Float, preferredModel: String = ""): SynthOutcome {
        val wanted = extVoice.ifBlank { if (gender == "male") MALE_ELEVEN_VOICE else DEFAULT_ELEVEN_VOICE }
        // Bangla script counts even when the app language is English.
        val bangla = lang == "bn" || text.any { it in '\u0980'..'\u09FF' }
        val models = modelOrder(if (bangla) BANGLA_ELEVEN_MODELS else ELEVEN_MODELS, preferredModel)
        val voices = if (wanted != DEFAULT_ELEVEN_VOICE) listOf(wanted, DEFAULT_ELEVEN_VOICE) else listOf(DEFAULT_ELEVEN_VOICE)
        val deadline = System.currentTimeMillis() + 25000
        val attempts = ArrayList<String>()
        var lastError = "no_audio"
        var lastModel = models.first()
        var lastStatus = 0
        var lastVoice = wanted
        // A dead key or spent quota will not get better with another model or voice: stop at once.
        // The caller (Voice Provider Manager) then moves to the next key.
        val tail = com.yasin.assistant.util.VoiceKeys.tail4(key)
        for (voice in voices) {
            for (model in models) {
                if (com.yasin.assistant.voice.DeadPathCache.isDead("elevenlabs", tail, model)) {
                    attempts.add("ElevenLabs $model skipped (dead path cached: ${com.yasin.assistant.voice.DeadPathCache.codeOf("elevenlabs", tail, model)})")
                    continue
                }
                if (System.currentTimeMillis() > deadline) {
                    return SynthOutcome(null, "elevenlabs", if (attempts.isEmpty()) "timeout" else lastError, model = lastModel, status = lastStatus, voice = lastVoice, attempts = attempts)
                }
                lastModel = model
                lastVoice = voice
                val r = elevenOnce(key, voice, text, model, speed)
                lastStatus = r.http
                attempts.add(
                    "ElevenLabs $model HTTP ${r.http} bytes=${r.bytes?.size ?: 0} voice=${voiceNameOf(voice)}" +
                        if (r.error.isNotBlank()) " err=${r.errText.ifBlank { r.error }.take(500)}" else ""
                )
                if (r.bytes != null) {
                    if (TtsCodec.isPlayable(r.bytes, "elevenlabs")) {
                        return SynthOutcome(r.bytes, "elevenlabs", "", model = model, status = r.http, voice = voice, attempts = attempts)
                    }
                    lastError = "bad_audio"
                    continue
                }
                lastError = r.error
                // 1.26.0: a dead key or spent quota is cached per key+model and never retried.
                if (com.yasin.assistant.voice.VoiceErrors.isDeadPath(lastError) || lastError == "limit") {
                    com.yasin.assistant.voice.DeadPathCache.mark("elevenlabs", com.yasin.assistant.util.VoiceKeys.tail4(key), model, lastError)
                    return SynthOutcome(null, "elevenlabs", lastError, model = model, status = r.http, voice = voice, attempts = attempts)
                }
                // A missing voice id: jump to the next voice (default Swati) before other models.
                if (lastError == "voice_missing") break
                // 400/422 (model refused for this account/plan): try the next model.
            }
        }
        return SynthOutcome(null, "elevenlabs", lastError, model = lastModel, status = lastStatus, voice = lastVoice, attempts = attempts)
    }

    /** One speech request. Returns bytes + "" on success, else null + reason code + HTTP status. */
    private fun elevenOnce(key: String, voiceId: String, text: String, model: String, speed: Float): Attempt {
        // stability 0.5 is accepted by every model (eleven_v3 allows only 0.0, 0.5 or 1.0).
        val body = JSONObject()
            .put("text", text)
            .put("model_id", model)
            .put(
                "voice_settings",
                JSONObject().put("speed", speed.coerceIn(0.7f, 1.2f)).put("stability", 0.5).put("similarity_boost", 0.75)
            )
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        var last = Attempt(null, "network", 0, "")
        for (attempt in 0 until 2) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 7000
                conn.readTimeout = 20000
                conn.doOutput = true
                conn.setRequestProperty("xi-api-key", key.trim())
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "audio/mpeg")
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                if (code in 200..299) {
                    val bytes = conn.inputStream.readBytes()
                    if (bytes.isNotEmpty()) return Attempt(bytes, "", code)
                    last = Attempt(null, "no_audio", code, "empty body")
                } else {
                    val errBody = try {
                        conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.take(600)
                    } catch (e: Exception) { null }
                    val reason = elevenError(code, errBody)
                    last = Attempt(null, reason, code, errBody?.replace(Regex("\\s+"), " ")?.trim().orEmpty())
                    // Only network/server troubles are worth a second try.
                    if (reason != "network" && reason != "server") return last
                }
            } catch (e: java.net.SocketTimeoutException) {
                // 1.22.0: a timeout gets its own clear error ("সার্ভার সময়মতো উত্তর দেয়নি").
                return Attempt(null, "timeout", last.http, "timeout")
            } catch (e: Exception) {
                last = Attempt(null, "network", last.http, (e.message ?: e.javaClass.simpleName).take(120))
            } finally {
                try { conn?.disconnect() } catch (e: Exception) {}
            }
            if (attempt == 0) try { Thread.sleep(350) } catch (e: Exception) {}
        }
        return last
    }

    private fun elevenError(code: Int, body: String?): String {
        val b = body?.lowercase() ?: ""
        if (b.contains("voice_not_found") || b.contains("voice not found")) return "voice_missing"
        if (b.contains("quota") || b.contains("limit_exceeded") || b.contains("credit")) return "limit"
        if (b.contains("invalid_api_key") || b.contains("invalid api key") || b.contains("unauthorized")) return "key_rejected"
        return when (code) {
            401 -> "key_rejected"
            402, 429 -> "limit"
            403 -> "forbidden"          // plan does not include this model
            404 -> "model_missing"
            400, 422 -> "model_refused"  // model refused for this account; try the next model
            in 500..599 -> "server"
            else -> "network"
        }
    }

    // ---------- Gemini TTS ----------

    private fun geminiChain(key: String, text: String, gender: String, geminiVoice: String, preferredModel: String = ""): SynthOutcome {
        val voiceName = VoicePolicy.resolveGeminiVoice(gender, geminiVoice)
        val attempts = ArrayList<String>()
        var lastError = "no_audio"
        var lastModel = GEMINI_TTS_MODEL
        var lastStatus = 0
        val deadline = System.currentTimeMillis() + 35000
        val models = modelOrder(GEMINI_TTS_MODELS, preferredModel)
        val tail = com.yasin.assistant.util.VoiceKeys.tail4(key)
        for (model in models) {
            if (com.yasin.assistant.voice.DeadPathCache.isDead("gemini_tts", tail, model)) {
                attempts.add("Gemini TTS $model skipped (dead path cached: ${com.yasin.assistant.voice.DeadPathCache.codeOf("gemini_tts", tail, model)})")
                continue
            }
            if (System.currentTimeMillis() > deadline) {
                lastError = "timeout"
                break
            }
            lastModel = model
            // 1.26.0: 3.x models use the documented Interactions API, 2.5 preview models use
            // generateContent. The invented "gemini-2.5-flash-tts" id is gone.
            val r = if (com.yasin.assistant.voice.GeminiTtsApi.usesInteractions(model))
                geminiInteractionsOnce(key, model, text, voiceName)
            else geminiOnce(key, model, text, voiceName)
            lastStatus = r.http
            attempts.add(
                "Gemini TTS $model HTTP ${r.http} bytes=${r.bytes?.size ?: 0} voice=$voiceName" +
                    if (r.error.isNotBlank()) " err=${r.errText.ifBlank { r.error }.take(500)}" else ""
            )
            if (r.bytes != null) {
                if (TtsCodec.isPlayable(r.bytes, "gemini")) {
                    return SynthOutcome(r.bytes, "gemini", "", model = model, status = r.http, voice = voiceName, attempts = attempts)
                }
                lastError = "bad_audio"
                continue
            }
            lastError = r.error
            // 1.26.0 error rules:
            // - 404 (model missing) / 400-422 (model refused) / 401-403: cache this key+model as a
            //   dead path and never retry it; a model-specific error moves to the next model.
            // - 429 quota exhausted / key rejected / key without TTS permission: stop this key at
            //   once and let the provider manager try the next key.
            // - 429 temporary rate limit: no endless retry; stop this key, next key/provider.
            if (com.yasin.assistant.voice.VoiceErrors.isDeadPath(lastError)) {
                com.yasin.assistant.voice.DeadPathCache.mark("gemini_tts", tail, model, lastError)
                val modelOnly = lastError == com.yasin.assistant.voice.VoiceErrors.MODEL_MISSING ||
                    lastError == com.yasin.assistant.voice.VoiceErrors.MODEL_REFUSED ||
                    lastError == com.yasin.assistant.voice.VoiceErrors.BAD_REQUEST
                if (modelOnly) continue
                break
            }
            if (lastError == com.yasin.assistant.voice.VoiceErrors.RATE_LIMITED || lastError == "timeout") break
        }
        return SynthOutcome(null, "gemini", lastError, model = lastModel, status = lastStatus, voice = voiceName, attempts = attempts)
    }

    /** 1.26.0: Gemini TTS through the documented Interactions API (/v1beta/interactions). */
    private fun geminiInteractionsOnce(key: String, model: String, text: String, voiceName: String): Attempt {
        val payload = com.yasin.assistant.voice.GeminiTtsApi.interactionsBody(
            model, text, voiceName, TtsCodec.styleHint(), stream = false
        ).toByteArray(Charsets.UTF_8)
        var last = Attempt(null, "network", 0, "")
        for (attempt in 0 until 2) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(com.yasin.assistant.voice.GeminiTtsApi.INTERACTIONS_URL).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 7000
                conn.readTimeout = 25000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key.trim())
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val c = com.yasin.assistant.voice.VoiceErrors.classifyHttp("gemini_tts", code, resp)
                    last = Attempt(null, c.code.ifBlank { "network" }, code, resp.replace(Regex("\\s+"), " ").trim().take(500))
                    if (!c.retryable) return last
                } else {
                    val wav = com.yasin.assistant.voice.GeminiTtsApi.parseInteractionAudio(resp)
                    if (wav != null) return Attempt(wav, "", code)
                    val err = com.yasin.assistant.voice.GeminiTtsApi.errorFrom(resp)
                    if (err != null) {
                        val c = com.yasin.assistant.voice.VoiceErrors.classifyHttp("gemini_tts", err.first, err.second)
                        return Attempt(null, c.code.ifBlank { "bad_request" }, code, err.second.take(500))
                    }
                    return Attempt(null, "no_audio", code, "no audio block in interaction reply: " + resp.replace(Regex("\\s+"), " ").take(240))
                }
            } catch (e: java.net.SocketTimeoutException) {
                return Attempt(null, "timeout", last.http, "timeout")
            } catch (e: Exception) {
                last = Attempt(null, "network", last.http, (e.message ?: e.javaClass.simpleName).take(240))
            } finally {
                try { conn?.disconnect() } catch (e: Exception) {}
            }
            if (attempt == 0) try { Thread.sleep(350) } catch (e: Exception) {}
        }
        return last
    }

    /** One Gemini TTS request. Returns WAV bytes + "" on success, else null + reason code + HTTP status. */
    private fun geminiOnce(key: String, model: String, text: String, voiceName: String): Attempt {
        val payload = TtsCodec.geminiBody(text, voiceName, model).toByteArray(Charsets.UTF_8)
        var last = Attempt(null, "network", 0, "")
        for (attempt in 0 until 2) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=" +
                        URLEncoder.encode(key.trim(), "UTF-8")
                )
                conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 7000
                conn.readTimeout = 20000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val c = com.yasin.assistant.voice.VoiceErrors.classifyHttp("gemini_tts", code, resp)
                    val reason = c.code.ifBlank { "network" }
                    last = Attempt(null, reason, code, resp.replace(Regex("\\s+"), " ").trim().take(500))
                    if (!c.retryable) return last
                } else {
                    val wav = TtsCodec.parseGeminiAudio(resp)
                    if (wav != null) return Attempt(wav, "", code)
                    // No audio in a 200 reply: keep the first 120 chars of why (finishReason, blockReason, text).
                    val why = try {
                        val o = JSONObject(resp)
                        val c = o.optJSONArray("candidates")?.optJSONObject(0)
                        val fr = c?.optString("finishReason").orEmpty()
                        val br = o.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                        ("no audio in reply" + (if (fr.isNotBlank()) " finish=$fr" else "") + (if (br.isNotBlank()) " block=$br" else "") + " " + resp.take(80))
                    } catch (e: Exception) { resp.take(100) }
                    return Attempt(null, "no_audio", code, why)
                }
            } catch (e: java.net.SocketTimeoutException) {
                return Attempt(null, "timeout", last.http, "timeout")
            } catch (e: Exception) {
                last = Attempt(null, "network", last.http, (e.message ?: e.javaClass.simpleName).take(120))
            } finally {
                try { conn?.disconnect() } catch (e: Exception) {}
            }
            if (attempt == 0) try { Thread.sleep(350) } catch (e: Exception) {}
        }
        return last
    }

    /** Single classifier for every Gemini TTS error (see VoiceErrors). */
    private fun geminiError(code: Int, body: String): String =
        com.yasin.assistant.voice.VoiceErrors.classifyHttp("gemini_tts", code, body).code.ifBlank { "network" }

    // ---------- Key checks (with the real HTTP status for the Voice log) ----------

    fun checkElevenKey(keyIn: String): KeyCheck {
        val key = keyIn.trim()
        if (key.isBlank()) return KeyCheck("key_empty", 0, "no key")
        return try {
            val conn = URL("https://api.elevenlabs.io/v1/user").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("xi-api-key", key)
            val code = conn.responseCode
            val text = try {
                val s = if (code in 200..299) conn.inputStream else conn.errorStream
                s?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.replace(Regex("\\s+"), " ")?.trim()?.take(160)
            } catch (e: Exception) { null }
            conn.disconnect()
            val c = when (code) {
                in 200..299 -> "ok"
                401, 403 -> "bad_key"
                429 -> "limit"
                in 500..599 -> "server"
                else -> "bad_request"
            }
            KeyCheck(c, code, text.orEmpty())
        } catch (e: java.net.SocketTimeoutException) {
            KeyCheck("timeout", 0, "timeout")
        } catch (e: Exception) {
            KeyCheck("network", 0, (e.message ?: e.javaClass.simpleName).take(160))
        }
    }

    fun checkGeminiVoiceKey(keyIn: String): KeyCheck {
        val key = keyIn.trim()
        if (key.isBlank()) return KeyCheck("key_empty", 0, "no key")
        return try {
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models?key=" + URLEncoder.encode(key, "UTF-8")
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            val code = conn.responseCode
            val text = try {
                val s = if (code in 200..299) conn.inputStream else conn.errorStream
                s?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.replace(Regex("\\s+"), " ")?.trim()?.take(160)
            } catch (e: Exception) { null }
            conn.disconnect()
            val c = when (code) {
                in 200..299 -> "ok"
                401, 403, 400 -> "bad_key"
                429 -> "limit"
                in 500..599 -> "server"
                else -> "bad_request"
            }
            KeyCheck(c, code, text.orEmpty())
        } catch (e: java.net.SocketTimeoutException) {
            KeyCheck("timeout", 0, "timeout")
        } catch (e: Exception) {
            KeyCheck("network", 0, (e.message ?: e.javaClass.simpleName).take(160))
        }
    }

    /** Simple check for the ElevenLabs key: ok, bad_key, limit, network. */
    fun testElevenKey(key: String): String = checkElevenKey(key).code

    /** Gemini TTS key check: reuses the text chat check with the TTS model name. */
    fun testGeminiVoiceKey(key: String): String = checkGeminiVoiceKey(key).code

    // ---------- ElevenLabs Voice Design (1.19.4: real HTTP status + error text) ----------

    data class VoicePreview(val generatedVoiceId: String, val audioBase64: String)
    data class DesignOutcome(
        val previews: List<VoicePreview>,
        val status: Int,
        val errorCode: String,
        val errorText: String,
        val blocked: Boolean
    )
    data class CreateOutcome(val voiceId: String?, val status: Int, val errorCode: String, val errorText: String, val blocked: Boolean)
    data class VoicesOutcome(val voices: List<VoiceDesign.VoiceInfo>, val status: Int, val errorCode: String, val errorText: String)

    /** Raw HTTP reply: status, body, and the exception text when status is 0. */
    private data class RawReply(val status: Int, val body: String, val error: String = "")

    private fun elevenPostRaw(path: String, key: String, payload: String, timeoutMs: Int = 45000): RawReply {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("https://api.elevenlabs.io/v1$path").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("xi-api-key", key.trim())
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = try {
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } catch (e: Exception) { "" }
            RawReply(code, text)
        } catch (e: Exception) {
            RawReply(0, "", (e.message ?: e.javaClass.simpleName).take(160))
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    private fun elevenGetRaw(path: String, key: String, timeoutMs: Int = 15000): RawReply {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://api.elevenlabs.io/v1$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = timeoutMs
                setRequestProperty("xi-api-key", key.trim())
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = try {
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } catch (e: Exception) { "" }
            RawReply(code, text)
        } catch (e: Exception) {
            RawReply(0, "", (e.message ?: e.javaClass.simpleName).take(160))
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    private fun errorReply(r: RawReply, write: Boolean): Pair<String, String> {
        val e = VoiceDesign.parseError(r.status, r.body, write)
        var text = VoiceDesign.errorLine(r.status, e)
        if (r.status == 0 && r.error.isNotBlank()) text += " (${r.error.replace(Regex("\\s+"), " ").take(120)})"
        return e.code to text
    }

    /** Step 1 with details: previews, or the real HTTP status + ElevenLabs error text. */
    fun designPreviewsDetailed(key: String, description: String): DesignOutcome {
        val k = key.trim()
        if (k.isBlank()) return DesignOutcome(emptyList(), 0, "no_key", "No ElevenLabs key is saved.", false)
        if (description.isBlank()) return DesignOutcome(emptyList(), 0, "validation", "Write a voice description first.", false)
        val r = elevenPostRaw(VoiceDesign.DESIGN_PATH, k, VoiceDesign.designBody(description))
        if (r.status in 200..299) {
            val previews = VoiceDesign.parsePreviews(r.body).map { VoicePreview(it.generatedVoiceId, it.audioBase64) }
            if (previews.isNotEmpty()) return DesignOutcome(previews, r.status, "", "", false)
            val body = r.body.replace(Regex("\\s+"), " ").take(200)
            return DesignOutcome(emptyList(), r.status, "empty", "ElevenLabs answered HTTP ${r.status} but sent no previews: $body", false)
        }
        val e = VoiceDesign.parseError(r.status, r.body, write = true)
        val (_, text) = errorReply(r, write = true)
        return DesignOutcome(emptyList(), r.status, e.code, text, e.blocked)
    }

    /** Step 2 with details: the new voice id, or the real HTTP status + ElevenLabs error text. */
    fun createVoiceDetailed(key: String, name: String, description: String, generatedVoiceId: String): CreateOutcome {
        val k = key.trim()
        if (k.isBlank()) return CreateOutcome(null, 0, "no_key", "No ElevenLabs key is saved.", false)
        if (generatedVoiceId.isBlank()) return CreateOutcome(null, 0, "validation", "No preview id to save.", false)
        val r = elevenPostRaw(VoiceDesign.CREATE_PATH, k, VoiceDesign.createBody(name, description, generatedVoiceId))
        if (r.status in 200..299) {
            val id = VoiceDesign.parseVoiceId(r.body)
            if (id != null) return CreateOutcome(id, r.status, "", "", false)
            val body = r.body.replace(Regex("\\s+"), " ").take(200)
            return CreateOutcome(null, r.status, "empty", "ElevenLabs answered HTTP ${r.status} but sent no voice_id: $body", false)
        }
        val e = VoiceDesign.parseError(r.status, r.body, write = true)
        val (_, text) = errorReply(r, write = true)
        return CreateOutcome(null, r.status, e.code, text, e.blocked)
    }

    /** GET /v1/voices for the voice picker, with the real HTTP status + ElevenLabs error text. */
    fun listVoices(keyIn: String): VoicesOutcome {
        val k = keyIn.trim()
        if (k.isBlank()) return VoicesOutcome(emptyList(), 0, "no_key", "No ElevenLabs key is saved.")
        val r = elevenGetRaw(VoiceDesign.VOICES_PATH, k)
        if (r.status in 200..299) return VoicesOutcome(VoiceDesign.parseVoices(r.body), r.status, "", "")
        val e = VoiceDesign.parseError(r.status, r.body, write = false)
        val (_, text) = errorReply(r, write = false)
        return VoicesOutcome(emptyList(), r.status, e.code, text)
    }

    /**
     * 1.19.5: Microsoft Edge TTS is DISABLED. It required a hardcoded service token (audit D8), which
     * was removed for security. This function returns the honest disabled result and never uses the network.
     */
    fun edgeSpeech(textIn: String, lang: String, gender: String, speed: Float = 0.88f): SynthOutcome {
        val first = EdgeTtsCodec.voicesFor(lang, gender).firstOrNull().orEmpty()
        return SynthOutcome(
            bytes = null,
            engine = "edge",
            error = "disabled",
            tried = "edge:disabled",
            model = first,
            status = 0,
            voice = first,
            attempts = listOf("EdgeTTS disabled: " + VoicePolicy.edgeDisabledNotice())
        )
    }

    /** Step 1: make voice previews from a description like "sweet, slow, young Bengali girl, playful". */
    fun designPreviews(key: String, description: String): List<VoicePreview> =
        designPreviewsDetailed(key, description).previews

    /** Step 2: save a chosen preview as a real voice. Returns the new voice id, or null. */
    fun createVoice(key: String, name: String, description: String, generatedVoiceId: String): String? =
        createVoiceDetailed(key, name, description, generatedVoiceId).voiceId
}
