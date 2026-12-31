package com.yasin.assistant.tools

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import com.yasin.assistant.core.OfflineCommand
import com.yasin.assistant.core.OfflineCommand.Kind
import com.yasin.assistant.util.RunControl
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1.20.6: runs one offline command on the phone (no internet, no API key).
 * Call / SMS / message / lock always ask Yasin first. Missing details are asked, never guessed.
 * Every result says plainly what really happened.
 */
class OfflineExecutor(
    private val context: Context,
    private val executor: ToolExecutor,
    private val ask: suspend (String, String) -> Boolean
) {
    private val automator = UniversalAutomator(context) { t, s -> ask(t, s) }

    suspend fun run(cmd: OfflineCommand): String {
        if (RunControl.isStopped()) return RunControl.stoppedResult()
        val dc = DeviceControl(context)
        return try {
            when (cmd.kind) {
                Kind.ASK -> cmd.question.ifBlank { "একটু পরিষ্কার করে বলবেন?" }
                Kind.FLASHLIGHT_ON -> dc.run("flashlight", JSONObject().put("on", true))
                Kind.FLASHLIGHT_OFF -> dc.run("flashlight", JSONObject().put("on", false))
                Kind.VOLUME_UP -> dc.run("volume", JSONObject().put("value", "up"))
                Kind.VOLUME_DOWN -> dc.run("volume", JSONObject().put("value", "down"))
                Kind.VOLUME_MUTE -> dc.run("mute", JSONObject())
                Kind.VOLUME_UNMUTE -> dc.run("unmute", JSONObject())
                Kind.VOLUME_SET -> dc.run("volume", JSONObject().put("percent", cmd.percent))
                Kind.BRIGHTNESS_SET -> brightness(cmd.percent)
                Kind.DND_ON -> dc.run("dnd", JSONObject().put("on", true))
                Kind.DND_OFF -> dc.run("dnd", JSONObject().put("on", false))
                Kind.LOCK -> {
                    if (!ask("AETHER · lock phone", "Lock the phone screen now?")) return "The user cancelled. The phone was not locked."
                    dc.run("lock", JSONObject())
                }
                Kind.OPEN_APP -> {
                    val app = cmd.arg.trim()
                    if (ToolExecutor.isBlockedPackage(app)) "Blocked: for safety, the assistant cannot use banking or payment apps."
                    else {
                        val err = automator.openAppSync(app)
                        if (err == null) "Opened \"$app\"." else err
                    }
                }
                Kind.CAMERA -> {
                    val err = automator.openAppSync("camera")
                    if (err == null) "Opened the camera." else err
                }
                Kind.BACK, Kind.HOME, Kind.RECENTS -> automator.control(cmd.kind.name.lowercase(), "", "", "", "", "", "", 0, 10, true)
                Kind.SCROLL_UP -> automator.control("scroll", "", "", "", "", "", "up", 0, 10, true)
                Kind.SCROLL_DOWN -> automator.control("scroll", "", "", "", "", "", "down", 0, 10, true)
                Kind.NOTIFICATIONS -> dc.run("notification_shade", JSONObject())
                Kind.QUICK_SETTINGS -> dc.run("quick_settings", JSONObject())
                Kind.SET_ALARM -> executor.execute("set_alarm", JSONObject()
                    .put("hour", cmd.hour).put("minute", cmd.minute).put("label", "AETHER"))
                Kind.SET_TIMER -> executor.execute("set_reminder", JSONObject()
                    .put("message", "AETHER timer: ${cmd.minutes} min").put("minutes", cmd.minutes))
                Kind.TIME -> "সময় / Time: " + SimpleDateFormat("hh:mm a", Locale.US).format(Date())
                Kind.DATE -> "তারিখ / Date: " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.US).format(Date())
                Kind.BATTERY -> battery()
                Kind.WIFI_SETTINGS -> openSettings(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi")
                Kind.BLUETOOTH_SETTINGS -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth")
                Kind.NOTE -> executor.execute("workspace", JSONObject()
                    .put("action", "note").put("folder", "jarvis")
                    .put("title", cmd.text.take(60)).put("content", cmd.text))
                Kind.TASK -> executor.execute("workspace", JSONObject()
                    .put("action", "task").put("folder", "jarvis")
                    .put("title", cmd.text.take(80)).put("content", cmd.text))
                Kind.CALL -> call(cmd.target)
                Kind.SMS -> sms(cmd.target, cmd.text)
                Kind.MESSAGE -> automator.sendMessage(cmd.arg, cmd.target, cmd.text, autoSend = false)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: SecurityException) {
            "Error: permission missing. ${e.message ?: ""}"
        } catch (e: Exception) {
            "Error: ${e.javaClass.simpleName}: ${e.message ?: ""}"
        }
    }

    private fun brightness(percent: Int): String {
        return try {
            val current = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            val curPct = current * 100 / 255
            val target = when {
                percent >= 0 -> percent
                percent == -2 -> (curPct + 15).coerceAtMost(100)
                percent == -3 -> (curPct - 15).coerceAtLeast(0)
                else -> curPct
            }
            automator.setBrightness(target)
        } catch (e: Exception) {
            "Error: brightness could not be read or changed (${e.javaClass.simpleName})."
        }
    }

    private fun battery(): String {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            var charging = bm?.isCharging ?: false
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = charging || st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL ||
                    i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
            if (cap in 0..100) "ব্যাটারি / Battery: $cap% · ${if (charging) "চার্জ হচ্ছে (charging)" else "চার্জ হচ্ছে না (not charging)"}"
            else "Error: battery level could not be read."
        } catch (e: Exception) {
            "Error: battery level could not be read (${e.javaClass.simpleName})."
        }
    }

    private fun openSettings(action: String, name: String): String {
        return try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "$name settings opened. Android does not let an app switch $name on or off directly."
        } catch (e: Exception) {
            "Error: could not open $name settings (${e.javaClass.simpleName})."
        }
    }

    private suspend fun call(target: String): String {
        val t = target.trim()
        if (t.isEmpty()) return "কাকে কল দেব? নাম বা নম্বর বলুন।"
        if (!ask("AETHER · call", "Phone call → $t")) return "The user cancelled. The call was not started."
        val digits = t.filter { it.isDigit() }
        return if (digits.length >= 6 && t.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }) {
            executor.execute("make_call", JSONObject().put("number", t).put("name", t))
        } else {
            automator.callInApp("phone", t)
        }
    }

    private suspend fun sms(target: String, text: String): String {
        if (target.isBlank()) return "কাকে SMS দেব? নম্বর বা নাম বলুন।"
        if (text.isBlank()) return "SMS-এ কী লিখব?"
        if (!ask("AETHER · SMS", "SMS → $target\n$text")) return "The user cancelled. No SMS draft was opened."
        val r = DeviceControl(context).run("sms", JSONObject().put("target", target).put("message", text))
        return if (r.startsWith("Error", true)) r
        else "SMS draft opened (NOT sent by AETHER; tap Send yourself): $r"
    }
}
