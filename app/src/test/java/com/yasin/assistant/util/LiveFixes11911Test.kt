package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.11: accessibility retry policy + action line, live fast path and reply chunking. */
class LiveFixes11911Test {

    @Test
    fun accessibilityRetriesAreLongerOffTheMainThreadOnly() {
        val main = AccessibilityReadiness.retryDelays(onMainThread = true)
        val worker = AccessibilityReadiness.retryDelays(onMainThread = false)
        assertEquals(AccessibilityReadiness.RETRY_DELAYS_MS, main)
        assertTrue(worker.size > main.size)
        assertTrue(worker.sum() >= 10_000L)
        assertEquals(main, worker.take(main.size))
        // The UI thread is never blocked for a long time.
        assertTrue(main.sum() <= 5000L)
    }

    @Test
    fun connectingBanglaReasonNamesTheExactAction() {
        val p = AccessibilityReadiness.Probe(serviceConnected = false, enabledByManager = true, enabledBySecureSetting = true)
        val bn = AccessibilityReadiness.reasonBn(p, 10, 12000)
        assertTrue(bn.contains("অ্যাক্সেসিবিলিটি একবার বন্ধ করে আবার চালু করুন"))
        assertTrue(bn.contains("Autostart"))
        assertEquals("", AccessibilityReadiness.reasonBn(AccessibilityReadiness.Probe(true, false, false), 1, 0))
    }

    @Test
    fun shortGreetingAndQuestionUseTheFastPath() {
        assertTrue(LiveFlow.isSimpleChat("হ্যালো"))
        assertTrue(LiveFlow.isSimpleChat("কেমন আছো তুমি?"))
        assertTrue(LiveFlow.isSimpleChat("আজ কত তারিখ"))
        assertFalse(LiveFlow.isSimpleChat("উইটসঅ্যাপে বাদশাহকে মেসেজ পাঠাও"))
        assertFalse(LiveFlow.isSimpleChat("গান চালাও"))
        assertFalse(LiveFlow.isSimpleChat("টর্চ জ্বালাও"))
        assertFalse(LiveFlow.isSimpleChat("open whatsapp"))
        // Long speech never takes the fast path.
        assertFalse(LiveFlow.isSimpleChat("আমি আজ অনেক ক্লান্ত হয়ে গেছি, তুমি একটু গান চালিয়ে দাও না"))
    }

    @Test
    fun replyIsSplitIntoSpeakableSentences() {
        val parts = LiveFlow.splitSentences("হ্যালো ইয়াসিন। আমি ভালো আছি, তুমি কেমন আছো?")
        assertEquals(2, parts.size)
        assertTrue(parts[0].startsWith("হ্যালো ইয়াসিন"))
        assertTrue(parts[1].endsWith("?"))
        assertEquals(listOf("এক বাক্য"), LiveFlow.splitSentences("এক বাক্য"))
        assertTrue(LiveFlow.splitSentences("").isEmpty())
        // A long answer is capped to 3 spoken pieces.
        val many = LiveFlow.splitSentences("এক। দুই। তিন। চার। পাঁচ। ছয়।")
        assertTrue(many.size <= 3)
        assertTrue(many.joinToString(" ").contains("ছয়"))
    }

    @Test
    fun shortPromptIsBanglaOnlyAndHonest() {
        val p = LiveFlow.shortPrompt("bn")
        assertTrue(p.contains("Bangla"))
        assertTrue(p.contains("No markdown"))
        assertTrue(p.contains("Never claim an action was done"))
    }
}
