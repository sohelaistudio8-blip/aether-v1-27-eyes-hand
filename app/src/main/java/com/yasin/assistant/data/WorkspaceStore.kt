package com.yasin.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 1.20.0: virtual computer workspace for Yasin and the agents.
 * Notes, files and tasks live in one folder per agent (jarvis, editor, manager, munshi, ...).
 * A delete always needs Yasin's confirmation card first (checked by ActionGuard/ToolExecutor).
 * Pure helpers (folderName, matches, newId) are unit-testable without Android.
 */
class WorkspaceStore(context: Context) {

    data class Item(
        val id: String,
        val kind: String,       // note, file, task
        val folder: String,
        val title: String,
        val content: String,
        val done: Boolean = false,
        val at: Long = System.currentTimeMillis()
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("kind", kind).put("folder", folder).put("title", title)
            .put("content", content).put("done", done).put("at", at)

        companion object {
            fun fromJson(o: JSONObject): Item = Item(
                o.optString("id"), o.optString("kind"), o.optString("folder"),
                o.optString("title"), o.optString("content"), o.optBoolean("done", false), o.optLong("at")
            )
        }
    }

    private val file = File(context.filesDir, "workspace.json")

    private fun read(): JSONArray = try {
        if (file.exists()) JSONArray(file.readText()) else JSONArray()
    } catch (e: Exception) { JSONArray() }

    private fun write(arr: JSONArray) {
        try { file.writeText(arr.toString()) } catch (e: Exception) {}
    }

    fun all(): List<Item> {
        val arr = read()
        val out = ArrayList<Item>()
        for (i in 0 until arr.length()) {
            try { out.add(Item.fromJson(arr.getJSONObject(i))) } catch (e: Exception) {}
        }
        return out.sortedByDescending { it.at }
    }

    fun inFolder(folder: String, kind: String = ""): List<Item> {
        val f = folder.trim().lowercase()
        return all().filter { (f.isEmpty() || it.folder == f) && (kind.isEmpty() || it.kind == kind) }
    }

    fun search(query: String): List<Item> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return all().filter { matches(it.title, it.content, q) }
    }

    fun add(kind: String, folder: String, title: String, content: String): Item {
        val arr = read()
        val item = Item(
            id = newId(kind),
            kind = kind,
            folder = folderName(folder),
            title = title.trim().ifBlank { kind },
            content = content
        )
        arr.put(item.toJson())
        write(arr)
        return item
    }

    fun setDone(id: String, done: Boolean): Boolean = update(id) { it.copy(done = done) }

    /** Delete one item. Callers must ask Yasin first (confirmation card). */
    fun delete(id: String): Item? {
        val arr = read()
        var removed: Item? = null
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id && removed == null) {
                removed = Item.fromJson(o)
            } else kept.put(o)
        }
        if (removed != null) write(kept)
        return removed
    }

    private fun update(id: String, change: (Item) -> Item): Boolean {
        val arr = read()
        var changed = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) {
                arr.put(i, change(Item.fromJson(o)).toJson())
                changed = true
            }
        }
        if (changed) write(arr)
        return changed
    }

    /** Short text answer for the workspace tool. */
    fun describe(items: List<Item>): String {
        if (items.isEmpty()) return "Workspace is empty for this folder."
        return items.joinToString("\n") { it ->
            val mark = if (it.kind == "task") (if (it.done) "[x] " else "[ ] ") else ""
            val body = it.content.replace(Regex("\\s+"), " ").take(120)
            "${it.id} | ${it.kind} | ${it.folder} | $mark${it.title}" + (if (body.isNotBlank() && body != it.title) " — $body" else "")
        }
    }

    companion object {
        /** Known built-in agent folders. */
        val BUILTIN_FOLDERS = listOf("jarvis", "editor", "manager", "munshi")

        /** Safe folder name from an agent id, name or free word (never a path). */
        fun folderName(raw: String): String {
            val clean = raw.trim().lowercase().replace(Regex("[^a-z0-9\\u0980-\\u09FF_-]"), "")
            return clean.take(24).ifBlank { "jarvis" }
        }

        fun matches(title: String, content: String, queryLower: String): Boolean {
            val q = queryLower.trim().lowercase()
            if (q.isEmpty()) return false
            return title.lowercase().contains(q) || content.lowercase().contains(q)
        }

        fun newId(kind: String): String {
            val p = when (kind) {
                "file" -> "f"
                "task" -> "t"
                else -> "n"
            }
            return p + System.currentTimeMillis().toString(36) + (100..999).random()
        }
    }
}
