package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.3: full screen text builder and app-window selection (shade rejected). */
class ScreenTextTest1193 {

    @Test
    fun whatsappListWithEightRowsIncludesEveryRowName() {
        val lines = ArrayList<String>()
        lines.add("WhatsApp")
        lines.add("Search")
        lines.add("Camera")
        val rows = listOf(
            "Badsha M", "বাচ্চা", "আম্মু", "Shahid", "Office Group", "Rakib", "Sumon vai", "Meta AI"
        )
        for (r in rows) {
            lines.add(r)
            lines.add("Last message preview for $r")
            lines.add("10:32")
        }
        lines.add("Chats")
        lines.add("Updates")
        lines.add("Communities")
        lines.add("Calls")
        val text = ScreenText.build(lines)
        for (r in rows) assertTrue("missing row $r", text.contains(r))
        assertTrue(text.contains("WhatsApp"))
        assertFalse(text.contains("stopped at"))
        assertFalse(text.contains("node limit"))
    }

    @Test
    fun truncationIsNeverSilent() {
        val lines = List(50) { "line $it with some text" }
        val capped = ScreenText.build(lines, charCap = 60)
        assertTrue(capped.contains("line 0"))
        assertTrue(capped.contains("stopped at 60 characters"))
        val nodeCapped = ScreenText.build(listOf("A", "B"), nodeCapHit = true)
        assertTrue(nodeCapped.contains("A"))
        assertTrue(nodeCapped.contains("node limit"))
    }

    @Test
    fun blankAndDuplicateLinesAreSkipped() {
        val text = ScreenText.build(listOf("Badsha M", "", "Badsha M", "   ", "Chats"))
        assertEquals("Badsha M\nChats", text)
    }

    @Test
    fun shadedWindowOnlyIsRejected() {
        val shade = ScreenText.Window("com.android.systemui", ScreenText.TYPE_APPLICATION, isActive = true, isFocused = true, layer = 90)
        val quick = ScreenText.Window("com.android.systemui", ScreenText.TYPE_APPLICATION, isActive = false, isFocused = false, layer = 91)
        assertEquals(-1, ScreenText.pickAppWindow(listOf(shade, quick)))
        assertEquals(-1, ScreenText.pickAppWindow(emptyList()))
        assertTrue(ScreenText.isSystemWindow("com.android.systemui"))
        assertFalse(ScreenText.isSystemWindow("com.whatsapp"))
    }

    @Test
    fun appWindowIsPickedOverShadeAndInactiveWindows() {
        val waBehind = ScreenText.Window("com.whatsapp", ScreenText.TYPE_APPLICATION, isActive = false, isFocused = false, layer = 2)
        val shade = ScreenText.Window("com.android.systemui", ScreenText.TYPE_APPLICATION, isActive = true, isFocused = true, layer = 90)
        val youtube = ScreenText.Window("com.google.android.youtube", ScreenText.TYPE_APPLICATION, isActive = true, isFocused = true, layer = 5)
        val ime = ScreenText.Window("com.google.android.inputmethod.latin", 2, isActive = true, isFocused = false, layer = 99)
        assertEquals(2, ScreenText.pickAppWindow(listOf(waBehind, shade, youtube, ime)))
        // Only the WhatsApp app window (behind the shade): still the app window, never the shade.
        assertEquals(0, ScreenText.pickAppWindow(listOf(waBehind, shade)))
    }
}
