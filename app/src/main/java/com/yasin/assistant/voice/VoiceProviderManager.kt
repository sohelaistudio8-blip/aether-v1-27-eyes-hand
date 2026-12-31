package com.yasin.assistant.voice

import com.yasin.assistant.net.TtsPlayback
import com.yasin.assistant.net.VoiceEngine
import kotlinx.coroutines.CancellationException

/**
 * 1.22.0: dedicated Voice Provider Manager. Independent from the Brain engine:
 * - user order: ElevenLabs first or Gemini TTS first
 * - each engine has several keys; a failed key cools down and the next key is tried
 *   (429 / quota, 402, wrong key, timeout ...)
 * - Android (phone) TTS is only the emergency fallback, and only when its Settings switch is on
 * - sequential fallback in normal talk (never two providers at once); parallel only in an explicit comparison
 * - clear error text: wrong key, quota finished, server timeout, no internet
 *
 * 1.23.0: [speak] adds the playback verdict to the fallback rule. A provider whose audio is silent
 * (SILENT_AUDIO) or cannot be played (WRITE_TIMEOUT / PLAY_FAILED) is not "ok": the manager moves on to
 * the next key/engine at once instead of waiting on a hanging player. [synthesize] (synthesis only)
 * stays for tests and callers that play separately.
 */
object VoiceProviderManager {
    const val ELEVENLABS = "elevenlabs"
    const val GEMINI = "gemini"
    const val LOCAL = "local"

    /** Premium engines in the chosen order, then the phone voice only when its emergency switch is on. */
    fun enginePlan(first: String, hasElevenKeys: Boolean, hasGeminiKeys: Boolean, phoneEmergencyOn: Boolean): List<String> {
        val premium = if (first == GEMINI) listOf(GEMINI, ELEVENLABS) else listOf(ELEVENLABS, GEMINI)
        val out = ArrayList<String>()
        for (e in premium) {
            if (e == ELEVENLABS && hasElevenKeys) out.add(e)
            if (e == GEMINI && hasGeminiKeys) out.add(e)
        }
        if (phoneEmergencyOn) out.add(LOCAL)
        return out
    }

    /** Clear Bangla/English meaning of every voice error code (wrong key, quota, timeout...). */
    fun errorText(lang: String, code: String): String {
        val bn = lang == "bn"
        return when (code) {
            "no_key" -> if (bn) "কী দেওয়া নেই" else "No key saved"
            "key_rejected" -> if (bn) "কী ভুল (সার্ভার গ্রহণ করেনি)" else "Key is wrong (server rejected it)"
            "limit", "quota_exhausted" -> if (bn) "কোটা শেষ (এই কী-তে আর চলবে না)" else "Quota exhausted (this key cannot continue)"
            "rate_limited" -> if (bn) "সাময়িক রেট-লিমিট (একটু পরে আবার চেষ্টা)" else "Temporary rate limit (retry later)"
            "forbidden" -> if (bn) "এই কী দিয়ে এই মডেল চলে না" else "This key is not allowed for this model"
            "model_refused" -> if (bn) "মডেল এই অ্যাকাউন্টে নেয়নি" else "Model refused for this account"
            "model_missing" -> if (bn) "মডেল পাওয়া যায়নি (ঠিকানা/নাম ভুল)" else "Model not found (wrong model id or endpoint)"
            "voice_missing" -> if (bn) "ভয়েস পাওয়া যায়নি" else "Voice not found"
            "key_not_allowed_tts" -> if (bn) "এই কী দিয়ে গলা বানানোর অনুমতি নেই" else "This key cannot make speech"
            "server" -> if (bn) "সার্ভারে সমস্যা" else "Server error"
            "timeout" -> if (bn) "সার্ভার সময়মতো উত্তর দেয়নি (টাইমআউট)" else "Server did not answer in time (timeout)"
            "network" -> if (bn) "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি" else "No internet or server unreachable"
            "no_audio" -> if (bn) "শব্দ আসেনি" else "No audio came"
            "bad_audio" -> if (bn) "অডিও ঠিক নেই" else "Audio is not valid"
            "wav_header_invalid" -> if (bn) "অডিওর ফরম্যাট ঠিক নেই" else "Audio format is not valid"
            "SILENT_AUDIO" -> if (bn) "অডিও এসেছে কিন্তু নীরব (শব্দ নেই)" else "Audio came but it is silent (SILENT_AUDIO)"
            "WRITE_TIMEOUT" -> if (bn) "ফোনের অডিওতে লেখা আটকে গেছে (৪ সেকেন্ড বাড়তি অপেক্ষা নয়)" else "Writing to the phone audio stalled (4 s timeout)"
            "DRAIN_TIMEOUT" -> if (bn) "শব্দ বাজা শেষ হয়নি (টাইমআউট)" else "Playback did not finish in time"
            "PLAY_TIMEOUT" -> if (bn) "শব্দ বাজানো সময়মতো শেষ হয়নি" else "Playback timed out"
            "AUDIO_TRACK" -> if (bn) "ফোনের অডিও চালু হয়নি" else "The phone audio output did not start"
            "play_failed" -> if (bn) "ফোনে শব্দ বাজেনি" else "The phone did not play the sound"
            "STOPPED" -> if (bn) "থামানো হয়েছে" else "Stopped"
            "disabled" -> if (bn) "বন্ধ" else "Disabled"
            else -> if (bn) "কারণ অজানা" else "Unknown reason"
        }
    }

