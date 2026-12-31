package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R

/**
 * 1.18: foreground service for AETHER's long phone tasks.
 * START_STICKY, low-importance persistent notification, partial wake lock only while a task runs.
 * If Android kills the process and restarts the service, the saved task is marked interrupted and
 * MainActivity is asked to resume it from the saved command.
 */
class TaskForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.yasin.assistant.TASK_START"
        const val ACTION_STOP = "com.yasin.assistant.TASK_STOP"
        const val EXTRA_RESUME = "resume_task"
        private const val CHANNEL_ID = "aether_task"
        private const val NOTIF_ID = 5
        private const val PREFS = "aether_task_state"
        private const val KEY_TASK = "pending_task"
        private const val KEY_AT = "pending_at"
        private const val KEY_INTERRUPTED = "interrupted"

        private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Remember the command that is running now, so it can be resumed after a kill. */
        fun saveTask(context: Context, text: String) {
            try {
                sp(context).edit().putString(KEY_TASK, text).putLong(KEY_AT, System.currentTimeMillis()).putBoolean(KEY_INTERRUPTED, false).apply()
            } catch (e: Exception) {}
        }

        /** Task finished normally: forget it. */
        fun clearTask(context: Context) {
            try {
                sp(context).edit().remove(KEY_TASK).remove(KEY_AT).putBoolean(KEY_INTERRUPTED, false).apply()
            } catch (e: Exception) {}
        }

        /** Command that was interrupted by a process kill, if any. */
        fun interruptedTask(context: Context): String? {
            val p = sp(context)
            if (!p.getBoolean(KEY_INTERRUPTED, false)) return null
            return p.getString(KEY_TASK, null)?.takeIf { it.isNotBlank() }
        }

        fun clearInterrupted(context: Context) {
            try { sp(context).edit().putBoolean(KEY_INTERRUPTED, false).apply() } catch (e: Exception) {}
        }

        /** Returns false when Android refuses a foreground-service start (for example from the background). */
        fun start(context: Context): Boolean {
            return try {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, TaskForegroundService::class.java).setAction(ACTION_START)
                )
                true
            } catch (e: Exception) { false }
        }

        fun stop(context: Context) {
            try {
                context.applicationContext.startService(
                    Intent(context.applicationContext, TaskForegroundService::class.java).setAction(ACTION_STOP)
                )
            } catch (e: Exception) {
                try { context.applicationContext.stopService(Intent(context.applicationContext, TaskForegroundService::class.java)) } catch (e2: Exception) {}
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            startForegroundCompat(notification())
        } catch (e: Exception) {
            // Foreground start can be refused; the service still works while allowed.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseLock()
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) {}
            stopSelf()
            return START_NOT_STICKY
        }
        // 1.19.1: if startForeground fails, stop at once. A service started with startForegroundService
        // that never reaches the foreground makes Android 14 kill the app.
        val fgOk = try { startForegroundCompat(notification()); true } catch (e: Exception) { false }
        if (!fgOk) {
            releaseLock()
            try { stopSelf() } catch (e: Exception) {}
            return START_NOT_STICKY
        }
        acquireLock()
        if (intent == null) {
            // Android restarted the service after a kill (START_STICKY with a null intent).
            val saved = sp(this).getString(KEY_TASK, null)
            if (saved.isNullOrBlank()) {
                // Nothing left to resume: do not hold a wake lock or a sticky notification.
                releaseLock()
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) {}
                stopSelf()
                return START_NOT_STICKY
            }
            if (!saved.isNullOrBlank()) {
                sp(this).edit().putBoolean(KEY_INTERRUPTED, true).apply()
                // 1.18: re-check the real service state after a restart.
                try { AssistantAccessibilityService.instance?.refresh() } catch (e: Exception) {}
                try {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .putExtra(EXTRA_RESUME, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                } catch (e: Exception) {}
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseLock()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "AETHER কাজ", NotificationManager.IMPORTANCE_LOW).apply {
                description = "AETHER একটি কাজ চালানোর সময় দেখানো হয়"
                setShowBadge(false)
            }
        )
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("AETHER কাজ করছে")
            .setContentText("কাজ চলছে… অ্যাপটা বন্ধ করবেন না")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun startForegroundCompat(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun acquireLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aether:task").apply {
                setReferenceCounted(false)
                // Safety timeout: the lock can never stay forever even if a stop call is lost.
                acquire(10 * 60_000L)
            }
        } catch (e: Exception) {}
    }

    private fun releaseLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {}
        wakeLock = null
    }
}
