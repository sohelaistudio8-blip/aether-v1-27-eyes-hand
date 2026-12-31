package com.yasin.assistant.util

/**
 * 1.20.6: YouTube ad rules (pure Kotlin).
 * - skip any visible "Skip" / "Skip Ad" / "Skip Ads" / "Skip 2 ads" / "বিজ্ঞাপন এড়িয়ে যান" control
 * - close the Sponsored / feedback panel with its X (Close / Dismiss) button
 * - never mistake "Skip" inside a video title for the ad button (the label must be short)
 */
object YouTubeAd {
    private val SKIP_RX = Regex("^(skip|skip\\s*ad|skip\\s*ads|skip\\s*\\d+\\s*ads?|skip\\s*advert|skip\\s*advertisement|বিজ্ঞাপন\\s*এড়িয়ে\\s*যান|স্কিপ)(\\s*[»>›→])?$")

    private val CLOSE_LABELS = setOf("close", "dismiss", "close ad", "hide ad", "x", "বন্ধ")

    private val PANEL_WORDS = listOf("sponsored", "why this ad", "visit advertiser", "feedback", "ad ·", "advertisement", "advert")

    fun isSkipLabel(label: String): Boolean {
        val l = label.trim().lowercase().replace(Regex("\\s+"), " ")
        if (l.isEmpty() || l.length > 34) return false
        return SKIP_RX.matches(l) || l == "skip" || l == "skip ad" || l == "skip ads"
    }

    fun isCloseLabel(label: String): Boolean = label.trim().lowercase() in CLOSE_LABELS

    fun isPanelText(label: String): Boolean {
        val l = label.trim().lowercase()
        if (l.isEmpty() || l.length > 80) return false
        return PANEL_WORDS.any { l == it || l.contains(it) }
    }

    fun hasSkip(labels: List<String>): Boolean = labels.any { isSkipLabel(it) }
    fun hasPanel(labels: List<String>): Boolean = labels.any { isPanelText(it) }
}
