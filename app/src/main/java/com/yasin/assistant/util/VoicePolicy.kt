package com.yasin.assistant.util

import com.yasin.assistant.net.VoiceEngine

/**
 * 1.19.5: pure voice policy rules: TTS fallback order, male/female voice choice, AudioRecord source
 * fallback, and the future natural Bengali female provider slot. No Android classes.
 *
 * TTS order (owner rule): ElevenLabs Swati S -> Gemini TTS -> phone TTS emergency backup.
 * Microsoft Edge TTS is disabled because it needs a hardcoded service token (audit item D8).
 */
object VoicePolicy {
    enum class Engine(val id: String, val label: String) {
        ELEVENLABS("elevenlabs", "ElevenLabs"),
        GEMINI("gemini", "Gemini TTS"),
        EDGE("edge", "Microsoft Edge TTS (disabled)"),
        PHONE("local", "Phone TTS (emergency backup)")
    }

    /** Edge TTS cannot work without a hardcoded service token. The token was removed, so the engine is off. */
    const val EDGE_ENABLED = false

    /** 1.20.1: phone emergency voice is OFF by default. Yasin turns it on in Settings if he wants it. */
    const val LOCAL_BACKUP_DEFAULT = false

    /**
     * Build the ordered engine plan. Premium engines come first (chosen engine first), then the
     * phone voice only when the user left the emergency backup switch on. Edge is never added.
     */
    fun chain(
        preferGemini: Boolean,
        hasElevenKey: Boolean,
        hasGeminiKey: Boolean,
        localBackupOn: Boolean,
        edgeEnabled: Boolean = EDGE_ENABLED
    ): List<Engine> {
        val out = ArrayList<Engine>()
        val premium = if (preferGemini) listOf(Engine.GEMINI, Engine.ELEVENLABS) else listOf(Engine.ELEVENLABS, Engine.GEMINI)
        for (e in premium) {
            if (e == Engine.ELEVENLABS && hasElevenKey) out.add(e)
            if (e == Engine.GEMINI && hasGeminiKey) out.add(e)
        }
        if (edgeEnabled) out.add(Engine.EDGE)
        if (localBackupOn) out.add(Engine.PHONE)
        return out
    }

    fun isPremium(e: Engine): Boolean = e == Engine.ELEVENLABS || e == Engine.GEMINI

    fun isRobotic(e: Engine): Boolean = e == Engine.PHONE

    /** 1.19.6: every voice notice is ALWAYS Bangla first, English second (owner rule), whatever the app language. */
    /**
     * 1.20.7: the notice carries the REAL cause (HTTP code / error text) in chat text, so the
     * reason can be read from the phone without opening the Voice log.
     */
    @Suppress("UNUSED_PARAMETER")
    fun unavailableNotice(lang: String, reasons: String = ""): String {
        val base = "গলা এখন পাওয়া যাচ্ছে না (ElevenLabs আর Gemini কাজ করেনি)। লেখা উত্তরটি দেখুন। আসল কারণ ভয়েস লগে আছে।\n" +
            "Voice Unavailable — Voice is unavailable (ElevenLabs and Gemini failed). Read the text reply. The real cause is in the Voice log."
        val r = reasons.replace(Regex("\\s+"), " ").trim().take(300)
        return if (r.isEmpty()) base else base + "\nকারণ / Cause: " + r
    }

    @Suppress("UNUSED_PARAMETER")
    fun emergencyNotice(lang: String): String =
        "প্রিমিয়াম গলা কাজ করেনি। ফোনের ইমার্জেন্সি ভয়েস ব্যবহার করা হলো।\n" +
            "Premium voice failed. Using the phone's emergency voice."

    fun edgeDisabledNotice(): String =
        "Edge TTS is disabled: it requires a hardcoded service token. The token was removed for security."

    /** ElevenLabs Swati S is the primary voice; male switch uses the male voice. */
    fun defaultElevenVoiceFor(gender: String): String =
        if (gender == "male") VoiceEngine.MALE_ELEVEN_VOICE else VoiceEngine.DEFAULT_ELEVEN_VOICE