    data class Result(
        val outcome: VoiceEngine.SynthOutcome,
        val engine: String,
        val keyIndex: Int,
        val keyTail: String,
        val keysTried: Int
    ) {
        val ok: Boolean get() = outcome.ok
        /** Error code of the last failure (synth or playback), empty on success. */
        val error: String get() = outcome.error
    }

    private fun tailOf(key: String): String = if (key.length <= 4) "••••" else key.takeLast(4)

    /**
     * Synthesizes with sequential fallback: first engine, all its keys in the supplied order, then
     * the other engine, then the phone emergency voice when enabled. Each try uses exactly one key.
     */
    suspend fun synthesize(
        first: String,
        elevenKeys: List<String>,
        geminiKeys: List<String>,
        extVoice: String,
        text: String,
        lang: String,
        gender: String,
        speed: Float,
        geminiVoice: String,
        phoneEmergencyOn: Boolean = false,
        elevenModel: String = "",
        geminiModel: String = "",
        onKeyResult: (engine: String, index: Int, key: String, ok: Boolean, code: String) -> Unit = { _, _, _, _, _ -> },
        localSynth: (suspend () -> VoiceEngine.SynthOutcome)? = null,
        synth: suspend (engine: String, key: String) -> VoiceEngine.SynthOutcome = { engine, key ->
            VoiceEngine.synthSingle(
                engine = engine,
                key = key,
                extVoice = extVoice,
                text = text,
                lang = lang,
                gender = gender,
                speed = speed,
                geminiVoice = geminiVoice,
                elevenModel = elevenModel,
                geminiModel = geminiModel
            )
        }
    ): Result = runLoop(
        first, elevenKeys, geminiKeys, phoneEmergencyOn, onKeyResult, localSynth, synth, accept = null
    )

    /**
     * 1.23.0: synthesize AND hand each successful synthesis to [accept] (which plays it and returns
     * "" on success, else a failure code such as "SILENT_AUDIO", "WRITE_TIMEOUT", "PLAY_FAILED").
     * When [accept] returns a failure code, the manager records it and continues with the next key,
     * the next engine, and finally the phone emergency voice (when enabled). Returning "STOPPED"
     * stops at once (user cancelled).
     */
    suspend fun speak(
        first: String,
        elevenKeys: List<String>,
        geminiKeys: List<String>,
        extVoice: String,
        text: String,
        lang: String,
        gender: String,
        speed: Float,
        geminiVoice: String,
        phoneEmergencyOn: Boolean = false,
        elevenModel: String = "",
        geminiModel: String = "",
        onKeyResult: (engine: String, index: Int, key: String, ok: Boolean, code: String) -> Unit = { _, _, _, _, _ -> },
        localSynth: (suspend () -> VoiceEngine.SynthOutcome)? = null,
        synth: suspend (engine: String, key: String) -> VoiceEngine.SynthOutcome = { engine, key ->
            VoiceEngine.synthSingle(
                engine = engine,
                key = key,
                extVoice = extVoice,
                text = text,
                lang = lang,
                gender = gender,
                speed = speed,
                geminiVoice = geminiVoice,
                elevenModel = elevenModel,
                geminiModel = geminiModel
            )
        },
        accept: suspend (Result) -> String,
        // 1.24.0: barge-in / Stop. Checked before every key and after synthesis, so a cancelled line
        // never waits for more network calls and never starts playing.
        isCancelled: () -> Boolean = { false }
    ): Result = runLoop(first, elevenKeys, geminiKeys, phoneEmergencyOn, onKeyResult, localSynth, synth, accept, isCancelled)

