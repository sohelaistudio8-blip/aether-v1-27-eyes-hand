package com.yasin.assistant.util

/**
 * 1.19.13: the WhatsApp search page ("Ask Meta AI or Search") has only one editable field.
 * It must be treated as a search box, never as the chat message box.
 * Pure Kotlin (no Android classes) so it is unit tested on a computer.
 */
object SearchField {

    /** Snapshot of an editable field: hint, content description, view id and shown text. */
    data class Node(
        val hint: String = "",
        val desc: String = "",
        val id: String = "",
        val text: String = ""
    )

    /** True for a search box, by hint, content description, view id or the text shown in it. */
    fun isSearchField(hint: String?, desc: String?, id: String?, text: String?): Boolean {
        val label = "${hint ?: ""} ${desc ?: ""} ${id ?: ""}".lowercase()
        val shown = text.orEmpty().lowercase()
        return label.contains("search") || label.contains("খুঁজ") || shown.startsWith("search") || shown.contains("or search")
    }

    /** Same check on a snapshot node. */
    fun isSearchField(n: Node): Boolean = isSearchField(n.hint, n.desc, n.id, n.text)

    /** The fields messageBox() may accept: search boxes are removed. */
    fun messageFields(fields: List<Node>): List<Node> = fields.filterNot { isSearchField(it) }

    /**
     * 1.20.0: after typing, the real search field must show the typed text.
     * Extra spaces and case are ignored; a chat box must not be mistaken for the search field.
     */
    fun typingLanded(expected: String, actual: String?): Boolean {
        val want = expected.trim().replace(Regex("\\s+"), " ").lowercase()
        if (want.isEmpty()) return false
        val got = actual.orEmpty().trim().replace(Regex("\\s+"), " ").lowercase()
        return got.isNotEmpty() && got.contains(want)
    }

    /** 1.20.0: which search-typing routes to try, in order: set text, focus+set, paste, reopen window. */
    val TYPING_ROUTES = listOf("tap_focus_set_text", "paste", "refind_window", "wait_retry")
}
