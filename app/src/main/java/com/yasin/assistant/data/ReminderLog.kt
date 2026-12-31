package com.yasin.assistant.data

import android.content.Context
import com.yasin.assistant.util.MissedSchedule
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 1.18: pending reminders kept on disk so a reminder whose time passed while the phone was off
 * is found and shown on the next app start (marked "missed", never as a fake on-time success).
 */
object ReminderLog {
    private const val FILE = "pending_reminders.json"

    private fun file(context: Context) = File(context.filesDir, FILE)

    @Synchronized
    fun add(context: Context, id: Int, at: Long, message: String) {
        try {
            val list = load(context).filter { it.id != id }.toMutableList()
            list.add(MissedSchedule.PendingReminder(id, at, message.take(300)))
            save(context, list)
        } catch (e: Exception) {}
    }

    @Synchronized
    fun remove(context: Context, id: Int) {
        try {
            val list = load(context).filter { it.id != id }
            save(context, list)
        } catch (e: Exception) {}
    }

    fun load(context: Context): List<MissedSchedule.PendingReminder> {
        return try {
            val f = file(context)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                MissedSchedule.PendingReminder(o.optInt("id"), o.optLong("at"), o.optString("message"))
            }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun save(context: Context, list: List<MissedSchedule.PendingReminder>) {
        val arr = JSONArray()
        for (r in list) arr.put(JSONObject().put("id", r.id).put("at", r.at).put("message", r.message))
        file(context).writeText(arr.toString(), Charsets.UTF_8)
    }
}
