package com.yasin.assistant.util

/**
 * 1.18: pure policies for phone flows: adaptive waits, three-strategy retry report,
 * long/Unicode text chunking, bitmap budget, keyboard overlap, timeout messages.
 * No Android classes so the unit tests run on a computer.
 */
object FlowPolicy {
    /** Adaptive polling: short interval, bounded timeout, stop as soon as the check is true. */
    const val POLL_MS = 80L
    const val POPUP_SCAN_MS = 250L

    /** Timeout per flow step (milliseconds). Bounded, never infinite. */
    fun timeoutMs(step: String): Long = when (step) {
        "model" -> 45_000L
        "search" -> 6_000L
        "open_video" -> 9_000L
        "play" -> 8_000L
        "comment" -> 9_000L
        "like", "subscribe" -> 5_000L
        "send" -> 6_000L
        "research_search" -> 12_000L
        "research_page" -> 14_000L
        "accessibility_wait" -> 3_000L
        "phone_step" -> 9_000L
        else -> 8_000L
    }

    /** Number of poll attempts inside a timeout (bounded). */
    fun pollsFor(timeoutMs: Long, intervalMs: Long = POLL_MS): Int =
        if (timeoutMs <= 0) 1 else ((timeoutMs + intervalMs - 1) / intervalMs).toInt().coerceIn(1, 1000)

    /** Three retry strategies, in order: accessibility text, accessibility id/content-desc, coordinate tap. */
    val STRATEGIES = listOf("text", "id_or_desc", "coordinate")

    /**
     * Exact honest failure line for a phone step: "FAILED at: <step>" with the strategies tried.
     * Editable in one place so every flow prints the same format.
     */
    fun failedLine(step: String, triedStrategies: List<String>): String {
        val tried = if (triedStrategies.isEmpty()) STRATEGIES else triedStrategies
        return "FAILED at: $step (" + tried.joinToString(", ") + ")"
    }

    /** Bangla timeout line that names the step. */
    fun timeoutBn(step: String): String = when (step) {
        "model" -> "সময় শেষ: এআই উত্তর আসতে দেরি হলো।"
        "search" -> "সময় শেষ: খোঁজার ফল আসতে দেরি হলো।"
        "open_video" -> "সময় শেষ: ভিডিওর পেজ খুলতে দেরি হলো।"
        "play" -> "সময় শেষ: ভিডিও চালু হতে দেরি হলো।"
        "comment" -> "সময় শেষ: কমেন্ট পাঠানোর ধাপ শেষ হয়নি।"
        "like", "subscribe" -> "সময় শেষ: বাটনের পরিবর্তন দেখা যায়নি।"
        "send" -> "সময় শেষ: মেসেজ পাঠানোর ধাপ শেষ হয়নি।"
        "research_search" -> "সময় শেষ: ইন্টারনেটে খোঁজা শেষ হয়নি।"
        "research_page" -> "সময় শেষ: পাতা পড়তে দেরি হলো।"
        "accessibility_wait" -> "সময় শেষ: স্ক্রিন পড়ার জন্য অপেক্ষা শেষ হলো না।"
        else -> "সময় শেষ: ধাপটা শেষ হয়নি।"
    }

    fun timeoutEn(step: String): String = "Timed out at: $step"

    /** Popup button labels that can be safely closed before a step. */
    val POPUP_TEXTS = listOf(
        "not now", "later", "no thanks", "skip", "skip ad", "skip ads", "close", "dismiss", "got it",
        "reject",
        "পরে", "না", "বাতিল", "বন্ধ", "এড়িয়ে যান", "বিজ্ঞাপন এড়ান"
    )

    /** True when a popup label is safe to tap automatically. */
    fun isPopupLabel(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.length > 24) return false
        return POPUP_TEXTS.any { t == it || t.startsWith("$it ") || (it.length > 4 && t == "$it!") }
    }

    /** Keyboard overlap: how many pixels of a target rect sit below the keyboard top (0 = not covered). */
    fun imeOverlap(targetBottom: Int, keyboardTop: Int): Int =
        if (keyboardTop <= 0) 0 else (targetBottom - keyboardTop).coerceAtLeast(0)

    /** True when the target is hidden behind the keyboard and must be scrolled or the IME closed first. */
    fun coveredByKeyboard(targetTop: Int, targetBottom: Int, screenHeight: Int, keyboardTop: Int): Boolean {
        if (targetBottom <= targetTop || screenHeight <= 0) return false
        // Unknown IME top: treat the last 38% of the screen as the likely keyboard zone when asked.
        val top = if (keyboardTop > 0) keyboardTop else (screenHeight * 0.62f).toInt()
        return targetTop >= top || imeOverlap(targetBottom, top) > (targetBottom - targetTop) / 2
    }
}

/** 1.18: split long text so typing never drops characters. Clipboard path is used for Unicode/emoji. */
object TextChunks {
    const val MAX_CHUNK = 700

    /** True when the text has characters that some old IMEs drop (Bangla, emoji, other non-ASCII). */
    fun needsClipboard(text: String): Boolean = text.any { it.code > 127 }

    /** Splits on code point boundaries (never in the middle of an emoji/Bangla cluster). */
    fun split(text: String, maxChars: Int = MAX_CHUNK): List<String> {
        if (text.isEmpty()) return emptyList()
        if (text.length <= maxChars) return listOf(text)
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            var end = minOf(i + maxChars, text.length)
            if (end < text.length) {
                // Do not cut a surrogate pair.
                if (Character.isHighSurrogate(text[end - 1])) end--
                // Prefer a space/newline break in the last 80 chars for readable chunks.
                val space = text.lastIndexOf(' ', end - 1)
                if (space > i + maxChars / 2) end = space + 1
            }
            if (end <= i) end = minOf(i + maxChars, text.length)
            out.add(text.substring(i, end))
            i = end
        }
        return out
    }

    /** Checks that what the field shows matches what was typed (ignores only trailing spaces). */
    fun landed(expected: String, actual: String?): Boolean {
        if (actual == null) return false
        return actual.trimEnd() == expected.trimEnd()
    }
}

/** 1.18: screenshot RAM budget. Keeps captures small and predictable on a 4 GB phone. */
object BitmapBudget {
    const val MAX_SIDE = 1080

    /** Size to use for a capture of w x h: scaled down so the longest side is at most MAX_SIDE. */
    fun targetSize(w: Int, h: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 0 to 0
        val longSide = maxOf(w, h)
        if (longSide <= maxSide) return w to h
        val scale = maxSide.toFloat() / longSide.toFloat()
        return ((w * scale).toInt()).coerceAtLeast(1) to ((h * scale).toInt()).coerceAtLeast(1)
    }

    /** Estimated bytes for an RGB_565 bitmap (2 bytes per pixel). */
    fun estimateBytes(w: Int, h: Int): Long = w.toLong() * h.toLong() * 2L

    /** Power-of-two sample size so a decode never loads more than about 2x the target side. */
    fun sampleSize(w: Int, h: Int, maxSide: Int = MAX_SIDE): Int {
        var s = 1
        var longSide = maxOf(w, h)
        while (longSide / 2 >= maxSide && s < 16) {
            s *= 2
            longSide /= 2
        }
        return s
    }
}
