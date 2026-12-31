package com.yasin.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.4: fake-excuse guard and real failure report. */
class ExcuseGuardTest1194 {

    private val sentence1 = "সোনা, ইউটিউব ওপেন করতে একটু সমস্যা হচ্ছে। তুমি একটু নিজে গানটা চালিয়ে নাও না গো?"
    private val sentence2 = "আসলে আমার স্ক্রিন পড়ার সিস্টেমে একটু সমস্যা হচ্ছে, তাই সরাসরি ইউটিউব ওপেন করতে পারিনি। আমি ঠিক করে নিচ্ছি"
    private val sentence3 = "ফোনের অ্যাক্সেসিবিলিটি পারমিশনটা একটু চেক করে নিতে হবে। তুমি একটু সেটিংস থেকে ওটা ঠিক করে দিলে..."

    private val realYtFailure =
        "YouTube task FAILED at: open video. The watch screen (player, Like, Subscribe) did not appear, so nothing else was done. " +
            "Screen: Home | Shorts | Search | Video title FAILED at: open_video (text, id_or_desc, coordinate)"

    @Test
    fun theThreePhoneSentencesAreBlocked() {
        assertTrue(ExcuseGuard.hasExcuse(sentence1))
        assertTrue(ExcuseGuard.hasExcuse(sentence2))
        assertTrue(ExcuseGuard.hasExcuse(sentence3))
    }

    @Test
    fun askUserToDecideCodeWorkIsBlocked() {
        assertTrue(ExcuseGuard.hasExcuse("কোন দিক ঠিক করব বলো?"))
        assertTrue(ExcuseGuard.hasExcuse("Which part should I fix?"))
        assertTrue(ExcuseGuard.hasExcuse("আমি ঠিক করে নিচ্ছি"))
        assertTrue(ExcuseGuard.hasExcuse("তুমি একটু নিজে গানটা চালিয়ে নাও"))
        assertTrue(ExcuseGuard.hasExcuse("You can play it yourself."))
    }

    @Test
    fun parseYoutubeFailureKeepsToolStepAndRealEnglishError() {
        val f = ExcuseGuard.parseFailure("phone_control", realYtFailure)
        assertNotNull(f)
        assertEquals("open video", f!!.step)
        assertTrue(f.error.contains("The watch screen (player, Like, Subscribe) did not appear"))
        assertFalse(f.error.contains("Screen: Home")) // screen dump is stripped from the English detail
        assertTrue(f.error.contains("FAILED at: open_video"))
    }

    @Test
    fun parsedFailureReportContainsAllThreePartsAndNoFakeSentence() {
        val f = ExcuseGuard.parseFailure("phone_control", realYtFailure)!!
        val report = ExcuseGuard.report(f)
        assertTrue(report.contains("tool: phone_control"))
        assertTrue(report.contains("step: open video"))
        assertTrue(report.contains("English:"))
        assertTrue(report.contains("The watch screen"))
        assertTrue(report.contains("বাংলা:"))
        assertFalse(report.contains("নিজে গানটা"))
        assertFalse(report.contains("স্ক্রিন পড়ার"))
        assertFalse(report.contains("অ্যাক্সেসিবিলিটি পারমিশনটা"))
        assertFalse(report.contains("ঠিক করে নিচ্ছি"))
        assertFalse(ExcuseGuard.hasExcuse(report))
    }

    @Test
    fun guardReplacesFakeExcuseWithRealReportWhenToolFailed() {
        val f = ExcuseGuard.parseFailure("phone_control", realYtFailure)!!
        for (s in listOf(sentence1, sentence2, sentence3)) {
            val out = ExcuseGuard.guard(s, f, emptySet(), true)
            assertTrue(out.contains("tool: phone_control"))
            assertTrue(out.contains("English:"))
            assertTrue(out.contains("The watch screen"))
            assertFalse(out.contains("নিজে গানটা"))
            assertFalse(out.contains("ঠিক করে নিচ্ছি"))
            assertFalse(out.contains("চেক করে নিতে হবে"))
        }
    }

    @Test
    fun guardRepairsExcuseEvenWithoutAToolFailure() {
        val out = ExcuseGuard.guard(sentence1, null, emptySet(), false)
        assertTrue(out.contains("English:"))
        assertTrue(out.contains("বাংলা:"))
        assertFalse(ExcuseGuard.hasExcuse(out))
        assertFalse(out.contains("নিজে গানটা"))
    }

    @Test
    fun honestReportAndNormalChatPassUnchanged() {
        val f = ExcuseGuard.parseFailure("phone_control", realYtFailure)!!
        val report = ExcuseGuard.report(f)
        assertEquals(report, ExcuseGuard.guard(report, f, emptySet(), true))
        val chat = "আজ তোমার দিন কেমন গেল?"
        assertEquals(chat, ExcuseGuard.guard(chat, null, emptySet(), false))
        assertFalse(ExcuseGuard.hasExcuse(chat))
    }

    @Test
    fun successAndCancelResultsAreNotFailures() {
        assertNull(ExcuseGuard.parseFailure("phone_control", "YouTube ALL DONE (every step verified).\nplay: done (verified: Pause control is visible)"))
        assertNull(ExcuseGuard.parseFailure("universal_message", "Message sent to 'Badsha' on WhatsApp (verified: a new message bubble appeared in the thread)."))
        assertNull(ExcuseGuard.parseFailure("universal_message", "The user cancelled. The message is typed in WhatsApp but NOT sent."))
        assertNull(ExcuseGuard.parseFailure("phone_control", "Opened YouTube and it is in front."))
    }

    @Test
    fun ownStatusScanIsNotAFailureButRealErrorStillIs() {
        val scan = "নিজের স্ক্যান (এই ফোনে এখন যা আছে):\nঅ্যাক্সেসিবিলিটি: ON\nশেষ সমস্যা: Error: old step did not finish. Screen: Home FAILED at: type_message (text, id_or_desc, coordinate)"
        assertNull(ExcuseGuard.parseFailure("phone_control", scan))
        assertFalse(ExcuseGuard.isFailureResult(scan))
        val real = "Error: no message box was found. Screen: WhatsApp FAILED at: type_message (text, id_or_desc, coordinate)"
        val f = ExcuseGuard.parseFailure("phone_control", real)
        assertNotNull(f)
        assertEquals("type_message", f!!.step)
        assertTrue(f.error.startsWith("Error: no message box was found"))
    }

    @Test
    fun sendFailureGetsStepAndRealError() {
        val r = "Error: no chat named 'Badsha' was found in WhatsApp. I did not open or message any other chat. Nothing was sent. " +
            "Screen: Chats | Search FAILED at: find_chat (text, id_or_desc, coordinate)"
        val f = ExcuseGuard.parseFailure("universal_message", r)
        assertNotNull(f)
        assertEquals("find_chat", f!!.step)
        assertTrue(f.error.contains("no chat named 'Badsha' was found in WhatsApp"))
        val report = ExcuseGuard.report(f)
        assertTrue(report.contains("মেসেজ পাঠানোর ধাপ 'find_chat' ব্যর্থ হয়েছে"))
    }
}
