package com.yasin.assistant.data.memory

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 1.17: Room memory operations with explicit user control. */
class MemoryRepo(private val context: Context) {

    private val db = MemoryDb.get(context)
    private val dao = db.memoryDao()

    /** Replaces every memory in one transaction (backup restore). */
    suspend fun replaceAll(items: List<MemoryEntity>) = withContext(Dispatchers.IO) {
        db.withTransaction {
            dao.clearAll()
            items.forEach { dao.insert(it) }
        }
    }

    suspend fun all(): List<MemoryEntity> = withContext(Dispatchers.IO) { dao.getAll() }

    suspend fun search(query: String): List<MemoryEntity> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) dao.getEnabled() else dao.search(q)
    }

    suspend fun enabled(): List<MemoryEntity> = withContext(Dispatchers.IO) { dao.getEnabled() }

    suspend fun save(fact: String, source: String): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.insert(MemoryEntity(fact = fact.trim().take(1000), source = source.trim().ifBlank { "user" }.take(120), createdAt = now, updatedAt = now, enabled = true))
    }

    suspend fun update(id: Long, fact: String) = withContext(Dispatchers.IO) {
        dao.updateFact(id, fact.trim().take(1000), System.currentTimeMillis())
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.setEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) { dao.delete(id) }

    suspend fun clearAll() = withContext(Dispatchers.IO) { dao.clearAll() }

    /** Export to a JSON string. The caller writes it to the file Yasin picked. */
    suspend fun exportJson(): String {
        val items = all().map { MemoryJson.Item(it.fact, it.source, it.createdAt, it.updatedAt, it.enabled) }
        return MemoryJson.export(items)
    }

    /** Import from JSON text. Returns how many facts were added. Duplicates are skipped. */
    suspend fun importJson(json: String): Int {
        val items = MemoryJson.parse(json)
        return insertNew(items)
    }

    /**
     * Copy the old JSON notes (agent_memory.json and call_notes.json) into Room.
     * The old files are NOT changed or deleted, so nothing is lost.
     */
    suspend fun importLegacyNotes(): Int {
        val out = ArrayList<MemoryJson.Item>()
        val now = System.currentTimeMillis()
        try {
            val f = File(context.filesDir, "agent_memory.json")
            if (f.exists()) out.addAll(MemoryJson.legacyAgentNotes(JSONObject(f.readText(Charsets.UTF_8)), now))
        } catch (e: Exception) {}
        try {
            val f = File(context.filesDir, "call_notes.json")
            if (f.exists()) out.addAll(MemoryJson.legacyCallNotes(JSONArray(f.readText(Charsets.UTF_8))))
        } catch (e: Exception) {}
        return insertNew(out)
    }

    private suspend fun insertNew(items: List<MemoryJson.Item>): Int = withContext(Dispatchers.IO) {
        val existing = dao.getAll().map { it.fact }.toHashSet()
        var added = 0
        for (m in items) {
            if (m.fact.isBlank() || existing.contains(m.fact)) continue
            dao.insert(MemoryEntity(fact = m.fact, source = m.source, createdAt = m.createdAt, updatedAt = m.updatedAt, enabled = m.enabled))
            existing.add(m.fact)
            added++
        }
        added
    }
}
