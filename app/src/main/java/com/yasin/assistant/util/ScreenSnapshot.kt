package com.yasin.assistant.util

/**
 * Eyes: structured screen snapshot (pure Kotlin, unit-testable).
 * Every element carries bounds + flags so actions can be confidence-gated
 * and verified instead of tapping the first substring match.
 */
object ScreenSnapshot {
    data class Element(
        val index: Int,
        val text: String,
        val desc: String,
        val hint: String,
        val viewId: String,
        val className: String,
        val left: Int, val top: Int, val right: Int, val bottom: Int,
        val clickable: Boolean, val editable: Boolean, val visible: Boolean,
        val enabled: Boolean, val focused: Boolean, val selected: Boolean,
        val checked: Boolean, val scrollable: Boolean, val password: Boolean
    ) {
        val label: String get() = text.ifBlank { desc }
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val hasBounds: Boolean get() = right > left && bottom > top
        /** Safe to tap: visible, enabled, real bounds, not a password field. */
        val tappable: Boolean get() = visible && enabled && hasBounds && !password
    }

    data class Snapshot(
        val atMs: Long,
        val packageName: String,
        val capped: Boolean,
        val elements: List<Element>
    ) {
        fun isStale(nowMs: Long, maxAgeMs: Long = 1500): Boolean = nowMs - atMs > maxAgeMs
        fun visibleLabels(): List<String> =
            elements.filter { it.visible && it.label.isNotBlank() }.map { it.label }
    }

    /**
     * Confidence-gated label match: exact visible match wins; a fuzzy match is
     * accepted only when it beats the runner-up by [margin]. Ambiguous = null
     * (ask / re-read, never guess-tap).
     */
    fun bestLabelMatch(
        query: String,
        elements: List<Element>,
        margin: Int = 8
    ): Element? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val scored = elements.filter { it.tappable && it.label.isNotBlank() }
            .map { it to ScreenEye.score(query, it.label) }
            .filter { it.second >= ScreenEye.MATCH_THRESHOLD }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return null
        val (best, bestScore) = scored.first()
        if (bestScore >= 96) return best
        val second = scored.getOrNull(1)?.second ?: 0
        return if (bestScore - second >= margin) best else null
    }
}
