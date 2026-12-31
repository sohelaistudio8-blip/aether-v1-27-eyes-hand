package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactNameTest {
    @Test
    fun fillerWordsAreNeverAName() {
        assertEquals("", ContactName.clean("একজন"))
        assertEquals("", ContactName.clean("একজন কে"))
        assertEquals("বাদশাহ এমকে", ContactName.clean("একজন কে বাদশাহ এমকে"))
        assertEquals("Badsha M", ContactName.clean("Badsha M"))
    }
}
