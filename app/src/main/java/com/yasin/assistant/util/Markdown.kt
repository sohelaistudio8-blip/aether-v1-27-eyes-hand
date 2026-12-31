package com.yasin.assistant.util

/** 1.17: chat text cleaner so bubbles never show raw markdown symbols. Pure Kotlin, unit tested. */
object Markdown {
    fun strip(input: String): String {
        if (input.isEmpty()) return input
        var s = input
        // Code fences and inline code: keep the content, drop the ticks.
        s = s.replace(Regex("```[a-zA-Z0-9_+\\-]*\\n?"), "")
        s = s.replace(Regex("`([^`\\n]+)`"), "$1")
        // Bold / italic / strikethrough markers.
        s = s.replace(Regex("\\*\\*\\*([^*\\n]+)\\*\\*\\*"), "$1")
        s = s.replace(Regex("\\*\\*([^*\\n]+)\\*\\*"), "$1")
        s = s.replace(Regex("__([^_\\n]+)__"), "$1")
        s = s.replace(Regex("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])"), "$1")
        s = s.replace(Regex("~~([^~\\n]+)~~"), "$1")
        // Heading marks at line start.
        s = s.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s+"), "")
        // Bullet marks: "- " or "* " at line start become a real bullet dot.
        s = s.replace(Regex("(?m)^\\s*[-*+]\\s+"), "• ")
        // Links [text](url) -> text (url)
        s = s.replace(Regex("\\[([^\\]\\n]+)\\]\\((https?://[^)\\s]+)\\)"), "$1 ($2)")
        return s
    }
}
