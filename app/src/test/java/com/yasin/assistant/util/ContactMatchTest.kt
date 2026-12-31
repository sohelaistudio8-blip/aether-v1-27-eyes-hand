package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.16: fuzzy contact match, "Badsha" -> "Badsha M". */
class ContactMatchTest {

    @Test
    fun badshaMatchesBadshaM() {
        assertEquals(90, ContactMatch.score("Badsha", "Badsha M"))
        assertTrue(ContactMatch.score("badsha", "Badsha M") > 0)
    }

    @Test
    fun exactMatchWins() {
        assertEquals(100, ContactMatch.score("Badsha M", "Badsha M"))
    }

    @Test
    fun fullTokenMatchWorks() {
        assertTrue(ContactMatch.score("Badsha", "Md Badsha Hossain") >= 85)
    }

    @Test
    fun typoStillMatches() {
        assertTrue(ContactMatch.score("Badsha", "Badsha M") > ContactMatch.score("Badsha", "Karim"))
        assertTrue(ContactMatch.score("Badsa", "Badsha M") >= 55)
    }

    @Test
    fun unrelatedNameDoesNotMatch() {
        assertEquals(0, ContactMatch.score("Badsha", "Karim Uddin"))
        assertEquals(0, ContactMatch.score("", "Badsha M"))
    }

    @Test
    fun groupChatDoesNotBeatTheRealPerson() {
        assertTrue(ContactMatch.isGroupLike("Badsha Fans Group"))
        assertTrue(ContactMatch.score("Badsha", "Badsha M") > ContactMatch.score("Badsha", "Badsha Fans Group"))
        assertTrue(ContactMatch.score("Badsha", "Badsha Fans Group") < 70)
        assertEquals(1, ContactMatch.bestIndex("Badsha", listOf("Badsha Fans Group", "Badsha M")))
        // If the user names the group, it still matches.
        assertTrue(ContactMatch.score("Badsha Fans Group", "Badsha Fans Group") == 100)
    }

    @Test
    fun bestIndexPicksTheRealContact() {
        val rows = listOf("Karim Uddin", "Badsha M", "Badsha Khan", "Rahim")
        assertEquals(1, ContactMatch.bestIndex("Badsha M", rows))
        assertTrue(ContactMatch.bestIndex("Badsha", rows) in 1..2)
        assertEquals(-1, ContactMatch.bestIndex("Nadia", rows))
    }
}
