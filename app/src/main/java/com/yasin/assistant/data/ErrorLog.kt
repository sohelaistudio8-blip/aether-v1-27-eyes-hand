package com.yasin.assistant.data

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 1.17: small on-phone ring buffer of the last errors, shown on the Device monitor screen. */
object ErrorLog {
    private const val FILE = "error_log.json"
    private const val MAX = 15

    @Synchronized
    fun add(context: Context, where: String, message: String) {
        try {
            val f = File(context.filesDir, FILE)
            val arr = if (f.exists()) try { JSONArray(f.readText(Charsets.UTF_8)) } catch (e: Exception) { JSONArray() } else JSONArray()
            val list = ArrayList<String>()
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
            val time = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
            list.add("$time · $where: ${message.replace("\n", " ").take(140)}")
            val out = JSONArray()
            for (s in list.takeLast(MAX)) out.put(s)
            f.writeText(out.toString(), Charsets.UTF_8)
        } catch (e: Exception) {}
    }

    fun load(context: Context): List<String> {
        return try {
            val f = File(context.filesDir, FILE)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun clear(context: Context) {
        try { File(context.filesDir, FILE).writeText("[]", Charsets.UTF_8) } catch (e: Exception) {}
    }
}
