package com.yasin.assistant.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.yasin.assistant.service.DailyReportReceiver
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyEntry(val at: Long, val agent: String, val summary: String)

/** What agents did today, kept on the phone for the evening report. */
object DailyLog {
    private const val FILE = "daily_log.json"
    private const val MAX = 40

    private fun read(context: Context): List<DailyEntry> {
        return try {
            val f = File(context.filesDir, FILE)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            val out = ArrayList<DailyEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(DailyEntry(o.optLong("at"), o.optString("agent"), o.optString("summary")))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun write(context: Context, list: List<DailyEntry>) {
        try {
            val arr = JSONArray()
            for (e in list.takeLast(MAX)) {
                arr.put(JSONObject().put("at", e.at).put("agent", e.agent).put("summary", e.summary))
            }
            File(context.filesDir, FILE).writeText(arr.toString())
        } catch (e: Exception) {
            // ignore storage errors
        }
    }

    fun add(context: Context, agent: String, summary: String) {
        val clean = summary.replace("\n", " ").trim().take(240)
        if (clean.isEmpty()) return
        val list = read(context).toMutableList()
        list.add(DailyEntry(System.currentTimeMillis(), agent.ifBlank { "Agent" }, clean))
        // keep only the last 3 days
        val cutoff = System.currentTimeMillis() - 3 * 24 * 3600_000L
        write(context, list.filter { it.at >= cutoff })
    }

    fun today(context: Context): List<DailyEntry> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        return read(context).filter { it.at >= start }
    }

    /** Entries of one agent from the last 3 days, newest last (max 20). */
    fun forAgent(context: Context, agentName: String): List<DailyEntry> {
        val n = agentName.trim()
        if (n.isEmpty()) return emptyList()
        return try {
            read(context).filter { it.agent.equals(n, true) }.takeLast(20)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clear(context: Context) {
        try {
            File(context.filesDir, FILE).delete()
        } catch (e: Exception) {
            // ignore
        }
    }
}

/** Builds the evening report from local data only. No network call. */
object DailyReport {
    private const val ACTION = "com.yasin.assistant.DAILY_REPORT"
    private const val REQUEST = 7778

    /** File written by the ViewModel while a confirmation card is waiting for Yasin's yes. */
    private const val PENDING_FILE = "pending_yes.txt"

    fun setPending(context: Context, summary: String?) {
        try {
            val f = File(context.filesDir, PENDING_FILE)
            if (summary.isNullOrBlank()) f.delete() else f.writeText(summary.replace("\n", " ").take(300))
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun pending(context: Context): String {
        return try {
            val f = File(context.filesDir, PENDING_FILE)
            if (f.exists()) f.readText().trim() else ""
        } catch (e: Exception) {
            ""
        }
    }

    fun build(context: Context, lang: String): String {
        val bn = lang == "bn"
        val sb = StringBuilder()
        val entries = DailyLog.today(context)
        val clients = ClientStore(context).load()
        if (bn) sb.append("আজকের রিপোর্ট · ").append(SimpleDateFormat("d MMMM", Locale.ENGLISH).format(Date())).append("\n")
        else sb.append("Daily report · ").append(SimpleDateFormat("d MMMM", Locale.ENGLISH).format(Date())).append("\n")

        if (bn) sb.append("\nএজেন্টরা আজ যা করেছে:\n") else sb.append("\nWhat agents did today:\n")
        if (entries.isEmpty()) {
            sb.append(if (bn) "- আজ কোনো এজেন্ট চালানো হয়নি।\n" else "- No agent ran today.\n")
        } else {
            for (e in entries.takeLast(8)) sb.append("- ${e.agent}: ${e.summary}\n")
        }

        val due = clients.filter { it.status != "paid" && it.followUpDate.isNotBlank() && it.followUpDate <= ClientStore(context).today() }
        val open = clients.filter { it.status != "paid" }
        if (bn) sb.append("\nবাকি কাজ:\n") else sb.append("\nPending:\n")
        if (open.isEmpty()) {
            sb.append(if (bn) "- কোনো খোলা ক্লায়েন্ট নেই।\n" else "- No open clients.\n")
        } else {
            for (c in open.take(8)) {
                val mark = if (due.any { it.id == c.id }) (if (bn) " (ফলো-আপ দরকার)" else " (follow-up due)") else ""
                val d = if (c.followUpDate.isNotBlank()) (if (bn) ", পরের ফলো-আপ " else ", next follow-up ") + c.followUpDate else ""
                sb.append("- ${c.name} [${c.status}]$d$mark\n")
            }
        }

        val p = pending(context)
        if (bn) sb.append("\nআপনার হ্যাঁ দরকার:\n") else sb.append("\nNeeds your yes:\n")
        if (p.isBlank()) {
            sb.append(if (bn) "- এখন কিছু অপেক্ষা করছে না।\n" else "- Nothing is waiting right now.\n")
        } else {
            sb.append("- $p\n")
        }
        return sb.toString().trim()
    }

    /** Schedule the next report at hour:minute local time (one-shot; the receiver reschedules). */
    fun schedule(context: Context, hour: Int, minute: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST,
            Intent(context, DailyReportReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.cancel(pi)
            val now = Calendar.getInstance()
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (next.timeInMillis <= now.timeInMillis + 30_000L) next.add(Calendar.DAY_OF_YEAR, 1)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pi)
        } catch (e: Exception) {
            // ignore
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST,
            Intent(context, DailyReportReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try { am.cancel(pi) } catch (e: Exception) {}
    }
}
