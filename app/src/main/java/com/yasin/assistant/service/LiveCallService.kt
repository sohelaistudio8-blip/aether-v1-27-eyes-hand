package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R

/**
 * 1.13: keeps the live call alive while AETHER controls other apps.
 * Android 14 stops microphone access of a background app without a microphone foreground service,
 * so this service keeps the mic and the call loop running while Yasin uses other apps.
 */
class LiveCallService : Service() {

    companion object {
        const val CHANNEL_ID = "live_call"
        // 1.19.5: unique id (TaskForegroundService uses 5). Android 14 rejects a second foreground
        // service that reuses the same notification id.
        const val NOTIF_ID = 6

        fun start(context: android.content.Context) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    Intent(context, LiveCallService::class.java)
                )
            } catch (e: Exception) {
                // Android may refuse; the call still works while the app is on screen.
            }
        }

        fun stop(context: android.content.Context) {
            try {
                context.stopService(Intent(context, LiveCallService::class.java))
            } catch (e: Exception) { }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "AETHER live call", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                }
            )
            val pi = PendingIntent.getActivity(
                this, 5, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notif: Notification = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("Live call is on")
                .setContentIntent(pi)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Throwable) {
            // Never crash the call because of the notification.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
}
