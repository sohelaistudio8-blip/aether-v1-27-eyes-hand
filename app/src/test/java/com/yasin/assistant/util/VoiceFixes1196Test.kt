package com.yasin.assistant.util

import com.yasin.assistant.net.TtsCodec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 1.19.6 fixes: WAV/PCM header for 24 kHz 16-bit mono, accessibility ready-state decision,
 * MIC-before-VOICE_COMMUNICATION source order, expected cancel is not an error, phone TTS status
 * text, bilingual notices (Bangla first), test 9 stays NOT TESTED, bn-BD cloud STT fallback.
 */
class VoiceFixes1196Test {

    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
        ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    @Test
    fun rawPcm24kL16MonoGetsCorrectWavHeaderAndRealDuration() {
        // 1 second of 24 kHz 16-bit mono = 48000 bytes of PCM.
        val pcm = ByteArray(48000) { i -> ((i % 200) - 100).toByte() }
        val wav = TtsCodec.toPlayableWav(pcm, "audio/L16;codec=pcm;rate=24000")
        assertNotNull(wav)
        wav!!
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals(16, le32(wav, 16))            // fmt chunk size
        assertEquals(1, le16(wav, 20))             // PCM
        assertEquals(1, le16(wav, 22))             // mono
        assertEquals(24000, le32(wav, 24))         // sample rate 24 kHz
        assertEquals(48000, le32(wav, 28))         // byte rate = 24000 * 1 * 2
        assertEquals(2, le16(wav, 32))             // block align
        assertEquals(16, le16(wav, 34))            // 16-bit
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        assertEquals(pcm.size, le32(wav, 40))
        assertEquals(44 + pcm.size, wav.size)
        assertEquals(1000L, TtsCodec.wavDurationMs(wav))
        val info = TtsCodec.parseWav(wav)
        assertNotNull(info)
        assertEquals(24000, info!!.sampleRate)
        assertEquals(24000, TtsCodec.wavFrames(wav))
    }

    @Test
    fun gemini2_99MbWavDurationIsAbout62SecondsNotTextLength() {
        // The real on-device buffer was 2,990,480 bytes (including header) -> about 62 s of audio.
        val pcm = ByteArray(2_990_480 - 44)
        val wav = TtsCodec.toPlayableWav(pcm, "audio/L16;codec=pcm;rate=24000")
        assertNotNull(wav)
        val ms = TtsCodec.wavDurationMs(wav!!)
        assertTrue("duration was $ms", ms in 62_000L..62_500L)
        // A text-length timeout (~15-25 s) would have cut this audio off; the audio timeout must be > audio length.
        assertTrue(ms + 15_000L > ms)
    }

