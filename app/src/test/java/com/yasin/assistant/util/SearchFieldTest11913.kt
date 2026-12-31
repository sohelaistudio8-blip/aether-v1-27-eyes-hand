package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.13: WhatsApp search page field is a search box, never the message box. */
class SearchFieldTest11913 {

    @Test
    fun searchFieldsAreDetectedAndMessageBoxIsNot() {
        assertTrue(SearchField.isSearchField(SearchField.Node(hint = "Search")))
        assertTrue(SearchField.isSearchField(SearchField.Node(text = "Ask Meta AI or Search")))
        assertTrue(SearchField.isSearchField(SearchField.Node(hint = "খুঁজুন")))
        assertTrue(SearchField.isSearchField(SearchField.Node(desc = "Search chats")))
        assertTrue(SearchField.isSearchField(SearchField.Node(id = "com.whatsapp:id/search_src_text")))
        assertTrue(SearchField.isSearchField(SearchField.Node(text = "Search")))
        assertFalse(SearchField.isSearchField(SearchField.Node(hint = "Type a message")))
        assertFalse(SearchField.isSearchField(SearchField.Node(text = "", id = "com.whatsapp:id/entry", desc = "Message")))
    }

    @Test
    fun messageBoxSkipsTheSearchField() {
        val search = SearchField.Node(text = "Ask Meta AI or Search", id = "com.whatsapp:id/search_src_text")
        val message = SearchField.Node(hint = "Type a message", id = "com.whatsapp:id/entry")
        val kept = SearchField.messageFields(listOf(search, message))
        assertEquals(1, kept.size)
        assertEquals("com.whatsapp:id/entry", kept[0].id)
        // Search page with only the search field: no message box is left to pick.
        assertTrue(SearchField.messageFields(listOf(search)).isEmpty())
    }
}
