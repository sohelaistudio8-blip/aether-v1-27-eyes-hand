package com.yasin.assistant.util

import com.yasin.assistant.core.OfflineCommands
import com.yasin.assistant.net.TtsCodec
import com.yasin.assistant.net.VoiceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.20.7: old edge glow only, safe ad skip, real timeouts/Stop, voice cause text, name case. */
class Aether1207Test {

    private fun src(path: String): String {
        val rel = path.removePrefix("app/")
        val f = listOf(File(path), File(rel), File("../$path")).firstOrNull { it.exists() } ?: File(path)
        return f.readText()
    }

    @Test
    fun oldEdgeGlowOnly_noSideOrbOrStepPill() {
        val s = src("app/src/main/java/com/yasin/assistant/service/EdgeGlowService.kt")
        // Old rotating border is back.
        assertTrue(s.contains("SweepGradient"))
        assertTrue(s.contains("EdgeGlowView"))
        // 1.20.5 extras are gone.
        assertFalse(s.contains("OrbView"))
        assertFalse(s.contains("pulse ring"))
        assertFalse(s.contains("Bouncing working dots"))
        assertFalse(s.contains("step pill"))
        assertFalse(s.contains("orbX"))
        // AppViewModel no longer pushes status text into the overlay.
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertFalse(vm.contains("EdgeGlowService.updateStatus"))
    }

    @Test
    fun adSkipTapsOnlyRealSmallClickableSkipButton() {
        val s = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        assertTrue(s.contains("fun adButtonBox("))
        assertTrue(s.contains("width() > dm.widthPixels * 0.45f"))
        assertTrue(s.contains("if (r.width() > dm.widthPixels * 0.22f"))
        assertTrue(s.contains("Re-read the tree and prove a Skip button with the same box is still there."))
        assertTrue(s.contains("vc.tap(cx, cy)"))
        // Never falls back to clicking a random ad-body node: the old plain click(skip) path is gone.
        assertFalse(s.contains("if (skip != null && vc.click(skip))"))
    }

    @Test
    fun everyToolHasARealDeadlineAndOverallDeadline() {
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("private fun toolTimeoutMs(name: String): Long"))
        assertTrue(vm.contains("approvalWaitMs"))
        assertTrue(vm.contains("active >= toolTimeout"))
        assertTrue(vm.contains("overallDeadline = System.currentTimeMillis() + 180_000L"))
        assertTrue(vm.contains("if (com.yasin.assistant.util.RunControl.isStopped()) return"))
        assertEquals(9_000L, FlowPolicy.timeoutMs("phone_step"))
        assertEquals(8_000L, FlowPolicy.timeoutMs("some_unknown_step"))
        val acc = src("app/src/main/java/com/yasin/assistant/service/AssistantAccessibilityService.kt")
        assertTrue(acc.contains("RunControl.isStopped()) return \"\""))
        assertTrue(acc.contains("RunControl.isStopped()) return null"))
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        assertTrue(ua.contains("পেজে কিছু পড়া যাচ্ছে না"))
    }

    @Test
    fun voiceUnavailableNoticeShowsTheRealCause() {
        val bare = VoicePolicy.unavailableNotice("bn")
        assertTrue(bare.contains("Voice Unavailable"))
        val withCause = VoicePolicy.unavailableNotice("bn", "ElevenLabs HTTP 401 err=invalid_api_key; Gemini HTTP 404 no audio")
        assertTrue(withCause.contains("Voice Unavailable"))
        assertTrue(withCause.contains("কারণ / Cause:"))
        assertTrue(withCause.contains("ElevenLabs HTTP 401"))
        assertTrue(withCause.contains("Gemini HTTP 404"))
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("VoicePolicy.unavailableNotice(effectiveLang(), describeAttempts(lastVoiceFailure)"))
        // Text fallback stays; phone voice stays an explicit emergency switch only.
        assertTrue(vm.contains("localTtsBackup"))
    }

    @Test
    fun voiceModelsAndShapesAreTheDocumentedOnesAgain() {
        // 1.26.0: docs checked 2026-12-29 - 3.8 flash first, the invented 2.5-flash-tts removed.
        assertEquals("gemini-3.8-flash-tts", TtsCodec.GEMINI_TTS_MODEL)
        assertEquals("gemini-3.8-flash-lite-tts", TtsCodec.GEMINI_TTS_FALLBACK)
        assertEquals("gemini-3.8-flash-tts", VoiceEngine.GEMINI_TTS_MODELS.first())
        assertTrue(VoiceEngine.GEMINI_TTS_MODELS.contains("gemini-2.5-flash-preview-tts"))
        assertFalse(VoiceEngine.GEMINI_TTS_MODELS.contains("gemini-2.5-flash-tts"))
        assertEquals(listOf("eleven_multilingual_v2", "eleven_turbo_v2_5", "eleven_flash_v2_5"), VoiceEngine.ELEVEN_MODELS)
        assertEquals("eleven_v3", VoiceEngine.BANGLA_ELEVEN_MODELS.first())
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v4_turbo"))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v4"))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_multilingual_v2"))
    }

    @Test
    fun offlineTargetKeepsTheUsersOwnSpelling() {
        assertEquals("Badsha M", OfflineCommands.parse("Badsha M ke call dao")!!.target)
        assertEquals("Badsha", OfflineCommands.parse("whatsapp e Badsha ke: Kemon Acho pathao")!!.target)
        assertEquals("Kemon Acho", OfflineCommands.parse("whatsapp e Badsha ke: Kemon Acho pathao")!!.text)
        assertEquals("Rahim", OfflineCommands.parse("Rahim ke sms: Hi bhai")!!.target)
        assertEquals("01712345678", OfflineCommands.parse("call 01712345678")!!.target)
        // A lowercase name still works as typed.
        assertEquals("badsha", OfflineCommands.parse("call badsha")!!.target)
    }

    @Test
    fun versionIsAtLeast1207() {
        val f = listOf(File("build.gradle"), File("app/build.gradle")).firstOrNull { it.exists() }!!
        val text = f.readText()
        val vc = Regex("versionCode\\s+(\\d+)").find(text)!!.groupValues[1].toInt()
        val vn = Regex("versionName\\s+'([^']+)'").find(text)!!.groupValues[1]
        assertTrue(vc >= 47)
        assertTrue(vn.startsWith("1.20.") || vn.startsWith("1.21.") || vn.startsWith("1.22.") || vn.startsWith("1.23.") || vn.startsWith("1.24.") || vn.startsWith("1.25.") || vn.startsWith("1.26.") || vn.startsWith("1.27."))
    }
}
