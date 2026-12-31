package com.yasin.assistant.util

/**
 * 1.16: YouTube step verification helpers (pure Kotlin, unit tested).
 * Each step is only "done" when the screen really shows the new state.
 */
object YouTubeCheck {

    private fun low(s: String) = s.lowercase().trim()

    /** Playing is proven by a Pause control (the player is running). */
    fun isPauseControl(text: String): Boolean {
        val t = low(text)
        if (t.isEmpty()) return false
        return t == "pause" || t == "pause video" || t == "পজ" || t.startsWith("pause ") || t.contains("pause video")
    }

    /** A Play control means the player is stopped. */
    fun isPlayControl(text: String): Boolean {
        val t = low(text)
        return t == "play" || t == "play video" || t == "replay" || t == "চালান"
    }

    /** The Like button is in the "not liked yet" state. */
    fun isLikeButton(text: String): Boolean {
        val t = low(text)
        if (t.isEmpty()) return false
        if (isLiked(text) || t.startsWith("dislike") || t.contains("dislikes")) return false
        if (t == "like" || t == "লাইক" || t.startsWith("like ") || t == "like this video") return true
        return t == "i like this" || t == "লাইক করুন"
    }

    /** After tapping Like the control says Liked / Remove like / Unlike. */
    fun isLiked(text: String): Boolean {
        val t = low(text)
        if (t.isEmpty()) return false
        return t == "liked" || t == "remove like" || t == "unlike" || t == "লাইক করা হয়েছে" ||
            t.contains("remove like") || t == "liked this video" || t.startsWith("unlike ")
    }

    /** The Subscribe button is in the "not subscribed yet" state. */
    fun isSubscribeButton(text: String): Boolean {
        val t = low(text)
        if (t.isEmpty()) return false
        if (isSubscribed(text)) return false
        return t == "subscribe" || t == "সাবস্ক্রাইব" || t == "subscribe to this channel" || t == "সাবস্ক্রাইব করুন"
    }

    /** After tapping Subscribe the control says Subscribed / Unsubscribe. */
    fun isSubscribed(text: String): Boolean {
        val t = low(text)
        if (t.isEmpty()) return false
        return t == "subscribed" || t == "unsubscribe" || t == "সাবস্ক্রাইব করা হয়েছে" ||
            t.contains("unsubscribe") || t == "subscribed to this channel"
    }

    /** Mini player bar text (it must be closed before the results page is clean). */
    fun isMiniPlayer(text: String): Boolean {
        val t = low(text)
        return t.contains("mini player") || t.contains("miniplayer") || t.contains("minimized player") ||
            t.contains("মিনি প্লেয়ার") || t == "close miniplayer" || t == "expand"
    }

    /** The video is playing if the Pause control is there or the progress value changed. */
    fun playing(pauseControlVisible: Boolean, progressBefore: Float = 0f, progressAfter: Float = 0f): Boolean =
        pauseControlVisible || (progressAfter > progressBefore + 0.0005f)

    /**
     * 1.19.3: parse a player elapsed-time label ("1:23", "1:02:03", "0:42 / 3:10") to seconds.
     * Returns null for titles like "Song 2:30" so a song name is never taken as elapsed time.
     */
    fun clockSeconds(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 24) return null
        val m = Regex("(\\d{1,2}:\\d{2}:\\d{2}|\\d{1,2}:\\d{2})").find(t) ?: return null
        val before = t.substring(0, m.range.first).trim()
        if (before.isNotEmpty() && !before.matches(Regex("[-–—•(\\[]*"))) return null
        val parts = m.groupValues[1].split(":").map { it.toIntOrNull() ?: return null }
        return when (parts.size) {
            2 -> if (parts[1] > 59) null else parts[0] * 60 + parts[1]
            3 -> if (parts[1] > 59 || parts[2] > 59) null else parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    /** Best title match for the search words. Returns an index or -1. (1.20.9: Bangla/Banglish aware.) */
    fun bestTitleIndex(query: String, titles: List<String>): Int =
        YouTubeGuard.bestTitleIndex(query, titles)

}
