package com.yasin.assistant.util

/**
 * 1.19.2: pure node selection for the chat send control.
 * Modern WhatsApp / imo draw the send arrow as a separate clickable round button to the RIGHT of the
 * message pill (outside the EditText bounds). This logic picks that node from a flat snapshot of the
 * screen, returns null when only the mic (empty box) exists, and gives the last-resort tap point.
 * No Android classes so it is unit tested.
 */
object SendControl {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        fun containsPoint(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
    }

    data class Node(
        val text: String,
        val desc: String,
        val id: String,
        val clickable: Boolean,
        val editable: Boolean,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val className: String = ""
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val valid: Boolean get() = width > 0 && height > 0
    }

    /** The picked node: index in the snapshot, and why it was picked (labeled = id/desc/text). */
    data class Pick(val index: Int, val labeled: Boolean)

    private val SEND_TEXTS = setOf("send", "send message", "পাঠান", "পাঠাও", "enviar", "senden", "envoyer", "submit")

    private val SEND_DESCS = setOf(
        "send", "send message", "send now", "send sms", "send arrow", "enviar", "senden", "envoyer",
        "পাঠান", "পাঠাও", "বার্তা পাঠান", "মেসেজ পাঠান", "submit", "arrow", "paper plane", "paperplane"
    )

    /** Desc words that are NEVER the send control (mic when the box is empty, emoji, attach...). */
    private val NOT_SEND = listOf(
        "mic", "microphone", "voice", "record", "audio", "emoji", "smiley", "sticker", "attach", "plus",
        "add", "camera", "gallery", "photo", "image", "clip", "মাইক", "ভয়েস", "ইমোজি", "অ্যাটাচ", "ক্যামেরা", "ছবি"
    )

    private val SEND_ID_LEAVES = setOf(
        "send", "sendbutton", "btnsend", "sendbtn", "sendmsg", "sendmessage", "ivsend", "composersend",
        "sendmessagebutton", "sendbuttoncontainer", "sendmsgbtn", "mainsend", "chatsend"
    )

    fun norm(s: String): String = s.trim().lowercase()

    /** True when a view id (e.g. com.whatsapp:id/send) is a send button id. */
    fun isSendId(id: String): Boolean {
        val rid = id.trim().lowercase()
        if (rid.isEmpty()) return false
        val leaf = rid.substringAfterLast('/').substringAfterLast(':')
        val compact = leaf.replace("_", "").replace("-", "")
        if (compact.contains("location") || compact.contains("contact") || compact.contains("media") || compact.contains("file")) return false
        if (compact in SEND_ID_LEAVES) return true
        // e.g. send_button_1 or btn_send_arrow
        return compact.startsWith("send") && (compact.endsWith("btn") || compact.endsWith("button") || compact == "send") ||
            (compact.startsWith("btn") || compact.startsWith("iv") || compact.startsWith("ic")) && compact.contains("send")
    }

    /** True when a content description says Send (case-insensitive, Bangla/English/Spanish/German/French). */
    fun isSendDesc(desc: String): Boolean {
        val d = norm(desc)
        if (d.isEmpty()) return false
        if (NOT_SEND.any { d == it || d.startsWith("$it ") || d.contains(it) }) return false
        if (d in SEND_DESCS) return true
        if (d.startsWith("send ") || d == "send" || d.startsWith("পাঠান") || d.startsWith("পাঠাও")) return true
        return false
    }

    fun isSendText(text: String): Boolean {
        val t = norm(text)
        return t in SEND_TEXTS
    }

    /**
     * Pick the send node for a message box. Order:
     * 1. clickable node with a send view id on the box row / right side
     * 2. clickable node with a send content description on the box row / right side
     * 3. clickable node with the exact text Send / পাঠান on the box row / right side
     * 4. rightmost clickable square node on the box row, strictly right of the box (unlabeled arrow)
     * Containers that cover the message box centre are ignored (never the root or the pill).
     */
    fun pickSendNode(nodes: List<Node>, box: Box): Pick? {
        if (box.width <= 0 || box.height <= 0) return null
        val rowTol = maxOf(60, box.height)
        val rowTop = box.centerY - rowTol
        val rowBottom = box.centerY + rowTol
        val skipped = HashSet<Int>()

        // Ignore wrappers that contain the message box centre (root, screen, pill container).
        nodes.forEachIndexed { i, n ->
            if (n.valid && n.left <= box.centerX && n.right >= box.centerX &&
                n.top <= box.centerY && n.bottom >= box.centerY) skipped.add(i)
        }

        fun onRow(n: Node): Boolean = n.centerY in rowTop..rowBottom
        val slack = maxOf(10, box.width / 10)
        // A round button at the right end of the row: right of the pill, or over its right edge.
        fun rightOfBox(n: Node): Boolean = n.centerX > box.centerX && n.right >= box.right - slack && n.left > box.left + box.width / 2
        fun rightHalf(n: Node): Boolean = n.centerX > box.centerX

        fun bestOf(pred: (Node) -> Boolean): Int? {
            var best = -1
            var bestX = Int.MIN_VALUE
            nodes.forEachIndexed { i, n ->
                if (i in skipped) return@forEachIndexed
                if (!n.valid || n.editable || !n.clickable || !onRow(n)) return@forEachIndexed
                if (!rightHalf(n) || !pred(n)) return@forEachIndexed
                if (n.centerX > bestX) { bestX = n.centerX; best = i }
            }
            return if (best >= 0) best else null
        }

        // 1. view id.
        bestOf { isSendId(it.id) }?.let { return Pick(it, true) }
        // 2. content description.
        bestOf { isSendDesc(it.desc) }?.let { return Pick(it, true) }
        // 3. text label (also on a non-clickable TextView whose parent is the button; click walks up).
        var label = -1
        var labelX = Int.MIN_VALUE
        nodes.forEachIndexed { i, n ->
            if (i in skipped) return@forEachIndexed
            if (!n.valid || n.editable || !onRow(n) || !rightHalf(n)) return@forEachIndexed
            if (isSendText(n.text) || isSendText(n.desc)) {
                if (n.centerX > labelX) { labelX = n.centerX; label = i }
            }
        }
        if (label >= 0) return Pick(label, true)
        // 4. unlabeled clickable square/round node strictly right of the box, rightmost wins.
        var square = -1
        var squareX = Int.MIN_VALUE
        nodes.forEachIndexed { i, n ->
            if (i in skipped) return@forEachIndexed
            if (!n.valid || n.editable || !n.clickable || !onRow(n) || !rightOfBox(n)) return@forEachIndexed
            if (NOT_SEND.any { d -> norm(n.desc).contains(d) }) return@forEachIndexed
            val ratio = n.width.toFloat() / n.height.toFloat()
            if (ratio < 0.4f || ratio > 2.5f) return@forEachIndexed
            if (n.width < 24 || n.height < 24 || n.width > rowTol * 3 || n.height > rowTol * 3) return@forEachIndexed
            if (n.centerX > squareX) { squareX = n.centerX; square = i }
        }
        if (square >= 0) return Pick(square, false)
        return null
    }

