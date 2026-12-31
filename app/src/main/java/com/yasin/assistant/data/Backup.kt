package com.yasin.assistant.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yasin.assistant.data.automation.AutomationScheduler
import com.yasin.assistant.data.automation.WorkflowStore
import com.yasin.assistant.data.history.HistoryRepo
import com.yasin.assistant.data.memory.MemoryRepo
import com.yasin.assistant.service.ScheduleAlarms
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup and restore of all app data as one JSON file in Downloads/AETHER.
 * Nothing is uploaded anywhere. Keys are included only when the user turns that on.
 */
object Backup {

    private val dataFiles = listOf("chat.json", "agents.json", "agent_memory.json", "agent_suggestions.json", "clients.json", "daily_log.json", "call_notes.json",
        "workflows.json", "workflow_history.json", "workflow_last.json", "pending_reminders.json")

    private val plainKeys = listOf(
        "provider_id", "base_url", "model", "language", "speak_replies", "edge_glow", "onboarded",
        "persona", "persona_custom", "voice_provider", "voice_id", "voice_gender",
        "wake_enabled", "voice_pitch", "wake_passphrase", "proactive", "proactive_minutes",
        "telegram_enabled", "telegram_chat_id", "payment_details",
        "daily_report_enabled", "daily_report_hour", "daily_report_minute",
        "capcut_enabled", "video_save_notes", "voice_profiles", "persona_favorites",
        "screen_watch", "announce_caller", "missed_call_sms", "missed_call_sms_text", "termux_enabled"
    )
    private val boolKeys = setOf(
        "speak_replies", "edge_glow", "onboarded", "wake_enabled", "proactive",
        "telegram_enabled", "daily_report_enabled", "capcut_enabled", "video_save_notes",
        "screen_watch", "announce_caller", "missed_call_sms", "termux_enabled"
    )
    private val intKeys = setOf("proactive_minutes", "daily_report_hour", "daily_report_minute")
    private val floatKeys = setOf("voice_pitch")

