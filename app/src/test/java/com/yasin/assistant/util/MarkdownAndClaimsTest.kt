package com.yasin.assistant.util

import com.yasin.assistant.core.Claims
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.17: play/song routing, markdown strip, no fake success claims. */
class PlayRoutingTest {

    private fun titles(t: String): List<String> = IntentRouter.classify(t).filter { it.kind == IntentRouter.Kind.PLAY }.map { it.target }
    private fun plays(t: String): Int = IntentRouter.classify(t).count { it.kind == IntentRouter.Kind.PLAY }

    @Test
    fun banglishPlayCommandsRouteToPlay() {
        assertEquals(listOf("mithya chilo mithya"), titles("mithya chilo mithya song charo"))
        assertEquals(listOf("Shape of You"), titles("Shape of You play koro"))
        assertEquals(listOf("Kesariya"), titles("youtube e Kesariya bajao"))
        assertTrue(plays("song YouTube e charo") == 1)
        assertEquals(listOf(""), titles("gan chalao"))
        assertTrue(plays("play") == 1)
    }

    @Test
    fun banglaPlayCommandsRouteToPlay() {
        assertEquals(listOf("তুমি একা"), titles("ইউটিউবে তুমি একা গানটা চালাও"))
        assertTrue(plays("গানটা বাজাও") == 1)
        assertTrue(plays("শোনাও একটা গান") == 1)
    }

    @Test
    fun sendAndCallAreNeverPlay() {
        assertEquals(0, plays("Badsha ke song pathao"))
        assertEquals(0, plays("song ta WhatsApp e pathao"))
        assertTrue(IntentRouter.classify("Badsha ke msg dao").any { it.kind == IntentRouter.Kind.SEND })
        assertTrue(IntentRouter.classify("Badsha ke call dao").any { it.kind == IntentRouter.Kind.CALL })
        assertTrue(plays("ami aj shundor ekta gan shunlam") == 0)
    }

    @Test
    fun fillerWordsAreNotPartOfTheNameOrBody() {
        val tasks = IntentRouter.classify("achaa wp teh Badsha ke msg dao ami aschi")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertEquals("WhatsApp", tasks[0].app)
        assertEquals("Badsha", tasks[0].target)
        assertEquals("ami aschi", tasks[0].message)
        val t2 = IntentRouter.classify("oi sun dekho Badsha M ke likhe pathao ami aschi")
        assertEquals(1, t2.size)
        assertEquals("Badsha M", t2[0].target)
        assertEquals("ami aschi", t2[0].message)
    }

    @Test
    fun quotedTitleWins() {
        assertEquals(listOf("Tumi Robe Nirobe"), titles("play \"Tumi Robe Nirobe\" on youtube"))
    }

    @Test
    fun markdownIsStripped() {
        val inText = "## শিরোনাম\n**গুরুত্বপূর্ণ** কথা\n- প্রথম\n- দ্বিতীয়\n`code` আর __bold__"
        val out = Markdown.strip(inText)
        assertFalse(out.contains("**"))
        assertFalse(out.contains("##"))
        assertFalse(out.contains("`"))
        assertTrue(out.contains("গুরুত্বপূর্ণ কথা"))
        assertTrue(out.contains("• প্রথম"))
        assertTrue(out.contains("code আর bold"))
    }

    @Test
    fun fakePlayClaimIsBlockedWithoutVerifiedTool() {
        assertTrue(Claims.claimsPlayed("গানটা চালিয়ে দিয়েছি, বাজছে"))
        assertTrue(Claims.claimsPlayed("Now playing: Kesariya"))
        assertFalse(Claims.claimsPlayed("গানটা চালানো হয়নি, বাজছে না"))
        val guarded = Claims.guard("গানটা চালিয়ে দিয়েছি, বাজছে!", emptySet(), true)
        assertFalse(guarded.contains("বাজছে!"))
        assertTrue(guarded.contains("যাচাই"))
        // With real verification the reply goes through unchanged.
        assertEquals("গানটা চালিয়ে দিয়েছি, বাজছে!", Claims.guard("গানটা চালিয়ে দিয়েছি, বাজছে!", setOf("play"), true))
    }

    @Test
    fun verifiedTagsReadToolResult() {
        val tags = Claims.verifiedTags("phone_control", "YouTube ALL DONE\nplay: done (verified: Pause control is visible)\nlike: done (verified: the button is now Liked)")
        assertTrue("play" in tags && "like" in tags)
        val bad = Claims.verifiedTags("phone_control", "YouTube task FAILED at: play. The video did not start")
        assertFalse("play" in bad)
    }

    @Test
    fun fakeSentClaimIsBlocked() {
        assertTrue(Claims.claimsSent("Badsha কে মেসেজ পাঠিয়ে দিয়েছি"))
        assertFalse(Claims.claimsSent("মেসেজ পাঠানো যায়নি"))
        val g = Claims.guard("Badsha কে মেসেজ পাঠিয়ে দিয়েছি", emptySet(), true)
        assertTrue(g.contains("যাচাই"))
    }
}
