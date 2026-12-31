package com.yasin.assistant.util

/**
 * 1.19.5: voice diagnostic result model.
 * Every row says where the result came from: "code-test (mock)" or "on-device".
 * A mock PASS is never a device PASS. Device rows start as NOT TESTED and only change when the
 * owner runs them on the phone.
 */
data class VoiceDiagCheck(
    val id: String,
    val title: String,
    val status: String,
    val source: String,
    val detail: String = "",
    val errorCode: String = "",
    val at: Long = 0L
)

object VoiceDiagnostics {
    const val PASS = "PASS"
    const val FAIL = "FAIL"
    const val NOT_TESTED = "NOT TESTED"
    const val RUNNING = "RUNNING"

    const val SOURCE_DEVICE = "on-device"
    const val SOURCE_MOCK = "code-test (mock)"

    /** The 10 requested diagnostic tests, in the requested order. */
    fun testDefs(): List<Pair<String, String>> = listOf(
        "t01" to "1. Standalone microphone recording (AudioRecord PCM)",
        "t02" to "2. Live-call AudioRecord (VOICE_COMMUNICATION / MIC)",
        "t03" to "3. Speech-to-text (recorded WAV -> text)",
        "t04" to "4. Android recognition service + bn-BD availability",
        "t05" to "5. Audio focus and audio session",
        "t06" to "6. Voice activity detection and silence detection",
        "t07" to "7. AI request/response pipeline",
        "t08" to "8. TTS generation and actual playback",
        "t09" to "9. Five-round continuous conversation",
        "t10" to "10. Lifecycle and network stress"
    )

    /** Status checks shown above the 10 tests. */
    fun preflightDefs(): List<Pair<String, String>> = listOf(
        "p01" to "Microphone permission (RECORD_AUDIO)",
        "p02" to "AudioRecord status",
        "p03" to "Speech recognition service",
        "p04" to "Bengali language (bn-BD) availability",
        "p05" to "Audio focus status",
        "p06" to "TTS provider status",
        "p07" to "Network status",
        "p08" to "Last error and error code",
        "p09" to "Voice pipeline status"
    )

    fun initialDeviceChecks(): List<VoiceDiagCheck> =
        (preflightDefs() + testDefs()).map { (id, title) -> VoiceDiagCheck(id, title, NOT_TESTED, SOURCE_DEVICE) }

    /** 1.19.6: short Bangla title for every check, shown above the English title (Bangla first). */
    fun banglaTitle(id: String): String = when (id) {
        "p01" -> "১. মাইক্রোফোনের অনুমতি"
        "p02" -> "২. অডিও রেকর্ডারের অবস্থা"
        "p03" -> "৩. কথা চেনার সেবা"
        "p04" -> "৪. বাংলা (bn-BD) ভাষা আছে কি না"
        "p05" -> "৫. অডিও ফোকাসের অবস্থা"
        "p06" -> "৬. গলার ভয়েসের অবস্থা"
        "p07" -> "৭. ইন্টারনেটের অবস্থা"
        "p08" -> "৮. শেষ সমস্যা আর কোড"
        "p09" -> "৯. ভয়েস পাইপলাইনের অবস্থা"
        "t01" -> "১. একা মাইক রেকর্ডিং (AudioRecord PCM)"
        "t02" -> "২. লাইভ কলের রেকর্ডিং (MIC / VOICE_COMMUNICATION)"
        "t03" -> "৩. কথা থেকে লেখা (রেকর্ড করা WAV → লেখা)"
        "t04" -> "৪. ফোনের কথা চেনার সেবা + বাংলা ভাষা"
        "t05" -> "৫. অডিও ফোকাস আর অডিও সেশন"
        "t06" -> "৬. কথা আর চুপ থাকা চেনা"
        "t07" -> "৭. এআই অনুরোধ আর উত্তর"
        "t08" -> "৮. গলা বানানো আর ফোনে সত্যিই বাজানো"
        "t09" -> "৯. টানা পাঁচ রাউন্ড কথা"
        "t10" -> "১০. জীবনচক্র আর নেটওয়ার্ক চাপ"
        else -> id
    }

    /** 1.19.6: test 9 stays NOT TESTED until the owner really speaks 5 live-call rounds. */
    fun fiveRoundCode(completedRounds: Int): String = if (completedRounds >= 5) "OK" else "NOT_TESTED"

    /** 1.19.6: status word in Bangla + English so the owner understands it at a glance. */
    fun statusText(status: String): String = when (status) {
        PASS -> "PASS / পাস"
        FAIL -> "FAIL / ব্যর্থ"
        NOT_TESTED -> "NOT TESTED / পরীক্ষা হয়নি"
        RUNNING -> "RUNNING / চলছে"
        else -> status
    }

    /**
     * Code-test row statuses. These come from the JVM unit tests in this build (mock PCM, mock AI,
     * mock TTS); they are NOT proof that anything works on the Vivo Y03t.
     */
    fun mockChecks(): List<VoiceDiagCheck> = listOf(
        VoiceDiagCheck("t01", "1. Mock audio: RMS, WAV framing, bytes per second", PASS, SOURCE_MOCK, "VoiceVadTest / VoicePipelineTest (JVM only)"),
        VoiceDiagCheck("t02", "2. Recorder source fallback decision (VOICE_COMMUNICATION -> MIC)", PASS, SOURCE_MOCK, "VoicePolicyTest (JVM only)"),
        VoiceDiagCheck("t03", "3. Mock WAV -> STT -> text hand-off", PASS, SOURCE_MOCK, "VoicePipelineTest with fake transcript (JVM only)"),
        VoiceDiagCheck("t04", "4. Recognition service + bn-BD", NOT_TESTED, SOURCE_MOCK, "Device API only; no computer test possible"),
        VoiceDiagCheck("t05", "5. Audio focus / call-mode session rules", PASS, SOURCE_MOCK, "VoicePolicyTest source/call-mode rules (JVM only)"),
        VoiceDiagCheck("t06", "6. VAD speech/silence decision", PASS, SOURCE_MOCK, "VoiceVadTest with mock PCM (JVM only)"),
        VoiceDiagCheck("t07", "7. Mock AI reply pipeline", PASS, SOURCE_MOCK, "VoicePipelineTest fake AI reply (JVM only)"),
        VoiceDiagCheck("t08", "8. TTS fallback order and phone-off decision", PASS, SOURCE_MOCK, "VoicePolicyTest fallback order (JVM only)"),
        VoiceDiagCheck("t09", "9. Five-round loop state machine", PASS, SOURCE_MOCK, "VoicePipelineTest five rounds (JVM only)"),
        VoiceDiagCheck("t10", "10. Error, retry and stop lifecycle", PASS, SOURCE_MOCK, "VoicePipelineTest error/retry/stop (JVM only)")
    )
}