    private val femaleDefaults = setOf(
        "", VoiceEngine.DEFAULT_ELEVEN_VOICE, VoiceEngine.SWATI_ENGAGING, VoiceEngine.ALT_ELEVEN_VOICE,
        VoiceEngine.MALE_ELEVEN_VOICE, VoiceEngine.MALE_ELEVEN_VOICE_OLD, VoiceEngine.ADAM_ELEVEN_VOICE
    )

    /**
     * Resolve the ElevenLabs voice id for the current gender setting.
     * The male switch overrides a female default; a real custom voice id is kept.
     */
    fun resolveElevenVoice(gender: String, selectedId: String): String {
        val id = selectedId.trim()
        if (gender == "male") {
            return if (id.isEmpty() || id in femaleDefaults) VoiceEngine.MALE_ELEVEN_VOICE else id
        }
        if (gender == "female" || gender == "default") {
            return if (id.isEmpty() || id == VoiceEngine.MALE_ELEVEN_VOICE) VoiceEngine.DEFAULT_ELEVEN_VOICE else id
        }
        return id.ifEmpty { VoiceEngine.DEFAULT_ELEVEN_VOICE }
    }

    /** Gemini TTS voice for the gender switch (Kore is the female default, Puck the male voice). */
    fun resolveGeminiVoice(gender: String, saved: String): String =
        if (gender == "male") "Puck" else saved.trim().ifEmpty { "Kore" }

    /** MediaRecorder.AudioSource values used by the recorder (kept here so tests need no Android). */
    const val SOURCE_MIC = 1
    const val SOURCE_VOICE_COMMUNICATION = 7

    /**
     * 1.19.6: MIC first in call mode too. On the Vivo Y03t (Android 14) VOICE_COMMUNICATION was almost
     * silent (peakRms 3.6) while MIC had real speech (peakRms 3229.8). VOICE_COMMUNICATION is the fallback.
     */
    fun sourceOrder(callMode: Boolean): List<Int> =
        if (callMode) listOf(SOURCE_MIC, SOURCE_VOICE_COMMUNICATION) else listOf(SOURCE_MIC)

    /** 1.19.6: a recording that opened but has almost no signal is not a plain PASS. */
    const val SILENT_STREAM_PEAK_RMS = 50.0

    fun classifyRecordStream(pcmBytes: Int, bps: Double, peakRms: Double): String = when {
        pcmBytes <= 0 || bps !in 18000.0..48000.0 -> VoiceDiagnostics.FAIL
        peakRms < SILENT_STREAM_PEAK_RMS -> VoiceDiagnostics.NOT_TESTED
        else -> VoiceDiagnostics.PASS
    }

    fun streamResultText(pcmBytes: Int, bps: Double, peakRms: Double): String =
        if (pcmBytes > 0 && peakRms < SILENT_STREAM_PEAK_RMS) "stream opened but no speech/silence"
        else if (pcmBytes <= 0 || bps !in 18000.0..48000.0) "stream did not open at a normal rate"
        else "stream opened with signal"

    /** 1.19.6: phone TTS state in plain words (Bangla + English) instead of raw codes like genderMissing. */
    fun ttsStatusText(status: String): String = when (status) {
        "ok" -> "ফোনের ব্যাকআপ গলা প্রস্তুত (নির্বাচিত গলার ভয়েস পাওয়া গেছে)\nPhone backup voice ready (selected-gender voice found)"
        "default_voice", "genderMissing" ->
            "ফোনের ব্যাকআপ গলা প্রস্তুত (সাধারণ ভয়েস; আলাদা পুরুষ/মহিলা ভয়েস পাওয়া যায়নি)\nPhone backup voice ready (default voice; no separate male/female phone voice found)"
        "missing" -> "ফোনের TTS-এ এই ভাষার ভয়েস নেই\nPhone TTS has no voice for this language"
        "init_failed" -> "ফোনের TTS চালু হয়নি\nPhone TTS did not start"
        "" -> "ফোনের TTS এখনো প্রস্তুত হয়নি\nPhone TTS not ready yet"
        else -> status
    }