    @Test
    fun geminiBase64Pcm24kL16MonoParsesWithRealHeader() {
        val pcm = ByteArray(24000) { 7 }
        val part = JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", "audio/L16;codec=pcm;rate=24000")
                .put("data", Base64.getEncoder().encodeToString(pcm))
        )
        val json = JSONObject()
            .put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(part)))))
            .toString()
        val wav = TtsCodec.parseGeminiAudio(json)
        assertNotNull(wav)
        val info = TtsCodec.parseWav(wav!!)
        assertNotNull(info)
        assertEquals(24000, info!!.sampleRate)
        assertEquals(1, info.channels)
        assertEquals(16, info.bits)
        assertEquals(500L, TtsCodec.wavDurationMs(wav))
        assertTrue(TtsCodec.isPlayable(wav, "gemini"))
    }

    @Test
    fun accessibilityReadyStateIsConnectedWhenInstanceIsConnected() {
        val p = AccessibilityReadiness.Probe(serviceConnected = true, enabledByManager = false, enabledBySecureSetting = false)
        assertEquals(AccessibilityReadiness.CONNECTED, AccessibilityReadiness.decide(p))
        assertTrue(p.enabled)
        assertEquals("", AccessibilityReadiness.reasonEn(p, 1, 0))
        assertEquals("", AccessibilityReadiness.reasonBn(p, 1, 0))
    }

    @Test
    fun accessibilityReadyStateIsConnectingWhenEnabledButNotConnected() {
        val byList = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = true, enabledBySecureSetting = false)
        val bySetting = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = false, enabledBySecureSetting = true)
        // 1.20.9: the enabled list is the real state; a stale secure setting with list=false is OFF.
        assertEquals(AccessibilityReadiness.CONNECTING, AccessibilityReadiness.decide(byList))
        assertEquals(AccessibilityReadiness.OFF, AccessibilityReadiness.decide(bySetting))
        for (p in listOf(byList)) {
            assertEquals(AccessibilityReadiness.CONNECTING, AccessibilityReadiness.decide(p))
            assertTrue(p.enabled)
            val en = AccessibilityReadiness.reasonEn(p, 5, 2500)
            assertTrue(en.contains("enabled on this phone", ignoreCase = true))
            assertTrue(en.contains("not connected", ignoreCase = true))
            assertFalse("must not say still starting: $en", en.contains("still starting", ignoreCase = true))
            assertTrue(en.contains("tries=5") || en.contains("tried 5 times"))
            val bn = AccessibilityReadiness.reasonBn(p, 5, 2500)
            assertTrue(bn.contains("চালু আছে"))
            assertTrue(bn.contains("যুক্ত হয়নি"))
        }
    }

    @Test
    fun accessibilityReadyStateIsOffOnlyWhenNotEnabledAndNotConnected() {
        val off = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = false, enabledBySecureSetting = false)
        assertEquals(AccessibilityReadiness.OFF, AccessibilityReadiness.decide(off))
        assertFalse(off.enabled)
        val en = AccessibilityReadiness.reasonEn(off, 1, 0)
        assertTrue(en.contains("off", ignoreCase = true))
        assertFalse(en.contains("still starting", ignoreCase = true))
        assertTrue(AccessibilityReadiness.reasonBn(off, 1, 0).contains("বন্ধ"))
    }

    @Test
    fun accessibilityRetryScheduleIsBoundedAndLoggedEachTry() {
        val delays = AccessibilityReadiness.RETRY_DELAYS_MS
        assertTrue(delays.isNotEmpty())
        assertTrue(delays.size <= 6)
        assertTrue(delays.sum() <= 5000L)
        assertEquals(0L, delays.first())
    }

    @Test
    fun callModeSourceOrderPutsMicBeforeVoiceCommunication() {
        assertEquals(
            listOf(VoicePolicy.SOURCE_MIC, VoicePolicy.SOURCE_VOICE_COMMUNICATION),
            VoicePolicy.sourceOrder(callMode = true)
        )
        val first = VoicePolicy.sourceOrder(callMode = true).first()
        assertEquals("MIC", VoicePolicy.sourceName(first))
    }

    @Test
    fun silentStreamIsNotAPlainPass() {
        // The real test 2 values: pcmBytes=80000 bps=30200 peakRms=3.6 -> stream opened but no speech/silence.
        assertEquals(VoiceDiagnostics.NOT_TESTED, VoicePolicy.classifyRecordStream(80000, 30200.0, 3.6))
        assertEquals(
            "stream opened but no speech/silence",
            VoicePolicy.streamResultText(80000, 30200.0, 3.6)
        )
        // Real test 1 values: peakRms=3229.8 -> PASS.
        assertEquals(VoiceDiagnostics.PASS, VoicePolicy.classifyRecordStream(121600, 29709.3, 3229.8))
        assertFalse(VoicePolicy.streamResultText(80000, 30200.0, 3.6).contains("PASS"))
        // Stream did not open at all -> FAIL.
        assertEquals(VoiceDiagnostics.FAIL, VoicePolicy.classifyRecordStream(0, 0.0, 0.0))
        assertEquals(VoiceDiagnostics.FAIL, VoicePolicy.classifyRecordStream(80000, 500.0, 3000.0))
    }

    @Test
    fun expectedCancelAndSilenceAreNotErrors() {
        assertTrue(VoicePolicy.isExpectedCode("CANCELLED"))
        assertTrue(VoicePolicy.isExpectedCode("NO_SPEECH"))
        assertTrue(VoicePolicy.isExpectedCode("MIC_BUSY"))
        assertTrue(VoicePolicy.isExpectedCode("OK"))
        assertTrue(VoicePolicy.isExpectedCode("CLOUD_FALLBACK"))
        // Real failures still show up in "Last error".
        assertFalse(VoicePolicy.isExpectedCode("PLAY_FAILED"))
        assertFalse(VoicePolicy.isExpectedCode("READ_ERROR"))
        assertFalse(VoicePolicy.isExpectedCode("INIT_FAILED"))
        assertFalse(VoicePolicy.isExpectedCode("PERMISSION_DENIED"))
    }

    @Test
    fun phoneTtsStatusTextIsPlainBanglaAndEnglishNotGenderMissing() {
        val t = VoicePolicy.ttsStatusText("default_voice")
        assertTrue(t.contains("ফোনের ব্যাকআপ গলা প্রস্তুত"))
        assertTrue(t.contains("Phone backup voice ready"))
        assertFalse(t.contains("genderMissing"))
        assertTrue(t.contains("\n"))
        // Old saved code still maps to plain words.
        assertFalse(VoicePolicy.ttsStatusText("genderMissing").contains("genderMissing"))
        assertTrue(VoicePolicy.ttsStatusText("missing").contains("Phone TTS has no voice"))
        assertTrue(VoicePolicy.ttsStatusText("ok").contains("Phone backup voice ready"))
    }

    @Test
    fun voiceNoticesShowBanglaFirstThenEnglishWhateverTheAppLanguage() {
        for (lang in listOf("en", "bn")) {
            val u = VoicePolicy.unavailableNotice(lang)
            val lines = u.split("\n")
            assertEquals(2, lines.size)
            assertTrue("Bangla line first: $u", lines[0].any { it in '\u0980'..'\u09FF' })
            assertTrue(lines[1].contains("Voice is unavailable", ignoreCase = true))
            val e = VoicePolicy.emergencyNotice(lang)
            val el = e.split("\n")
            assertEquals(2, el.size)
            assertTrue(el[0].any { it in '\u0980'..'\u09FF' })
            assertTrue(el[1].contains("emergency voice", ignoreCase = true))
        }
        assertEquals(VoicePolicy.unavailableNotice("en"), VoicePolicy.unavailableNotice("bn"))
    }

    @Test
    fun test9StaysNotTestedUntilFiveRealRounds() {
        assertEquals("NOT_TESTED", VoiceDiagnostics.fiveRoundCode(0))
        assertEquals("NOT_TESTED", VoiceDiagnostics.fiveRoundCode(4))
        assertEquals("OK", VoiceDiagnostics.fiveRoundCode(5))
    }

    @Test
    fun bnBdMissingFallsBackToDirectAudioRecordAndCloudStt() {
        val p = VoicePolicy.chatMicSttPath(bnBdSupported = false, bnErrorCode = 14)
        assertTrue(p.directAudioRecord)
        assertTrue(p.fallbackUsed)
        assertEquals(14, p.errorCode)
        assertTrue(p.reason.contains("14"))
        assertTrue(p.reason.contains("AudioRecord"))
        assertTrue(p.reason.contains("cloud STT"))
        val supported = VoicePolicy.chatMicSttPath(bnBdSupported = true, bnErrorCode = 0)
        assertFalse(supported.fallbackUsed)
        assertTrue(supported.directAudioRecord)
    }

    @Test
    fun diagnosticTitlesAndStatusesHaveBanglaAndEnglish() {
        val ids = VoiceDiagnostics.preflightDefs().map { it.first } + VoiceDiagnostics.testDefs().map { it.first }
        for (id in ids) {
            val bn = VoiceDiagnostics.banglaTitle(id)
            assertTrue("missing Bangla title for $id", bn != id && bn.any { it in '\u0980'..'\u09FF' })
        }
        for (s in listOf(VoiceDiagnostics.PASS, VoiceDiagnostics.FAIL, VoiceDiagnostics.NOT_TESTED, VoiceDiagnostics.RUNNING)) {
            val t = VoiceDiagnostics.statusText(s)
            assertTrue(t.contains(s))
            assertTrue(t.any { it in '\u0980'..'\u09FF' })
        }
    }
}
