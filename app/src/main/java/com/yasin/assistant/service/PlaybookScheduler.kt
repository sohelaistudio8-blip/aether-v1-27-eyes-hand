package com.yasin.assistant.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.yasin.assistant.util.PlaybookRules
import com.yasin.assistant.util.ScheduledTask
import org.json.JSONObject
import java.util.UUID

/**
 * 1.20.5: stores scheduled tasks and schedules them on TWO paths:
 *  - WorkManager one-time work with initial delay
 *  - AlarmManager exact alarm when allowed, otherwise setAndAllowWhileIdle
 * Both paths end in the same unique work name, so only one run happens.
 * A task is claimed when work starts; done is written only after the result is known.
 * cancel() cancels BOTH the WorkManager work and the AlarmManager PendingIntent.
 */
object PlaybookScheduler {
    const val ACTION_ALARM = "com.yasin.assistant.PLAYBOOK_ALARM"
    const val EXTRA_ID = "playbook_id"
    private const val PREFS = "aether_playbooks"
    private val lock = Any()

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun workName(id: String): String = "aether_playbook_$id"

    /** Create a new scheduled task and schedule it. Returns the task id. */
    fun add(context: Context, kind: String, payload: JSONObject, delayMinutes: Int, now: Long = System.currentTimeMillis()): ScheduledTask {
        val id = UUID.randomUUID().toString().take(8)
        val task = ScheduledTask(id = id, kind = kind, payload = payload.toString(), at = PlaybookRules.dueAt(now, delayMinutes))
        synchronized(lock) {
            sp(context).edit().putString("task_$id", task.toJson().toString()).remove("done_$id").commit()
        }
        schedule(context, id, task.at)
        return task
    }

    fun get(context: Context, id: String): ScheduledTask? = synchronized(lock) {
        val raw = sp(context).getString("task_$id", null) ?: return null
        try { ScheduledTask.fromJson(JSONObject(raw)) } catch (e: Exception) { null }
    }

    fun isDone(context: Context, id: String): Boolean = sp(context).getBoolean("done_$id", false)

    fun all(context: Context): List<ScheduledTask> = synchronized(lock) {
        val out = ArrayList<ScheduledTask>()
        for (k in sp(context).all.keys) {
            if (k.startsWith("task_")) {
                val raw = sp(context).getString(k, null) ?: continue
                try { out.add(ScheduledTask.fromJson(JSONObject(raw))) } catch (e: Exception) {}
            }
        }
        out.sortedBy { it.at }
    }

    /** Claim the task when work starts. Never sets done. Returns false when it must not run. */
    fun claim(context: Context, id: String, now: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val task = get(context, id) ?: return false
        if (isDone(context, id)) return false
        if (!PlaybookRules.canClaim(task, now)) return false
        val running = PlaybookRules.claimed(task, now)
        sp(context).edit().putString("task_$id", running.toJson().toString()).commit()
        true
    }

    /** Write the real result. Only now is done_$id set. */
    fun finish(context: Context, id: String, ok: Boolean, result: String) = synchronized(lock) {
        val task = get(context, id) ?: return
        val finished = PlaybookRules.finished(task, ok, result)
        sp(context).edit()
            .putString("task_$id", finished.toJson().toString())
            .putBoolean("done_$id", true)
            .commit()
        Unit
    }

    /** Cancel both scheduling paths and mark the task cancelled (never runs again). */
    fun cancel(context: Context, id: String) {
        val app = context.applicationContext
        try { WorkManager.getInstance(app).cancelUniqueWork(workName(id)) } catch (e: Exception) {}
        try {
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val pi = alarmPending(app, id)
            am?.cancel(pi)
            pi.cancel()
        } catch (e: Exception) {}
        synchronized(lock) {
            val task = get(app, id)
            if (task != null) {
                sp(app).edit()
                    .putString("task_$id", PlaybookRules.cancelled(task).toJson().toString())
                    .putBoolean("done_$id", true)
                    .commit()
            } else {
                sp(app).edit().putBoolean("done_$id", true).commit()
            }
        }
    }

    fun cancelAll(context: Context) {
        for (t in all(context)) cancel(context, t.id)
    }

    /** Drop old finished entries (keeps the list short, clears the done flags after they served their purpose). */
    fun prune(context: Context, keepMs: Long = 24 * 3600_000L, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val s = sp(context)
            val ed = s.edit()
            for (t in all(context)) {
                if ((t.status == "done" || t.status == "failed" || t.status == "cancelled") && now - t.at > keepMs) {
                    ed.remove("task_${t.id}").remove("done_${t.id}")
                }
            }
            ed.apply()
        }
    }

    fun schedule(context: Context, id: String, atMillis: Long) {
        val app = context.applicationContext
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        try {
            val req = OneTimeWorkRequestBuilder<PlaybookWorker>()
                .setInputData(Data.Builder().putString(EXTRA_ID, id).build())
                .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(app).enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, req)
        } catch (e: Exception) {}
        try {
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = alarmPending(app, id)
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
            }
        } catch (e: SecurityException) {
            try {
                val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                am?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, alarmPending(app, id))
            } catch (e2: Exception) {}
        } catch (e: Exception) {}
    }

    private fun alarmPending(app: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            app,
            workName(id).hashCode(),
            Intent(app, PlaybookAlarmReceiver::class.java)
                .setAction(ACTION_ALARM)
                .putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