    private suspend fun runLoop(
        first: String,
        elevenKeys: List<String>,
        geminiKeys: List<String>,
        phoneEmergencyOn: Boolean,
        onKeyResult: (engine: String, index: Int, key: String, ok: Boolean, code: String) -> Unit,
        localSynth: (suspend () -> VoiceEngine.SynthOutcome)?,
        synth: suspend (engine: String, key: String) -> VoiceEngine.SynthOutcome,
        accept: (suspend (Result) -> String)?,
        isCancelled: () -> Boolean = { false }
    ): Result {
        val plan = enginePlan(first, elevenKeys.any { it.isNotBlank() }, geminiKeys.any { it.isNotBlank() }, phoneEmergencyOn)
        val allAttempts = ArrayList<String>()
        var tried = 0
        var lastError = "no_key"
        var lastOutcome: VoiceEngine.SynthOutcome? = null
        for (engine in plan) {
            if (isCancelled()) {
                allAttempts.add("$engine cancelled before synthesis")
                lastError = "STOPPED"
                lastOutcome = VoiceEngine.SynthOutcome(null, engine, "STOPPED", attempts = allAttempts)
                break
            }
            if (engine == LOCAL) {
                val local = try {
                    localSynth?.invoke()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (local != null) {
                    allAttempts.addAll(local.attempts)
                    if (local.ok) {
                        val res = Result(local.copy(engine = LOCAL, attempts = allAttempts), LOCAL, -1, "", tried)
                        if (accept == null) return res
                        val code = try { accept(res) } catch (e: CancellationException) { throw e } catch (e: Exception) { "PLAY_FAILED" }
                        if (code.isEmpty()) return res
                        allAttempts.add("phone-tts play=$code")
                        lastOutcome = res.outcome.copy(bytes = null, error = code, attempts = allAttempts)
                        lastError = code
                        if (code == "STOPPED") break
                    } else {
                        lastOutcome = local
                        lastError = local.error
                    }
                }
                continue
            }
            val keys = if (engine == ELEVENLABS) elevenKeys else geminiKeys
            for ((i, key) in keys.withIndex()) {
                if (key.isBlank()) continue
                tried++
                val tail = tailOf(key)
                val out = try {
                    synth(engine, key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    VoiceEngine.SynthOutcome(
                        null, engine, "network", tried = "$engine:network",
                        attempts = listOf("$engine key …$tail exception ${e.javaClass.simpleName}")
                    )
                }
                val labelled = out.copy(attempts = out.attempts.map { it + " key=…$tail" })
                allAttempts.addAll(labelled.attempts)
                if (isCancelled()) {
                    // Barge-in / Stop happened while this line was synthesizing: keep the audio unused.
                    allAttempts.add("$engine key=…$tail cancelled before play")
                    lastOutcome = labelled.copy(bytes = null, error = "STOPPED", attempts = allAttempts)
                    lastError = "STOPPED"
                    break
                }
                if (out.ok) {
                    val res = Result(labelled.copy(engine = engine, attempts = allAttempts), engine, i, tail, tried)
                    if (accept == null) {
                        onKeyResult(engine, i, key, true, "ok")
                        return res
                    }
                    val code = try {
                        accept(res)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "PLAY_FAILED"
                    }
                    if (code.isEmpty()) {
                        onKeyResult(engine, i, key, true, "ok")
                        return res
                    }
                    // The key made audio but the phone could not play it (silent audio / stalled write).
                    // This is not a key fault: tell the caller with the playback code and move on.
                    allAttempts.add("$engine key=…$tail play=$code")
                    onKeyResult(engine, i, key, false, code)
                    lastOutcome = labelled.copy(bytes = null, error = code, attempts = allAttempts)
                    lastError = code
                    // A silent / unplayable audio from this engine is a provider problem, not a key
                    // problem: go straight to the next engine instead of trying its other keys.
                    break
                }
                lastOutcome = labelled
                lastError = out.error
                onKeyResult(engine, i, key, false, out.error)
            }
            if (lastError == "STOPPED") break
        }
        val base = lastOutcome ?: VoiceEngine.SynthOutcome(null, "", "no_key", tried = "", attempts = allAttempts)
        return Result(base.copy(bytes = null, error = lastError, attempts = allAttempts), "", -1, "", tried)
    }

    /** Convenience: precheck code for synthesized bytes before any playback (silent WAV => SILENT_AUDIO). */
    fun audioPrecheck(outcome: VoiceEngine.SynthOutcome): String {
        val b = outcome.bytes ?: return outcome.error.ifBlank { "no_audio" }
        return TtsPlayback.precheckCode(b, outcome.engine)
    }
}
