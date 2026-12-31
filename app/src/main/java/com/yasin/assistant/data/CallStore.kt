package com.yasin.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CallNote(val who: String, val number: String, val note: String, val at: Long)

/** Small call-note list kept on the phone (private app file, last 100 notes). */
class CallStore(context: Context) {

    private val file = File(context.filesDir, "call_notes.json")

    fun load(): List<CallNote> {
        val out = ArrayList<CallNote>()
        try {
            if (!file.exists()) return out
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(CallNote(o.optString("who"), o.optString("number"), o.optString("note"), o.optLong("at")))
            }
        } catch (e: Exception) {
            // ignore broken file
        }
        return out
    }

    fun add(who: String, number: String, note: String) {
        val clean = note.trim().take(400)
        if (clean.isEmpty()) return
        try {
            val arr = JSONArray()
            val old = load()
            val start = (old.size - 99).coerceAtLeast(0)
            for (i in start until old.size) {
                val n = old[i]
                arr.put(JSONObject().put("who", n.who).put("number", n.number).put("note", n.note).put("at", n.at))
            }
            arr.put(
                JSONObject().put("who", who.trim().take(80)).put("number", number.trim().take(40))
                    .put("note", clean).put("at", System.currentTimeMillis())
            )
            file.writeText(arr.toString())
        } catch (e: Exception) {
            // ignore storage errors
        }
    }

    fun recentText(count: Int = 5): String {
        val list = load().takeLast(count)
        if (list.isEmpty()) return ""
        val fmt = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US)
        return list.joinToString("\n") { n ->
            val who = n.who.ifBlank { n.number.ifBlank { "unknown" } }
            "- ${fmt.format(java.util.Date(n.at))} · $who: ${n.note}"
        }
    }
}
