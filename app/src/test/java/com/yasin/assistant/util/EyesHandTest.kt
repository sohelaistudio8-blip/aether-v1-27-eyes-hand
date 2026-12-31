package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eyes+Hand confidence gates: ambiguous fuzzy matches must never guess-tap. */
class EyesHandTest {

    private fun el(i: Int, label: String, visible: Boolean = true) = ScreenSnapshot.Element(
        index = i, text = label, desc = "", hint = "", viewId = "", className = "",
        left = 0, top = i * 100, right = 400, bottom = i * 100 + 80,
        clickable = true, editable = false, visible = visible, enabled = true,
        focused = false, selected = false, checked = false, scrollable = false,
        password = false
    )

    @Test
    fun ambiguousFirstTokenMatchIsRejected() {
        // "Badsha" scores 92 against both rows: no safe winner.
        assertEquals(-1, ScreenEye.bestIndex("Badsha", listOf("Badsha M", "Badsha Khan")))
    }

    @Test
    fun exactMatchStillWins() {
        assertEquals(1, ScreenEye.bestIndex("Badsha M", listOf("Badsha Khan", "Badsha M")))
    }

    @Test
    fun snapshotMatchRequiresMarginAndVisibility() {
        val els = listOf(el(0, "Badsha M"), el(1, "Badsha Khan"), el(2, "Badsha M", visible = false))
        assertNull(ScreenSnapshot.bestLabelMatch("Badsha", els))
        assertEquals(0, ScreenSnapshot.bestLabelMatch("Badsha M", els)?.index)
    }

    @Test
    fun staleSnapshotIsDetected() {
        val snap = ScreenSnapshot.Snapshot(atMs = 1000, packageName = "x", capped = false, elements = emptyList())
        assertTrue(snap.isStale(nowMs = 3000))
    }
}
