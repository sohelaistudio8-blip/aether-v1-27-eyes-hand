package com.yasin.assistant.data

import com.yasin.assistant.data.history.AgentTaskEntity
import com.yasin.assistant.data.history.ChatEntity
import com.yasin.assistant.data.history.ChatMsgEntity
import com.yasin.assistant.data.history.LessonEntity
import com.yasin.assistant.data.memory.MemoryEntity
import org.json.JSONArray
import org.json.JSONObject

/** JSON form of the Room tables inside a backup file (pure Kotlin, unit tested). */
object BackupTables {

    data class History(
        val chats: List<ChatEntity>,
        val messages: List<ChatMsgEntity>,
        val tasks: List<AgentTaskEntity>,
        val lessons: List<LessonEntity>
    )

    /** null means the backup has no such section, so the phone's data must be kept. */
    data class Tables(val history: History?, val memories: List<MemoryEntity>?)

    private fun <T> array(items: List<T>, f: (T) -> JSONObject) = JSONArray().also { a -> items.forEach { a.put(f(it)) } }

    private fun <T> list(a: JSONArray, f: (JSONObject) -> T): List<T> = (0 until a.length()).map { f(a.getJSONObject(it)) }

    fun encode(root: JSONObject, h: History, memories: List<MemoryEntity>) {
        root.put("history", JSONObject()
            .put("chats", array(h.chats) { JSONObject().put("id", it.id).put("title", it.title).put("createdAt", it.createdAt).put("updatedAt", it.updatedAt) })
            .put("messages", array(h.messages) { JSONObject().put("id", it.id).put("chatId", it.chatId).put("role", it.role).put("text", it.text).put("at", it.at) })
            .put("tasks", array(h.tasks) { JSONObject().put("id", it.id).put("agentId", it.agentId).put("agentName", it.agentName).put("summary", it.summary).put("at", it.at) })
            .put("lessons", array(h.lessons) { JSONObject().put("id", it.id).put("agentId", it.agentId).put("text", it.text).put("source", it.source).put("at", it.at) }))
        root.put("memories", array(memories) {
            JSONObject().put("id", it.id).put("fact", it.fact).put("source", it.source)
                .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt).put("enabled", it.enabled)
        })
    }

    /** Throws when a section is present but damaged, before anything on the phone is changed. */
    fun decode(root: JSONObject): Tables {
        val history = if (!root.has("history")) null else root.getJSONObject("history").let { h ->
            History(
                list(h.getJSONArray("chats")) { ChatEntity(it.getString("id"), it.getString("title"), it.getLong("createdAt"), it.getLong("updatedAt")) },
                list(h.getJSONArray("messages")) { ChatMsgEntity(it.getLong("id"), it.getString("chatId"), it.getString("role"), it.getString("text"), it.getLong("at")) },
                list(h.getJSONArray("tasks")) { AgentTaskEntity(it.getLong("id"), it.getString("agentId"), it.getString("agentName"), it.getString("summary"), it.getLong("at")) },
                list(h.getJSONArray("lessons")) { LessonEntity(it.getLong("id"), it.getString("agentId"), it.getString("text"), it.getString("source"), it.getLong("at")) }
            )
        }
        val memories = if (!root.has("memories")) null else list(root.getJSONArray("memories")) {
            MemoryEntity(it.getLong("id"), it.getString("fact"), it.getString("source"), it.getLong("createdAt"), it.getLong("updatedAt"), it.getBoolean("enabled"))
        }
        return Tables(history, memories)
    }
}
