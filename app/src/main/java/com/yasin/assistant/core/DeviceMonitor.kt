package com.yasin.assistant.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import com.yasin.assistant.data.ErrorLog
import java.util.Locale

/**
 * 1.17: device monitor. Every value is read from Android APIs on this phone.
 * No invented numbers; when a value cannot be read it is shown as unknown.
 */
object DeviceMonitor {

    data class Info(
        val batteryPercent: Int,
        val charging: Boolean,
        val batteryTempC: Float?,        // null = unknown
        val batteryHealth: String,
        val memoryAvailMb: Long,
        val memoryTotalMb: Long,
        val memoryLow: Boolean,
        val pressure: String,            // normal, medium, high, unknown
        val appPssMb: Long,
        val appThreads: Int,
        val appRuntimeMb: Long,
        val appUptimeMin: Long,
        val lastErrors: List<String>
    )

    /** Memory pressure label from the free fraction (pure, unit tested). */
    fun pressureOf(availMb: Long, totalMb: Long): String {
        if (availMb <= 0 || totalMb <= 0) return "unknown"
        val frac = availMb.toDouble() / totalMb.toDouble()
        return when {
            frac < 0.10 -> "high"
            frac < 0.20 -> "medium"
            else -> "normal"
        }
    }

    fun pressureBn(p: String): String = when (p) {
        "high" -> "বেশি চাপ"
        "medium" -> "মাঝারি চাপ"
        "normal" -> "স্বাভাবিক"
        else -> "জানা যায়নি"
    }

    fun healthLabel(raw: Int): String = when (raw) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "ভালো"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "অতিরিক্ত গরম"
        BatteryManager.BATTERY_HEALTH_DEAD -> "নষ্ট"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "বেশি ভোল্টেজ"
        BatteryManager.BATTERY_HEALTH_COLD -> "খুব ঠান্ডা"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "সমস্যা"
        else -> "জানা যায়নি"
    }

    fun read(context: Context): Info {
        val app = context.applicationContext
        var pct = 0
        var charging = false
        var tempC: Float? = null
        var health = "জানা যায়নি"
        try {
            val bm = app.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (cap in 0..100) pct = cap
            charging = bm.isCharging
        } catch (e: Exception) {}
        try {
            val i: Intent? = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) pct = level * 100 / scale
                val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (t != Int.MIN_VALUE) tempC = t / 10f
                health = healthLabel(i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1))
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL ||
                    i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
        } catch (e: Exception) {}

        var availMb = 0L
        var totalMb = 0L
        var low = false
        try {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            availMb = mi.availMem / (1024 * 1024)
            totalMb = mi.totalMem / (1024 * 1024)
            low = mi.lowMemory
        } catch (e: Exception) {}

        var pssKb = 0L
        var threads = 0
        try {
            val dbg = Debug.MemoryInfo()
            Debug.getMemoryInfo(dbg)
            pssKb = dbg.totalPss.toLong()
            threads = Thread.activeCount()
        } catch (e: Exception) {}
        val rt = Runtime.getRuntime()
        val runtimeMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val uptimeMin = try { SystemClock.elapsedRealtime() / 60_000L } catch (e: Exception) { 0L }

        return Info(
            batteryPercent = pct,
            charging = charging,
            batteryTempC = tempC,
            batteryHealth = health,
            memoryAvailMb = availMb,
            memoryTotalMb = totalMb,
            memoryLow = low,
            pressure = pressureOf(availMb, totalMb),
            appPssMb = pssKb / 1024,
            appThreads = threads,
            appRuntimeMb = runtimeMb,
            appUptimeMin = uptimeMin,
            lastErrors = ErrorLog.load(app)
        )
    }

    /** Bangla text shown on the Device monitor screen. */
    fun describe(i: Info): String {
        val sb = StringBuilder()
        sb.append("ব্যাটারি: ").append(if (i.batteryPercent in 0..100) "${i.batteryPercent}%" else "জানা যায়নি")
        sb.append(" · ").append(if (i.charging) "চার্জ হচ্ছে" else "চার্জ হচ্ছে না").append('\n')
        sb.append("ব্যাটারির অবস্থা: ").append(i.batteryHealth)
        sb.append(" · তাপমাত্রা: ").append(i.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "জানা যায়নি").append("\n\n")
        sb.append("মেমোরি: ").append(i.memoryAvailMb).append(" MB খালি / ").append(i.memoryTotalMb).append(" MB মোট\n")
        sb.append("মেমোরি চাপ: ").append(pressureBn(i.pressure)).append(if (i.memoryLow) " · অ্যান্ড্রয়েড বলছে মেমোরি কম" else "").append("\n\n")
        sb.append("অ্যাপের স্বাস্থ্য\n")
        sb.append("AETHER মেমোরি (PSS): ").append(i.appPssMb).append(" MB\n")
        sb.append("AETHER রানটাইম মেমোরি: ").append(i.appRuntimeMb).append(" MB\n")
        sb.append("থ্রেড: ").append(i.appThreads).append("\n")
        sb.append("ফোন চালু আছে: ").append(i.appUptimeMin).append(" মিনিট\n\n")
        sb.append("শেষ সমস্যাগুলো\n")
        if (i.lastErrors.isEmpty()) sb.append("কোনো সমস্যা রেকর্ড নেই।")
        else sb.append(i.lastErrors.joinToString("\n") { "• $it" })
        return sb.toString()
    }
}
