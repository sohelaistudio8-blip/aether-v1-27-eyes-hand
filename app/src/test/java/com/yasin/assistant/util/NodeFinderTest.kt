package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Node finder: a text node whose clickable parent is the real button. */
class NodeFinderTest {

    @Test
    fun textMatchesAnyNode() {
        assertTrue(NodeFinder.textMatches("Send", "send"))
        assertTrue(NodeFinder.textMatches("  Message  ", "message", exact = true))
        assertFalse(NodeFinder.textMatches("Send", "", exact = false))
        assertFalse(NodeFinder.textMatches("Send message", "send", exact = true))
    }

    @Test
    fun nearestClickableAncestorOfATextNodeIsFound() {
        // Chain: TextView "Message" (not clickable) -> FrameLayout (not clickable) -> ImageButton/Button (clickable) -> parent.
        val chain = listOf(false, false, true, true)
        val idx = NodeFinder.nearestClickable(chain)
        assertEquals(2, idx)
    }

    @Test
    fun clickableNodeItselfIsUsedFirst() {
        assertEquals(0, NodeFinder.nearestClickable(listOf(true, true)))
    }

    @Test
    fun noClickableAncestorGivesMinusOne() {
        assertEquals(-1, NodeFinder.nearestClickable(listOf(false, false, false)))
        assertEquals(-1, NodeFinder.nearestClickable(emptyList()))
    }

    @Test
    fun ratioPointStaysInsideTheScreen() {
        val (x, y) = NodeFinder.ratioPoint(720, 1497, 0.93f, 0.94f)
        assertEquals(669.6f, x, 0.1f)
        assertEquals(1407.18f, y, 0.1f)
        val (x2, y2) = NodeFinder.ratioPoint(720, 1497, 2f, -1f)
        assertTrue(x2 <= 718f && y2 >= 2f)
    }

    @Test
    fun tickTextsAreRecognised() {
        assertTrue(NodeFinder.isTick("Sent"))
        assertTrue(NodeFinder.isTick("✓✓"))
        assertTrue(NodeFinder.isTick("পাঠানো হয়েছে"))
        assertFalse(NodeFinder.isTick("Hello Yasin"))
    }
}
