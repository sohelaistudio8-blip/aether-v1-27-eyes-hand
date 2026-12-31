package com.yasin.assistant.util

/** Rejects filler words that the model or speech text may pass as a contact name. */
object ContactName {
    private val FILLERS = setOf(
        "একজন", "একজনকে", "ওকে", "তাকে", "তারে", "ওরে", "একটা", "কাউকে", "কেউ",
        "someone", "somebody", "him", "her"
    )

    /** The name without leading filler words; empty when nothing real is left. */
    fun clean(raw: String): String {
        val words = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var i = 0
        while (i < words.size && (words[i].lowercase() in FILLERS || (i > 0 && words[i] == "কে"))) i++
        return words.drop(i).joinToString(" ")
    }
}
