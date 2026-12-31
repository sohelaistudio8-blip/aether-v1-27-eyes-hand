package com.yasin.assistant.data.memory

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.17: JSON export/import for memories (pure Kotlin, unit tested).
 * Also converts the old JSON notes (agent_memory.json, call_notes.json) without deleting them.
 */
object MemoryJson {

    data class Item(
        val fact: String,
        val source: String,
        val createdAt: Long,
        val updatedAt: Long,
        val enabled: Boolean
    )

    fun export(items: List<Item>): String {
        val arr = JSONArray()
        for (m in items) {
            arr.put(
                JSONObject()
                    .put("fact", m.fact)
                    .put("source", m.source)
                    .put("createdAt", m.createdAt)
                    .put("updatedAt", m.updatedAt)
                    .put("enabled", m.enabled)
            )
        }
        return JSONObject()
            .put("app", "aether")
            .put("kind", "memory")
            .put("version", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("memories", arr)
            .toString(2)
    }

    /** Reads an exported file. Throws IllegalArgumentException when the file is not an AETHER memory export. */
    fun parse(json: String): List<Item> {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("bad json") }
        if (root.optString("kind") != "memory") throw IllegalArgumentException("not a memory export")
        val arr = root.optJSONArray("memories") ?: throw IllegalArgumentException("no memories")
        val out = ArrayList<Item>()
        val now = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fact = o.optString("fact").trim()
            if (fact.isEmpty()) continue
            out.add(
                Item(
                    fact = fact.take(1000),
                    source = o.optString("source", "import").ifBlank { "import" }.take(120),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now),
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        return out
    }

    /** Old per-agent notes file: JSON object of agentId -> [note strings]. */
    fun legacyAgentNotes(root: JSONObject, now: Long): List<Item> {
        val out = ArrayList<Item>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val agentId = keys.next()
            val arr = root.optJSONArray(agentId) ?: continue
            for (i in 0 until arr.length()) {
                val note = arr.optString(i).trim()
                if (note.isNotEmpty()) out.add(Item(note.take(1000), "old agent note", now, now, true))
            }
        }
        return out
    }

    /** Old call notes file: JSON array of {who, number, note, at}. */
    fun legacyCallNotes(root: JSONArray): List<Item> {
        val out = ArrayList<Item>()
        for (i in 0 until root.length()) {
            val o = root.optJSONObject(i) ?: continue
            val note = o.optString("note").trim()
            if (note.isEmpty()) continue
            val who = o.optString("who").ifBlank { o.optString("number") }
            val at = o.optLong("at", System.currentTimeMillis())
            out.add(Item("$who: $note".take(1000), "old call note", at, at, true))
        }
        return out
    }
}
