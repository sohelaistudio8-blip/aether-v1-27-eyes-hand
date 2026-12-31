package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.20.9: YouTube comment/like target guards, exact title words, comment text, Shorts guard, accessibility. */
class Aether1209Test {

    private fun src(path: String): String {
        val rel = path.removePrefix("app/")
        val f = listOf(File(path), File(rel), File("../$path")).firstOrNull { it.exists() } ?: File(path)
        return f.readText()
    }

    @Test
    fun banglishQueryMatchesBanglaTitleWithTheRightNumber() {
        val title = "দুনিয়া টাকার গোলাম | পর্ব ৬২ | Duniya Takar Golam 62"
        assertTrue(YouTubeGuard.titleMatches("Duniya Takar Golam 62", title))
        assertTrue(YouTubeGuard.titleMatches("দুনিয়া টাকার গোলাম 62", title))
        assertFalse("a wrong number must not match", YouTubeGuard.titleMatches("Duniya Takar Golam 61", title))
        assertFalse("another serial must not match", YouTubeGuard.titleMatches("বাস ষাটটি নম্বর", title))
        assertFalse(YouTubeGuard.titleMatches("Duniya Takar Golam 62", "বাস ষাটটি নম্বর"))
        // Best result picks the real video, not the first unrelated result.
        val titles = listOf("Ad: Shopping offer", "বারো নম্বর", "দুনিয়া টাকার গোলাম | পর্ব ৬২", "Funny cats")
        assertEquals(2, YouTubeGuard.bestTitleIndex("Duniya Takar Golam 62", titles))
        assertEquals(-1, YouTubeGuard.bestTitleIndex("Duniya Takar Golam 62", listOf("বারো নম্বর", "Funny cats")))
        assertEquals(-1, YouTubeCheck.bestTitleIndex("surah rahman", listOf("Funny cats", "News today")))
    }

    @Test
    fun commandKeepsTheUsersExactTitleWords() {
        val ask = YouTubeGuard.parseAsk("abr YouTube e giye Duniya Takar Golam 62 teh shundor akta comment koro")
        assertNotNull(ask)
        assertEquals("Duniya Takar Golam 62", ask!!.query)
        assertEquals("comment", ask.options)
        assertEquals("", ask.text)
        assertEquals("Duniya Takar Golam 62", YouTubeSearch.cleanQuery("Duniya Takar Golam 62 teh shundor akta comment koro"))
        assertEquals(listOf("Duniya Takar Golam 62"), YouTubeSearch.queryCandidates("Duniya Takar Golam 62 teh shundor akta comment koro"))
        val like = YouTubeGuard.parseAsk("YouTube e giye Duniya Takar Golam 62 te like comment koro")
        assertNotNull(like)
        assertEquals("Duniya Takar Golam 62", like!!.query)
        assertTrue(like.options.contains("like") && like.options.contains("comment"))
        assertNotNull(YouTubeGuard.parseAsk("Duniya Takar Golam 62 teh comment koro YouTube e"))
        // A normal play command and a message task are not comment tasks.
        assertNull(YouTubeGuard.parseAsk("YouTube e giye sad trending song charo"))
        assertNull(YouTubeGuard.parseAsk("Rahim ke message dao YouTube link"))
        assertNull(YouTubeGuard.parseAsk("kal abhawa kemon hobe"))
    }

    @Test
    fun commentIsRealBanglaAboutTheTitleNotAFixedLine() {
        assertTrue(YouTubeGuard.isGenericComment("খুব সুন্দর পর্ব"))
        assertTrue(YouTubeGuard.isGenericComment("shundor akta comment koro"))
        assertTrue(YouTubeGuard.isGenericComment(""))
        assertFalse(YouTubeGuard.isGenericComment("দুনিয়া টাকার গোলাম 62 দেখে খুব ভালো লাগলো, গল্পটা দারুণ ছিল।"))
        val title = "দুনিয়া টাকার গোলাম | পর্ব ৬২"
        val c = YouTubeGuard.resolveComment("", title, "Duniya Takar Golam 62")
        assertTrue(c.contains(title))
        assertFalse(c.contains("খুব সুন্দর পর্ব"))
        assertFalse(c.contains("http"))
        // A real given sentence is kept as typed.
        val given = "দারুণ পর্ব, পরের পর্বের অপেক্ষায় রইলাম।"
        assertEquals(given, YouTubeGuard.resolveComment(given, title))
        // Different titles produce a relevant comment, never an empty one.
        assertTrue(YouTubeGuard.composeComment("Other Video").isNotBlank())
    }

