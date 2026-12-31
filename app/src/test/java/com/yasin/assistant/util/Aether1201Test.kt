package com.yasin.assistant.util

import com.yasin.assistant.core.ActionGuard
import com.yasin.assistant.core.ExcuseGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.20.1: WhatsApp clear/robust typing rule, YouTube query cleaning + submit fallbacks, voice switch, complaints. */
class Aether1201Test {

    @Test
    fun messageBoxMustHoldOnlyTheNewTextOnce() {
        // Clean box with exactly the message passes.
        assertTrue(SendControl.boxExactlyHasMessage("hello bro", "hello bro", ""))
        assertTrue(SendControl.boxExactlyHasMessage("  hello   bro ", "hello bro", "old draft"))
        // Old draft still mixed with the new text fails (the real 1.20.0 failure).
        assertFalse(SendControl.boxExactlyHasMessage("old draft hello bro", "hello bro", "old draft"))
        // Same message typed twice fails (no double text).
        assertFalse(SendControl.boxExactlyHasMessage("hello bro hello bro", "hello bro", "old draft"))
        // Empty box or only the old draft fails.
        assertFalse(SendControl.boxExactlyHasMessage("", "hello bro", "old draft"))
        assertFalse(SendControl.boxExactlyHasMessage("old draft", "hello bro", "old draft"))
        // The same text as an old draft is allowed (it becomes the message).
        assertTrue(SendControl.boxExactlyHasMessage("hello bro", "hello bro", "hello bro"))
    }

    @Test
    fun youtubeQueryDropsCommandWordsAndBuildsRetries() {
        assertEquals("sad trending", YouTubeSearch.cleanQuery("YouTube khule akta sad trending song charo"))
        assertEquals("sad trending", YouTubeSearch.cleanQuery("youtube kholo ekta sad trending gan dao"))
        assertEquals("Shape of You", YouTubeSearch.cleanQuery("play Shape of You on youtube"))
        assertEquals("Tumi Robe Nirobe", YouTubeSearch.cleanQuery("play \"Tumi Robe Nirobe\" on youtube"))
        // The real failure sentence routes through IntentRouter to the clean title.
        val tasks = IntentRouter.classify("YouTube khule akta sad trending song charo")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.PLAY, tasks[0].kind)
        assertEquals("sad trending", tasks[0].target)
        // 1.20.9: candidates keep only the user's own title words (no invented suffix or 2-word cut).
        val c = YouTubeSearch.queryCandidates("YouTube khule akta sad trending song charo")
        assertTrue(c.isNotEmpty())
        assertEquals("sad trending", c.first())
        assertTrue(c.size in 1..3)
        assertTrue(c.distinct().size == c.size)
        assertEquals(listOf("Duniya Takar Golam 62"), YouTubeSearch.queryCandidates("Duniya Takar Golam 62"))
        // A title with a real media word keeps its meaning.
        assertEquals("sad song", YouTubeSearch.cleanQuery("sad song charo"))
    }

    @Test
    fun complaintAndCapabilityTalkIsNotATaskNorAName() {
        // The real 20:27 sentence.
        assertTrue(IntentRouter.isComplaint("to msg to pathate parco nh"))
        assertTrue(IntentRouter.isComplaint("tumi ki msg pathate paro na?"))
        assertTrue(IntentRouter.isComplaint("তুমি মেসেজ পাঠাতে পারো না"))
        assertTrue(IntentRouter.isComplaint("এটা হয় না"))
        assertFalse(IntentRouter.isComplaint("Badsha M ke WhatsApp e msg dao ami aschi"))
        assertFalse(IntentRouter.isComplaint("YouTube khule akta sad trending song charo"))
        // Complaint sentences never become send/call/play tasks.
        assertTrue(IntentRouter.classify("to msg to pathate parco nh").isEmpty())
        assertTrue(IntentRouter.classify("tumi ki msg pathate paro na?").isEmpty())
        assertTrue(IntentRouter.classify("তুমি মেসেজ পাঠাতে পারো না").isEmpty())
        // A real command still routes as usual.
        assertEquals(IntentRouter.Kind.SEND, IntentRouter.classify("Badsha ke msg dao ami aschi")[0].kind)
        // A complaint sentence is never used as a chat/contact name.
        assertTrue(IntentRouter.looksLikeFakeTarget("pathate parco nh"))
        assertTrue(IntentRouter.looksLikeFakeTarget("তার পারো না"))
        assertFalse(IntentRouter.looksLikeFakeTarget("Badsha M"))
        assertFalse(IntentRouter.looksLikeFakeTarget("Rahim"))
    }

    @Test
    fun phoneBackupVoiceIsOffByDefaultAndShowsVoiceUnavailable() {
        // 1.20.1 owner rule: the phone emergency voice must not turn on by itself.
        assertFalse(VoicePolicy.LOCAL_BACKUP_DEFAULT)
        val u = VoicePolicy.unavailableNotice("bn")
        assertTrue(u.contains("Voice Unavailable"))
        assertTrue(u.contains("Voice is unavailable", ignoreCase = true))
        assertEquals(2, u.split("\n").size)
        // Emergency notice still exists only for the explicit switch-on path.
        assertTrue(VoicePolicy.emergencyNotice("bn").contains("emergency voice", ignoreCase = true))
    }

    @Test
    fun phoneLoopPromptTellsTheModelToSeeThinkDoVerify() {
        val p = LiveFlow.shortPrompt("bn")
        assertTrue(p.contains("read the screen first"))
        assertTrue(p.contains("check the screen after each step"))
        assertTrue(p.contains("try another way"))
        assertTrue(p.contains("not a task"))
        // Existing fast-path rules stay intact.
        assertFalse(LiveFlow.isSimpleChat("YouTube khule akta sad trending song charo"))
        assertTrue(LiveFlow.isSimpleChat("হ্যালো"))
    }

    @Test
    fun oldSafetyAndConfirmationRulesRemainIntact() {
        // Outbound and destructive actions still confirm.
        assertTrue(ActionGuard.needsConfirmation("send_whatsapp", mapOf("target" to "x", "message" to "y")))
        assertTrue(ActionGuard.needsConfirmation("device_control", mapOf("action" to "send_sms")))
        assertTrue(ActionGuard.needsConfirmation("workspace", mapOf("action" to "delete")))
        // Strict tools still reject unknown arguments.
        assertFalse(ActionGuard.validate("open_app", mapOf("app" to "youtube", "sudo" to "yes")).ok)
        // Failure reports still show tool, step and English error.
        val f = ExcuseGuard.parseFailure("universal_message", "Error: the message text did not appear cleanly in the WhatsApp message box (old text left: yes). Nothing was sent. Screen: x FAILED at: type_message (set_text_empty, set_text)")
        assertTrue(f != null)
        assertEquals("type_message", f!!.step)
        assertTrue(ExcuseGuard.report(f).contains("English:"))
    }
}
