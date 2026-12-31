package com.yasin.assistant.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * 1.19.5: readable voice log kept in the app's own files. Keeps the last 400 lines so a phone test
 * shows the real cause of a failure (step, engine, HTTP status, error body, recognizer code).
 * Shown in Settings and in the Voice diagnostic screen.
 */
object VoiceLog {
    private const val FILE = "aether_voice_log.txt"
    private const val MAX_LINES = 400

    @Synchronized
    fun add(context: Context, line: String) {
        try {
            val f = File(context.filesDir, FILE)
            val old = if (f.exists()) f.readLines(Charsets.UTF_8).filter { it.isNotBlank() } else emptyList()
            val all = (old + line).takeLast(MAX_LINES)
            f.writeText(all.joinToString("\n"), Charsets.UTF_8)
        } catch (e: Exception) {
            // the log must never break speaking
        }
    }

    fun read(context: Context): String = try {
        val f = File(context.filesDir, FILE)
        if (f.exists()) f.readText(Charsets.UTF_8) else ""
    } catch (e: Exception) {
        ""
    }

    @Synchronized
    fun clear(context: Context) {
        try { File(context.filesDir, FILE).delete() } catch (e: Exception) {}
    }
}

/**
 * Structured voice log line with timestamp, session id, step, error code, buffer bytes, RMS value
 * and callback status. One line per event, so the phone log tells the whole story.
 */
object VoiceSessionLog {
    private val counter = AtomicInteger(1)

    fun newSessionId(prefix: String = "v"): String {
        val t = try { SimpleDateFormat("MMdd-HHmmss", Locale.US).format(Date()) } catch (e: Exception) { "0" }
        return "$prefix-$t-${counter.getAndIncrement()}"
    }

    fun stamp(): String = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
    } catch (e: Exception) { "" }

    fun line(
        sessionId: String,
        step: String,
        code: String = "OK",
        bufferBytes: Int = 0,
        rms: Double = 0.0,
        callback: String = "-",
        detail: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append(stamp()).append(" | sid=").append(sessionId.ifBlank { "-" })
        sb.append(" | step=").append(step)
        sb.append(" | code=").append(code.ifBlank { "-" })
        sb.append(" | buf=").append(bufferBytes).append("B")
        sb.append(" | rms=").append(String.format(Locale.US, "%.1f", rms))
        sb.append(" | cb=").append(callback.ifBlank { "-" })
        if (detail.isNotBlank()) sb.append(" | ").append(detail.replace(Regex("\\s+"), " ").take(1200))
        return sb.toString()
    }
}
