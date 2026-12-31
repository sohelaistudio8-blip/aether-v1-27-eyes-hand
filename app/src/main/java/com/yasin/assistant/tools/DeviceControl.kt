package com.yasin.assistant.tools

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.KeyEvent
import com.yasin.assistant.service.AssistantAccessibilityService

/**
 * 1.20.0: extra phone controls that do not need the screen: flashlight, volume, media,
 * clipboard, notification shade, quick settings, lock screen, calendar, SMS draft, location and DND.
 * Every action reports the real result and the real reason on failure. Actions that send, call,
 * post, delete or lock are shown on the confirmation card first (see ActionGuard.needsConfirmation).
 * Limits are honest: Android does not allow lock bypass, banking secure screens or PIN/OTP reading.
 */
class DeviceControl(private val context: Context) {

    private val audio: AudioManager? get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** True when the action is one of the supported device_control actions. */
    fun run(actionIn: String, args: org.json.JSONObject): String {
        val action = actionIn.trim().lowercase().replace(" ", "_").replace("-", "_")
        return try {
            when (action) {
                "flashlight", "torch" -> flashlight(args)
                "volume", "volume_up", "volume_down", "mute", "unmute" -> volume(action, args)
                "media", "media_play", "play", "pause", "next", "previous", "stop" -> media(action, args)
                "clipboard", "copy", "paste", "get_clipboard", "set_clipboard" -> clipboard(action, args)
                "notification_shade", "notifications", "open_notifications", "shade" -> global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Notification shade opened.")
                "quick_settings", "quick_settings_panel" -> global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Quick settings opened.")
                "lock", "lock_screen", "lock_phone" -> lockScreen()
                "calendar", "add_calendar", "calendar_event", "add_event" -> calendar(args)
                "sms", "send_sms", "draft_sms" -> smsDraft(args)
                "location", "get_location", "where_am_i" -> location()
                "dnd", "do_not_disturb" -> dnd(args)
                "open_settings", "settings" -> openSettings(args.optString("value").ifBlank { args.optString("query") })
                else -> "Error: unknown device_control action '$action'."
            }
        } catch (e: SecurityException) {
            "Error: permission missing for $action (${e.message ?: "SecurityException"})."
        } catch (e: Exception) {
            "Error: $action failed (${e.javaClass.simpleName}: ${e.message ?: ""})."
        }
    }

    private fun global(actionId: Int, okLine: String): String {
        val svc = AssistantAccessibilityService.instance
            ?: return "Error: accessibility service is not connected, so screen controls cannot run."
        return if (svc.globalAction(actionId)) okLine else "Error: Android refused the global action."
    }

