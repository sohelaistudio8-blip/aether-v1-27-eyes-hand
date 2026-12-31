package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.2: send-button node selection on the real WhatsApp / imo layouts (720x1497 phone). */
class SendControlTest1192 {

    private val box = SendControl.Box(left = 70, top = 900, right = 560, bottom = 1000) // centerY 950

    private fun emoji() = SendControl.Node(
        text = "", desc = "Emoji", id = "com.whatsapp:id/emoji_btn", clickable = true, editable = false,
        left = 80, top = 915, right = 150, bottom = 985, className = "android.widget.ImageButton"
    )

    private fun plus() = SendControl.Node(
        text = "", desc = "Plus", id = "com.whatsapp:id/plus_btn", clickable = true, editable = false,
        left = 160, top = 915, right = 230, bottom = 985, className = "android.widget.ImageButton"
    )

    private fun boxNode() = SendControl.Node(
        text = "kemon aso", desc = "", id = "com.whatsapp:id/entry", clickable = true, editable = true,
        left = 70, top = 900, right = 560, bottom = 1000, className = "android.widget.EditText"
    )

    private fun arrow(desc: String = "Send", id: String = "com.whatsapp:id/send", clickable: Boolean = true) = SendControl.Node(
        text = "", desc = desc, id = id, clickable = clickable, editable = false,
        left = 600, top = 905, right = 690, bottom = 995, className = "android.widget.ImageButton"
    )

    @Test
    fun whatsappArrowByContentDescAnyCase() {
        for (d in listOf("Send", "send", "SEND", "Send message", "পাঠান", "Enviar")) {
            val nodes = listOf(emoji(), plus(), boxNode(), arrow(desc = d, id = ""))
            val pick = SendControl.pickSendNode(nodes, box)
            assertNotNull("should find arrow for desc $d", pick)
            assertEquals(3, pick!!.index)
            assertTrue(pick.labeled)
        }
    }

    @Test
    fun whatsappArrowByResourceId() {
        val nodes = listOf(emoji(), plus(), boxNode(), arrow(desc = "", id = "com.whatsapp:id/send"))
        val pick = SendControl.pickSendNode(nodes, box)
        assertNotNull(pick)
        assertEquals(3, pick!!.index)
        assertTrue(SendControl.isSendId("com.whatsapp:id/send"))
        assertTrue(SendControl.isSendId("com.whatsapp:id/send_btn"))
        assertTrue(SendControl.isSendId("com.imo.android.imoim:id/sendButton"))
        assertFalse(SendControl.isSendId("com.whatsapp:id/emoji_btn"))
    }

    @Test
    fun whatsappUnlabeledRoundArrowIsRightmostClickableSquare() {
        // No desc, no id: the arrow is a plain clickable round view right of the pill.
        val round = SendControl.Node(
            text = "", desc = "", id = "", clickable = true, editable = false,
            left = 595, top = 900, right = 695, bottom = 1000, className = "android.view.View"
        )
        val nodes = listOf(emoji(), plus(), boxNode(), round)
        val pick = SendControl.pickSendNode(nodes, box)
        assertNotNull(pick)
        assertEquals(3, pick!!.index)
        assertFalse(pick.labeled)
    }

    @Test
    fun whatsappEmptyBoxMicOnlyGivesNoSend() {
        // Box empty: WhatsApp shows a mic on the right, not an arrow. Pick must be null (never tap the mic).
        val mic = SendControl.Node(
            text = "", desc = "Voice message", id = "com.whatsapp:id/mic", clickable = true, editable = false,
            left = 600, top = 905, right = 690, bottom = 995, className = "android.widget.ImageButton"
        )
        val nodes = listOf(emoji(), plus(), boxNode(), mic)
        assertNull(SendControl.pickSendNode(nodes, box))
    }

