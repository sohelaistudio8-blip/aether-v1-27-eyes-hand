package com.yasin.assistant.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.4: re-check the WhatsApp / imo send proof helpers (box empty after send, typed text present). */
class SendProofTest1194 {

    private val msg = "কেমন আছো? কাল দেখা হবে ইনশাআল্লাহ"

    @Test
    fun boxEmptyAfterSendIsProof() {
        assertTrue(SendControl.boxCleared("", msg))
        assertTrue(SendControl.boxCleared("   ", msg))
        assertTrue(SendControl.boxCleared(null, msg))
        // Text still in the box (with a draft): not cleared.
        assertFalse(SendControl.boxCleared(msg, msg))
        assertFalse(SendControl.boxCleared("prefix " + msg, msg))
    }

    @Test
    fun typedTextMustBeInTheBoxAndNotJustTheContactName() {
        assertTrue(SendControl.boxHasMessage(msg, msg, "Badsha"))
        assertTrue(SendControl.boxHasMessage("prefix " + msg, msg, "Badsha"))
        assertFalse(SendControl.boxHasMessage("", msg, "Badsha"))
        assertFalse(SendControl.boxHasMessage("Badsha", msg, "Badsha"))
        assertFalse(SendControl.boxHasMessage("কেমন আছো? কাল দেখা হবে না", msg, "Badsha"))
    }

    @Test
    fun whatsappAndImoArrowRightOfPillStillSelectedAndMicIsNeverPicked() {
        val box = SendControl.Box(70, 900, 560, 1000)
        val waBox = SendControl.Node("", "", "com.whatsapp:id/entry", true, true, 70, 900, 560, 1000)
        val imoBox = SendControl.Node("", "", "com.imo.android.imoim:id/input", true, true, 70, 900, 560, 1000)
        val waArrow = SendControl.Node("", "", "", true, false, 595, 900, 695, 1000) // unlabeled round arrow right of the pill
        val imoArrow = SendControl.Node("", "পাঠান", "com.imo.android.imoim:id/send_btn", true, false, 595, 900, 695, 1000)
        val mic = SendControl.Node("", "Voice message", "com.whatsapp:id/mic", true, false, 595, 900, 695, 1000)
        val pickWa = SendControl.pickSendNode(listOf(waBox, waArrow), box)
        assertTrue(pickWa != null && pickWa.index == 1 && !pickWa.labeled)
        val pickImo = SendControl.pickSendNode(listOf(imoBox, imoArrow), box)
        assertTrue(pickImo != null && pickImo.index == 1 && pickImo.labeled)
        // Box empty: WhatsApp shows the mic only -> null, never a tap on the mic.
        assertTrue(SendControl.pickSendNode(listOf(waBox, mic), box) == null)
    }
}