    /** Expected outcomes that must never be shown as "Last error" (e.g. a deliberate cancel or silence). */
    fun isExpectedCode(code: String): Boolean {
        val c = code.trim()
        return c.isBlank() || c == "OK" || c == "-" || c == "CONTINUE" || c == "IGNORED_NOT_LISTENING" ||
            c == "CANCELLED" || c == "STOPPED" || c == "NO_SPEECH" || c == "MIC_BUSY" || c == "NOT_TESTED" ||
            c == "CLOUD_FALLBACK" || c.startsWith("RETRY_")
    }

    /**
     * 1.19.6: chat mic speech-to-text path. Chat always uses direct AudioRecord + cloud STT (the same
     * path as live call). When the phone recognizer has no bn-BD (RecognitionSupport error 14), this
     * fallback is used on purpose and the real error is logged.
     */
    data class SttPath(val directAudioRecord: Boolean, val fallbackUsed: Boolean, val errorCode: Int, val reason: String)

    fun chatMicSttPath(bnBdSupported: Boolean?, bnErrorCode: Int): SttPath {
        if (bnBdSupported == true) {
            return SttPath(true, false, 0, "phone recognizer has bn-BD; chat still uses direct AudioRecord + cloud STT")
        }
        val err = if (bnErrorCode != 0) bnErrorCode else 14
        return SttPath(
            true, true, err,
            "phone recognizer bn-BD not available (RecognitionSupport error=$err); using direct AudioRecord + cloud STT (same path as live call)"
        )
    }

    fun sourceName(source: Int): String = when (source) {
        SOURCE_MIC -> "MIC"
        SOURCE_VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
        else -> "SOURCE_$source"
    }

    fun shouldFallbackSource(source: Int, initialized: Boolean): Boolean =
        !initialized && source != SOURCE_MIC

    data class EngineAttempt(val engine: Engine, val ok: Boolean, val http: Int = 0, val bytes: Int = 0, val error: String = "")

    /** Pure fallback simulator: returns the first engine whose attempt succeeds, or null. */
    fun firstWorking(plan: List<Engine>, tryEngine: (Engine) -> EngineAttempt): EngineAttempt? {
        for (e in plan) {
            val r = tryEngine(e)
            if (r.ok) return r
        }
        return null
    }

    /** One natural-voice provider entry. A new natural Bengali female provider can be registered later. */
    data class ProviderSlot(
        val id: String,
        val label: String,
        val natural: Boolean,
        val needsKey: String,
        val enabled: Boolean,
        val note: String
    )

    val FUTURE_NATURAL_BN_FEMALE = ProviderSlot(
        id = "future_natural_bn_female",
        label = "Future natural Bengali female voice",
        natural = true,
        needsKey = "",
        enabled = false,
        note = "Add a provider adapter, audition a sample, then enable it here."
    )

    fun naturalProviders(): List<ProviderSlot> = listOf(
        ProviderSlot("elevenlabs_swati_s", "ElevenLabs Swati S", true, "ElevenLabs key", true, "Primary voice"),
        ProviderSlot("gemini_kore", "Gemini TTS (Kore)", true, "Gemini key", true, "Secondary voice"),
        FUTURE_NATURAL_BN_FEMALE
    )

    /** Steps for auditioning any candidate natural voice before enabling it as AETHER's voice. */
    fun auditionChecklist(): List<String> = listOf(
        "Add the provider adapter behind the same synthChain interface.",
        "Synthesize a short Bangla sample with the candidate voice.",
        "Play the sample on this phone and confirm real sound came out.",
        "Check the Voice log line: engine, model, HTTP status, bytes and play=yes.",
        "Only then make it the active voice; keep ElevenLabs Swati S as primary."
    )
}
