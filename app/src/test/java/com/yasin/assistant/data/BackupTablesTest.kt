package com.yasin.assistant.data

import com.yasin.assistant.data.history.AgentTaskEntity
import com.yasin.assistant.data.history.ChatEntity
import com.yasin.assistant.data.history.ChatMsgEntity
import com.yasin.assistant.data.history.LessonEntity
import com.yasin.assistant.data.memory.MemoryEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTablesTest {

    @Test
    fun allTablesSurviveARoundTrip() {
        val history = BackupTables.History(
            listOf(ChatEntity("a", "প্রথম", 1, 2), ChatEntity("b", "Second", 3, 4)),
            listOf(ChatMsgEntity(1, "a", "user", "হ্যালো \"Jarvis\"", 5)),
            listOf(AgentTaskEntity(2, "r", "Researcher", "done", 6)),
            listOf(LessonEntity(3, "", "be brief", "user", 7))
        )
        val memories = listOf(MemoryEntity(4, "likes tea", "user", 8, 9, false))
        val root = JSONObject()
        BackupTables.encode(root, history, memories)
        val out = BackupTables.decode(JSONObject(root.toString()))
        assertEquals(history, out.history)
        assertEquals(memories, out.memories)
    }

    @Test
    fun oldBackupHasNoSectionsSoNothingIsReplaced() {
        val out = BackupTables.decode(JSONObject("""{"app":"AETHER","format":1}"""))
        assertNull(out.history)
        assertNull(out.memories)
    }

    @Test(expected = org.json.JSONException::class)
    fun damagedSectionIsRejected() {
        BackupTables.decode(JSONObject("""{"history":{"chats":[{"id":"a"}]}}"""))
    }
}
