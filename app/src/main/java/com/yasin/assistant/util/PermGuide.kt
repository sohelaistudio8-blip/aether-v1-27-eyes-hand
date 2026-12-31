package com.yasin.assistant.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** 1.18: one-tap permission banner helpers. Real state is always read again, never assumed. */
object PermGuide {

    fun isOn(context: Context, kind: String): Boolean = when (kind) {
        "accessibility" -> isAccessibilityEnabled(context)
        "overlay" -> try { Settings.canDrawOverlays(context) } catch (e: Exception) { false }
        "notifications" -> {
            try {
                android.os.Build.VERSION.SDK_INT < 33 ||
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } catch (e: Exception) { true }
        }
        else -> true
    }

    /** Opens the exact system page for the missing permission. Returns true when an intent was started. */
    fun openSettings(context: Context, kind: String): Boolean {
        return try {
            val i = when (kind) {
                "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                else -> Intent(Settings.ACTION_SETTINGS)
            }
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e2: Exception) { false }
        }
    }

    /** Short Bangla + English texts for the banner (pure, unit tested). */
    fun bannerBn(kind: String): String = when (kind) {
        "accessibility" -> "স্ক্রিন পড়ার অনুমতি এখন বন্ধ, তাই ফোনের কাজ চলবে না।"
        "overlay" -> "ওভারলে অনুমতি বন্ধ, তাই কিছু দেখানো যাবে না।"
        "notifications" -> "নোটিফিকেশনের অনুমতি বন্ধ, তাই রিমাইন্ডার দেখাবে না।"
        else -> "একটা অনুমতি বন্ধ আছে।"
    }

    fun bannerEn(kind: String): String = when (kind) {
        "accessibility" -> "Screen reading (accessibility) is off, so phone actions cannot run."
        "overlay" -> "Overlay permission is off."
        "notifications" -> "Notification permission is off, so reminders cannot show."
        else -> "A permission is off."
    }
}