    private fun flashlight(args: org.json.JSONObject): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "Error: camera service is not available."
        val id = try { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }
        catch (e: Exception) { null } ?: return "Error: this phone has no flashlight."
        val on = if (args.has("on")) args.optBoolean("on", true) else {
            val v = args.optString("value").lowercase()
            !(v == "off" || v == "false" || v == "বন্ধ")
        }
        return try {
            cm.setTorchMode(id, on)
            if (on) "Flashlight is ON." else "Flashlight is OFF."
        } catch (e: Exception) {
            "Error: flashlight could not be changed (${e.javaClass.simpleName})."
        }
    }

    private fun volume(action: String, args: org.json.JSONObject): String {
        val am = audio ?: return "Error: audio service is not available."
        val pct = args.optInt("percent", -1)
        val stream = AudioManager.STREAM_MUSIC
        return when {
            action == "volume_up" || action == "volume" && args.optString("value").lowercase().contains("up") -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Volume up (${volumePercent(am)}%)."
            }
            action == "volume_down" || action == "volume" && args.optString("value").lowercase().contains("down") -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Volume down (${volumePercent(am)}%)."
            }
            action == "mute" || (action == "volume" && args.optString("value").lowercase() == "mute") -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Media volume muted."
            }
            action == "unmute" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                "Media volume unmuted (${volumePercent(am)}%)."
            }
            pct in 0..100 -> {
                val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
                am.setStreamVolume(stream, Math.round(max * pct / 100f), AudioManager.FLAG_SHOW_UI)
                "Volume set to $pct% (${volumePercent(am)}%)."
            }
            else -> "Error: volume needs value up/down/mute or percent 0-100."
        }
    }

    private fun volumePercent(am: AudioManager): Int {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max).coerceIn(0, 100)
    }

    private fun media(action: String, args: org.json.JSONObject): String {
        val am = audio ?: return "Error: audio service is not available."
        val v = args.optString("value").lowercase()
        val key = when {
            action == "play" || action == "media_play" || (action == "media" && (v == "play" || v == "pause")) -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            action == "pause" || action == "stop" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            action == "next" || (action == "media" && v == "next") -> KeyEvent.KEYCODE_MEDIA_NEXT
            action == "previous" || (action == "media" && (v == "previous" || v == "prev")) -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return "Media key sent (${KeyEvent.keyCodeToString(key)})."
    }

    private fun clipboard(action: String, args: org.json.JSONObject): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return "Error: clipboard is not available."
        val isGet = action == "get_clipboard" || (action == "clipboard" && args.optString("value").lowercase() == "get")
        if (isGet) {
            val text = try { cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty() } catch (e: Exception) { "" }
            return if (text.isBlank()) "Clipboard is empty." else "Clipboard text: $text"
        }
        val text = args.optString("text").ifBlank { args.optString("value") }.ifBlank { args.optString("content") }
        if (text.isBlank()) return "Error: clipboard copy needs text."
        cm.setPrimaryClip(ClipData.newPlainText("AETHER", text))
        return "Copied ${text.length} characters to the clipboard."
    }

    private fun lockScreen(): String = global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Screen locked.")

    private fun calendar(args: org.json.JSONObject): String {
        val title = args.optString("title").ifBlank { args.optString("text") }.ifBlank { "AETHER event" }
        val whenText = args.optString("when").ifBlank { args.optString("date") }
        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.Events.DESCRIPTION, args.optString("value"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Optional start/end parsed from "YYYY-MM-DD HH:mm" or milliseconds.
        val start = parseTime(whenText)
        if (start > 0) {
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + args.optInt("seconds", 3600) * 1000L)
        }
        return launch(intent, "Calendar event form opened (${title}). Yasin must tap Save.")
    }

    private fun parseTime(s: String): Long {
        if (s.isBlank()) return 0L
        s.trim().toLongOrNull()?.let { return it }
        val m = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})[ T](\\d{1,2}):(\\d{2})").find(s) ?: return 0L
        val c = java.util.Calendar.getInstance()
        c.set(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt(), m.groupValues[4].toInt(), m.groupValues[5].toInt(), 0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun smsDraft(args: org.json.JSONObject): String {
        val number = args.optString("target").ifBlank { args.optString("to") }.ifBlank { args.optString("number") }
        val body = args.optString("message").ifBlank { args.optString("text") }.ifBlank { args.optString("body") }
        if (number.isBlank()) return "Error: SMS needs a phone number (target)."
        val uri = Uri.parse("smsto:" + Uri.encode(number))
        val intent = Intent(Intent.ACTION_SENDTO, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (body.isNotBlank()) intent.putExtra("sms_body", body)
        return launch(intent, "SMS app opened for $number with the message ready. Yasin must tap Send.")
    }

    private fun location(): String {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return "Error: location service is not available."
        val enabled = try {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (e: Exception) { false }
        if (!enabled) return "Error: phone location is off. Turn on location to get a location."
        val loc = try {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
        } catch (e: SecurityException) { null } catch (e: Exception) { null }
            ?: return "Error: no location fix yet (location permission missing or no recent fix)."
        return "Last known location: ${"%.5f".format(loc.latitude)}, ${"%.5f".format(loc.longitude)} (accuracy ${loc.accuracy.toInt()} m)."
    }

    private fun dnd(args: org.json.JSONObject): String {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return "Error: notification service is not available."
        val allowed = try { nm.isNotificationPolicyAccessGranted } catch (e: Exception) { false }
        if (!allowed) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            launch(intent, "Do Not Disturb needs the Do Not Disturb access permission; settings opened.")
        }
        val v = args.optString("value").lowercase()
        val on = when {
            args.has("on") -> args.optBoolean("on", true)
            v == "off" || v == "false" || v == "বন্ধ" -> false
            else -> true
        }
        val filter = if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        return try {
            nm.setInterruptionFilter(filter)
            val now = nm.currentInterruptionFilter
            if (now == filter) (if (on) "Do Not Disturb is ON." else "Do Not Disturb is OFF.")
            else "Error: Android refused to change Do Not Disturb (filter=$now)."
        } catch (e: SecurityException) {
            "Error: Do Not Disturb access permission is missing."
        }
    }

    private fun openSettings(value: String): String {
        val intent = when (value.trim().lowercase()) {
            "wifi", "wi-fi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display", "brightness" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound", "volume" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launch(intent, "Settings opened.")
    }

    private fun launch(intent: Intent, okLine: String): String {
        return try {
            context.startActivity(intent)
            okLine
        } catch (e: Exception) {
            "Error: could not open the screen (${e.javaClass.simpleName})."
        }
    }
}
