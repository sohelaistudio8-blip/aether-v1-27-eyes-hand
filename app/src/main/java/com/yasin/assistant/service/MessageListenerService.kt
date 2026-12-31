package com.yasin.assistant.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.yasin.assistant.net.AutoReplyHandler

/**
 * Watches incoming chat notifications so a per-contact auto-reply agent can read the message
 * and reply as Yasin by itself (the agent is assigned to that person in the Agents tab).
 * Only apps with an agent assigned to auto-reply are acted on; everything else is ignored.
 */
class MessageListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: MessageListenerService? = null
            private set

        /** 1.13: cancel all notifications this listener is allowed to remove. Returns count or -1. */
        fun clearAllNow(): Int {
            val s = instance ?: return -1
            return try {
                var n = 0
                for (sbn in s.activeNotifications ?: emptyArray()) {
                    if (sbn.packageName == s.packageName) continue
                    try { s.cancelNotification(sbn.key); n++ } catch (e: Exception) {}
                }
                n
            } catch (e: Throwable) { -1 }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            if (sbn == null) return
            val pkg = sbn.packageName ?: return
            if (pkg == applicationContext.packageName) return
            val extras = sbn.notification?.extras ?: return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                .ifEmpty { extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty() }
            if (title.isEmpty() || text.isEmpty()) return
            if (text.length > 1200) return
            AutoReplyHandler.onNotification(applicationContext, pkg, title, text, sbn.postTime)
        } catch (e: Throwable) {
            // A listener must never crash.
        }
    }

    override fun onListenerConnected() {
        try { super.onListenerConnected() } catch (e: Throwable) {}
        instance = this
    }

    override fun onListenerDisconnected() {
        try { super.onListenerDisconnected() } catch (e: Throwable) {}
        if (instance === this) instance = null
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        try { super.onDestroy() } catch (e: Throwable) {}
    }
}
