package com.yasin.assistant.data.memory

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** 1.17: memory JSON export/import and old-notes conversion. */
class MemoryJsonTest {

    @Test
    fun exportParseRoundTrip() {
        val items = listOf(
            MemoryJson.Item("My shop is in Dhaka", "user", 1000L, 2000L, true),
            MemoryJson.Item("Client Badsha prefers WhatsApp", "chat", 1500L, 1600L, false)
        )
        val parsed = MemoryJson.parse(MemoryJson.export(items))
        assertEquals(2, parsed.size)
        assertEquals("My shop is in Dhaka", parsed[0].fact)
        assertEquals("user", parsed[0].source)
        assertEquals(2000L, parsed[0].updatedAt)
        assertFalse(parsed[1].enabled)
    }

    @Test
    fun badJsonRejected() {
        assertThrows(IllegalArgumentException::class.java) { MemoryJson.parse("not json") }
        assertThrows(IllegalArgumentException::class.java) { MemoryJson.parse("{\"kind\":\"other\"}") }
    }

    @Test
    fun parseSkipsEmptyFacts() {
        val json = "{\"kind\":\"memory\",\"memories\":[{\"fact\":\"  \"},{\"fact\":\"Keep this\"}]}"
        val parsed = MemoryJson.parse(json)
        assertEquals(1, parsed.size)
        assertEquals("Keep this", parsed[0].fact)
    }

    @Test
    fun legacyNotesConverted() {
        val root = JSONObject().put("a1", JSONArray().put("lesson one").put("  ").put("lesson two"))
        val notes = MemoryJson.legacyAgentNotes(root, 500L)
        assertEquals(2, notes.size)
        assertEquals("lesson one", notes[0].fact)
        assertEquals(500L, notes[0].createdAt)

        val calls = JSONArray().put(JSONObject().put("who", "Badsha").put("note", "wants 2 videos").put("at", 700L)).put(JSONObject().put("who", "X").put("note", " "))
        val callItems = MemoryJson.legacyCallNotes(calls)
        assertEquals(1, callItems.size)
        assertEquals("Badsha: wants 2 videos", callItems[0].fact)
        assertEquals(700L, callItems[0].createdAt)
    }
}
