package com.yasin.assistant.util

/**
 * 1.20.0: sentence-by-sentence speech chunks (pure Kotlin, unit-testable).
 * The first sentence is sent to TTS at once so sound starts sooner; the rest follow while it plays.
 * A very long sentence is split on commas/spaces so no single request is huge.
 */
object SpeechChunks {
    const val MAX_CHUNK_CHARS = 160
    const val MAX_CHUNKS = 6

    private val ENDERS = charArrayOf('\n', '।', '.', '?', '!', '…', ';', ':', ',')

    fun chunk(textIn: String, maxLen: Int = MAX_CHUNK_CHARS): List<String> {
        val text = textIn.trim()
        if (text.isEmpty()) return emptyList()
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        for (ch in text) {
            if (ch in ENDERS) {
                if (ch != '…' || cur.isNotEmpty()) cur.append(ch)
                val s = cur.toString().trim()
                if (s.any { it.isLetterOrDigit() }) parts.add(s)
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
        }
        val tail = cur.toString().trim()
        if (tail.any { it.isLetterOrDigit() }) parts.add(tail)
        if (parts.isEmpty()) return listOf(text.take(maxLen.coerceAtLeast(20)))
        // Join tiny pieces (for example a short "হ্যাঁ।") with the next piece.
        val merged = ArrayList<String>()
        val buf = StringBuilder()
        for (p in parts) {
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(p)
            if (buf.length >= 12) {
                merged.add(buf.toString().trim())
                buf.setLength(0)
            }
        }
        if (buf.isNotEmpty()) {
            if (merged.isNotEmpty()) merged[merged.size - 1] = (merged[merged.size - 1] + " " + buf).trim()
            else merged.add(buf.toString().trim())
        }
        // Split any piece longer than maxLen at a space (or hard cut when there is no space).
        val bounded = ArrayList<String>()
        for (m in merged) {
            var rest = m
            while (rest.length > maxLen) {
                var cut = rest.lastIndexOf(' ', maxLen)
                if (cut < maxLen / 2) cut = maxLen
                val head = rest.substring(0, cut).trim()
                if (head.isNotEmpty()) bounded.add(head)
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) bounded.add(rest)
        }
        // Cap the number of TTS requests; fold the tail into the last chunk.
        if (bounded.size > MAX_CHUNKS) {
            val head = bounded.take(MAX_CHUNKS - 1)
            val rest = bounded.drop(MAX_CHUNKS - 1).joinToString(" ")
            return head + rest
        }
        return bounded
    }
}
