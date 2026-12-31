package com.yasin.assistant.util

import com.yasin.assistant.core.Claims
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.18: wait/retry/timeout/chunk/bitmap/keyboard/missed-work pure logic. */
class FlowPolicyTest {

    @Test
    fun adaptiveWaitIsBounded() {
        assertEquals(1, FlowPolicy.pollsFor(40, 80))
        assertEquals(10, FlowPolicy.pollsFor(800, 80))
        assertTrue(FlowPolicy.pollsFor(1_000_000, 80) <= 1000)
        assertEquals(45_000L, FlowPolicy.timeoutMs("model"))
        assertTrue(FlowPolicy.timeoutMs("search") in 3000..10_000)
        assertTrue(FlowPolicy.timeoutBn("play").contains("সময় শেষ"))
        assertTrue(FlowPolicy.timeoutBn("send").contains("মেসেজ"))
        assertTrue(FlowPolicy.timeoutEn("search").startsWith("Timed out at:"))
    }

    @Test
    fun failedLineHasStepAndAllStrategies() {
        val line = FlowPolicy.failedLine("comment", emptyList())
        assertEquals("FAILED at: comment (text, id_or_desc, coordinate)", line)
        val partial = FlowPolicy.failedLine("like", listOf("text", "id_or_desc"))
        assertEquals("FAILED at: like (text, id_or_desc)", partial)
        assertEquals(3, FlowPolicy.STRATEGIES.size)
    }

    @Test
    fun popupLabelsAreRecognised() {
        assertTrue(FlowPolicy.isPopupLabel("Not now"))
        assertTrue(FlowPolicy.isPopupLabel("Skip Ad"))
        assertTrue(FlowPolicy.isPopupLabel("ঠিক আছে"))
        assertTrue(FlowPolicy.isPopupLabel("Allow"))
        assertFalse(FlowPolicy.isPopupLabel("Subscribe"))
        assertFalse(FlowPolicy.isPopupLabel("Badsha"))
        assertFalse(FlowPolicy.isPopupLabel(""))
        assertFalse(FlowPolicy.isPopupLabel("A very long sentence that is not a button label"))
    }

    @Test
    fun keyboardOverlapIsComputed() {
        assertEquals(0, FlowPolicy.imeOverlap(1000, 1200))
        assertEquals(200, FlowPolicy.imeOverlap(1400, 1200))
        assertTrue(FlowPolicy.coveredByKeyboard(1300, 1400, 1600, 1200))
        assertFalse(FlowPolicy.coveredByKeyboard(600, 700, 1600, 1200))
        assertEquals(0, FlowPolicy.imeOverlap(1400, 0))
    }

    @Test
    fun textChunksSplitSafelyAndKeepAllCharacters() {
        assertTrue(TextChunks.split("").isEmpty())
        assertEquals(listOf("hello"), TextChunks.split("hello"))
        val long = "শুভ সকাল! " + "ক".repeat(1500) + " 😀😀"
        val chunks = TextChunks.split(long, 700)
        assertTrue(chunks.size >= 3)
        assertEquals(long, chunks.joinToString(""))
        for (c in chunks) assertTrue(c.length <= 701)
        // No broken surrogate pair at the end of a chunk.
        for (c in chunks) assertFalse(Character.isHighSurrogate(c.last()))
        assertTrue(TextChunks.needsClipboard("হ্যালো 😀"))
        assertFalse(TextChunks.needsClipboard("plain ascii"))
        assertTrue(TextChunks.landed("ami aschi", "ami aschi"))
        assertTrue(TextChunks.landed("ami aschi", "ami aschi  "))
        assertFalse(TextChunks.landed("ami aschi", "ami asch"))
        assertFalse(TextChunks.landed("ami aschi", null))
    }

    @Test
    fun bitmapBudgetCapsLongSide() {
        assertEquals(607 to 1080, BitmapBudget.targetSize(1080, 1920))
        assertEquals(1080 to 1920, BitmapBudget.targetSize(1080, 1920, 1920))
        assertEquals(519 to 1080, BitmapBudget.targetSize(720, 1497))
        assertEquals(720 to 1497, BitmapBudget.targetSize(720, 1497, 1920))
        val (w, h) = BitmapBudget.targetSize(2160, 3840)
        assertEquals(607, w)
        assertEquals(1080, h)
        assertEquals(0 to 0, BitmapBudget.targetSize(0, 100))
        assertEquals(1080L * 1920L * 2L, BitmapBudget.estimateBytes(1080, 1920))
        assertEquals(1, BitmapBudget.sampleSize(1080, 1920))
        assertEquals(2, BitmapBudget.sampleSize(2160, 3840))
        assertEquals(4, BitmapBudget.sampleSize(4320, 7680))
    }

    @Test
    fun missedRemindersAreFilteredAndOrdered() {
        val now = 1_000_000L
        val list = listOf(
            MissedSchedule.PendingReminder(1, now - 500_000, "old one"),
            MissedSchedule.PendingReminder(2, now + 500_000, "future"),
            MissedSchedule.PendingReminder(3, now - 60_000, "just now (grace)"),
            MissedSchedule.PendingReminder(4, now - 400_000, "second old"),
            MissedSchedule.PendingReminder(5, now - 500_000, " ")
        )
        val due = MissedSchedule.dueReminders(list, now)
        assertEquals(listOf("old one", "second old"), due.map { it.message })
    }

    @Test
    fun missedWorkflowsUseRealInterval() {
        val now = 1_700_000_000_000L
        val list = listOf(
            // last run 3 hours ago, every 60 min -> missed
            MissedSchedule.Scheduled("a", "A", 60, now - 3 * 3_600_000L),
            // last run 20 min ago, every 60 min -> not missed
            MissedSchedule.Scheduled("b", "B", 60, now - 1_200_000L),
            // never run -> new, not marked missed
            MissedSchedule.Scheduled("c", "C", 60, 0),
            // below WorkManager minimum is treated as 15 min
            MissedSchedule.Scheduled("d", "D", 5, now - 40 * 60_000L)
        )
        val missed = MissedSchedule.missedWorkflows(list, now)
        assertEquals(listOf("a", "d"), missed.map { it.first })
        assertEquals(now - 2 * 3_600_000L, missed[0].second)
    }

    @Test
    fun claimsGuardCoversNewOpenAndReminderClaims() {
        // 1.18: new claim strings are covered by the same guard.
        assertTrue(Claims.claimsOpened("অ্যাপটা খুলে দিয়েছি"))
        assertFalse(Claims.claimsOpened("অ্যাপ খোলা যায়নি"))
        assertTrue(Claims.claimsReminded("রিমাইন্ডার সেট করে দিয়েছি"))
        assertEquals(true, Claims.guard("অ্যাপটা খুলে দিয়েছি", emptySet(), true).contains("যাচাই"))
        assertEquals(true, Claims.guard("রিমাইন্ডার সেট করে দিয়েছি", emptySet(), true).contains("যাচাই"))
        assertTrue("open_app" in Claims.verifiedTags("open_app", "Opened YouTube on the phone."))
        assertTrue("reminder" in Claims.verifiedTags("set_reminder", "Reminder set for 10 minutes from now."))
    }
}
