package com.yasin.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** One business client. Stored on the phone only. status is one of [statuses]. */
data class Client(
    val id: String,
    val name: String,
    val platform: String = "",
    val status: String = "new",
    val notes: String = "",
    val followUpDate: String = "" // yyyy-MM-dd, empty = no follow-up
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("platform", platform)
        .put("status", status)
        .put("notes", notes)
        .put("followUpDate", followUpDate)

    companion object {
        val statuses = listOf("new", "quoted", "working", "delivered", "paid")
        fun newId(): String = "cl" + System.currentTimeMillis().toString(36)

        fun normalizeStatus(s: String): String {
            val v = s.trim().lowercase()
            return if (v in statuses) v else "new"
        }

        fun fromJson(o: JSONObject): Client = Client(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name"),
            platform = o.optString("platform"),
            status = normalizeStatus(o.optString("status", "new")),
            notes = o.optString("notes"),
            followUpDate = o.optString("followUpDate")
        )
    }
}

/** Clients are stored in the app's private files. */
class ClientStore(context: Context) {

    private val file = File(context.filesDir, "clients.json")

    fun load(): List<Client> {
        return try {
            if (!file.exists()) return emptyList()
            val arr = JSONArray(file.readText())
            val out = ArrayList<Client>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val c = Client.fromJson(o)
                if (c.name.isNotBlank()) out.add(c)
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(list: List<Client>) {
        try {
            val arr = JSONArray()
            for (c in list) arr.put(c.toJson())
            file.writeText(arr.toString())
        } catch (e: Exception) {
            // ignore storage errors
        }
    }

    fun upsert(client: Client) {
        val list = load().toMutableList()
        val idx = list.indexOfFirst { it.id == client.id }
        if (idx >= 0) list[idx] = client else list.add(client)
        save(list)
    }

    fun delete(id: String) {
        save(load().filter { it.id != id })
    }

    fun byId(id: String): Client? = load().firstOrNull { it.id == id }

    /** Today's date as yyyy-MM-dd, used for follow-up dates. */
    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

    /** Clients whose follow-up date is today or already past, and are not paid. */
    fun dueFollowUps(): List<Client> {
        val t = today()
        return load().filter { it.status != "paid" && it.followUpDate.isNotBlank() && it.followUpDate <= t }
    }

    /** Short follow-up draft, ready to edit or send after confirmation. */
    fun draftFor(client: Client, bn: Boolean): String {
        val n = client.name.ifBlank { "there" }
        return if (bn) {
            "আসসালামু আলাইকুম $n, আপনার প্রজেক্টের ব্যাপারে জানতে চাইছিলাম। কোনো প্রশ্ন থাকলে বা কী করতে চান জানাবেন। — ইয়াসিন"
        } else {
            "Hi $n, just following up on your project. Let me know if you have any questions or what you would like to do next. — Yasin"
        }
    }

    companion object {
        /** Milliseconds for a local date (yyyy-MM-dd) at hour:minute, or -1 when the date is bad. */
        fun timeOf(date: String, hour: Int, minute: Int): Long {
            return try {
                val parts = date.trim().split("-")
                if (parts.size != 3) return -1
                val y = parts[0].toInt()
                val m = parts[1].toInt()
                val d = parts[2].toInt()
                if (m !in 1..12 || d !in 1..31) return -1
                val cal = Calendar.getInstance()
                cal.set(Calendar.YEAR, y)
                cal.set(Calendar.MONTH, m - 1)
                cal.set(Calendar.DAY_OF_MONTH, d)
                cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            } catch (e: Exception) {
                -1
            }
        }
    }
}