    /**
     * Keyboard enter may send only a single-line field. A multi-line field (WhatsApp / imo message box,
     * TYPE_TEXT_FLAG_MULTI_LINE = 0x20000) turns Enter into a newline, so enter must be skipped there.
     * (The public Android node API does not expose the IME action id; input type is the public signal.)
     */
    fun imeEnterIsSafe(inputType: Int): Boolean {
        if (inputType == 0) return false
        return (inputType and 0x20000) == 0 // TYPE_TEXT_FLAG_MULTI_LINE
    }

    /** Public IME_ACTION_SEND id (kept for flows that can read an action id directly). */
    fun isImeSendActionId(action: Int): Boolean = action == 4

    /** True when the box no longer holds the message (WhatsApp / imo clear the box after send). */
    fun boxCleared(boxText: String?, message: String): Boolean {
        val t = boxText.orEmpty()
        val probe = message.trim().take(20).trim()
        if (probe.isEmpty()) return t.isBlank()
        return !t.contains(probe, ignoreCase = true)
    }

    /** True when the typed message is really in the box (and not only the contact name). */
    fun boxHasMessage(boxText: String?, message: String, target: String = ""): Boolean {
        val t = boxText.orEmpty()
        val probe = message.trim().take(30).trim()
        if (probe.isEmpty() || !t.contains(probe, ignoreCase = true)) return false
        return target.isBlank() || !t.trim().equals(target.trim(), ignoreCase = true)
    }

    /**
     * 1.20.1: the box really shows ONLY the new message. A leftover draft, old text mixed in,
     * or the same message typed twice must never pass (no double text, no old draft sent).
     */
    fun boxExactlyHasMessage(boxText: String?, message: String, oldText: String = ""): Boolean {
        fun norm(s: String) = s.replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "").trim().replace(Regex("\\s+"), " ")
        val t = norm(boxText.orEmpty())
        val m = norm(message)
        if (m.isEmpty() || t.isEmpty()) return false
        val old = norm(oldText)
        if (old.isNotEmpty() && !old.equals(m, ignoreCase = true) && t.contains(old, ignoreCase = true)) return false
        return t == m
    }

    /**
     * 1.21.1: real new-bubble proof. A node proves the send only when:
     *  - it is not editable, is not one of the old texts (before),
     *  - its text holds the start of the message, and
     *  - its box sits OUTSIDE the message input row (above the box). A mirror node inside the
     *    input pill can never look like a sent message.
     */
    fun isNewSentBubble(
        nodeText: String,
        nodeBox: Box?,
        inputBox: Box?,
        message: String,
        before: Set<String>
    ): Boolean {
        val t = nodeText.trim()
        val probe = message.trim().take(12).trim()
        if (probe.isEmpty() || t.isEmpty()) return false
        if (t in before) return false
        if (!t.contains(probe, ignoreCase = true)) return false
        if (nodeBox != null && inputBox != null) {
            val rowTop = inputBox.top - 4
            val rowBottom = inputBox.bottom + 4
            val overlapsRow = nodeBox.top < rowBottom && nodeBox.bottom > rowTop
            if (overlapsRow) return false
        }
        return true
    }

    /** Last-resort tap: very right edge of the box row minus a small inset, at the box's vertical centre. */
    fun fallbackPoint(box: Box, screenWidth: Int, screenHeight: Int, imeTop: Int): Pair<Int, Int> {
        val inset = maxOf(14, (screenWidth * 0.035f).toInt())
        val x = (screenWidth - inset).coerceIn(1, maxOf(1, screenWidth - 1))
        var y = box.centerY
        if (imeTop in 1 until screenHeight && y > imeTop - 12) y = imeTop - 12
        y = y.coerceIn(1, maxOf(1, screenHeight - 1))
        return x to y
    }
}
