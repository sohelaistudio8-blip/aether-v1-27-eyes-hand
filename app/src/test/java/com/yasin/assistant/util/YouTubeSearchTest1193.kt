package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.3: YouTube search entry picker (mic never picked) and voice overlay detection. */
class YouTubeSearchTest1193 {

    private fun node(desc: String = "", text: String = "", id: String = "", clickable: Boolean = true, editable: Boolean = false, top: Int = 100, left: Int = 0) =
        YouTubeSearch.Node(text = text, desc = desc, id = id, clickable = clickable, editable = editable, top = top, left = left, right = left + 80, bottom = top + 60)

    private fun ytHome() = listOf(
        node(desc = "Home", top = 1800),
        node(desc = "Shorts", top = 1800),
        node(desc = "Create", top = 1800),
        node(desc = "Voice search", top = 110, left = 520),
        node(desc = "Search YouTube", top = 110, left = 600),
        node(desc = "Account", top = 110, left = 670)
    )

    @Test
    fun youtubeSearchIconIsPickedAndMicIsNeverPicked() {
        val nodes = ytHome()
        val pick = YouTubeSearch.pickSearchEntry(nodes)
        assertNotNull(pick)
        assertEquals("Search YouTube", nodes[pick!!].desc)
        val ranked = YouTubeSearch.rankSearchEntries(nodes)
        assertFalse(ranked.contains(3)) // Voice search
        assertEquals(4, ranked.first()) // Search YouTube
    }

    @Test
    fun micOnlyScreenGivesNoSearchEntry() {
        val nodes = listOf(
            node(desc = "Voice search", top = 110),
            node(desc = "Navigate up", top = 80),
            node(desc = "Close", top = 80),
            node(desc = "Try saying", top = 700),
            node(desc = "Listening...", top = 500)
        )
        assertNull(YouTubeSearch.pickSearchEntry(nodes))
        assertTrue(YouTubeSearch.rankSearchEntries(nodes).isEmpty())
        assertTrue(YouTubeSearch.isVoiceNode(node(desc = "Voice search")))
        assertTrue(YouTubeSearch.isVoiceNode(node(id = "com.google.android.youtube:id/voice_search_button")))
    }

    @Test
    fun descVariantsAndResourceIdAreRanked() {
        val descSearch = listOf(node(desc = "Voice search"), node(desc = "Search"))
        assertEquals(1, YouTubeSearch.pickSearchEntry(descSearch))
        val idOnly = listOf(node(desc = "Voice search"), node(id = "com.google.android.youtube:id/search_icon", desc = "Search YouTube"))
        assertEquals(1, YouTubeSearch.pickSearchEntry(idOnly))
        val searchBar = listOf(node(desc = "Search", clickable = true, top = 200), node(desc = "Search YouTube", top = 110))
        assertEquals(1, YouTubeSearch.rankSearchEntries(searchBar).first())
        assertEquals(2, YouTubeSearch.rankSearchEntries(searchBar).size)
        assertTrue(YouTubeSearch.isSearchId("com.google.android.youtube:id/search_icon"))
        assertTrue(YouTubeSearch.isSearchId("com.google.android.youtube:id/menu_search"))
        assertFalse(YouTubeSearch.isSearchId("com.google.android.youtube:id/mic"))
    }

    @Test
    fun searchFieldIsPickedOnSearchScreen() {
        val nodes = listOf(
            node(desc = "Back", clickable = true),
            node(desc = "Voice search", clickable = true),
            node(desc = "Search", id = "com.google.android.youtube:id/search_edit_text", clickable = true, editable = true, top = 110)
        )
        assertEquals(2, YouTubeSearch.pickSearchField(nodes))
        assertNull(YouTubeSearch.pickSearchField(listOf(node(desc = "Voice search"), node(desc = "Cancel"))))
    }

    @Test
    fun voiceOverlayIsDetected() {
        assertTrue(YouTubeSearch.isVoiceOverlay(listOf("Close", "Voice", "Song", "Listening...", "Try saying")))
        // A home-screen mic with desc "Voice search" is not the overlay (the home screen must not be closed).
        assertFalse(YouTubeSearch.isVoiceOverlay(listOf("Voice search", "Navigate up", "Search YouTube", "Voice search")))
        assertFalse(YouTubeSearch.isVoiceOverlay(listOf("Search YouTube", "Home", "Shorts", "Subscriptions")))
    }

    @Test
    fun elapsedClockParserAcceptsPlayerTimesOnly() {
        assertEquals(42, YouTubeCheck.clockSeconds("0:42"))
        assertEquals(83, YouTubeCheck.clockSeconds("1:23"))
        assertEquals(42, YouTubeCheck.clockSeconds("0:42 / 3:10"))
        assertEquals(62, YouTubeCheck.clockSeconds("-1:02"))
        assertEquals(3723, YouTubeCheck.clockSeconds("1:02:03"))
        assertNull(YouTubeCheck.clockSeconds("Song 2:30"))
        assertNull(YouTubeCheck.clockSeconds("Badsha M"))
        assertNull(YouTubeCheck.clockSeconds("9:99"))
        // Playing proof: Pause control or a changed progress/time value.
        assertTrue(YouTubeCheck.playing(true, 0f, 0f))
        assertTrue(YouTubeCheck.playing(false, 0.10f, 0.12f))
        assertFalse(YouTubeCheck.playing(false, 0.10f, 0.10f))
    }

    @Test
    fun entryTagNamesTheStrategy() {
        assertEquals("desc:search youtube", YouTubeSearch.entryTag(node(desc = "Search YouTube")))
        assertEquals("id:search_icon", YouTubeSearch.entryTag(node(id = "com.google.android.youtube:id/search_icon")))
    }
}