    @Test
    fun imoLayoutFindsSendButton() {
        // imo: pill with emoji inside, separate round send button at right with a chat-app id.
        val imoEmoji = SendControl.Node(
            text = "", desc = "Emoji", id = "com.imo.android.imoim:id/emoji", clickable = true, editable = false,
            left = 85, top = 920, right = 150, bottom = 985
        )
        val imoBox = SendControl.Node(
            text = "kemon aso", desc = "", id = "com.imo.android.imoim:id/input", clickable = true, editable = true,
            left = 70, top = 900, right = 560, bottom = 1000
        )
        val imoSend = SendControl.Node(
            text = "", desc = "", id = "com.imo.android.imoim:id/send_btn", clickable = true, editable = false,
            left = 595, top = 900, right = 695, bottom = 1000, className = "android.widget.ImageView"
        )
        val nodes = listOf(imoEmoji, imoBox, imoSend)
        val pick = SendControl.pickSendNode(nodes, box)
        assertNotNull(pick)
        assertEquals(2, pick!!.index)
        assertTrue(pick.labeled)
    }

    @Test
    fun pillButtonsInsideBoxAreNeverPicked() {
        // Only the emoji and + buttons exist (no send control): must return null, not the + button.
        val nodes = listOf(emoji(), plus(), boxNode())
        assertNull(SendControl.pickSendNode(nodes, box))
    }

    @Test
    fun wrapperContainingTheBoxIsIgnored() {
        val root = SendControl.Node(
            text = "Badsha M", desc = "Send", id = "com.whatsapp:id/root", clickable = true, editable = false,
            left = 0, top = 0, right = 720, bottom = 1497
        )
        val nodes = listOf(root, emoji(), plus(), boxNode(), arrow())
        val pick = SendControl.pickSendNode(nodes, box)
        assertNotNull(pick)
        assertEquals(4, pick!!.index)
    }

    @Test
    fun imeEnterIsSkippedOnMultilineWhatssAppBox() {
        // WhatsApp / imo message box: TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_MULTI_LINE -> Enter adds a newline.
        assertFalse(SendControl.imeEnterIsSafe(0x1 or 0x20000))
        assertFalse(SendControl.imeEnterIsSafe(0x20001))
        assertFalse(SendControl.imeEnterIsSafe(0))      // unknown type -> do not press enter
        assertTrue(SendControl.imeEnterIsSafe(0x1))     // single-line field: enter is safe
        assertFalse(SendControl.isImeSendActionId(0))   // IME_ACTION_UNSPECIFIED
        assertFalse(SendControl.isImeSendActionId(1))   // IME_ACTION_NONE
        assertTrue(SendControl.isImeSendActionId(4))    // IME_ACTION_SEND
    }

    @Test
    fun rightEdgeArrowOverlappingTheBoxRightEndIsStillFound() {
        // If the EditText spans the full row and the round arrow sits over its right end.
        val wideBox = SendControl.Box(left = 40, top = 900, right = 690, bottom = 1000)
        val arrow = SendControl.Node(
            text = "", desc = "", id = "", clickable = true, editable = false,
            left = 600, top = 905, right = 690, bottom = 995
        )
        val emoji = SendControl.Node(
            text = "", desc = "Emoji", id = "", clickable = true, editable = false,
            left = 55, top = 915, right = 125, bottom = 985
        )
        val wideBoxNode = SendControl.Node(
            text = "kemon aso", desc = "", id = "entry", clickable = true, editable = true,
            left = 40, top = 900, right = 690, bottom = 1000
        )
        val pick = SendControl.pickSendNode(listOf(emoji, wideBoxNode, arrow), wideBox)
        assertNotNull(pick)
        assertEquals(2, pick!!.index)
    }

    @Test
    fun fallbackPointIsRightEdgeOfBoxRow() {
        val (x, y) = SendControl.fallbackPoint(box, 720, 1497, imeTop = 1000)
        assertEquals(695, x) // 720 - 25 (small inset), not the pill's + button at x~195
        assertEquals(950, y) // box vertical centre
    }

    @Test
    fun fallbackPointStaysAboveKeyboard() {
        val lowBox = SendControl.Box(left = 70, top = 980, right = 560, bottom = 1080)
        val (_, y) = SendControl.fallbackPoint(lowBox, 720, 1497, imeTop = 1040)
        assertEquals(1028, y)
    }
}
