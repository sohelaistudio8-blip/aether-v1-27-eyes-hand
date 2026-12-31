package com.yasin.assistant.util

/**
 * Pure node-matching rules for phone control (no Android classes, so the unit test runs on a computer).
 * A button in most apps is an ImageButton/FrameLayout with no text; the text sits on a child TextView.
 * So we match the text on any node, then walk to the nearest clickable ancestor and click that.
 */
object NodeFinder {
    /** Match a node's text against the wanted words. exact = whole text (or one line) equals the query. */
    fun textMatches(text: String, query: String, exact: Boolean = false): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        val t = text.trim().lowercase()
        if (t.isEmpty()) return false
        if (exact) return t == q || t.split('\n').any { it.trim() == q }
        return t.contains(q)
    }

    /**
     * [clickableChain] is the node itself first, then its parent, grandparent, ... (true = isClickable).
     * Returns the index of the nearest clickable ancestor, or -1 when none is clickable.
     */
    fun nearestClickable(clickableChain: List<Boolean>): Int = clickableChain.indexOfFirst { it }

    /** Screen-ratio tap point, clamped inside the screen. */
    fun ratioPoint(widthPx: Int, heightPx: Int, ratioX: Float, ratioY: Float): Pair<Float, Float> {
        val x = (widthPx * ratioX).coerceIn(2f, (widthPx - 2).coerceAtLeast(2).toFloat())
        val y = (heightPx * ratioY).coerceIn(2f, (heightPx - 2).coerceAtLeast(2).toFloat())
        return Pair(x, y)
    }

    /** True when a text looks like a send/delivered tick shown in a chat thread. */
    fun isTick(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return t == "✓" || t == "✓✓" || t == "✔" || t == "Sent" || t == "Delivered" || t == "Read" ||
            t == "পাঠানো হয়েছে" || t.startsWith("✓")
    }
}