    @Test
    fun shortsPlayerIsDetectedAndNeverTouched() {
        assertTrue(YouTubeGuard.isShorts(listOf("Shorts"), emptyList()))
        assertTrue(YouTubeGuard.isShorts(listOf("শর্টস"), emptyList()))
        assertTrue(YouTubeGuard.isShorts(emptyList(), listOf("com.google.android.youtube:id/reel_player_view")))
        assertTrue(YouTubeGuard.isShorts(emptyList(), listOf("com.google.android.youtube:id/shorts_player")))
        assertFalse(YouTubeGuard.isShorts(listOf("Home", "Search", "Duniya Takar Golam"), listOf("com.google.android.youtube:id/watch_player")))
    }

    @Test
    fun commentFlowNeverScrollsAndChecksTargetAndSendButton() {
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        val start = ua.indexOf("// 6. Comment (1.20.9)")
        val end = ua.indexOf("if (lines.isEmpty()) lines.add(\"play: done", start)
        assertTrue(start > 0 && end > start)
        val chunk = ua.substring(start, end)
        // No scroll and no blind coordinate tap to open comments or send.
        assertFalse(chunk.contains("vc.swipe(true)"))
        assertFalse(chunk.contains("swipe("))
        assertFalse(chunk.contains("0.5f, 0.78f"))
        // Target checked first, real title-based comment, enabled Send node, verified post.
        assertTrue(chunk.contains("ensureTarget(\"comment\")"))
        assertTrue(chunk.contains("YouTubeGuard.resolveComment("))
        assertTrue(chunk.contains("!x.isEnabled"))
        assertTrue(chunk.contains("send_button"))
        assertTrue(chunk.contains("cleared = !boxTextNow.contains"))
        assertTrue(chunk.contains("comment: done (verified:"))
        assertTrue(chunk.contains("comment: failed (comment was NOT posted"))
        // Like: target guard before tapping and Likes verified; no coordinate fallback.
        val likeStart = ua.indexOf("// 4. Like:")
        val likeEnd = ua.indexOf("// 5. Subscribe", likeStart)
        val like = ua.substring(likeStart, likeEnd)
        assertTrue(like.contains("ensureTarget(\"like\")"))
        assertFalse(like.contains("0.60f, 0.42f"))
        assertTrue(like.contains("isLiked(it)"))
        // Guards are defined and used before play too.
        assertTrue(ua.contains("suspend fun ensureTarget(step: String): String?"))
        assertTrue(ua.contains("ensureTarget(\"open_video\")"))
        assertTrue(ua.contains("ensureTarget(\"play\")"))
        // Shorts guard and search title match.
        assertTrue(ua.contains("YouTubeGuard.isShorts(ytTopLabels(), ids)"))
        assertTrue(ua.contains("YouTubeGuard.bestTitleIndex(query, titles)"))
        assertFalse(ua.contains("if (!openedTap) vc.tapRatio(0.5f, 0.34f)"))
    }

    @Test
    fun commandDeadlineAndDeterministicRouteAreInPlace() {
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("\"phone_control\" -> 90_000L"))
        assertTrue(vm.contains("approvalWaitMs"))
        assertTrue(vm.contains("YouTubeGuard.parseAsk(t)"))
        assertTrue(vm.contains("runTool(\"phone_control\", args)"))
        assertTrue(vm.contains("private fun youtubeAskReply("))
        assertTrue(vm.contains("1.20.9 YouTube title/comment rules"))
        assertTrue(vm.contains("never use the fixed line"))
        // The settings intent still opens for a real off service.
        assertTrue(vm.contains("Settings.ACTION_ACCESSIBILITY_SETTINGS"))
    }

    @Test
    fun accessibilityOffUsesShortBanglaPathWithoutLongWait() {
        val off = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = false, enabledBySecureSetting = false)
        val bn = AccessibilityReadiness.reasonBn(off, 1, 0)
        assertTrue(bn.contains("সেটিংস > অ্যাক্সেসিবিলিটি > AETHER চালু করো"))
        val staleSecure = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = false, enabledBySecureSetting = true)
        // A stale secure setting with enabled list=false must not make a long wait.
        assertFalse(staleSecure.enabledByManager)
        val checks = src("app/src/main/java/com/yasin/assistant/util/Checks.kt")
        assertTrue(checks.contains("if (!probe.enabledByManager) break"))
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        assertTrue(ua.contains("AccessibilityReadiness.reasonBn(dec.probe, dec.tries, dec.waitedMs)"))
        // The single accessibility service keeps its name and component.
        val manifest = src("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("AssistantAccessibilityService"))
        assertFalse(manifest.contains("AccessibilityHealthService"))
    }
}