    /** Writes the backup file and returns a plain message with the file name. */
    suspend fun export(context: Context, includeKeys: Boolean): String {
        val prefs = Prefs(context)
        val root = JSONObject()
        root.put("app", "AETHER")
        root.put("format", 2)
        root.put("created", System.currentTimeMillis())
        root.put("includes_secrets", includeKeys)

        val sp = prefs.raw()
        val values = JSONObject()
        for (k in plainKeys) {
            when {
                boolKeys.contains(k) -> values.put(k, sp.getBoolean(k, k == "daily_report_enabled" || k == "video_save_notes"))
                intKeys.contains(k) -> values.put(k, sp.getInt(k, if (k == "daily_report_hour") 21 else if (k == "proactive_minutes") 90 else 0))
                floatKeys.contains(k) -> values.put(k, sp.getFloat(k, 0f).toDouble())
                else -> values.put(k, sp.getString(k, "") ?: "")
            }
        }
        if (includeKeys) {
            values.put("api_key", prefs.apiKey)
            values.put("voice_key", prefs.voiceKey)
            values.put("telegram_token", prefs.telegramToken)
        }
        root.put("prefs", values)

        val files = JSONObject()
        for (name in dataFiles) {
            val f = File(context.filesDir, name)
            if (f.exists()) {
                try {
                    files.put(name, f.readText())
                } catch (e: Exception) {
                    // skip unreadable file
                }
            }
        }
        root.put("files", files)
        // A database read error fails the export, so a backup is never silently incomplete.
        BackupTables.encode(root, HistoryRepo(context).snapshot(), MemoryRepo(context).all())

        val name = "AETHER_backup_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json"
        val bytes = root.toString().toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return "Error: could not create the backup file in Downloads."
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            return "Backup saved: Downloads/AETHER/$name" + (if (includeKeys) " (with keys)" else " (keys not included)")
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dir = File(baseDir, "AETHER")
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, name)
            f.writeBytes(bytes)
            return "Backup saved: ${f.absolutePath}" + (if (includeKeys) " (with keys)" else " (keys not included)")
        }
    }

    /** Restores from the JSON text read from a file the user picked. Returns a plain summary. */
    suspend fun restore(context: Context, json: String): String {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return "Error: this file is not a valid AETHER backup."
        }
        if (root.optString("app") != "AETHER") return "Error: this file is not an AETHER backup."
        val tables = try {
            BackupTables.decode(root)
        } catch (e: Exception) {
            return "Error: the chats or memories in this backup are damaged. Nothing was changed."
        }
        val files = root.optJSONObject("files")
        // Databases first: if the history write fails, nothing else has been touched.
        tables.history?.let { HistoryRepo(context).replaceAll(it) }
        var memoryFailed = false
        tables.memories?.let {
            try { MemoryRepo(context).replaceAll(it) } catch (e: Exception) { memoryFailed = true }
        }
        // A backup from 1.19.8 or older holds one chat only: add it beside the current ones.
        if (tables.history == null && files != null && files.has("chat.json")) {
            try { addOldChat(context, files.getString("chat.json")) } catch (e: Exception) {
                android.util.Log.w("AETHER_BACKUP", "old chat import failed: ${e.javaClass.simpleName}")
            }
        }
        // Stop schedules that belong to the data about to be replaced.
        if (files != null) {
            if (files.has("agents.json")) ScheduleAlarms.cancelAgents(context, AgentStore(context).load())
            if (files.has("pending_reminders.json")) ScheduleAlarms.cancelReminders(context)
            if (files.has("workflows.json")) {
                for (w in WorkflowStore(context).load()) AutomationScheduler.cancelWorkflow(context, w.id, record = false)
            }
        }
        val prefs = Prefs(context)
        val values = root.optJSONObject("prefs")
        var prefCount = 0
        if (values != null) {
            val sp = prefs.raw()
            val ed = sp.edit()
            for (k in plainKeys) {
                if (!values.has(k)) continue
                when {
                    boolKeys.contains(k) -> ed.putBoolean(k, values.optBoolean(k))
                    intKeys.contains(k) -> ed.putInt(k, values.optInt(k))
                    floatKeys.contains(k) -> ed.putFloat(k, values.optDouble(k, 0.0).toFloat())
                    else -> ed.putString(k, values.optString(k))
                }
                prefCount++
            }
            for (k in listOf("api_key", "voice_key", "telegram_token")) {
                val v = values.optString(k, "")
                if (v.isNotBlank()) {
                    ed.putString(k, v)
                    prefCount++
                }
            }
            ed.apply()
        }
        var fileCount = 0
        if (files != null) {
            val names = files.keys()
            while (names.hasNext()) {
                val name = names.next()
                if (name !in dataFiles) continue
                try {
                    File(context.filesDir, name).writeText(files.optString(name))
                    fileCount++
                } catch (e: Exception) {
                    // skip one bad file, keep the rest
                }
            }
        }
        ScheduleAlarms.armFutureReminders(context)
        AutomationScheduler.rescheduleAll(context)
        if (prefCount == 0 && fileCount == 0 && tables.history == null && tables.memories == null) {
            return "Error: the backup file is empty."
        }
        val notes = when {
            memoryFailed -> " Memories could NOT be restored; the current ones were kept."
            tables.history == null -> " This older backup has no memories or full history, so the current ones were kept."
            else -> " Chats, lessons and memories were restored."
        }
        return "Restored $prefCount settings and $fileCount data files from the backup.$notes"
    }

    private suspend fun addOldChat(context: Context, json: String) {
        val arr = JSONArray(json)
        val items = (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { it.optString("role") to it.optString("text") }
            .filter { it.second.isNotEmpty() && (it.first == "user" || it.first == "assistant") }
        if (items.isEmpty()) return
        val id = java.util.UUID.randomUUID().toString()
        val repo = HistoryRepo(context)
        repo.createChat(id, "Restored chat")
        repo.replaceMessages(id, items)
    }
}
