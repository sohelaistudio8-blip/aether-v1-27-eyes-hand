package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19: chat-list contact matching (Bangla + English) and lesson rules. */
class ContactMatch119Test {

    @Test
    fun banglaNameMatchesExactly() {
        val names = listOf("Badsha M", "বাচ্চা", "আম্মু", "Office Group")
        assertEquals(1, ChatListMatcher.bestIndex("বাচ্চা", names))
        assertEquals(100, ChatListMatcher.score("বাচ্চা", "বাচ্চা"))
    }

    @Test
    fun banglaAndEnglishSpellingsMatch() {
        // "Baccha" typed in English should find the Bangla chat name "বাচ্চা".
        assertTrue(ChatListMatcher.score("Baccha", "বাচ্চা") >= 72)
        assertTrue(ChatListMatcher.score("baccha", "বাচ্চা") >= 72)
        assertTrue(ChatListMatcher.score("বাচ্চা", "Baccha") >= 72)
        assertTrue(ChatListMatcher.score("baccha", "বাচ্চা蚕") >= 72)
    }

    @Test
    fun rowWithPreviewLineStillMatches() {
        assertEquals(100, ChatListMatcher.score("বাচ্চা", "বাচ্চা\nকাল আসব"))
        assertTrue(ChatListMatcher.score("বাচ্চা", "বাচ্চা\nকাল আসব") >= 90)
    }

    @Test
    fun smallTypoAndPrefixMatch() {
        assertTrue(ChatListMatcher.score("Badsha", "Badsha M") >= 80)
        assertTrue(ChatListMatcher.score("Badsh", "Badsha M") >= 72)
        assertTrue(ChatListMatcher.score("Badsha", "Badshaa") >= 72)
        assertTrue(ChatListMatcher.score("badsha m", "Badsha M") >= 95)
    }

    @Test
    fun badshaVariantsAndSplitRowMatch() {
        // 1.19.2: "Badsha M" with/without initials, spaces, case, and split over two text nodes.
        assertEquals(100, ChatListMatcher.score("Badsha M", " badsha m "))
        assertTrue(ChatListMatcher.score("Badsha M", "Badsha") >= 72)
        assertTrue(ChatListMatcher.score("Badsha", "Badsha M") >= 72)
        assertEquals(95, ChatListMatcher.score("Badsha M", "BadshaM"))
        val joined = ChatListMatcher.joinRow(listOf("Badsha", "M"))
        assertEquals("badsha m", joined)
        assertEquals(100, ChatListMatcher.score("Badsha M", joined))
        assertEquals(1, ChatListMatcher.bestIndex("Badsha M", listOf("আম্মু", joined, "Office")))
    }

    @Test
    fun wrongNameIsRejected() {
        assertTrue(ChatListMatcher.score("বাচ্চা", "আম্মু") < 72)
        assertTrue(ChatListMatcher.score("Badsha", "Meta AI") < 72)
        assertEquals(-1, ChatListMatcher.bestIndex("বাচ্চা", listOf("আম্মু", "Office", "Meta AI")))
        assertEquals(0, ChatListMatcher.score("", "বাচ্চা"))
        assertFalse(ChatListMatcher.sameScreen(emptyList(), listOf("a")))
    }

    @Test
    fun endOfListDetection() {
        assertTrue(ChatListMatcher.sameScreen(listOf("A", "B"), listOf(" a ", "b")))
        assertFalse(ChatListMatcher.sameScreen(listOf("A", "B"), listOf("C", "D")))
    }

    @Test
    fun lessonCleaningAndDuplicates() {
        assertEquals("", LessonRules.clean("  ab "))
        assertEquals("ei jinis mone rakho", LessonRules.clean("ei   jinis\nmone rakho"))
        assertEquals("user", LessonRules.sourceOf("weird"))
        assertEquals("correction", LessonRules.sourceOf("CORRECTION"))
        assertEquals(500, LessonRules.clean("x".repeat(900)).length)
        assertTrue(LessonRules.duplicate(listOf("Keep replies short"), " keep replies short "))
        assertFalse(LessonRules.duplicate(listOf("Keep replies short"), "Send photo by 5 pm"))
    }

    @Test
    fun lessonPromptBlockListsLessonsAndToldTips() {
        val lessons = listOf(
            LessonRules.Lesson(1, "agentA", "Client Badsha likes short replies", "user", 10),
            LessonRules.Lesson(2, "", "Backup the file before editing", "correction", 20),
            LessonRules.Lesson(3, "", "Close the keyboard before tapping send", "tip", 30)
        )
        val block = LessonRules.promptBlock("agentA", lessons)
        assertTrue(block.contains("Client Badsha likes short replies"))
        assertTrue(block.contains("Backup the file before editing"))
        assertTrue(block.contains("TIPS ALREADY TAUGHT"))
        assertTrue(block.contains("Close the keyboard before tapping send"))
        assertTrue(LessonRules.teachingInstruction(true).contains("Learn-while-chatting is ON"))
        assertTrue(LessonRules.teachingInstruction(false).contains("OFF"))
    }
}
