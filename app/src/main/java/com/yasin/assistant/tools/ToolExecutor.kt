package com.yasin.assistant.tools

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import android.os.Environment
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import com.yasin.assistant.data.Agent
import com.yasin.assistant.data.AgentStore
import com.yasin.assistant.data.CallStore
import com.yasin.assistant.data.Client
import com.yasin.assistant.data.ClientStore
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.service.AssistantAccessibilityService
import com.yasin.assistant.service.ClientFollowupReceiver
import com.yasin.assistant.service.ReminderReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs one tool action on the phone and returns a plain text result for the model.
 * Nothing is sent, posted, published or booked without asking Yasin first:
 * tools in [needsConfirm] ask before they start, and every "last step" (send, post,
 * publish, book) asks again with the confirmLater callback.
 */
class ToolExecutor(
    private val context: Context,
    private val confirmLater: suspend (String, String) -> Boolean = { _, _ -> false }
) {

    private val acc: AssistantAccessibilityService?
        get() = AssistantAccessibilityService.instance
    private val agentStore = AgentStore(context)

    /** Set while an agent run is active, so remember_note knows where to save. */
    var currentAgentId: String? = null

    /** True only for an explicit "send this message" command or an assigned auto-reply agent. */
    @Volatile
    var autoSend: Boolean = false

    companion object {
        private val needsConfirm = setOf("send_whatsapp", "send_sms", "make_call", "create_agent", "n8n_automation", "memory_save", "remember_lesson", "screen_find_contact")

        // Banking, payment and wallet apps are never touched.
        private val blockedWords = listOf(
            "bank", "bkash", "nagad", "rocket", "upay", "paypal", "binance", "payoneer",
            "stripe", "wallet", "paisa", "khalti", "esewa", "brac", "citytouch", "sbi", "visa", "mastercard"
        )

        fun isBlockedPackage(pkg: String): Boolean {
            val p = pkg.lowercase()
            return blockedWords.any { p.contains(it) }
        }

        fun needsConfirm(name: String): Boolean = name in needsConfirm

        /** 1.20.0: confirmation also depends on the action (workspace delete, device lock/SMS, phone send). */
        fun needsConfirmArgs(name: String, args: JSONObject): Boolean =
            needsConfirm(name) || computerNeedsConfirm(name, args) ||
                com.yasin.assistant.core.ActionGuard.needsConfirmation(name, com.yasin.assistant.core.ActionGuard.mapOf(args))

        /** OMNIDESK: terminal and browser actions on the virtual computer always ask Yasin first. */
        fun computerNeedsConfirm(name: String, args: JSONObject): Boolean {
            if (name != "virtual_computer") return false
            val act = args.optString("action").trim().lowercase()
            return act == "terminal" || act == "browser"
        }

        private fun computerSummary(args: JSONObject): String {
            val act = args.optString("action").trim().lowercase()
            return when (act) {
                "terminal" -> "Virtual Computer → Terminal\n${args.optString("command").take(300)}"
                "browser" -> {
                    val url = args.optString("url").trim()
                    val actions = args.optString("actions").trim()
                    "Virtual Computer → Browser (Chromium)\n" + (if (url.isNotBlank()) url else actions.take(300))
                }
                "start" -> "Start the virtual computer"
                "stop" -> "Stop the virtual computer"
                else -> "Virtual Computer → $act"
            }
        }

        /** 1.19.7: full approval preview: recipient, platform, account, full message text and attachments. */
        /** 1.20.0: short confirmation text for device_control actions. */
        private fun deviceSummary(args: JSONObject): String {
            val a = args.optString("action")
            return when (a.trim().lowercase()) {
                "sms", "send_sms" -> "SMS → ${args.optString("target")}\n${args.optString("message").ifBlank { args.optString("text") }}"
                "lock", "lock_screen" -> "Lock the phone screen"
                else -> "Device: $a"
            }
        }

        private fun messageSummary(platform: String, target: String, account: String, args: JSONObject): String {
            val sb = StringBuilder()
            sb.append(platform.ifBlank { "message" }).append(" → ").append(target.ifBlank { "(no recipient)" })
            if (account.isNotBlank()) sb.append("\naccount: ").append(account)
            val msg = args.optString("message").ifBlank { args.optString("text") }
            if (msg.isNotEmpty()) sb.append("\n").append(msg)
            val att = args.optString("attachment").ifBlank {
                args.optString("attachments").ifBlank {
                    args.optString("image").ifBlank { args.optString("file").ifBlank { args.optString("media") } }
                }
            }
            if (att.isNotBlank()) sb.append("\nattachment: ").append(att)
            return sb.toString()
        }

        fun summary(name: String, args: JSONObject): String = when (name) {
            "universal_message" -> messageSummary(args.optString("app"), args.optString("target"), args.optString("account"), args)
            "send_whatsapp" -> messageSummary("WhatsApp", args.optString("target"), args.optString("account"), args)
            "send_sms" -> messageSummary("SMS", args.optString("number"), args.optString("account"), args)
            "send_message" -> messageSummary(args.optString("app"), args.optString("target").ifBlank { args.optString("number") }, args.optString("account"), args)
            "phone_control" -> if (args.optString("action") == "send_message" || args.optString("action") == "send")
                messageSummary(args.optString("app"), args.optString("target").ifBlank { args.optString("contact") }.ifBlank { args.optString("name") }.ifBlank { args.optString("recipient") }.ifBlank { args.optString("to") }, args.optString("account"), args)
            else name
            "virtual_computer" -> computerSummary(args)
            "device_control" -> deviceSummary(args)
            "app_playbook" -> "${args.optString("kind")} → ${args.optString("app")} ${args.optString("target")}\n${args.optString("title").ifBlank { args.optString("text") }}".trim()
            "phone_task" -> "phone_task (${args.optString("steps").take(100)})"
            "scheduled_tasks" -> "scheduled_tasks → ${args.optString("action").ifBlank { "schedule" }}"
            "workspace" -> "Workspace → ${args.optString("action")}\n${args.optString("folder")} ${args.optString("title")} ${args.optString("id")}".trim()
            "social_upload" -> {
                val sb = StringBuilder("${args.optString("platform")} → ${args.optString("account")}")
                val cap = args.optString("caption").ifBlank { args.optString("title") }
                if (cap.isNotBlank()) sb.append("\n").append(cap)
                val md = args.optString("media").ifBlank { args.optString("file") }
                if (md.isNotBlank()) sb.append("\nattachment: ").append(md)
                sb.toString()
            }
            "make_post" -> messageSummary(args.optString("platform"), args.optString("target").ifBlank { args.optString("account") }, args.optString("account"), args)
            "make_call" -> ("Call → ${args.optString("number")} ${args.optString("name")}").trim()
            "create_agent" -> "New agent: ${args.optString("name")} — ${args.optString("role")}\n${args.optString("instruction").take(140)}"
            "memory_save" -> "মেমোরিতে সেভ করব:\n${args.optString("text").take(160)}"
            "remember_lesson" -> "মনে রাখব:\n${args.optString("text").take(160)}"
            "screen_find_contact" -> "${args.optString("app")} → ${args.optString("name")}\n${args.optString("message")}"
            else -> name
        }
    }

    private fun accShortReason(): String =
        if (com.yasin.assistant.util.isAccessibilityEnabled(context)) "the accessibility service is enabled on this phone but not connected yet" else "the accessibility service is off on this phone"

    /** 1.19.6: real readiness (connected / enabled-but-connecting / off) with bounded retries and logged tries. */
    private fun accOrError(): String? {
        if (acc != null) return null
        val (svc, dec) = com.yasin.assistant.util.ensureAccessibility(context, "tool")
        if (svc != null) return null
        if (dec.state == com.yasin.assistant.util.AccessibilityReadiness.OFF) {
            return "Error: the accessibility service is off. " + com.yasin.assistant.util.AccessibilityReadiness.reasonBn(dec.probe, dec.tries, dec.waitedMs)
        }
        val reason = com.yasin.assistant.util.AccessibilityReadiness.reasonEn(dec.probe, dec.tries, dec.waitedMs)
        return "Error: $reason. Do not ask Yasin to tap or toggle anything; say plainly that phone control cannot run right now."
    }

    private fun blockedError(): String? {
        val pkg = acc?.currentPackage().orEmpty()
        return if (pkg.isNotEmpty() && isBlockedPackage(pkg)) "Blocked: for safety, the assistant cannot use banking or payment apps." else null
    }

    private suspend fun ask(title: String, summary: String): Boolean {
        // 1.19.7: approval bypass removed. EVERY outbound/destructive action asks the user.
        return confirmLater(title, summary)
    }

    private fun installed(pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun installedOfficeApps(): String {
        val list = listOf(
            "Excel" to "com.microsoft.office.excel",
            "Sheets" to "com.google.android.apps.sheets",
            "Word" to "com.microsoft.office.word",
            "Docs" to "com.google.android.apps.docs.editors.docs"
        ).filter { installed(it.second) }.map { it.first }
        return list.joinToString(", ").ifEmpty { "none" }
    }

    suspend fun execute(name: String, args: JSONObject): String {
        // 1.17: direct callers (agents, automations) also pass the allowlist + schema gate.
        val gate = com.yasin.assistant.core.ActionGuard.validate(name, com.yasin.assistant.core.ActionGuard.mapOf(args))
        if (!gate.ok) return com.yasin.assistant.core.ActionGuard.rejectBn(name, gate)
        return try {
            when (name) {
                "open_app" -> openApp(args.optString("app"))
                "read_screen" -> readScreen()
                "screen_apps", "recognize_apps" -> recognizeApps()
                "tap" -> tap(args.optString("text"))
                "type_text" -> typeText(args.optString("text"))
                "press" -> press(args.optString("button"))
                "scroll" -> scroll(args.optString("direction", "down"))
                "open_settings" -> openSettings(args.optString("section"))
                "open_url" -> openUrl(args.optString("url"))
                "search_web" -> openUrl("https://www.google.com/search?q=" + Uri.encode(args.optString("query")))
                "set_alarm" -> setAlarm(args)
                "set_reminder" -> setReminder(args)
                "make_call" -> makeCall(args.optString("number"), args.optString("name"))
                "send_sms" -> sendSms(args.optString("number"), args.optString("message"))
                "send_whatsapp" -> sendWhatsapp(args.optString("target"), args.optString("message"))
                "send_message" -> sendMessage(args.optString("app"), args.optString("target"), args.optString("message"))
                "universal_message" -> sendInAnyApp(args.optString("app"), args.optString("target"), args.optString("message"))
                // 1.21.1: never auto-send. The approval card is always shown before Send is tapped.
                "screen_find_contact" -> universalAutomator().findContactAndSend(
                    args.optString("app"), args.optString("name"), args.optString("message"), autoSend = false
                )
                "remember_lesson" -> rememberLesson(args)
                "read_chat" -> universalAutomator().readChat(args.optString("app"), args.optString("target"))
                "universal_action" -> universalAutomator().universalAction(
                    args.optString("app"), args.optString("action"), args.optString("query"),
                    args.optString("text"), args.optInt("seconds", 10)
                )
                "universal_navigate" -> universalAutomator().navigate(
                    args.optString("app"), args.optString("screen"), args.optString("tap_text"),
                    args.optString("type_text"), args.optString("key"), args.optString("direction")
                )
                "phone_control" -> {
                    val act = args.optString("action").trim().lowercase()
                    // 1.20.0: accept the common field names the model uses (contact/message/body).
                    val target = args.optString("target").ifBlank { args.optString("contact") }.ifBlank { args.optString("name") }.ifBlank { args.optString("recipient") }.ifBlank { args.optString("to") }
                    val text = args.optString("text").ifBlank { args.optString("message") }.ifBlank { args.optString("body") }
                    if (act == "self_scan" || act == "self_check" || act == "diagnose" || act == "self_diagnose") selfDiagnosis()
                    else universalAutomator().control(
                        args.optString("action"), args.optString("app"), target,
                        text, args.optString("query"), args.optString("screen"),
                        args.optString("direction"), args.optInt("percent", 0), args.optInt("seconds", 10), autoSend,
                        args.optString("options")
                    )
                }
                "device_control" -> DeviceControl(context).run(args.optString("action"), args)
                "phone_task" -> phoneTaskTool(args.optString("steps"))
                "app_playbook" -> appPlaybookTool(args)
                "scheduled_tasks" -> scheduledTasksTool(args)
                "workspace" -> workspaceTool(args)
                "app_list" -> allAppsList(args.optString("query"))
                "phone_guard" -> phoneGuardScan()
                "video_transcript" -> videoTranscript(args.optString("url"), args.optInt("seconds", 30))
                "n8n_automation" -> n8nAutomation(args.optString("url"), args.optString("payload"))
                "compose_email" -> composeEmail(args.optString("to"), args.optString("subject"), args.optString("body"))
                "youtube_upload" -> youtubeUpload(args.optString("title"), args.optString("description"), args.optString("tags"))
                "make_post" -> makePost(args.optString("app"), args.optString("kind"), args.optString("text"), args.optString("target"))
                "office_write" -> officeWrite(args.optString("app"), args.optString("content"))
                "book_ride" -> bookRide(args.optString("app"), args.optString("pickup"), args.optString("drop"), args.optString("vehicle"))
                "remember_note" -> rememberNote(args.optString("note"))
                "memory_save" -> memorySave(args)
                "memory_search" -> memorySearch(args.optString("query"))
                "web_research" -> com.yasin.assistant.net.Research.run(args.optString("query"), args.optInt("max_sources", 4), Prefs(context))
                "save_client" -> saveClient(args)
                "make_invoice" -> makeInvoice(args)
                "download_video" -> downloadVideo(args.optString("url"), args.optString("file_name"))
                "capcut_edit" -> capcutEdit(args.optString("action"), args.optString("text"))
                "write_code" -> writeCode(args.optString("file_name"), args.optString("code"))
                "suggest_instruction" -> suggestInstruction(args.optString("new_instruction"), args.optString("reason"))
                "social_upload" -> socialUpload(
                    args.optString("app"), args.optString("kind"), args.optString("file"),
                    args.optString("title"), args.optString("description"), args.optString("tags"),
                    args.optString("caption")
                )
                "social_action" -> socialAction(
                    args.optString("app"), args.optString("action"), args.optString("query"),
                    args.optString("text"), args.optString("target")
                )
                "social_inbox" -> socialInbox(args.optString("app"), args.optInt("count", 5))
                "website" -> website(args.optString("action"), args.optString("name"), args.optString("file"), args.optString("content"))
                "browser_ai" -> browserAi(args.optString("site"), args.optString("question"))
                "video_control" -> videoControl(args.optString("action"), args.optString("query"), args.optInt("seconds", 10))
                "save_call_note" -> saveCallNote(args.optString("name"), args.optString("number"), args.optString("note"))
                "termux_run" -> termuxRun(args.optString("command"))
                "create_agent" -> createAgent(args)
                "virtual_computer" -> virtualComputer(args)
                else -> "Error: unknown tool $name"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 1.20.8: Stop / timeout cancels the tool; do not swallow it as a normal error.
            throw e
        } catch (e: SecurityException) {
            "Error: permission missing. ${e.message ?: ""}"
        } catch (e: Exception) {
            "Error: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /**
     * OMNIDESK first milestone: one Jarvis virtual computer. Talks to the backend URL + token that
     * Yasin saved in the Virtual Computer screen (no URL or token in code). Sensitive actions
     * (terminal, browser) already passed the approval card before this runs. Polls the task and
     * returns the real result or the real error; never fakes success.
     */
    private suspend fun virtualComputer(args: JSONObject): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val prefs = com.yasin.assistant.data.Prefs(context)
        val base = com.yasin.assistant.net.OmniDesk.normalizeBase(prefs.omniDeskUrl)
        val token = prefs.omniDeskToken.trim()
        val invalid = com.yasin.assistant.net.OmniDesk.validateConnection(base, token)
        if (invalid != null) {
            return@withContext "Error: Virtual Computer is not connected. Open Virtual Computer in the app and set the server URL and token. ($invalid)"
        }
        val client = com.yasin.assistant.net.OmniDeskClient(base, token)
        val action = args.optString("action").trim().lowercase()
        fun waitTask(id: Int, timeoutMs: Long = 40_000): String {
            var waited = 0L
            var last = ""
            while (waited <= timeoutMs) {
                val r = client.getTask(id)
                val t = r.json()?.optJSONObject("task")
                if (r.ok && t != null) {
                    last = com.yasin.assistant.net.OmniDesk.formatTask(t)
                    val st = t.optString("status")
                    if (st == "done" || st == "failed" || st == "cancelled") return last
                } else if (r.code == 401 || r.code == 403) {
                    return "Error: ${r.errorText()}"
                }
                Thread.sleep(com.yasin.assistant.net.OmniDesk.POLL_INTERVAL_MS)
                waited += com.yasin.assistant.net.OmniDesk.POLL_INTERVAL_MS
            }
            return "The task is still running on the virtual computer (checked for ${timeoutMs / 1000}s). Last state: ${last.ifBlank { "unknown" } }"
        }
        try {
            when (action) {
                "status" -> {
                    val r = client.status()
                    val j = r.json()
                    if (r.ok && j != null) com.yasin.assistant.net.OmniDesk.formatStatus(j) else "Error: ${r.errorText()}"
                }
                "start", "stop" -> {
                    val r = if (action == "start") client.startComputer() else client.stopComputer()
                    if (!r.ok) "Error: ${r.errorText()}"
                    else {
                        val st = client.status()
                        val j = st.json()
                        val head = if (action == "start") "Start requested. " else "Stop requested. "
                        if (st.ok && j != null) head + com.yasin.assistant.net.OmniDesk.formatStatus(j) else head + "Status check failed: ${st.errorText()}"
                    }
                }
                "screenshot" -> {
                    val r = client.createTask("screenshot", JSONObject(), approved = true)
                    val t = r.json()?.optJSONObject("task")
                    if (!r.ok || t == null) "Error: ${r.errorText()}" else waitTask(t.optInt("id", 0), 20_000)
                }
                "terminal" -> {
                    val cmd = args.optString("command").trim()
                    if (cmd.isEmpty()) return@withContext "Error: terminal needs a command."
                    val payload = JSONObject().put("command", cmd)
                    val to = args.optInt("timeout_sec", 0)
                    if (to > 0) payload.put("timeout_sec", to)
                    val r = client.createTask("shell", payload, approved = true, agent = args.optString("agent", "jarvis").ifBlank { "jarvis" })
                    val t = r.json()?.optJSONObject("task")
                    if (!r.ok || t == null) "Error: ${r.errorText()}" else waitTask(t.optInt("id", 0), 45_000)
                }
                "browser" -> {
                    val actions = org.json.JSONArray()
                    val raw = args.optString("actions").trim()
                    if (raw.isNotEmpty()) {
                        try {
                            val arr = org.json.JSONArray(raw)
                            for (i in 0 until arr.length()) actions.put(arr.get(i))
                        } catch (e: Exception) {
                            return@withContext "Error: actions is not valid JSON: ${e.message}"
                        }
                    } else {
                        val url = args.optString("url").trim()
                        if (url.isNotEmpty()) actions.put(JSONObject().put("action", "open").put("url", url))
                        val sel = args.optString("selector").trim()
                        val text = args.optString("text")
                        if (sel.isNotEmpty()) {
                            if (text.isNotEmpty()) actions.put(JSONObject().put("action", "fill").put("selector", sel).put("text", text))
                            else actions.put(JSONObject().put("action", "text").put("selector", sel))
                        }
                        val key = args.optString("key").trim()
                        if (key.isNotEmpty()) actions.put(JSONObject().put("action", "press").put("key", key))
                    }
                    if (actions.length() == 0) return@withContext "Error: browser needs url or actions."
                    val r = client.createTask("browser", JSONObject().put("actions", actions), approved = true, agent = args.optString("agent", "jarvis").ifBlank { "jarvis" })
                    val t = r.json()?.optJSONObject("task")
                    if (!r.ok || t == null) "Error: ${r.errorText()}" else waitTask(t.optInt("id", 0), 60_000)
                }
                "task" -> {
                    val id = args.optInt("task_id", 0)
                    if (id <= 0) return@withContext "Error: task needs task_id."
                    val r = client.getTask(id)
                    val t = r.json()?.optJSONObject("task")
                    if (r.ok && t != null) com.yasin.assistant.net.OmniDesk.formatTask(t) else "Error: ${r.errorText()}"
                }
                "tasks" -> {
                    val r = client.listTasks(10)
                    val arr = r.json()?.optJSONArray("tasks")
                    if (r.ok && arr != null) com.yasin.assistant.net.OmniDesk.formatTaskList(arr) else "Error: ${r.errorText()}"
                }
                "task_cancel" -> {
                    val id = args.optInt("task_id", 0)
                    if (id <= 0) return@withContext "Error: task_cancel needs task_id."
                    val r = client.cancelTask(id)
                    val t = r.json()?.optJSONObject("task")
                    if (r.ok && t != null) com.yasin.assistant.net.OmniDesk.formatTask(t) else "Error: ${r.errorText()}"
                }
                else -> "Error: unknown virtual_computer action '$action'. Use status, start, stop, terminal, browser, screenshot, task, tasks or task_cancel."
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            "Error: virtual computer request failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** 1.20.5: run PhoneTask steps with the accessibility service (sensitive taps ask first). */
    private suspend fun phoneTaskTool(stepsText: String): String {
        val (steps, err) = com.yasin.assistant.util.PhoneTask.parseSafe(stepsText)
        if (steps == null) return "Error: ${err ?: "bad steps"}"
        val (ok, result) = com.yasin.assistant.tools.PhoneTaskRunner(context) { t, s -> ask(t, s) }.run(steps)
        return when {
            ok -> result
            result.startsWith("The user cancelled", true) || result.startsWith("Refused", true) || result.startsWith("Blocked", true) || result.startsWith("Error", true) -> result
            else -> "Error: $result"
        }
    }

    /** 1.20.5: run one named app playbook with the verified 1.20.1 flows, or schedule it for later. */
    private suspend fun appPlaybookTool(args: JSONObject): String {
        val kind = args.optString("kind")
        val pb = com.yasin.assistant.util.AppPlaybooks.build(
            kind = kind,
            app = args.optString("app"),
            target = args.optString("target").ifBlank { args.optString("contact") }.ifBlank { args.optString("name") }.ifBlank { args.optString("recipient") }.ifBlank { args.optString("to") },
            text = args.optString("text").ifBlank { args.optString("message") }.ifBlank { args.optString("body") },
            title = args.optString("title"),
            description = args.optString("description"),
            whenText = args.optString("when_text").ifBlank { args.optString("when") },
            query = args.optString("query")
        )
        if (pb.error.isNotBlank()) return "Error: ${pb.error}"
        if (isBlockedPackage(pb.app)) return "Blocked: for safety, the assistant cannot use banking or payment apps."
        val delay = args.optInt("delay_minutes", 0)
        if (delay > 0) {
            val payload = JSONObject()
                .put("kind", pb.kind).put("app", pb.app).put("target", pb.target).put("text", pb.text)
                .put("title", pb.title).put("description", pb.description).put("when_text", pb.whenText).put("query", pb.query)
            val task = com.yasin.assistant.service.PlaybookScheduler.add(context, pb.kind, payload, delay)
            return "Scheduled #${task.id} (${pb.kind}) at ${timeText(task.at)}. It runs once. The final sensitive step asks Yasin first; no answer in 2 minutes means it does not run."
        }
        val automator = universalAutomator()
        return when (pb.mode) {
            "message" -> automator.sendMessage(pb.app, pb.target, pb.text, autoSend = false)
            "call" -> {
                if (!ask("AETHER · call", com.yasin.assistant.util.AppPlaybooks.summary(pb))) return "The user cancelled this action. Call was not started."
                automator.callInApp(pb.app, pb.target)
            }
            "youtube_comment" -> automator.youtubeFlow(pb.query, pb.text, "comment", 10, autoSend = false)
            "youtube_reply" -> automator.universalAction("youtube", "reply", pb.query, pb.text, 10, autoSend = false)
            "plan" -> {
                val (ok, result) = com.yasin.assistant.tools.PhoneTaskRunner(context) { t, s -> ask(t, s) }
                    .run(pb.steps, pb.confirmIndex, stopAtFirstRead = true, autoConfirmSensitive = false)
                when {
                    ok -> result
                    result.startsWith("The user cancelled", true) || result.startsWith("File picker step reached", true) -> result
                    else -> "Error: $result"
                }
            }
            else -> "Error: unsupported playbook '${pb.kind}'"
        }
    }

    /** 1.20.5: schedule, list or cancel a later task (WorkManager + AlarmManager, runs once). */
    private fun scheduledTasksTool(args: JSONObject): String {
        val action = args.optString("action").trim().lowercase()
        val delay = args.optInt("delay_minutes", 0)
        if (action.isBlank() || action == "schedule" || action == "add" || action == "create") {
            var kind = args.optString("kind").trim()
            val steps = args.optString("steps")
            if (kind.isBlank() && steps.isNotBlank()) kind = "phone_task"
            if (kind.isBlank()) {
                if (action.isBlank()) return "Error: scheduled_tasks needs an action (schedule, list, cancel) or a kind with delay_minutes."
                return "Error: scheduled_tasks schedule needs a kind (message, call, youtube_upload, youtube_schedule, youtube_comment, youtube_reply, phone_task)."
            }
            if (delay <= 0) return "Error: scheduled_tasks needs delay_minutes (at least 1)."
            if (delay > 7 * 24 * 60) return "Error: delay_minutes is too large; the limit is 10080 (7 days)."
            val payload = JSONObject()
            if (kind == "phone_task") {
                val (parsed, err) = com.yasin.assistant.util.PhoneTask.parseSafe(steps)
                if (parsed == null) return "Error: ${err ?: "bad steps"}"
                payload.put("steps", steps)
            } else {
                val pb = com.yasin.assistant.util.AppPlaybooks.build(
                    kind = kind,
                    app = args.optString("app"),
                    target = args.optString("target"),
                    text = args.optString("text").ifBlank { args.optString("message") },
                    title = args.optString("title"),
                    description = args.optString("description"),
                    whenText = args.optString("when_text"),
                    query = args.optString("query")
                )
                if (pb.error.isNotBlank()) return "Error: ${pb.error}"
                if (isBlockedPackage(pb.app)) return "Blocked: for safety, the assistant cannot use banking or payment apps."
                payload.put("kind", pb.kind).put("app", pb.app).put("target", pb.target).put("text", pb.text)
                    .put("title", pb.title).put("description", pb.description).put("when_text", pb.whenText).put("query", pb.query)
            }
            val task = com.yasin.assistant.service.PlaybookScheduler.add(context, kind, payload, delay)
            return "Scheduled #${task.id} ($kind) at ${timeText(task.at)}. It runs once. The final sensitive step asks Yasin first; no answer in 2 minutes means it does not run."
        }
        return when (action) {
            "list", "ls" -> {
                val tasks = com.yasin.assistant.service.PlaybookScheduler.all(context)
                if (tasks.isEmpty()) "No scheduled tasks."
                else "Scheduled tasks:\n" + tasks.joinToString("\n") { t ->
                    "#${t.id} ${t.kind} · ${timeText(t.at)} · ${t.status}" + if (t.result.isNotBlank()) " · ${t.result.replace("\n", " ").take(90)}" else ""
                }
            }
            "cancel", "remove", "delete" -> {
                val id = args.optString("id").trim()
                if (id.isBlank() || id == "all") {
                    val tasks = com.yasin.assistant.service.PlaybookScheduler.all(context).filter { it.status == "scheduled" || it.status == "running" }
                    for (t in tasks) com.yasin.assistant.service.PlaybookScheduler.cancel(context, t.id)
                    "Cancelled ${tasks.size} scheduled task(s). Both the WorkManager work and the alarm are cancelled."
                } else {
                    val t = com.yasin.assistant.service.PlaybookScheduler.get(context, id)
                        ?: return "Error: no scheduled task with id '$id'."
                    com.yasin.assistant.service.PlaybookScheduler.cancel(context, id)
                    "Cancelled scheduled task #${t.id} (${t.kind}). Both the WorkManager work and the alarm are cancelled."
                }
            }
            else -> "Error: unknown scheduled_tasks action '$action'. Use list, cancel or schedule."
        }
    }

    private fun timeText(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(at))

    /** 1.20.0: virtual computer workspace tool (notes, files, tasks, search; delete asks first). */
    private fun workspaceTool(args: JSONObject): String {
        val store = com.yasin.assistant.data.WorkspaceStore(context)
        val action = args.optString("action").trim().lowercase()
        val folderRaw = args.optString("folder")
        val folder = (if (folderRaw.isBlank()) (currentAgentId ?: "jarvis") else folderRaw).let { com.yasin.assistant.data.WorkspaceStore.folderName(it) }
        val title = args.optString("title").trim()
        val content = args.optString("content")
        return when (action) {
            "note", "file", "task" -> {
                if (title.isBlank() && content.isBlank()) return "Error: workspace $action needs a title or content."
                val item = store.add(action, folder, title, content)
                "Saved ${item.kind} ${item.id} in folder '${item.folder}': ${item.title}"
            }
            "list", "ls" -> "Folder '${folder}':\n" + store.describe(store.inFolder(folder))
            "all" -> store.describe(store.all())
            "search", "find" -> {
                val q = args.optString("query")
                if (q.isBlank()) return "Error: workspace search needs a query."
                store.describe(store.search(q))
            }
            "done", "complete" -> {
                val id = args.optString("id")
                val ok = store.setDone(id, args.optBoolean("done", true))
                if (ok) "Task $id marked done." else "Error: no workspace task with id '$id'."
            }
            "delete", "remove" -> {
                val id = args.optString("id")
                val gone = store.delete(id)
                if (gone != null) "Deleted ${gone.kind} ${gone.id} (${gone.title}) from folder '${gone.folder}'." else "Error: no workspace item with id '$id'."
            }
            else -> "Error: unknown workspace action '$action'."
        }
    }

    // ---------- Small helpers ----------

    /** Generic app automation with the approval card wired to Yasin's confirmation. */
    private fun universalAutomator(): UniversalAutomator =
        UniversalAutomator(context) { title, summary -> ask(title, summary) }

    /** Auto-reply agents also ask on the approval card before anything is sent (1.21.1). */
    suspend fun autoSendMessage(app: String, target: String, message: String): String =
        UniversalAutomator(context) { title, summary -> confirmLater(title, summary) }.sendMessage(app, target, message, autoSend = false)

    /** 1.21.1: imo has no search box; find the chat by reading and scrolling the list first. */
    private suspend fun sendInAnyApp(app: String, target: String, message: String): String {
        val a = app.trim().lowercase()
        return if (a.contains("imo") || a.contains("com.imo")) {
            universalAutomator().findContactAndSend(app, target, message, autoSend = false)
        } else universalAutomator().sendMessage(app, target, message, autoSend = false)
    }

    /** 1.20.6: deterministic message route shows the approval card first (exact recipient + text), then sends. */
    suspend fun routedSend(app: String, target: String, message: String): String =
        UniversalAutomator(context) { title, summary -> confirmLater(title, summary) }.sendMessage(app, target, message, autoSend = false)

    /** Public entry for the deterministic call route: opens the chat/contact, taps call, verifies. Never types text. */
    suspend fun routedCall(app: String, target: String): String =
        UniversalAutomator(context) { _, _ -> true }.callInApp(app, target)

    private fun start(intent: Intent): Boolean {
        if (intent.resolveActivity(context.packageManager) == null) return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    private suspend fun launchPkg(pkg: String): Boolean {
        val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
        delay(2500)
        return true
    }

    private suspend fun tapAny(
        svc: AssistantAccessibilityService,
        texts: List<String>,
        ids: List<String> = emptyList()
    ): Boolean {
        for (id in ids) {
            val n = svc.findById(id)
            if (n != null && svc.click(n)) return true
        }
        for (t in texts) {
            val n = svc.findByText(t)
            if (n != null && svc.click(n)) return true
        }
        return false
    }

    private suspend fun typeInto(svc: AssistantAccessibilityService, text: String): Boolean {
        var node = svc.findEditable()
        var tries = 0
        while (node == null && tries < 4) {
            delay(600)
            node = svc.findEditable()
            tries++
        }
        if (node == null || node.isPassword) return false
        return svc.setText(node, text)
    }

    private fun findContactNumber(name: String): String? {
        if (name.isBlank()) return null
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(name))
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            var fallback: String? = null
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                val limit = System.currentTimeMillis() + 1500
                while (c.moveToNext() && System.currentTimeMillis() < limit) {
                    val num = c.getString(0) ?: continue
                    val dn = c.getString(1) ?: ""
                    if (dn.equals(name, true)) return num
                    if (fallback == null) fallback = num
                }
            }
            fallback
        } catch (e: Exception) {
            null
        }
    }

    private fun label(pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    // ---------- Basic tools ----------

    private val appAliases = mapOf(
        "linkedin" to "com.linkedin.android",
        "linked in" to "com.linkedin.android",
        "whatsapp" to "com.whatsapp",
        "facebook" to "com.facebook.katana",
        "messenger" to "com.facebook.orca",
        "instagram" to "com.instagram.android",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "telegram" to "org.telegram.messenger",
        "tiktok" to "com.zhiliaoapp.musically",
        "capcut" to "com.lemon.lvoverseas",
        "termux" to "com.termux",
        "settings" to "com.android.settings",
        "camera" to "com.android.camera",
        "photos" to "com.google.android.apps.photos",
        "gallery" to "com.vivo.gallery",
        "play store" to "com.android.vending",
        "google play" to "com.android.vending"
    )

    private suspend fun openApp(app: String): String {
        val pm = context.packageManager
        val q = app.trim()
        if (q.isEmpty()) return "Error: app name is empty."
        val low = q.lowercase()
        val isLinkedIn = low.contains("linkedin") || low.contains("linked in")
        var pkg: String? = null

        // 1. A package name typed directly.
        if (q.contains(".") && pm.getLaunchIntentForPackage(q) != null) pkg = q

        // 2. Known app names, OEM/system aliases (imo, iManager, Pathao...) through the one PackageManager resolver.
        if (pkg == null) {
            pkg = try {
                com.yasin.assistant.tools.UniversalAutomator(context) { _, _ -> false }.resolvePackage(q)
            } catch (e: Exception) { null }
        }
        if (pkg == null) {
            val alias = appAliases.entries.firstOrNull { (k, _) -> low == k || low == "$k app" || low.contains(k) }
            if (alias != null && pm.getLaunchIntentForPackage(alias.value) != null) pkg = alias.value
        }

        // 3. Label lookup across all installed launcher apps. Guarded so a lookup error never says "missing".
        if (pkg == null) {
            try {
                val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                val apps = pm.queryIntentActivities(main, 0)
                val match = apps.firstOrNull { it.loadLabel(pm).toString().equals(q, true) }
                    ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(q, true) }
                    ?: apps.firstOrNull { it.activityInfo.packageName.contains(low, true) }
                if (match != null) pkg = match.activityInfo.packageName
            } catch (e: Exception) {
                return "Error: AETHER could not read the installed-app list right now (${e.javaClass.simpleName}). The app may still be installed. Try again, or open it by hand."
            }
        }

        // 4. Package exists but no launcher entry yet (Label lookup by package).
        if (pkg == null) {
            try {
                @Suppress("DEPRECATION")
                val all = pm.getInstalledApplications(0)
                val hit = all.firstOrNull { pm.getApplicationLabel(it).toString().equals(q, true) || pm.getApplicationLabel(it).toString().contains(q, true) }
                if (hit != null && pm.getLaunchIntentForPackage(hit.packageName) != null) pkg = hit.packageName
            } catch (e: Exception) {
                // keep pkg null and report honestly below
            }
        }

        if (pkg == null) {
            if (isLinkedIn) {
                // Only when the LinkedIn app is really absent: open linkedin.com in the browser.
                val webOk = try { start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/"))) } catch (e: Exception) { false }
                return if (webOk) "LinkedIn app was not found in the installed-app list, so I opened linkedin.com in the browser."
                else "Error: LinkedIn app was not found in the installed-app list, and no browser was found to open linkedin.com."
            }
            return "Error: AETHER's installed-app list did not find '$app'. If the app is installed, open it by hand or tell me its package name (for example com.linkedin.android). FAILED at: open_app (package_intent, installed_list, label_lookup)"
        }
        if (isBlockedPackage(pkg)) {
            return "Blocked: for safety, the assistant cannot use banking or payment apps."
        }
        val intent = pm.getLaunchIntentForPackage(pkg)
            ?: return "Error: '$app' ($pkg) is installed but has no launch screen, so it could not be opened. FAILED at: open_app (package_intent, installed_list, label_lookup)"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            delay(900)
            "Opened ${label(pkg)} ($pkg)."
        } catch (e: Exception) {
            "Error: could not open $app ($pkg): ${e.javaClass.simpleName}. FAILED at: open_app (package_intent, installed_list, label_lookup)"
        }
    }

    private fun readScreen(): String {
        accOrError()?.let { return it }
        blockedError()?.let { return it }
        val res = acc!!.readScreenResult()
        if (com.yasin.assistant.util.ScreenText.isUsable(res.text)) return res.text
        return com.yasin.assistant.util.ScreenText.failure(res)
    }

    /** 1.23.0: the eyes — recognize which apps are on the current screen (names, icons, package). */
    private suspend fun recognizeApps(): String {
        accOrError()?.let { return it }
        blockedError()?.let { return it }
        return try {
            com.yasin.assistant.eye.ScreenApps.recognize(context, acc!!)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            "Error: the eyes could not read this screen right now (${e.javaClass.simpleName})."
        }
    }

    private suspend fun tap(text: String): String {
        accOrError()?.let { return it }
        blockedError()?.let { return it }
        val service = acc!!
        val q = text.trim()
        if (q.isEmpty()) return "Error: text is empty."
        val pkg = try { service.currentPackage() } catch (e: Exception) { "" }
        // 1.19.3: never tap in Recents, the notification shade, quick settings or the launcher.
        if (com.yasin.assistant.util.ScreenText.isSystemWindow(pkg) || pkg.lowercase().contains("launcher")) {
            return "Error: the screen in front is not an app page (it is '$pkg', e.g. Recents or the notification shade). Nothing was tapped. Open the app again, then tap."
        }
        val node = service.findByText(q, exact = true) ?: service.findByText(q)
        if (node == null) {
            // 1.19.3: in Settings, rows like "About phone" are found through Settings search (handled by tapText).
            if (pkg.equals("com.android.settings", true)) return UniversalAutomator(context) { _, _ -> true }.tapText(q)
            return "Error: no '$q' on screen. Visible texts: " + service.readScreen().lines().take(50).joinToString(" | ")
        }
        return if (service.click(node)) "Tapped '$q'." else "Error: '$q' was found but could not be tapped."
    }

    private fun typeText(text: String): String {
        accOrError()?.let { return it }
        blockedError()?.let { return it }
        val service = acc!!
        val node = service.findEditable()
            ?: return "Error: no text field found. Tap the text field first, then try again."
        if (node.isPassword) return "Refused: password fields are blocked for safety."
        return if (service.setText(node, text)) "Typed the text." else "Error: could not type into the field."
    }

    private fun press(button: String): String {
        accOrError()?.let { return it }
        val service = acc!!
        val ok = when (button.trim().lowercase()) {
            "back" -> service.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> service.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            "recents" -> service.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
            else -> return "Error: button must be back, home or recents."
        }
        return if (ok) "Pressed $button." else "Error: could not press $button."
    }

    private fun scroll(direction: String): String {
        accOrError()?.let { return it }
        blockedError()?.let { return it }
        val up = !direction.trim().equals("up", true)
        val ok = acc!!.swipe(up)
        return if (ok) "Scrolled $direction." else "Error: could not scroll."
    }

    private fun openSettings(section: String): String {
        val action = when (section.trim().lowercase()) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "language" -> Settings.ACTION_LOCALE_SETTINGS
            "date" -> Settings.ACTION_DATE_SETTINGS
            "about", "about phone", "device info" -> Settings.ACTION_DEVICE_INFO_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return if (start(Intent(action))) "Opened settings ($section)." else "Error: could not open settings."
    }

    private fun openUrl(url: String): String {
        var u = url.trim()
        if (u.isEmpty()) return "Error: URL is empty."
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
        return if (start(Intent(Intent.ACTION_VIEW, Uri.parse(u)))) "Opened $u." else "Error: no browser found."
    }

    private fun setAlarm(args: JSONObject): String {
        val hour = args.optInt("hour", -1)
        val minute = args.optInt("minute", -1)
        val labelText = args.optString("label", "")
        if (hour !in 0..23 || minute !in 0..59) return "Error: hour must be 0-23 and minute 0-59."
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, labelText)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (!start(intent)) return "Error: no clock app found."
        return "Alarm set for %02d:%02d.".format(hour, minute)
    }

    private fun setReminder(args: JSONObject): String {
        val message = args.optString("message").trim()
        val minutes = args.optInt("minutes", 0)
        if (message.isEmpty()) return "Error: reminder text is empty."
        if (minutes < 1) return "Error: minutes must be at least 1."
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val id = (System.currentTimeMillis() % 100000).toInt() + 1000
        val intent = Intent(context, ReminderReceiver::class.java)
            .putExtra("message", message)
            .putExtra("id", id)
        val pi = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = System.currentTimeMillis() + minutes * 60_000L
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        // 1.18: remember it on disk so a reminder missed while the phone was off is shown next start.
        try { com.yasin.assistant.data.ReminderLog.add(context, id, at, message) } catch (e: Exception) {}
        val canNotify = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return if (canNotify) "Reminder set for $minutes minutes from now."
        else "Reminder set for $minutes minutes from now, but notifications are off, so it may not show."
    }

    private fun makeCall(numberIn: String, nameIn: String): String {
        var n = numberIn.trim()
        val name = nameIn.trim()
        if (n.isEmpty() && name.isNotEmpty()) {
            val looked = findContactNumber(name)
                ?: return if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    "Error: contacts permission is off, and no number was given. Allow Contacts in Settings > Phone setup, or give the phone number."
                } else {
                    "Error: contact '$name' was not found in the phone contacts."
                }
            n = looked
        }
        if (n.isEmpty()) return "Error: number is empty."
        val canCall = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val ok = start(Intent(action, Uri.parse("tel:" + Uri.encode(n))))
        return when {
            !ok -> "Error: no phone app found."
            canCall -> "Calling ${if (name.isNotEmpty()) "$name ($n)" else n}."
            else -> "Phone dialer is open with $n, but the call permission is off. Android also does not let the app speak into the call audio. Tell Yasin once, plainly, that the dialer is ready."
        }
    }

    private fun sendSms(number: String, message: String): String {
        val n = number.trim()
        if (n.isEmpty()) return "Error: number is empty."
        if (message.isBlank()) return "Error: message is empty."
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n)))
            .putExtra("sms_body", message)
        if (!start(intent)) return "Error: no SMS app found."
        return "SMS app is open with the message typed. The user must tap send."
    }

    // ---------- Messaging ----------

    private suspend fun sendMessage(app: String, targetIn: String, message: String): String {
        val a = app.trim().lowercase()
        val target = targetIn.trim()
        if (target.isEmpty()) return "Error: target is empty."
        if (message.isBlank()) return "Error: message is empty."
        if (a == "sms" || a == "text" || a == "message") {
            val num = if (target.any { it.isLetter() }) (findContactNumber(target) ?: return "Error: contact '$target' was not found in the phone contacts, or Contacts permission is off. Never invent a number; ask Yasin for the real number.") else target
            return smsWithConfirm(num, message)
        }
        // Every chat app goes through the one universal screen controller: search, open chat, clear box,
        // open keyboard, type in one go, send, verify the real bubble. imo has no search box: list scan first.
        return sendInAnyApp(app, target, message)
    }

    private suspend fun legacySendMessageDisabled(app: String, target: String, message: String): String {
        val a = app.trim().lowercase()
        val pkg = when (a) {
            "whatsapp", "wa" -> "com.whatsapp"
            "messenger", "fb messenger", "facebook messenger" -> "com.facebook.orca"
            "telegram", "tg" -> "org.telegram.messenger"
            "instagram", "ig", "instagram dm" -> "com.instagram.android"
            else -> return universalAutomator().sendMessage(app, target, message, autoSend)
        }
        if (!installed(pkg)) return "Error: ${pkg.substringAfterLast('.')} ($app) is not installed on this phone."
        val svc = acc
        if (svc == null) {
            // Without accessibility, WhatsApp can still open a prefilled chat for a phone number.
            val digits = target.filter { it.isDigit() }
            if (pkg == "com.whatsapp" && digits.length >= 8 && target.count { it.isLetter() } == 0) {
                var num = digits
                if (num.length == 11 && num.startsWith("01")) num = "880" + num.drop(1)
                val url = "https://wa.me/$num?text=" + Uri.encode(message)
                return if (start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) "WhatsApp is open with the message ready. The user must tap send, because " + accShortReason() + "." else "Error: WhatsApp is not installed."
            }
            return accOrError() ?: "Error: the screen could not be read."
        }
        return when {
            pkg == "com.whatsapp" -> whatsappFlow(svc, target, message)
            pkg == "com.facebook.orca" -> messengerFlow(svc, target, message)
            pkg == "org.telegram.messenger" -> telegramFlow(svc, target, message)
            else -> instagramFlow(svc, target, message)
        }
    }

    private suspend fun smsWithConfirm(number: String, message: String): String {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).putExtra("sms_body", message)
        if (!start(intent)) return "Error: no SMS app found."
        delay(2000)
        val svc = acc ?: return "SMS app is open with the message typed. The user must tap send, because " + accShortReason() + "."
        if (!ask("Send SMS?", "SMS → $number\n$message")) return "The user cancelled. The SMS is typed but NOT sent."
        val ok = tapAny(svc, listOf("Send", "পাঠান", "SMS পাঠান", "Send SMS"), listOf("send", "send_button", "fab", "sms_send"))
        return if (ok) "SMS sent to $number." else "Error: the SMS is typed, but the send button was not found, so nothing was sent. The screen may have changed; try another send path or report the failure honestly."
    }

    private suspend fun whatsappFlow(svc: AssistantAccessibilityService, target: String, message: String): String {
        val digits = target.filter { it.isDigit() }
        val looksLikeNumber = digits.length >= 8 && target.count { it.isLetter() } == 0
        val pm = context.packageManager
        if (looksLikeNumber) {
            var num = digits
            if (num.length == 11 && num.startsWith("01")) num = "880" + num.drop(1)
            val url = "https://wa.me/$num?text=" + Uri.encode(message)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (intent.resolveActivity(pm) == null) return "Error: WhatsApp is not installed."
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else {
            val launch = pm.getLaunchIntentForPackage("com.whatsapp") ?: return "Error: WhatsApp is not installed."
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
        }
        delay(3500)
        if (!looksLikeNumber) {
            val search = svc.findById("menuitem_search") ?: svc.findByText("Search") ?: svc.findByText("খুঁজুন")
            if (search != null) { svc.click(search); delay(1200) }
            if (!typeInto(svc, target)) return "Could not find the WhatsApp search box. The user must finish sending by hand."
            delay(2500)
            val row = svc.findById("contactpicker_row_name") ?: svc.findByText(target, exact = true) ?: svc.findByText(target)
                ?: return "Contact '$target' not found in WhatsApp. The user must pick the chat by hand."
            svc.click(row)
            delay(2500)
        }
        val entry = svc.findById("entry")
        if (entry != null && entry.isVisibleToUser) {
            svc.click(entry)
            delay(700)
            svc.setText(entry, message)
            delay(1000)
        }
        if (!ask("Send WhatsApp message?", "WhatsApp → $target\n$message")) return "The user cancelled. The WhatsApp message is typed but NOT sent."
        val send = svc.findById("send")
        val clicked = if (send != null && send.isVisibleToUser) svc.click(send) else {
            val btn = svc.find { n ->
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                d.equals("Send", true) || d == "পাঠান" || d.equals("পাঠান", true)
            }
            if (btn != null) svc.click(btn) else false
        }
        delay(1200)
        return if (clicked) "NOT CONFIRMED: the WhatsApp send button was tapped, but the message bubble was not checked by this old path. Nothing is claimed as sent." else "Error: the WhatsApp message is typed, but the send button was not found, so nothing was sent. Try another send path or report the failure honestly."
    }

    private suspend fun sendWhatsapp(target: String, message: String): String {
        if (target.isBlank()) return "Error: target is empty."
        if (message.isBlank()) return "Error: message is empty."
        accOrError()?.let { return it }
        // 1.21.1: use the verified universal flow: open chat, type, approval card, tap Send,
        // and report success ONLY after a new message bubble is really seen.
        return universalAutomator().sendMessage("WhatsApp", target.trim(), message, autoSend = false)
    }

    private suspend fun messengerFlow(svc: AssistantAccessibilityService, target: String, message: String): String {
        if (!launchPkg("com.facebook.orca")) return "Error: Messenger is not installed."
        delay(1200)
        tapAny(svc, listOf("Search", "খুঁজুন"), listOf("search"))
        delay(1200)
        if (!typeInto(svc, target)) return "Messenger is open. The search box was not found; the user must pick the chat by hand."
        delay(2500)
        val row = svc.findByText(target) ?: svc.findById("name")
            ?: return "Messenger is open. Contact '$target' was not found in search."
        svc.click(row)
        delay(2500)
        if (!typeInto(svc, message)) return "Messenger chat is open. The message box was not found."
        delay(1000)
        if (!ask("Send Messenger message?", "Messenger → $target\n$message")) return "The user cancelled. The message is typed in Messenger but NOT sent."
        val send = svc.findById("send") ?: svc.find { n ->
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            d.equals("Send", true) || d == "পাঠান"
        }
        val ok = if (send != null) svc.click(send) else tapAny(svc, listOf("Send"), emptyList())
        delay(1200)
        return if (ok) "Messenger message sent to $target." else "Error: the Messenger message is typed, but the send button was not found, so nothing was sent. Try another send path or report the failure honestly."
    }

    private suspend fun telegramFlow(svc: AssistantAccessibilityService, target: String, message: String): String {
        if (!launchPkg("org.telegram.messenger")) return "Error: Telegram is not installed."
        delay(1500)
        tapAny(svc, listOf("Search", "খুঁজুন"), listOf("search", "menu_search"))
        delay(1200)
        if (!typeInto(svc, target)) return "Telegram is open. The search box was not found; the user must pick the chat by hand."
        delay(2500)
        val row = svc.findByText(target)
            ?: return "Telegram is open. Contact '$target' was not found in search."
        svc.click(row)
        delay(2500)
        if (!typeInto(svc, message)) return "Telegram chat is open. The message box was not found."
        delay(800)
        if (!ask("Send Telegram message?", "Telegram → $target\n$message")) return "The user cancelled. The message is typed in Telegram but NOT sent."
        val send = svc.findById("send") ?: svc.find { n ->
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            d.equals("Send", true) || d == "পাঠান"
        }
        val ok = if (send != null) svc.click(send) else tapAny(svc, listOf("Send"), emptyList())
        delay(1200)
        return if (ok) "Telegram message sent to $target." else "Error: the Telegram message is typed, but the send button was not found, so nothing was sent. Try another send path or report the failure honestly."
    }

    private suspend fun instagramFlow(svc: AssistantAccessibilityService, target: String, message: String): String {
        if (!launchPkg("com.instagram.android")) return "Error: Instagram is not installed."
        delay(1500)
        if (!tapAny(svc, listOf("Direct", "Messages", "Inbox", "ডাইরেক্ট"), listOf("direct_inbox", "inbox"))) {
            return "Instagram is open. The Direct messages button was not found; the user must open the chat by hand."
        }
        delay(2000)
        if (!tapAny(svc, listOf("New message", "Create", "Search", "নতুন মেসেজ"), emptyList())) return "Instagram Direct is open. The new message button was not found."
        delay(1200)
        if (!typeInto(svc, target)) return "Instagram Direct is open. The search box was not found."
        delay(2500)
        val row = svc.findByText(target)
            ?: return "Instagram Direct is open. Contact '$target' was not found in search."
        svc.click(row)
        delay(2500)
        if (!typeInto(svc, message)) return "Instagram chat is open. The message box was not found."
        delay(800)
        if (!ask("Send Instagram DM?", "Instagram → $target\n$message")) return "The user cancelled. The message is typed in Instagram but NOT sent."
        val send = svc.find { n ->
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            d.equals("Send", true) || d == "পাঠান" || d.equals("Send message", true)
        }
        val ok = if (send != null) svc.click(send) else tapAny(svc, listOf("Send"), emptyList())
        delay(1200)
        return if (ok) "Instagram message sent to $target." else "Error: the Instagram message is typed, but the send button was not found, so nothing was sent. Try another send path or report the failure honestly."
    }

    // ---------- Email ----------

    private suspend fun composeEmail(to: String, subject: String, body: String): String {
        val addr = to.trim()
        if (addr.isEmpty() || !addr.contains("@")) return "Error: give a full email address in 'to'."
        val gmail = installed("com.google.android.gm")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(addr)))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        if (gmail) intent.setPackage("com.google.android.gm")
        if (intent.resolveActivity(context.packageManager) == null && gmail) intent.setPackage(null)
        if (intent.resolveActivity(context.packageManager) == null) {
            return "Error: no email app found. Install Gmail from the Play Store."
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        val svc = acc
        if (svc == null) {
            delay(2500)
            return "The email draft is open, but accessibility is off so AETHER cannot press Send or read the From account."
        }
        // Wait for the compose screen (Send button or a Subject field).
        val sendNode = svc.waitFor(5000) { n ->
            try {
                n.viewIdResourceName?.endsWith(":id/compose_send") == true ||
                    (n.contentDescription?.toString()?.trim().equals("Send", true) == true && n.isClickable)
            } catch (e: Throwable) { false }
        }
        if (sendNode == null) return "Error: Gmail did not open the compose screen. The screen shows: " + svc.readScreen().replace("\n", " | ").take(220)
        // Separate fields: fill To, Subject and Body if Gmail did not take them from the intent.
        val fields = svc.editables()
        fun fillIfEmpty(hints: List<String>, value: String) {
            if (value.isBlank()) return
            val f = fields.firstOrNull { n ->
                val h = ((n.hintText?.toString() ?: "") + " " + (n.viewIdResourceName ?: "") + " " + (n.contentDescription?.toString() ?: "")).lowercase()
                hints.any { h.contains(it) }
            }
            if (f != null && f.text?.toString().orEmpty().isBlank()) {
                svc.setText(f, value)
                try { Thread.sleep(180) } catch (e: Exception) {}
            }
        }
        fillIfEmpty(listOf("to", "recipient"), addr)
        fillIfEmpty(listOf("subject"), subject)
        fillIfEmpty(listOf("body", "compose email", "message", "write"), body)
        delay(300)
        // Read the "From" account shown by Gmail.
        val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        val fromAccount = svc.allNodes().mapNotNull { n ->
            val txt = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty())
            emailRe.findAll(txt).map { it.value }.firstOrNull { !it.equals(addr, true) && !it.endsWith("@gmail.com", true) || !it.equals(addr, true) }
        }.firstOrNull { !it.equals(addr, true) }
            ?: svc.find { n ->
                val d = (n.contentDescription?.toString() ?: "").lowercase()
                d.contains("from") && emailRe.containsMatchIn(d)
            }?.let { emailRe.find(it.contentDescription?.toString() ?: "")?.value }
        val fromLine = if (fromAccount != null) "From account: $fromAccount" else "From account: not shown on screen (Gmail uses the default account)"
        if (!ask("Send email?", "To: $addr\nSubject: $subject\n$fromLine\n\n$body")) {
            return "The user cancelled. The email stays as a draft and is NOT sent."
        }
        // 1.15: never ask Yasin to press Send. Tap the send arrow, else IME action, else a coordinate tap.
        val send = scFindSend(svc)
        var ok = if (send != null) svc.click(send) else false
        if (!ok) {
            val focused = svc.findEditable()
            if (focused != null) ok = svc.submitTyped()
        }
        if (!ok) {
            // Gmail compose send sits in the top bar, right side.
            svc.refresh()
            val dm = context.resources.displayMetrics
            ok = svc.tap(dm.widthPixels * 0.92f, dm.heightPixels * 0.075f)
        }
        // Wait for the "Message sent" snackbar or the compose screen closing.
        val end = System.currentTimeMillis() + 4000
        var snackbar = false
        var closed = false
        while (System.currentTimeMillis() < end) {
            delay(150)
            val nodes = svc.allNodes()
            snackbar = nodes.any { n ->
                try {
                    val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).lowercase()
                    t.contains("message sent") || t.contains("মেসেজ পাঠানো হয়েছে") || t.contains("email sent")
                } catch (e: Throwable) { false }
            }
            val composeOpen = nodes.any { n ->
                try { n.viewIdResourceName?.endsWith(":id/compose_send") == true } catch (e: Throwable) { false }
            }
            if (snackbar) { closed = true; break }
            if (!composeOpen) { closed = true; break }
        }
        if (!closed) return "Gmail compose is still open after tapping Send, so the email may not have been sent. Check Gmail before telling Yasin it was sent."
        // Verify in Sent (best effort): back to Gmail, open Sent, look for the subject.
        var inSent = false
        try {
            if (subject.isNotBlank()) {
                delay(700)
                val menu = svc.find { n ->
                    val d = n.contentDescription?.toString().orEmpty().lowercase()
                    d.contains("navigation drawer") || d.contains("open menu")
                }
                if (menu != null) svc.click(menu)
                val sent = svc.waitFor(1800) { n ->
                    try {
                        val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).trim()
                        t.equals("Sent", true) || t.equals("প্রেরিত", true)
                    } catch (e: Throwable) { false }
                }
                if (sent != null) {
                    svc.click(sent)
                    val hit = svc.waitFor(3000) { n ->
                        try {
                            val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty())
                            t.contains(subject.take(24), true)
                        } catch (e: Throwable) { false }
                    }
                    inSent = hit != null
                }
            }
        } catch (e: Throwable) {}
        val proof = when {
            inSent -> "Verified: the subject appears in Sent."
            snackbar -> "Gmail showed 'Message sent'."
            else -> "Verified: the compose screen closed."
        }
        return "Email sent to $addr. $proof ${fromLine.replace("account:", "account used:")}."
    }

    private fun scFindSend(svc: AssistantAccessibilityService): android.view.accessibility.AccessibilityNodeInfo? =
        svc.findById("compose_send") ?: svc.find { n ->
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            d.equals("Send", true) || d.equals("Send email", true)
        }

    // ---------- YouTube ----------

    private suspend fun youtubeUpload(title: String, description: String, tags: String): String =
        socialUpload("youtube", "video", "", title, description, tags, "")

    // ---------- Social posts and comments ----------

    private suspend fun makePost(appIn: String, kindIn: String, text: String, target: String): String {
        val kind = kindIn.trim().lowercase().ifEmpty { "post" }
        if (text.isBlank()) return "Error: text is empty."
        // Posts and reels use the one clear upload path (social_upload).
        if (kind != "comment") return socialUpload(appIn, kind, "", "", "", "", text)
        // Comments keep the quick flow: the post must already be on screen.
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        val app = appIn.trim().lowercase()
        return when {
            app.contains("facebook") || app == "fb" -> facebookPost(svc, kind, text)
            app.contains("instagram") || app == "ig" -> instagramPost(svc, kind, text, target)
            app.contains("tiktok") -> tiktokPost(svc, kind, text)
            else -> "Error: unsupported app '$appIn'. Use tiktok, facebook or instagram."
        }
    }

    private suspend fun facebookPost(svc: AssistantAccessibilityService, kind: String, text: String): String {
        if (!installed("com.facebook.katana")) return "Error: Facebook is not installed."
        if (!launchPkg("com.facebook.katana")) return "Error: could not open Facebook."
        delay(2500)
        if (kind == "comment") {
            return "Facebook is open. Open the post you want to comment on, then tell me again (commenting needs the post on screen)."
        }
        if (!tapAny(svc, listOf("What's on your mind", "Write something", "Create post", "কী ভাবছেন", "পোস্ট লিখুন"), listOf("status_textview", "composer"))) {
            return "Facebook is open. The post box was not found; the user must tap it by hand, or ask AETHER when the post box is visible."
        }
        delay(2000)
        if (!typeInto(svc, text)) return "The Facebook post box is open, but the text field was not found."
        delay(1200)
        if (!ask("Post on Facebook?", text)) return "The user cancelled. Nothing was posted on Facebook."
        val ok = tapAny(svc, listOf("Post", "পোস্ট"), emptyList())
        delay(2000)
        return if (ok) "Facebook post was posted." else "The post text is typed. The Post button was not found; the user must tap Post."
    }

    private suspend fun instagramPost(svc: AssistantAccessibilityService, kind: String, text: String, target: String): String {
        if (!installed("com.instagram.android")) return "Error: Instagram is not installed."
        if (!launchPkg("com.instagram.android")) return "Error: could not open Instagram."
        delay(2500)
        if (kind == "comment") {
            val field = svc.find { n -> (n.className?.toString()?.contains("EditText") == true || n.isEditable) && n.isVisibleToUser }
            if (field == null || field.isPassword) return "Instagram is open. Open a post and tap the comment line first, then ask again."
            svc.click(field)
            delay(600)
            svc.setText(field, text)
            delay(800)
            if (!ask("Post Instagram comment?", text)) return "The user cancelled. Nothing was posted."
            val ok = tapAny(svc, listOf("Post", "পোস্ট"), emptyList())
            return if (ok) "Instagram comment was posted." else "The comment is typed. Tap Post by hand."
        }
        val isReel = kind == "reel"
        if (!tapAny(svc, listOf("Create", "New post", "New reel", "তৈরি"), listOf("create"))) {
            return "Instagram is open. The Create (+) button was not found."
        }
        delay(2000)
        if (isReel) tapAny(svc, listOf("Reel", "রিল"), emptyList())
        delay(2500)
        val media = svc.find { n -> n.isClickable && n.className?.toString()?.contains("ImageView") == true && n.isVisibleToUser }
        if (media != null) svc.click(media) else return "Instagram is open on the picker. Pick a photo or video by hand, then ask again."
        delay(2000)
        tapAny(svc, listOf("Next", "পরবর্তী"), emptyList())
        delay(2500)
        tapAny(svc, listOf("Next", "পরবর্তী"), emptyList())
        delay(2500)
        if (!typeInto(svc, text)) return "Instagram is on the caption screen. Could not type the caption."
        delay(1000)
        if (!ask("Post on Instagram?", text)) return "The user cancelled. Nothing was posted on Instagram."
        val ok = tapAny(svc, listOf("Share", "Post", "শেয়ার", "পোস্ট"), emptyList())
        delay(2000)
        return if (ok) "Instagram post was shared." else "Instagram is on the caption screen. Share button not found; tap Share by hand."
    }

    private suspend fun tiktokPost(svc: AssistantAccessibilityService, kind: String, text: String): String {
        val pkg = if (installed("com.zhiliaoapp.musically")) "com.zhiliaoapp.musically" else if (installed("com.ss.android.ugc.trill")) "com.ss.android.ugc.trill" else null
        if (pkg == null) return "Error: TikTok is not installed."
        if (!launchPkg(pkg)) return "Error: could not open TikTok."
        delay(2500)
        if (kind == "comment") {
            val field = svc.find { n -> (n.isEditable || n.className?.toString()?.contains("EditText") == true) && n.isVisibleToUser }
            if (field == null || field.isPassword) return "TikTok is open. Open the video you want to comment on, tap the comment line, then ask again."
            svc.click(field)
            delay(600)
            svc.setText(field, text)
            delay(800)
            if (!ask("Post TikTok comment?", text)) return "The user cancelled. Nothing was posted."
            val ok = tapAny(svc, listOf("Post", "পোস্ট"), emptyList())
            return if (ok) "TikTok comment was posted." else "Comment is typed. Tap Post by hand."
        }
        if (!tapAny(svc, listOf("Create", "Camera", "+", "তৈরি করুন"), listOf("create", "camera"))) {
            return "TikTok is open. The Create (+) button was not found."
        }
        delay(2000)
        if (!tapAny(svc, listOf("Upload", "Upload a video", "আপলোড"), emptyList())) {
            return "TikTok is on the camera screen. Upload was not found; open Upload and pick a video by hand."
        }
        delay(3000)
        val media = svc.find { n -> n.isClickable && n.className?.toString()?.contains("ImageView") == true && n.isVisibleToUser }
        if (media != null) svc.click(media) else return "TikTok is on the picker. Pick a video by hand, then ask again."
        delay(3000)
        repeat(2) { if (tapAny(svc, listOf("Next", "পরবর্তী"), emptyList())) delay(2500) }
        if (typeInto(svc, text)) delay(800)
        if (!ask("Post on TikTok?", text)) return "The user cancelled. Nothing was posted on TikTok."
        val ok = tapAny(svc, listOf("Post", "Published", "পোস্ট"), emptyList())
        delay(2000)
        return if (ok) "TikTok Post was tapped." else "TikTok is on the final screen. The Post button was not found; tap Post by hand."
    }

    // ---------- Social 1.6: one upload path, comments/replies, likes, follows, inbox ----------

    private data class Social(val id: String, val label: String)

    private fun socialApp(appIn: String): Social? {
        val a = appIn.trim().lowercase()
        return when {
            a.contains("tiktok") || a == "tt" -> Social("tiktok", "TikTok")
            a.contains("youtube") || a == "yt" -> Social("youtube", "YouTube")
            a.contains("facebook") || a == "fb" -> Social("facebook", "Facebook")
            a.contains("instagram") || a == "ig" -> Social("instagram", "Instagram")
            else -> null
        }
    }

    private fun socialPkg(s: Social): String? = when (s.id) {
        "youtube" -> "com.google.android.youtube"
        "facebook" -> "com.facebook.katana"
        "instagram" -> "com.instagram.android"
        "tiktok" -> listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill").firstOrNull { installed(it) }
        else -> null
    }

    /** Open the app and find the post/video/profile: by link (http...) or by search words. Returns "" on success. */
    private suspend fun openSocialTarget(svc: AssistantAccessibilityService, app: Social, query: String): String {
        val q = query.trim()
        if (q.startsWith("http://", true) || q.startsWith("https://", true)) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(q))
            val pkg = socialPkg(app)
            if (pkg != null) view.setPackage(pkg)
            if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
            if (!start(view)) return "Error: could not open the link in ${app.label} or a browser."
            delay(5000)
            return ""
        }
        val pkg = socialPkg(app) ?: return "Error: ${app.label} is not installed."
        if (!launchPkg(pkg)) return "Error: could not open ${app.label}."
        delay(2800)
        if (q.isNotEmpty()) {
            val err = searchAndOpenResult(svc, app, q)
            if (err != null) return err
        }
        return ""
    }

    private suspend fun searchAndOpenResult(svc: AssistantAccessibilityService, app: Social, query: String): String? {
        val opened = tapAny(
            svc,
            listOf("Search", "খুঁজুন", "সার্চ"),
            listOf("search", "search_button", "search_tab", "search_icon", "search_bar", "search_toolbar", "menu_search")
        )
        if (!opened) {
            val field = svc.find { n -> (n.isEditable || n.className?.toString()?.contains("EditText") == true) && n.isVisibleToUser && !n.isPassword }
            if (field == null) return "${app.label} is open, but the Search button was not found (the app screen may have changed). Open search by hand and ask again."
            svc.click(field)
        }
        delay(1600)
        if (!typeInto(svc, query)) return "${app.label} search is open, but the search field was not found."
        delay(600)
        val submitted = svc.submitTyped() || tapAny(svc, listOf("Search", "খুঁজুন", "Go"), emptyList())
        if (!submitted) delay(300)
        delay(3200)
        val words = query.lowercase().split(" ").map { it.trim() }.filter { it.length >= 3 }
        val hit = svc.find { n ->
            n.isClickable && n.isVisibleToUser && words.any { w ->
                n.text?.toString()?.lowercase()?.contains(w) == true || n.contentDescription?.toString()?.lowercase()?.contains(w) == true
            }
        } ?: svc.find { n ->
            n.isClickable && n.isVisibleToUser && n.className?.toString()?.let { it.contains("ImageView") || it.contains("VideoView") } == true
        }
        if (hit == null) return "${app.label} search is open, but no matching post or video was found to open. The screen may have changed, or there are no results for \"$query\"."
        svc.click(hit)
        delay(3500)
        return null
    }

    /** Like / Follow / Subscribe / Save buttons. Exact text first; risky partial words (Following, Followers, Likes, Subscribed, Saved) are skipped. */
    private fun findActionButton(svc: AssistantAccessibilityService, exact: List<String>, ids: List<String>): android.view.accessibility.AccessibilityNodeInfo? {
        for (id in ids) {
            val n = svc.findById(id)
            if (n != null && n.isVisibleToUser) return n
        }
        val ex = exact.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val bad = listOf("following", "followers", "likes", "liked by", "subscribed", "subscribers", "subscriptions", "saved", "unsave", "unlike", "unfollow", "unsubscribe")
        return svc.find { n ->
            if (!n.isVisibleToUser) return@find false
            val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
            val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (t.isEmpty() && d.isEmpty()) return@find false
            if (bad.any { b -> t == b || d == b || t.startsWith(b + " ") || d.startsWith(b + " ") }) return@find false
            (t.isNotEmpty() && ex.any { e -> t == e || t.startsWith(e + " ") }) ||
                (d.isNotEmpty() && ex.any { e -> d == e || d.startsWith(e + " ") || d.startsWith(e + "(") || d.startsWith(e + ",") })
        }
    }

    /** Find the action button, ask Yasin on the confirmation card, then tap it. */
    private suspend fun socialTapGuarded(
        svc: AssistantAccessibilityService, app: Social, where: String, title: String,
        exact: List<String>, ids: List<String>, verb: String
    ): String {
        val node = findActionButton(svc, exact, ids)
            ?: return "${app.label}: the $verb button was not found on this screen (the app layout may have changed). Nothing was changed."
        if (!ask(title, where)) return "The user cancelled. Nothing was tapped on ${app.label}."
        val ok = svc.click(node)
        delay(1600)
        return if (ok) "$verb button was tapped on ${app.label}. Check the app to confirm it worked."
        else "${app.label}: the $verb button was found but could not be tapped. Try again or tap it by hand."
    }

    private suspend fun socialComment(svc: AssistantAccessibilityService, app: Social, where: String, textIn: String, isReply: Boolean): String {
        val text = textIn.trim()
        if (text.isEmpty()) return "Error: text is empty. Draft the comment or reply text first, then call again."
        val kind = if (isReply) "reply" else "comment"
        // Open the comment box if a placeholder is visible.
        tapAny(
            svc,
            listOf("Add a comment", "Add a comment…", "Add a comment...", "Write a comment", "Comment...", "মন্তব্য যোগ করুন", "কমেন্ট লিখুন", "মন্তব্য করুন"),
            listOf("comment_edit_text", "comment_text", "comment_placeholder", "add_comment", "comment_button", "comment_composer")
        )
        delay(1300)
        val fieldExists = svc.find { n -> (n.isEditable || n.className?.toString()?.contains("EditText") == true) && n.isVisibleToUser && !n.isPassword } != null
        if (!fieldExists) return "${app.label}: the comment box was not found on this screen (the screen may have changed). Open the comments by hand and ask again."
        // Ask BEFORE typing, as Yasin sees the exact text on the confirmation card.
        if (!ask("Post ${app.label} $kind?", "$where\n\n$text")) return "The user cancelled. Nothing was typed or posted on ${app.label}."
        if (!typeInto(svc, text)) return "The ${app.label} comment box is open, but the text field was not found."
        delay(900)
        val posted = tapAny(
            svc,
            listOf("Post", "Reply", "Send", "Publish", "উত্তর", "পোস্ট", "পাঠান"),
            listOf("comment_post", "send", "submit", "reply_send", "btn_post", "comment_send")
        )
        delay(2000)
        return if (posted) "The $kind text was typed and the Post button was tapped on ${app.label}. Check the app to confirm it appears."
        else "The $kind is typed in ${app.label}, but the Post/Reply button was not found (the screen may have changed). The user must tap it by hand."
    }

    private suspend fun socialAction(appIn: String, actionIn: String, query: String, text: String, target: String): String {
        val app = socialApp(appIn) ?: return "Error: unsupported app '$appIn'. Use tiktok, youtube, facebook or instagram."
        val action = actionIn.trim().lowercase().ifEmpty { "read" }
        val known = listOf("read", "open", "comment", "reply", "like", "follow", "subscribe", "save")
        if (action !in known) return "Error: unknown action '$actionIn'. Use read, comment, reply, like, follow, subscribe or save."
        if (action == "subscribe" && app.id != "youtube") return "Error: subscribe is for YouTube. Use follow for TikTok, Facebook or Instagram."
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        if (socialPkg(app) == null) return "Error: ${app.label} is not installed on this phone."
        val err = openSocialTarget(svc, app, query)
        if (err.isNotEmpty()) return err
        val where = app.label + if (query.isBlank()) "" else " · " + query.trim().take(60)
        return when (action) {
            "read", "open" -> {
                if (action == "open" && query.isBlank()) "Error: give search words or a link to open a post or video."
                else {
                    val screen = svc.readScreen()
                    if (screen.isBlank()) "The screen is empty; ${app.label} may still be loading. Ask again in a moment."
                    else "Screen text from $where (first 1500 characters; use it to read comments or draft a reply):\n" + screen.take(1500)
                }
            }
            "comment", "reply" -> socialComment(svc, app, where, text, action == "reply")
            "like" -> socialTapGuarded(
                svc, app, where, "Like this post on ${app.label}?",
                listOf("Like", "Like this video", "Like this post", "লাইক", "লাইক করুন", "লাইক দিন"),
                listOf("like_button", "like", "like_container", "button_like", "video_like_button", "like_icon"),
                "Like"
            )
            "save" -> socialTapGuarded(
                svc, app, where, "Save (bookmark) this post on ${app.label}?",
                listOf("Save", "Save to playlist", "Save video", "Add to playlist", "Bookmark", "Add to Favorites", "Favorite", "সেভ", "সংরক্ষণ করুন", "প্লেলিস্টে সেভ করুন"),
                listOf("save_button", "save", "bookmark", "add_to_playlist", "save_to_playlist", "save_icon", "bookmark_button"),
                "Save"
            )
            "subscribe" -> socialTapGuarded(
                svc, app, where, "Subscribe to this channel on YouTube?",
                listOf("Subscribe", "Subscribe to this channel", "সাবস্ক্রাইব করুন", "সাবস্ক্রাইব"),
                listOf("subscribe_button", "subscribe", "channel_subscribe_button", "subscribe_button_text"),
                "Subscribe"
            )
            "follow" -> {
                var w = where
                if (target.isNotBlank()) {
                    val terr = openSocialTarget(svc, app, target)
                    if (terr.isNotEmpty()) return terr
                    delay(1200)
                    w = app.label + " · " + target.trim().take(60)
                }
                socialTapGuarded(
                    svc, app, w, "Follow this account on ${app.label}?",
                    listOf("Follow", "Follow back", "ফলো করুন", "ফলো"),
                    listOf("follow_button", "follow", "button_follow", "profile_follow_button", "follow_btn"),
                    "Follow"
                )
            }
            else -> "Error: unknown action '$action'."
        }
    }

    private suspend fun socialInbox(appIn: String, countIn: Int): String {
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        val apps: List<Social> = if (appIn.isBlank() || appIn.trim().equals("all", true)) {
            listOf("youtube", "tiktok", "facebook", "instagram").mapNotNull { socialApp(it) }
        } else listOfNotNull(socialApp(appIn))
        if (apps.isEmpty()) return "Error: unsupported app '$appIn'. Use tiktok, youtube, facebook, instagram or all."
        val count = countIn.coerceIn(1, 8)
        val sb = StringBuilder()
        val tabNoise = listOf("Home", "Shorts", "Subscriptions", "Library", "Profile", "Create", "Notifications", "Search", "Inbox", "Friends", "Watch", "Menu", "Marketplace", "Reels", "Explore", "Following", "For You", "Activity", "All", "You", "Back")
        for (app in apps) {
            val pkg = socialPkg(app)
            if (pkg == null) {
                sb.append("${app.label}: not installed.\n")
                continue
            }
            if (!launchPkg(pkg)) {
                sb.append("${app.label}: could not open.\n")
                continue
            }
            delay(2600)
            val opened = tapAny(
                svc,
                listOf("Notifications", "Inbox", "Activity", "All activity", "বিজ্ঞপ্তি", "কার্যক্রম", "সব কার্যক্রম"),
                listOf("notifications", "notification", "inbox", "activity", "notifications_tab", "menu_item_notifications", "menu_notifications", "activity_button")
            )
            if (!opened) {
                sb.append("${app.label}: the Notifications tab was not found (the app layout may have changed). Open Notifications in ${app.label} by hand and ask again, or tell me the comment text to reply to.\n")
                continue
            }
            delay(2800)
            val lines = svc.readScreen().lines().map { it.trim() }.filter { it.length >= 3 }
                .filter { l -> tabNoise.none { l.equals(it, true) } }
                .distinct().take(count * 3)
            if (lines.isEmpty()) sb.append("${app.label}: the notifications list looks empty.\n")
            else sb.append("${app.label} recent notifications/comments (newest first):\n")
                .append(lines.joinToString("\n") { "- " + it.take(160) }.take(900)).append("\n")
        }
        val body = sb.toString().trim().ifEmpty { "No recent notifications were read from the social apps." }
        return "Draft one short reply per real comment or mention in Yasin's style (use his persona/tone setting), show the drafts to him in chat, and for each draft he approves call social_action with action reply, the app, query (the post or person) and the approved text. Use only the text below; do not invent comments.\n\n$body"
    }

    // ----- One clear upload path for all four apps -----

    private suspend fun pickMedia(svc: AssistantAccessibilityService, file: String): Boolean {
        val name = file.trim().substringAfterLast('/')
        if (name.isNotEmpty()) {
            val n = svc.findByText(name)
            if (n != null && svc.click(n)) return true
        }
        val media = svc.find { n ->
            if (!n.isClickable || !n.isVisibleToUser) return@find false
            val cls = n.className?.toString().orEmpty()
            val d = n.contentDescription?.toString()?.lowercase().orEmpty()
            val t = n.text?.toString()?.lowercase().orEmpty()
            (cls.contains("ImageView") || cls.contains("VideoView")) && !d.contains("camera") && !t.contains("camera") && !d.contains("close") && !d.contains("back")
        }
        return media != null && svc.click(media)
    }

    private suspend fun socialUpload(
        appIn: String, kindIn: String, file: String, title: String,
        description: String, tags: String, caption: String
    ): String {
        val app = socialApp(appIn) ?: return "Error: unsupported app '$appIn'. Use tiktok, youtube, facebook or instagram."
        val kind = kindIn.trim().lowercase().ifEmpty { if (app.id == "youtube") "video" else "post" }
        val titleT = title.trim()
        val text = caption.trim().ifEmpty { titleT }
        val desc = description.trim()
        val tagsT = tags.trim()
        if (titleT.isEmpty() && text.isEmpty()) return "Error: give a caption or a title for the upload."
        when (app.id) {
            "youtube" -> if (kind !in listOf("video", "short")) return "Error: YouTube supports kind 'video' or 'short'."
            "tiktok" -> if (kind !in listOf("video", "post", "reel")) return "Error: TikTok supports kind 'video'."
            "instagram" -> if (kind !in listOf("post", "reel")) return "Error: Instagram supports kind 'post' or 'reel'."
            "facebook" -> if (kind !in listOf("post", "reel", "video", "story")) return "Error: Facebook supports kind 'post', 'reel', 'video' or 'story'."
        }
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        val pkg = socialPkg(app) ?: return "Error: ${app.label} is not installed on this phone."
        val summary = buildString {
            append("${app.label} · $kind")
            if (titleT.isNotEmpty()) append("\nTitle: $titleT")
            if (text.isNotEmpty() && text != titleT) append("\nCaption: $text")
            if (desc.isNotEmpty()) append("\nDescription: $desc")
            if (tagsT.isNotEmpty()) append("\nTags: $tagsT")
            append("\nMedia: ").append(if (file.isNotBlank()) "file looking for \"${file.trim()}\", else " else "").append("the first recent photo/video in the picker")
        }
        if (!launchPkg(pkg)) return "Error: could not open ${app.label}."
        delay(2800)
        return when (app.id) {
            "youtube" -> uploadYoutube(svc, kind, file, titleT, text, desc, tagsT, summary)
            "tiktok" -> uploadTiktok(svc, file, text, summary)
            "instagram" -> uploadInstagram(svc, kind, file, text, summary)
            else -> uploadFacebook(svc, kind, file, text, summary)
        }
    }

    private suspend fun uploadYoutube(
        svc: AssistantAccessibilityService, kind: String, file: String, title: String,
        text: String, description: String, tags: String, summary: String
    ): String {
        if (!tapAny(svc, listOf("Create", "Camera", "তৈরি করুন", "ক্যামেরা"), listOf("creation_entry", "create"))) {
            return "YouTube is open, but the Create (+) button was not found. The app screen may have changed; open Upload by hand and try again."
        }
        delay(1800)
        val entry = if (kind == "short") {
            tapAny(svc, listOf("Create a Short", "Create a short", "Shorts", "Create Short", "শর্ট ভিডিও"), emptyList())
        } else {
            tapAny(svc, listOf("Upload a video", "Upload videos", "Upload", "আপলোড করুন"), emptyList())
        }
        if (!entry) return "YouTube Create is open, but '${if (kind == "short") "Create a Short" else "Upload a video"}' was not found. The app screen may have changed; open it by hand."
        delay(3800)
        if (!pickMedia(svc, file)) return "YouTube picker is open. No photo or video thumbnail was found to pick; choose the file by hand and try again."
        delay(3200)
        repeat(2) { if (tapAny(svc, listOf("Next", "পরবর্তী"))) delay(2600) }
        val fields = svc.editables()
        val useTitle = title.ifEmpty { text.take(100) }
        if (fields.size >= 1 && !fields[0].isPassword) svc.setText(fields[0], useTitle)
        if (description.isNotEmpty() && fields.size >= 2 && !fields[1].isPassword) svc.setText(fields[1], description)
        if (tags.isNotEmpty() && fields.size >= 3 && !fields[2].isPassword) svc.setText(fields[2], tags)
        delay(900)
        if (!ask(if (kind == "short") "Publish Short on YouTube?" else "Publish video on YouTube?", summary + if (description.isEmpty() && fields.size < 2) "\nDescription: (not filled; field not found)" else "")) {
            return "The user cancelled. Nothing was published on YouTube; the upload stays as a draft."
        }
        repeat(3) { if (tapAny(svc, listOf("Next", "পরবর্তী"))) delay(2300) }
        val done = tapAny(svc, listOf("Publish", "Save or publish", "প্রকাশ করুন", "Upload video", "Upload Short", "Post", "পাবলিশ"), emptyList())
        delay(2500)
        return if (done) "YouTube publish was tapped for '${useTitle.take(60)}'. Check the app to confirm the upload finished."
        else "The upload is at the last step. The Publish button was not found (the app screen may have changed); tap Publish by hand."
    }

    private suspend fun uploadTiktok(svc: AssistantAccessibilityService, file: String, text: String, summary: String): String {
        if (!tapAny(svc, listOf("Create", "Camera", "+", "তৈরি করুন"), listOf("create", "camera", "create_button"))) {
            return "TikTok is open, but the Create (+) button was not found. The app screen may have changed; open Upload by hand."
        }
        delay(2200)
        if (!tapAny(svc, listOf("Upload", "Upload a video", "Upload video", "আপলোড"))) {
            return "TikTok opened the camera, but the Upload button was not found. The app screen may have changed; open Upload by hand."
        }
        delay(3200)
        if (!pickMedia(svc, file)) return "TikTok picker is open. No video thumbnail was found; pick the video by hand and try again."
        delay(3200)
        repeat(2) { if (tapAny(svc, listOf("Next", "পরবর্তী"))) delay(2600) }
        if (text.isNotEmpty()) {
            if (typeInto(svc, text)) delay(900) else delay(300)
        }
        if (!ask("Post on TikTok?", summary)) return "The user cancelled. Nothing was posted on TikTok."
        val ok = tapAny(svc, listOf("Post", "Post now", "Published", "পোস্ট"), listOf("post_button", "btn_post"))
        delay(2200)
        return if (ok) "TikTok Post was tapped. Check the app to confirm it published." else "TikTok is at the last step. The Post button was not found (the app screen may have changed); tap Post by hand."
    }

    private suspend fun uploadInstagram(svc: AssistantAccessibilityService, kind: String, file: String, text: String, summary: String): String {
        val isReel = kind == "reel"
        if (!tapAny(svc, listOf("Create", "New post", "New reel", "তৈরি"), listOf("create", "creation_tab", "create_button", "feed_creation_button"))) {
            return "Instagram is open, but the Create (+) button was not found. The app screen may have changed; open Create by hand."
        }
        delay(2200)
        if (isReel) { tapAny(svc, listOf("Reel", "Reels", "রিল"), emptyList()); delay(2600) }
        if (!pickMedia(svc, file)) return "Instagram picker is open. No photo or video was found to pick; choose it by hand and try again."
        delay(2200)
        repeat(2) { if (tapAny(svc, listOf("Next", "পরবর্তী"))) delay(2600) }
        if (text.isNotEmpty() && !typeInto(svc, text)) {
            return "Instagram is on the caption screen, but the caption field was not found (the app screen may have changed)."
        }
        delay(1000)
        if (!ask(if (isReel) "Post Reel on Instagram?" else "Post on Instagram?", summary)) return "The user cancelled. Nothing was posted on Instagram."
        val ok = tapAny(svc, listOf("Share", "Post", "শেয়ার", "পোস্ট"), listOf("share_button", "post_button"))
        delay(2200)
        return if (ok) "Instagram Share was tapped. Check the app to confirm it posted." else "Instagram is on the caption screen. The Share button was not found (the app screen may have changed); tap Share by hand."
    }

    private suspend fun uploadFacebook(svc: AssistantAccessibilityService, kind: String, file: String, text: String, summary: String): String {
        if (kind == "post") {
            if (!tapAny(svc, listOf("What's on your mind", "Write something", "Create post", "কী ভাবছেন", "পোস্ট লিখুন"), listOf("status_textview", "composer"))) {
                return "Facebook is open, but the post box was not found. The app screen may have changed; tap it by hand."
            }
            delay(2000)
            if (!typeInto(svc, text)) return "The Facebook post box is open, but the text field was not found."
            delay(1000)
            if (!ask("Post on Facebook?", summary)) return "The user cancelled. Nothing was posted on Facebook."
            val ok = tapAny(svc, listOf("Post", "পোস্ট"), emptyList())
            delay(2200)
            return if (ok) "Facebook Post was tapped. Check the app to confirm it posted." else "The post text is typed. The Post button was not found (the app screen may have changed); tap Post by hand."
        }
        val isStory = kind == "story"
        if (!tapAny(svc, listOf("What's on your mind", "Create post", "Create", "+", "কী ভাবছেন", "তৈরি করুন"), listOf("status_textview", "composer", "create"))) {
            return "Facebook is open, but the Create button was not found. The app screen may have changed."
        }
        delay(2000)
        val chosen = if (isStory) tapAny(svc, listOf("Story", "Stories", "Add to story", "Create story", "স্টোরি"), emptyList())
        else tapAny(svc, listOf("Reel", "Reels", "Video", "Photo/video", "Photo or video", "রিল", "ভিডিও"), emptyList())
        if (!chosen) return "Facebook Create is open, but '${if (isStory) "Story" else "Reel"}' was not found. The app screen may have changed; open it by hand."
        delay(3000)
        if (!pickMedia(svc, file)) return "Facebook picker is open. No media was found to pick; choose the file by hand and try again."
        delay(2600)
        repeat(2) { if (tapAny(svc, listOf("Next", "পরবর্তী", "Continue", "Add"))) delay(2400) }
        if (text.isNotEmpty()) { typeInto(svc, text); delay(800) }
        if (!ask(if (isStory) "Share to Facebook Story?" else "Post on Facebook?", summary)) return "The user cancelled. Nothing was published on Facebook."
        val ok = if (isStory) tapAny(svc, listOf("Share to story", "Share", "Done", "Your story", "Publish", "শেয়ার"), emptyList())
        else tapAny(svc, listOf("Publish", "Share", "Post", "Next", "পোস্ট", "শেয়ার"), emptyList())
        delay(2500)
        return if (ok) "Facebook ${if (isStory) "story Share" else "Publish"} button was tapped. Check the app to confirm."
        else "Facebook is at the last step. The ${if (isStory) "Share" else "Publish"} button was not found (the app screen may have changed); tap it by hand."
    }

    // ---------- Office ----------

    private data class OfficeApp(val pkg: String, val label: String, val ext: String, val mime: String)

    private suspend fun officeWrite(appIn: String, content: String): String {
        val a = appIn.trim().lowercase()
        if (content.isBlank()) return "Error: content is empty."
        val o = when {
            a.contains("excel") -> OfficeApp("com.microsoft.office.excel", "Excel", "csv", "text/csv")
            a.contains("sheet") -> OfficeApp("com.google.android.apps.sheets", "Google Sheets", "csv", "text/csv")
            a.contains("word") -> OfficeApp("com.microsoft.office.word", "Word", "txt", "text/plain")
            a.contains("doc") -> OfficeApp("com.google.android.apps.docs.editors.docs", "Google Docs", "txt", "text/plain")
            else -> return "Error: unsupported office app '$appIn'. Use excel, sheets, word or docs."
        }
        if (!installed(o.pkg)) {
            return "Error: ${o.label} is not installed. Installed office apps on this phone: ${installedOfficeApps()}."
        }
        if (Build.VERSION.SDK_INT < 29) {
            // Older Android: share the text into the office app, which lets the user save it as a file.
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content).setPackage(o.pkg)
            return if (start(send)) "Opened ${o.label} with your text. Save it as a new file there." else "Error: could not open ${o.label}."
        }
        val name = "AETHER_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "." + o.ext
        val uri: Uri
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, o.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
            }
            uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return "Error: could not create the file in Downloads."
            context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        } catch (e: Exception) {
            return "Error: could not save the file: ${e.message}"
        }
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, o.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            .setPackage(o.pkg)
        if (view.resolveActivity(context.packageManager) != null) {
            context.startActivity(view)
            return "Created $name in Downloads/AETHER and opened it in ${o.label} with the content."
        }
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content).setPackage(o.pkg)
        return if (start(share)) "Saved $name in Downloads/AETHER. Opened ${o.label} with your text as a fallback."
        else "Saved $name in Downloads/AETHER, but could not open ${o.label}."
    }

    // ---------- Ride booking ----------

    private suspend fun bookRide(appIn: String, pickup: String, drop: String, vehicle: String): String {
        val a = appIn.trim().lowercase()
        val pkg = when {
            a.contains("pathao") -> "com.pathao.user"
            a.contains("uber") -> "com.ubercab"
            a.contains("rapido") -> "com.rapido.passenger"
            else -> return "Error: unsupported ride app '$appIn'. Use pathao, uber or rapido."
        }
        if (!installed(pkg)) return "Error: $appIn is not installed. Ride apps must be installed and logged in by Yasin first."
        if (pickup.isBlank() || drop.isBlank()) return "Error: pickup and drop are both needed."
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        if (isBlockedPackage(pkg)) return "Blocked for safety."
        if (!launchPkg(pkg)) return "Error: could not open $appIn."
        delay(3500) // ride apps take a while to load maps
        if (pickup.isNotBlank()) {
            if (typeInto(svc, pickup)) {
                delay(2500)
                tapAny(svc, listOf(pickup), emptyList())
                delay(1800)
            }
        }
        if (drop.isNotBlank()) {
            val fields = svc.editables()
            val dropField = fields.lastOrNull { it.isVisibleToUser && !it.isPassword }
            if (dropField != null) {
                svc.click(dropField)
                delay(500)
                svc.setText(dropField, drop)
                delay(2500)
                tapAny(svc, listOf(drop), emptyList())
                delay(1800)
            }
        }
        delay(2000)
        val v = vehicle.trim().lowercase()
        if (v.isNotEmpty()) {
            val names = when {
                v.contains("bike") || v.contains("moto") || v.contains("বাইক") -> listOf("Bike", "Motorbike", "Motorcycle", "Pathao Bike", "Moto", "বাইক")
                v.contains("auto") || v.contains("cng") || v.contains("অটো") -> listOf("Auto", "CNG", "Auto rickshaw", "অটো")
                else -> listOf("Car", "UberX", "Cab", "Car Plus", "গাড়ি")
            }
            tapAny(svc, names, emptyList())
            delay(2500)
        }
        delay(2500)
        val screen = svc.readScreen()
        val fareLine = screen.lines().firstOrNull { l ->
            l.contains("৳") || l.contains("Tk") || l.contains("₹") || l.contains("$") || l.lowercase().contains("fare") || l.contains("টাকা")
        } ?: "(fare was not read from the screen)"
        if (!ask("Book ride?", "$appIn → $pickup → $drop (${vehicle.ifBlank { "any" }})\nFare shown: $fareLine")) {
            return "The user cancelled. No ride was booked. Fare shown: $fareLine."
        }
        val booked = tapAny(svc, listOf("Confirm", "Book", "Request", "নিশ্চিত করুন", "বুক করুন"), listOf("confirm_button", "book_button", "request_button"))
        delay(1500)
        return "Fare shown: $fareLine. " + if (booked) "Booking button tapped in $appIn. Fare and availability depend on the app and location; check the app screen." else "$appIn is on the confirm screen; the Book button was not found. The user must tap Book by hand."
    }

    // ---------- Business: clients and invoices ----------

    private fun saveClient(args: JSONObject): String {
        val name = args.optString("name").trim()
        if (name.isEmpty()) return "Error: client name is required."
        val store = ClientStore(context)
        val list = store.load().toMutableList()
        val idx = list.indexOfFirst { it.name.trim().equals(name, true) }
        val old = if (idx >= 0) list[idx] else null
        val platform = args.optString("platform").trim().ifEmpty { old?.platform ?: "" }
        val statusArg = args.optString("status").trim()
        val status = if (statusArg.isNotEmpty()) Client.normalizeStatus(statusArg) else old?.status ?: "new"
        val notes = args.optString("notes").trim().ifEmpty { old?.notes ?: "" }
        val follow = args.optString("follow_up_date").trim().ifEmpty { old?.followUpDate ?: "" }
        if (follow.isNotEmpty() && !Regex("\\d{4}-\\d{2}-\\d{2}").matches(follow)) {
            return "Error: follow_up_date must be YYYY-MM-DD or empty."
        }
        val client = Client(
            id = old?.id ?: Client.newId(),
            name = name,
            platform = platform.take(60),
            status = status,
            notes = notes.take(600),
            followUpDate = follow
        )
        if (idx >= 0) list[idx] = client else list.add(client)
        store.save(list)
        ClientFollowupReceiver.scheduleAll(context)
        val fu = if (follow.isNotEmpty()) " Next follow-up: $follow." else ""
        return "Client saved: $name [${client.status}]" + (if (platform.isNotEmpty()) " on $platform" else "") + ".$fu"
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun makeInvoice(args: JSONObject): String {
        val client = args.optString("client").trim()
        val itemsRaw = args.optString("items").trim()
        val total = args.optString("total").trim()
        val note = args.optString("note").trim()
        if (client.isEmpty()) return "Error: client name is required."
        if (itemsRaw.isEmpty()) return "Error: items are required, one per line."
        if (total.isEmpty()) return "Error: total is required."
        val prefs = Prefs(context)
        val payment = prefs.paymentDetails.trim()
        val no = "INV-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val date = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Invoice $no</title>").append("<style>body{font-family:sans-serif;color:#1b1f2a;max-width:720px;margin:24px auto;padding:0 16px}h1{color:#0a6c8c}table{width:100%;border-collapse:collapse;margin:14px 0}td,th{border-bottom:1px solid #ccd;padding:8px;text-align:left;vertical-align:top}th{background:#f2f6f8}.tot{font-size:1.2em;font-weight:bold}.box{background:#f6f8fa;border:1px solid #dde;border-radius:8px;padding:12px;margin-top:16px;white-space:pre-wrap}p{margin:14px 0 0;color:#556}</style></head><body>")
        sb.append("<h1>INVOICE</h1>")
        sb.append("<p><b>Invoice no:</b> ").append(no).append("<br><b>Date:</b> ").append(date).append("<br><b>From:</b> Yasin</p>")
        sb.append("<p><b>Bill to:</b> ").append(escapeHtml(client)).append("</p>")
        sb.append("<table><tr><th>Item</th><th>Amount</th></tr>")
        for (line in itemsRaw.split("\n")) {
            val l = line.trim()
            if (l.isEmpty()) continue
            val parts = l.split("|").map { it.trim() }
            val desc = if (parts.size >= 3) parts[0] + " x " + parts[1] else parts[0]
            val amt = if (parts.size >= 3) parts[2] else if (parts.size == 2) parts[1] else ""
            sb.append("<tr><td>").append(escapeHtml(desc)).append("</td><td>").append(escapeHtml(amt)).append("</td></tr>")
        }
        sb.append("</table>")
        sb.append("<p class=\"tot\">Total: ").append(escapeHtml(total)).append("</p>")
        sb.append("<div class=\"box\"><b>Payment details</b><br>")
        sb.append(if (payment.isNotEmpty()) escapeHtml(payment) else "(Not set yet. Add payment details in AETHER Settings.)")
        sb.append("</div>")
        sb.append("<p>Do not send card numbers, PINs or OTPs. Payment details above are the only payment information for this invoice.</p>")
        if (note.isNotEmpty()) sb.append("<p>").append(escapeHtml(note)).append("</p>")
        sb.append("</body></html>")
        val html = sb.toString()
        val name = "Invoice_${no}_${client.replace(Regex("[^A-Za-z0-9]"), "_").take(20)}.html"
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/html")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "Error: could not create the invoice file in Downloads."
                context.contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(baseDir, "AETHER")
                if (!dir.exists()) dir.mkdirs()
                File(dir, name).writeBytes(html.toByteArray(Charsets.UTF_8))
            }
            val payNote = if (payment.isNotEmpty()) "Payment details from Settings are in the invoice."
            else "Payment details are not set yet, so the invoice shows a placeholder. Ask Yasin to add them in Settings."
            "Invoice $no saved: Downloads/AETHER/$name (client: $client, total: $total). $payNote"
        } catch (e: Exception) {
            "Error: could not save the invoice: ${e.message}"
        }
    }

    // ---------- Video download (plain HttpURLConnection, direct links only) ----------

    private fun humanSize(bytes: Long): String {
        if (bytes < 0) return "unknown"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb) else "${bytes / 1024} KB"
    }

    private suspend fun downloadVideo(urlIn: String, nameIn: String): String {
        var url = urlIn.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return "Error: give a full http or https link that points directly to a video file."
        }
        // Social page links: these sites block app downloads. Say so plainly before any network call.
        try {
            val host = URL(url).host.lowercase()
            val blockedHosts = listOf(
                "youtube.com" to "YouTube", "youtu.be" to "YouTube", "tiktok.com" to "TikTok",
                "facebook.com" to "Facebook", "fb.watch" to "Facebook", "fb.com" to "Facebook",
                "instagram.com" to "Instagram", "instagr.am" to "Instagram"
            )
            val hit = blockedHosts.firstOrNull { host == it.first || host.endsWith("." + it.first) }
            if (hit != null) {
                return "Error: this is a ${hit.second} link, not a direct video file. ${hit.second} blocks app downloads, so AETHER cannot download it. This is not a fake success: nothing was saved. Use the video you already have, or share the app post with social_action instead."
            }
        } catch (e: Exception) {
            // keep going; the normal flow below reports bad links
        }
        var conn: HttpURLConnection? = null
        try {
            // Follow up to 5 redirects by hand.
            var current = url
            for (hop in 0 until 5) {
                val c = URL(current).openConnection() as HttpURLConnection
                c.connectTimeout = 20000
                c.readTimeout = 30000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AETHER")
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank()) return "Error: the link redirected to nowhere (HTTP $code)."
                    current = if (loc.startsWith("http", true)) loc else URL(URL(current), loc).toString()
                    continue
                }
                conn = c
                if (code !in 200..299) {
                    val why = when (code) {
                        401, 403 -> "the site refused the download (HTTP $code), often because it blocks downloads"
                        404 -> "the file was not found (HTTP 404)"
                        else -> "HTTP $code"
                    }
                    c.disconnect()
                    return "Error: could not download. $why."
                }
                break
            }
            val c = conn ?: return "Error: too many redirects."
            val type = (c.contentType ?: "").substringBefore(';').trim().lowercase()
            val disposition = c.getHeaderField("Content-Disposition") ?: ""
            val pathGuess = URL(c.url.toString()).path.lowercase()
            val mediaExt = listOf(".mp4", ".webm", ".mkv", ".mov", ".m4v", ".3gp", ".mp3", ".m4a", ".avi")
            val looksMedia = type.startsWith("video/") || type.startsWith("audio/") ||
                type == "application/octet-stream" || type == "binary/octet-stream" ||
                (type.isEmpty() && mediaExt.any { pathGuess.endsWith(it) }) ||
                (disposition.isNotEmpty() && mediaExt.any { disposition.lowercase().contains(it) })
            if (!looksMedia) {
                c.disconnect()
                val shown = if (type.isEmpty()) "unknown type" else type
                return "Error: this link did not return a video file (server sent: $shown, likely a web page). YouTube, TikTok, Facebook and Instagram block app downloads; AETHER cannot download from them. Nothing was saved. Use a direct link to a video file instead."
            }
            val len = c.contentLengthLong
            if (len > 250L * 1024 * 1024) {
                c.disconnect()
                return "Error: the file is too big (${humanSize(len)}). The limit is 250 MB."
            }
            if (len < 0 || len > 4L * 1024 * 1024) {
                val ok = ask("Download video?", "Download from:\n$url\nSize: ${humanSize(len)}\nSaved to Downloads/AETHER on this phone.")
                if (!ok) {
                    c.disconnect()
                    return "The user cancelled the download. Nothing was saved."
                }
            }
            // File name: given name, else from Content-Disposition, else from the URL path.
            var name = nameIn.trim()
            if (name.isEmpty()) {
                val m = Regex("filename\\*?=(?:UTF-8''|\")?([^\";]+)", RegexOption.IGNORE_CASE).find(disposition)
                name = m?.groupValues?.get(1)?.trim()?.trim('"') ?: ""
            }
            if (name.isEmpty()) {
                name = URL(c.url.toString()).path.substringAfterLast('/').ifBlank { "video" }
            }
            name = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
            if (mediaExt.none { name.lowercase().endsWith(it) }) {
                val ext = when {
                    type.contains("webm") -> ".webm"
                    type.contains("matroska") -> ".mkv"
                    type.contains("quicktime") -> ".mov"
                    type.contains("mpeg") && type.startsWith("audio/") -> ".mp3"
                    type.contains("mp4") && type.startsWith("audio/") -> ".m4a"
                    type.startsWith("audio/") -> ".mp3"
                    else -> ".mp4"
                }
                name += ext
            }
            val maxBytes = 250L * 1024 * 1024
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, if (type.isNotEmpty()) type else "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri == null) {
                    c.disconnect()
                    return "Error: could not create the file in Downloads."
                }
                var total = 0L
                try {
                    c.inputStream.use { input ->
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            total = copyLimited(input, out, maxBytes)
                        } ?: return "Error: could not open the file for writing."
                    }
                } catch (e: Exception) {
                    try { context.contentResolver.delete(uri, null, null) } catch (ex: Exception) {}
                    c.disconnect()
                    return "Error: download stopped: ${e.message}"
                }
                c.disconnect()
                if (total < 0) {
                    try { context.contentResolver.delete(uri, null, null) } catch (ex: Exception) {}
                    return "Error: the file is larger than 250 MB, so the download was stopped."
                }
                if (total <= 0) {
                    try { context.contentResolver.delete(uri, null, null) } catch (ex: Exception) {}
                    return "Error: the server sent an empty file."
                }
                return "Downloaded $name (${humanSize(total)}) to Downloads/AETHER."
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(baseDir, "AETHER")
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, name)
                var total = 0L
                try {
                    c.inputStream.use { input -> outFile.outputStream().use { out -> total = copyLimited(input, out, maxBytes) } }
                } catch (e: Exception) {
                    try { outFile.delete() } catch (ex: Exception) {}
                    c.disconnect()
                    return "Error: download stopped: ${e.message}"
                }
                c.disconnect()
                if (total < 0 || total <= 0) {
                    try { outFile.delete() } catch (ex: Exception) {}
                    return "Error: the file was too big or empty; nothing was saved."
                }
                return "Downloaded $name (${humanSize(total)}) to ${outFile.absolutePath}."
            }
        } catch (e: Exception) {
            try { conn?.disconnect() } catch (ex: Exception) {}
            return "Error: download failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** Copies input to output; returns bytes copied, or -1 when the limit is passed. */
    private fun copyLimited(input: InputStream, out: java.io.OutputStream, maxBytes: Long): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return -1
            out.write(buf, 0, n)
        }
        out.flush()
        return total
    }

    // ---------- 1.12: all apps, phone guard, video transcript, n8n ----------

    /** Every installed app, including system and OEM apps (iManager, Phone Manager, imo...). */
    private fun allAppsList(queryIn: String): String {
        val q = queryIn.trim().lowercase()
        return try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val all = pm.getInstalledApplications(0)
            data class Row(val label: String, val pkg: String, val system: Boolean)
            val rows = all.mapNotNull { ai ->
                try {
                    val label = pm.getApplicationLabel(ai).toString()
                    val sys = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    Row(label, ai.packageName, sys)
                } catch (e: Exception) { null }
            }.filter { r ->
                q.isEmpty() || r.label.lowercase().contains(q) || r.pkg.lowercase().contains(q)
            }.sortedWith(compareBy({ it.system }, { it.label.lowercase() }))
            if (rows.isEmpty()) return "No installed app matches '$queryIn'. Total installed apps: ${all.size}."
            val sb = StringBuilder()
            sb.append("Installed apps on this phone: ${all.size} total (showing ${rows.size}").append(if (q.isNotEmpty()) " matching '$queryIn'" else "").append("). System apps are marked [system].\n")
            for (r in rows.take(400)) {
                sb.append("- ").append(r.label).append(" (").append(r.pkg).append(")")
                if (r.system) sb.append(" [system]")
                sb.append("\n")
            }
            if (rows.size > 400) sb.append("... and ${rows.size - 400} more.\n")
            sb.toString()
        } catch (e: Exception) {
            "Error: could not read the installed app list (${e.javaClass.simpleName})."
        }
    }

    /**
     * 1.16 real self-diagnosis ("nijeke scan kor"): only facts read from the phone right now.
     * No made-up permissions, no bragging, no question at the end. Short Bangla lines.
     */
    suspend fun selfDiagnosis(): String {
        val sb = StringBuilder()
        sb.append("নিজের স্ক্যান (এই ফোনে এখন যা আছে):\n")
        val problems = ArrayList<String>()
        // 1. Accessibility service: the connected instance is the truth.
        val svc = AssistantAccessibilityService.instance
        val accEnabled = com.yasin.assistant.util.isAccessibilityEnabled(context)
        sb.append("- অ্যাক্সেসিবিলিটি সেবা: ").append(if (svc != null) "চালু ও সংযুক্ত" else if (accEnabled) "চালু, কিন্তু এখনো সংযুক্ত হয়নি" else "বন্ধ")
        if (svc == null) problems.add("অ্যাক্সেসিবিলিটি সেবা চলছে না, তাই ফোন নিয়ন্ত্রণ এখন কাজ করবে না")
        // 2. Screen readable: root exists + node count + clickable count.
        if (svc != null) {
            val (rootOk, nodes, clickable) = svc.rootStats()
            val pkg = svc.currentPackage()
            val appLabel = try {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg.ifEmpty { "অজানা" } }
            sb.append("\n- স্ক্রিন পড়া যাচ্ছে: ").append(if (rootOk) "হ্যাঁ, ${nodes}টি নোড, ${clickable}টি ক্লিকযোগ্য" else "না")
            if (!rootOk) problems.add("স্ক্রিনের নোড পড়া যাচ্ছে না") else sb.append("\n- এখন স্ক্রিনে: ").append(appLabel).append(if (pkg.isNotEmpty()) " ($pkg)" else "")
        } else {
            sb.append("\n- স্ক্রিন পড়া যাচ্ছে: না (সেবা চলছে না)")
        }
        // 3. Overlay permission: read from the system now.
        val overlay = try { Settings.canDrawOverlays(context) } catch (e: Exception) { false }
        sb.append("\n- ওভারলে অনুমতি: ").append(if (overlay) "আছে" else "নেই")
        // 1.17: real errors from the on-phone error log, newest last.
        val errs = try { com.yasin.assistant.data.ErrorLog.load(context) } catch (e: Exception) { emptyList() }
        if (errs.isNotEmpty()) {
            sb.append("\n- শেষ সমস্যা:\n")
            for (e in errs.takeLast(4)) sb.append("  • ").append(e).append("\n")
        }
        // 4. Network reachable: real request to a small Google endpoint.
        val net = withContext(Dispatchers.IO) {
            try {
                val conn = (URL("https://clients3.google.com/generate_204").openConnection() as HttpURLConnection)
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                conn.requestMethod = "GET"
                val code = conn.responseCode
                conn.disconnect()
                code in 200..399
            } catch (e: Exception) { false }
        }
        sb.append("\n- নেটওয়ার্ক: ").append(if (net) "পৌঁছাচ্ছে" else "পৌঁছাচ্ছে না")
        if (!net) problems.add("নেটওয়ার্কে পৌঁছানো যাচ্ছে না, তাই AI উত্তর ও ভয়েস আটকে থাকবে")
        // 5. Voice: the real last result from the Voice log.
        val vlog = com.yasin.assistant.util.VoiceLog.read(context).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lastVoice = vlog.lastOrNull()
        if (lastVoice == null) {
            sb.append("\n- ভয়েস: এখনো কোনো ফল লেখা নেই")
        } else if (lastVoice.contains("play=no")) {
            sb.append("\n- ভয়েস: ব্যর্থ (শেষ চেষ্টা: ").append(lastVoice.take(140)).append(")")
            problems.add("ভয়েসের শেষ চেষ্টা ব্যর্থ হয়েছে")
        } else if (lastVoice.contains("play=yes")) {
            sb.append("\n- ভয়েস: শেষ চেষ্টায় শব্দ বাজেছে").append(" (").append(lastVoice.take(100)).append(")")
        } else {
            sb.append("\n- ভয়েস: শেষ লগ: ").append(lastVoice.take(140))
        }
        // 6. Clear answer: what fails and what will be done about it.
        if (problems.isEmpty()) {
            sb.append("\n\nসমস্যা এখানে: কোনো সমস্যা পাইনি। উপরের ৫টি জিনিস এখন ফোন থেকে সত্যিই পড়া হয়েছে।")
        } else {
            sb.append("\n\nসমস্যা এখানে: ")
            sb.append(problems.joinToString("। "))
            sb.append("।")
            if (svc == null) sb.append(" অ্যাক্সেসিবিলিটি সেটিংস স্ক্রিন খুলে দিচ্ছি, সেখানেই এটি একবার চালু করতে হবে।")
            if (!net) sb.append(" ইন্টারনেট এলে সব আবার চলবে।")
            if (lastVoice != null && lastVoice.contains("play=no")) sb.append(" ভয়েস এখনই নিজে থেকে আবার চালানোর চেষ্টা করছি।")
        }
        return sb.toString()
    }

    /** Honest local safety scan: dangerous permissions, overlay apps, accessibility, unknown sources. */
    fun phoneGuardScan(): String {
        return try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val all = pm.getInstalledApplications(0)
            val danger = mapOf(
                Manifest.permission.CAMERA to "camera",
                Manifest.permission.RECORD_AUDIO to "microphone",
                Manifest.permission.ACCESS_FINE_LOCATION to "location",
                Manifest.permission.READ_SMS to "read SMS",
                Manifest.permission.SEND_SMS to "send SMS",
                Manifest.permission.READ_CONTACTS to "contacts",
                Manifest.permission.READ_CALL_LOG to "call log"
            )
            val risky = ArrayList<String>()
            for (ai in all) {
                if (ai.packageName == context.packageName) continue
                val sys = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                if (sys) continue
                val perms = try {
                    pm.getPackageInfo(ai.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions ?: emptyArray()
                } catch (e: Exception) { emptyArray() }
                val hits = danger.filterKeys { perms.contains(it) }.values.toList()
                if (hits.size >= 3) {
                    val label = try { pm.getApplicationLabel(ai).toString() } catch (e: Exception) { ai.packageName }
                    risky.add("$label (${ai.packageName}): ${hits.joinToString(", ")}")
                }
            }
            val overlayApps = try {
                val ops = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0)
                ops.size
            } catch (e: Exception) { 0 }
            val unknownSources = try {
                if (Build.VERSION.SDK_INT >= 26) pm.canRequestPackageInstalls() else Settings.Secure.getInt(context.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1
            } catch (e: Exception) { false }
            val accOn = com.yasin.assistant.util.isAccessibilityEnabled(context)
            val overlayOn = Settings.canDrawOverlays(context)
            val sb = StringBuilder()
            sb.append("Phone guard scan (local, on this phone):\n")
            sb.append("- Third-party apps with 3+ dangerous permissions (${risky.size}): ").append(if (risky.isEmpty()) "none" else "\n" + risky.take(15).joinToString("\n") { "  $it" }).append("\n")
            sb.append("- AETHER accessibility: ").append(if (accOn) "on" else "off").append("\n")
            sb.append("- AETHER overlay permission: ").append(if (overlayOn) "on" else "off").append("\n")
            sb.append("- Install of unknown apps allowed for AETHER: ").append(if (unknownSources) "yes" else "no").append("\n")
            sb.append("- Apps that can open web links: ").append(overlayApps).append("\n")
            sb.append("Note: Android does not let an app list every other app's overlay or accessibility access without extra permissions, so those two are not reported here. Tell Yasin the real findings above and what to check.")
            sb.toString()
        } catch (e: Exception) {
            "Error: the scan could not finish (${e.javaClass.simpleName})."
        }
    }

    private fun httpGet(url: String, timeoutMs: Int = 12000): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            conn.setRequestProperty("Accept-Language", "en,bn;q=0.8")
            val code = conn.responseCode
            val text = if (code in 200..299) conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else null
            if (code !in 200..299) conn.errorStream?.close()
            conn.disconnect()
            text
        } catch (e: Exception) { null }
    }

    /** Real transcript from caption sources first; then on-screen captions while the video plays. */
    private suspend fun videoTranscript(urlIn: String, secondsIn: Int): String {
        val url = urlIn.trim()
        val secs = secondsIn.coerceIn(8, 90)
        val svc = acc
        // 1. YouTube real caption tracks (public timedtext JSON), no API key needed.
        val ytId = Regex("(?:v=|youtu\\.be/|shorts/|live/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.getOrNull(1)
        if (ytId != null) {
            try {
                val html = httpGet("https://www.youtube.com/watch?v=$ytId&hl=en")
                if (html != null) {
                    val m = Regex("\"captionTracks\":\\[(.*?)\\]").find(html)
                    if (m != null) {
                        val tracks = Regex("\"baseUrl\":\"(.*?)\"").findAll(m.groupValues[1]).map { it.groupValues[1].replace("\\u0026", "&").replace("\\/", "/") }.toList()
                        val track = tracks.firstOrNull { it.contains("lang=bn") } ?: tracks.firstOrNull { it.contains("lang=en") } ?: tracks.firstOrNull()
                        if (track != null) {
                            val j = httpGet(track + "&fmt=json3")
                            if (j != null && j.contains("events")) {
                                val sb = StringBuilder()
                                try {
                                    val events = JSONObject(j).optJSONArray("events")
                                    if (events != null) for (i in 0 until events.length()) {
                                        val segs = events.optJSONObject(i)?.optJSONArray("segs") ?: continue
                                        val line = StringBuilder()
                                        for (k in 0 until segs.length()) line.append(segs.optJSONObject(k)?.optString("utf8").orEmpty())
                                        val t = line.toString().replace("\n", " ").trim()
                                        if (t.isNotEmpty()) sb.append(t).append(if (t.endsWith(".") || t.endsWith("।") || t.endsWith("?")) "\n" else " ")
                                    }
                                } catch (e: Exception) {}
                                if (sb.length > 40) return "Transcript (from YouTube captions):\n" + sb.toString().trim().take(3500)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // fall through to on-screen captions
            }
        }
        // 2. On-screen captions fallback: open the video and collect changing caption lines while it plays.
        if (svc == null) return accOrError() ?: "Error: the screen could not be read."
        if (url.isNotEmpty()) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (url.contains("youtu", true) && installed("com.google.android.youtube")) view.setPackage("com.google.android.youtube")
            if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
            if (start(view)) delay(3500) else return "Error: could not open the video link."
        }
        val seen = LinkedHashSet<String>()
        val noise = listOf("youtube", "shorts", "subscribe", "share", "like", "comment", "views", "watch", "home", "search", "profile")
        val end = System.currentTimeMillis() + secs * 1000L
        var emptyPolls = 0
        while (System.currentTimeMillis() < end) {
            val lines = svc.readScreen().lines().map { it.trim() }.filter { l ->
                l.length in 3..120 && noise.none { l.equals(it, true) } &&
                    l.any { it.isLetter() } && !l.startsWith("http")
            }
            for (l in lines) if (seen.add(l) && seen.size > 400) break
            if (lines.isEmpty()) emptyPolls++ else emptyPolls = 0
            delay(900)
        }
        // Caption lines are usually the changing short lines; keep the later lines as the spoken text.
        val captionCandidates = seen.filter { it.split(" ").size in 2..20 }
        return if (captionCandidates.size >= 3) {
            "Captions read from the screen while the video played (may miss some lines):\n" + captionCandidates.takeLast(120).joinToString("\n").take(3500)
        } else {
            "Error: no caption source and no on-screen captions were found for this video. The screen text was: " + svc.readScreen().replace("\n", " | ").take(260)
        }
    }

    /** POST data to an n8n (or other) webhook. Exact URL and payload are on the confirmation card first. */
    private suspend fun n8nAutomation(urlIn: String, payloadIn: String): String {
        val url = urlIn.trim()
        if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) return "Error: give the full webhook URL (https://...)."
        if (ToolExecutor.isBlockedPackage(url)) return "Error: that URL looks like a banking or payment site, so it is blocked."
        val raw = payloadIn.trim().ifEmpty { "{}" }
        // n8n webhooks expect JSON. Plain text is wrapped so the workflow always receives valid JSON.
        val isJson = try { JSONObject(raw); true } catch (e: Exception) {
            try { JSONArray(raw); true } catch (e2: Exception) { false }
        }
        val payload = if (isJson) raw else JSONObject().put("data", raw).toString()
        if (!ask("Send to n8n workflow?", "URL: $url\nData: ${payload.take(300)}")) {
            return "The user cancelled. Nothing was sent to n8n."
        }
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 25000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.take(400).orEmpty()
            conn.disconnect()
            if (code in 200..299) "Sent to the n8n workflow. Server answered HTTP $code. ${body.take(200)}"
            else "Error: the webhook answered HTTP $code, so the workflow did not run. ${body.take(160)}"
        } catch (e: Exception) {
            "Error: could not reach the webhook (${e.javaClass.simpleName}). Check the URL and internet."
        }
    }

    // ---------- CapCut (experimental screen automation, off by default) ----------

    private suspend fun capcutEdit(actionIn: String, text: String): String {
        val action = actionIn.trim().lowercase()
        if (!Prefs(context).capcutEnabled) {
            return "Error: CapCut editing is off. Ask Yasin to turn on 'CapCut editing (experimental)' in AETHER Settings > Video tools first."
        }
        val pkg = when {
            installed("com.lemon.lvoverseas") -> "com.lemon.lvoverseas"
            installed("com.lemon.lv") -> "com.lemon.lv"
            else -> return "Error: CapCut is not installed on this phone."
        }
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        if (!launchPkg(pkg)) return "Error: could not open CapCut."
        delay(3500)
        return when (action) {
            "import_video" -> {
                if (!tapAny(svc, listOf("New project", "Create new", "New Project", "নতুন প্রজেক্ট", "+"), listOf("new_project", "create"))) {
                    "CapCut is open. The New project button was not found; CapCut's screen may have changed."
                } else {
                    delay(2500)
                    val media = svc.find { n -> n.isClickable && n.className?.toString()?.contains("ImageView") == true && n.isVisibleToUser }
                    if (media != null) {
                        svc.click(media)
                        delay(2000)
                        tapAny(svc, listOf("Add", "Next", "Done", "যোগ করুন"), emptyList())
                        "CapCut: picked the first video from the picker and tapped through. Check the timeline; if nothing was added, choose the clip by hand."
                    } else "CapCut opened the picker. Pick a video by hand, then ask for the next step."
                }
            }
            "trim" -> {
                if (!ask("CapCut: trim clip?", "CapCut → trim the current clip.\nThis changes your project timeline.")) {
                    return "The user cancelled. CapCut was not changed."
                }
                val ok = tapAny(svc, listOf("Trim", "ট্রিম", "Split", "Cut"), listOf("trim", "split"))
                delay(1500)
                if (ok) {
                    tapAny(svc, listOf("Done", "Save", "✓", "OK", "সম্পন্ন"), emptyList())
                    "CapCut: tapped Trim and confirmed. Trim values depend on the app screen; check the clip length."
                } else "CapCut is open. The Trim button was not found; CapCut's screen may have changed."
            }
            "add_text" -> {
                if (!tapAny(svc, listOf("Text", "টেক্সট", "টেক্সট যোগ করুন"), listOf("text"))) {
                    return "CapCut is open. The Text button was not found; open the project timeline first."
                }
                delay(1800)
                if (!tapAny(svc, listOf("Add text", "Default text", "Text", "টেক্সট যোগ করুন"), listOf("add_text"))) {
                    return "CapCut is on the Text tab. Add text button was not found."
                }
                delay(1800)
                val t = text.trim().ifEmpty { "AETHER" }
                val typed = typeInto(svc, t)
                delay(800)
                tapAny(svc, listOf("Done", "Save", "✓", "OK", "সম্পন্ন"), emptyList())
                if (typed) "CapCut: added the text '$t' to the project." else "CapCut opened the text editor, but the typing field was not found. Type the text by hand."
            }
            "add_music" -> {
                if (!tapAny(svc, listOf("Audio", "Music", "অডিও", "সংগীত"), listOf("audio", "music"))) {
                    return "CapCut is open. The Audio button was not found."
                }
                delay(1800)
                if (!tapAny(svc, listOf("Music", "সংগীত"), emptyList())) return "CapCut is on the Audio tab. Music was not found."
                delay(2500)
                val row = svc.find { n -> n.isClickable && n.isVisibleToUser && n.className?.toString()?.contains("ImageView") == true }
                if (row != null) {
                    svc.click(row)
                    delay(1500)
                    tapAny(svc, listOf("Use", "Add", "Add to timeline", "যোগ করুন"), emptyList())
                    "CapCut: picked the first music track and tapped add. Check the timeline for the audio."
                } else "CapCut is on the Music list. Pick a track by hand."
            }
            "export" -> {
                if (!ask("Export from CapCut?", "CapCut → export the current project to a video file on the phone.")) {
                    return "The user cancelled. Nothing was exported."
                }
                if (!tapAny(svc, listOf("Export", "এক্সপোর্ট", "Save", "Share"), listOf("export", "save"))) {
                    return "CapCut is open. The Export button was not found; open the project and try again."
                }
                delay(4000)
                tapAny(svc, listOf("Export", "Confirm", "Done", "Save", "এক্সপোর্ট"), emptyList())
                delay(2000)
                "CapCut: tapped Export. Rendering can take a while on a 4 GB phone; check CapCut for the finished file."
            }
            "captions", "auto_captions" -> {
                if (!tapAny(svc, listOf("Text", "টেক্সট"), listOf("text"))) return "CapCut is open. The Text button was not found; open the project timeline first."
                delay(1200)
                if (tapAny(svc, listOf("Auto captions", "Captions", "অটো ক্যাপশন"), listOf("auto_caption", "captions"))) {
                    delay(1800)
                    val started = tapAny(svc, listOf("Generate", "Create", "Start", "তৈরি করুন"), emptyList())
                    if (!started) {
                        "CapCut: opened Auto captions, but the Generate button was not found. Tap Generate by hand and check the result."
                    } else {
                        delay(2500)
                        val done = svc.waitFor(4000) { n ->
                            val l = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
                            n.isVisibleToUser && (l.contains("Captions", true) || l.contains("ক্যাপশন") || l.contains("Failed", true) || l.contains("Try again", true))
                        }
                        if (done != null) "CapCut: Auto captions was started and CapCut answered. Check the text track on the timeline; AETHER cannot confirm every spoken word."
                        else "CapCut: tapped Generate for Auto captions. Generating takes time on a 4 GB phone; check the text track on the timeline."
                    }
                } else "CapCut is on the Text tab. Auto captions was not found (CapCut may have changed its layout)."
            }
            "auto_edit" -> {
                if (!tapAny(svc, listOf("New project", "New Project", "নতুন প্রজেক্ট", "+"), listOf("new_project", "create"))) {
                    return "CapCut is open. The New project button was not found; CapCut's screen may have changed."
                }
                delay(1800)
                val media = svc.waitFor(3000) { n ->
                    n.isClickable && n.isVisibleToUser && n.className?.toString()?.contains("ImageView") == true
                }
                if (media == null) return "CapCut opened the picker, but no video thumbnail was found. Pick a video by hand, then ask for trim or captions."
                svc.click(media)
                delay(900)
                tapAny(svc, listOf("Add", "Next", "Done", "যোগ করুন"), emptyList())
                // Verify that CapCut reached the editor (timeline tools appear).
                val editor = svc.waitFor(4000) { n ->
                    val l = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
                    n.isVisibleToUser && (l.equals("Export", true) || l == "Trim" || l == "Split" || l == "টেক্সট" || l.equals("Text", true) || l.equals("Audio", true))
                }
                if (editor != null) "CapCut: added the first clip and the editor is open. Next you can ask for trim, auto captions, text or export."
                else "CapCut: opened a new project and picked the first clip, but the editor was not confirmed on screen. Check the timeline before the next step."
            }
            else -> "Error: action must be import_video, auto_edit, trim, add_text, captions, add_music or export."
        }
    }

    // ---------- Coder: small web files in Downloads/AETHER ----------

    private fun writeCode(fileNameIn: String, code: String): String {
        if (code.isBlank()) return "Error: code is empty."
        if (code.length > 300_000) return "Error: the code is too long (limit about 300 KB)."
        val allowed = listOf("html", "htm", "css", "js", "txt", "md", "json", "xml")
        var name = fileNameIn.trim().substringAfterLast('/').substringAfterLast('\\')
        if (name.isEmpty()) name = "index.html"
        name = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        if (!name.contains('.')) name += ".html"
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in allowed) return "Error: only these file types are allowed: ${allowed.joinToString(", ")}."
        val mime = when (ext) {
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js" -> "application/javascript"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "md", "txt" -> "text/plain"
            else -> "text/plain"
        }
        val bytes = code.toByteArray(Charsets.UTF_8)
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "Error: could not create the file in Downloads."
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                var opened = false
                if (ext == "html" || ext == "htm") {
                    val view = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "text/html")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    opened = start(view)
                }
                val where = "Downloads/AETHER/$name"
                return if (ext == "html" || ext == "htm") {
                    if (opened) "Saved $where (${bytes.size} bytes) and opened it in the browser."
                    else "Saved $where (${bytes.size} bytes). No browser app was found to open it; open the file from Files."
                } else "Saved $where (${bytes.size} bytes)."
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(baseDir, "AETHER")
                if (!dir.exists()) dir.mkdirs()
                val f = File(dir, name)
                f.writeBytes(bytes)
                "Saved ${f.absolutePath} (${bytes.size} bytes). Open it from a file manager."
            }
        } catch (e: Exception) {
            "Error: could not save the code file: ${e.message}"
        }
    }

    // ---------- 1.7: websites, browser AI, video control, call notes, Termux ----------

    private fun siteName(nameIn: String): String {
        val n = nameIn.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-').take(40)
        return n.ifEmpty { "site" }
    }

    private fun siteRelDir(name: String): String = Environment.DIRECTORY_DOWNLOADS + "/AETHER/websites/$name/"

    private fun siteFiles(name: String): List<Pair<String, Uri>> {
        val out = ArrayList<Pair<String, Uri>>()
        val rel = siteRelDir(name).trimEnd('/')
        if (Build.VERSION.SDK_INT < 29) {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dir = File(base, "AETHER/websites/$name")
            dir.listFiles()?.forEach { f -> out.add(f.name to Uri.fromFile(f)) }
            return out
        }
        try {
            val sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"
            val args = arrayOf(rel + "%")
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns._ID),
                sel, args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val rp = (c.getString(1) ?: "").trimEnd('/')
                    if (rp == rel) {
                        val id = c.getLong(2)
                        out.add((c.getString(0) ?: "") to ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id))
                    }
                }
            }
        } catch (e: Exception) {
            // ignore query errors
        }
        return out
    }

    /** Writes or overwrites one file in the website folder. Returns "" on success or an error text. */
    private fun siteWrite(name: String, fileName: String, bytes: ByteArray, mime: String): String {
        if (Build.VERSION.SDK_INT < 29) {
            return try {
                val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(base, "AETHER/websites/$name")
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).writeBytes(bytes)
                ""
            } catch (e: Exception) {
                "Error: could not save the file: ${e.message}"
            }
        }
        return try {
            val rel = siteRelDir(name)
            val existing = siteFiles(name).firstOrNull { it.first == fileName }
            if (existing != null) {
                val out = context.contentResolver.openOutputStream(existing.second, "wt")
                    ?: return "Error: could not open the existing file for writing."
                out.use { it.write(bytes) }
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "Error: could not create the file in Downloads."
                val out = context.contentResolver.openOutputStream(uri)
                    ?: return "Error: could not open the new file for writing."
                out.use { it.write(bytes) }
            }
            ""
        } catch (e: Exception) {
            "Error: could not save the file: ${e.message}"
        }
    }

    private fun sitePreview(name: String): String {
        val files = siteFiles(name)
        val index = files.firstOrNull { it.first == "index.html" }
            ?: return "Error: index.html was not found for website '$name'. Use action template or write first."
        if (Build.VERSION.SDK_INT < 29) {
            return "index.html is saved in the app's Downloads/AETHER/websites/$name folder. Open it from a file manager (browser preview works on Android 10 and newer)."
        }
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(index.second, "text/html").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (start(view)) "Opened website '$name' (index.html) in the browser for preview. The file is in Downloads/AETHER/websites/$name/."
        else "Website '$name' is saved in Downloads/AETHER/websites/$name/, but no browser app was found to preview it. Open index.html from Files."
    }

    private val landingTemplate: String = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>My Website</title>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; color: #0f172a; background: #f8fafc; line-height: 1.6; }
  header { padding: 18px 22px; display: flex; align-items: center; justify-content: space-between; }
  .brand { font-weight: 700; letter-spacing: 1px; }
  .btn { display: inline-block; padding: 12px 20px; border-radius: 12px; background: #0ea5e9; color: #fff; text-decoration: none; font-weight: 600; border: 0; cursor: pointer; font-size: 16px; }
  .hero { padding: 70px 22px 60px; text-align: center; background: linear-gradient(135deg, #0ea5e9, #6366f1); color: #fff; }
  .hero h1 { font-size: 34px; margin: 0 0 12px; }
  .hero p { max-width: 560px; margin: 0 auto 24px; opacity: .95; }
  section { max-width: 900px; margin: 0 auto; padding: 40px 22px; }
  .cards { display: grid; gap: 16px; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); }
  .card { background: #fff; border-radius: 16px; padding: 20px; box-shadow: 0 6px 20px rgba(15, 23, 42, .08); }
  footer { text-align: center; padding: 24px; color: #64748b; font-size: 14px; }
  .light { background: #fff; border-radius: 16px; }
</style>
</head>
<body>
<header><div class="brand">MY WEBSITE</div><a class="btn" href="#contact">Contact</a></header>
<div class="hero">
  <h1>Welcome to my website</h1>
  <p>Write here what you offer, for whom, and why people should choose you. Edit this text or ask AETHER to change it.</p>
  <a class="btn" href="#contact">Get started</a>
</div>
<section>
  <div class="cards">
    <div class="card"><h3>Service one</h3><p>Short description of your first service or product.</p></div>
    <div class="card"><h3>Service two</h3><p>Short description of your second service or product.</p></div>
    <div class="card"><h3>Service three</h3><p>Short description of your third service or product.</p></div>
  </div>
</section>
<section id="contact" class="light">
  <h2>Contact</h2>
  <p>Email: you@example.com<br>Phone: +880 1XXXXXXXXX</p>
  <button class="btn" id="hello">Say hello</button>
  <p id="reply"></p>
</section>
<footer>&copy; <span id="year"></span> My Website</footer>
<script>
  document.getElementById("year").textContent = new Date().getFullYear();
  document.getElementById("hello").addEventListener("click", function () {
    document.getElementById("reply").textContent = "Thanks for tapping! Replace this with your own message.";
  });
</script>
</body>
</html>
"""

    private val siteReadme: String = """How to edit this website
- index.html holds the page. CSS is inside <style> and JavaScript inside <script>, so the browser preview works.
- Ask AETHER to change text, colors or sections, or to add another page.
- Free hosting needs your own account (GitHub Pages or Netlify). AETHER can open the sign-up page and guide you, but it cannot create an account or sign in for you.
- When you host with a free service, upload index.html (and any other files you added).
"""

    private suspend fun website(actionIn: String, nameIn: String, fileIn: String, content: String): String {
        val action = actionIn.trim().lowercase().ifEmpty { "template" }
        val name = siteName(nameIn)
        return when (action) {
            "hosting", "host", "hosting_help" -> "Free hosting needs Yasin's own account. AETHER can open the sign-up page and guide him step by step, but it cannot create an account, sign in, or upload for him. Options: 1) GitHub Pages: sign up at https://github.com/signup, create a repository named <username>.github.io, upload index.html, then open https://<username>.github.io. 2) Netlify Drop: sign up at https://app.netlify.com/signup, then upload the website folder (Downloads/AETHER/websites/$name) from its Sites page. The files are already in Downloads/AETHER/websites/$name/. Use open_url to open the sign-up page if Yasin asks."
            "list" -> {
                val files = siteFiles(name)
                if (files.isEmpty()) "Website '$name' has no files yet in Downloads/AETHER/websites/$name/. Use action template or write."
                else "Files in Downloads/AETHER/websites/$name/:\n" + files.joinToString("\n") { "- " + it.first }
            }
            "template" -> {
                val a = siteWrite(name, "index.html", landingTemplate.toByteArray(Charsets.UTF_8), "text/html")
                if (a.isNotEmpty()) return a
                val b = siteWrite(name, "README.txt", siteReadme.toByteArray(Charsets.UTF_8), "text/plain")
                if (b.isNotEmpty()) return b
                "Created a small landing page for '$name' in Downloads/AETHER/websites/$name/: index.html (complete page with HTML, CSS in <style> and JS in <script>) and README.txt. Change the text and colors with action write. " + sitePreview(name)
            }
            "preview" -> sitePreview(name)
            "write", "create", "edit", "add" -> {
                if (content.isBlank()) return "Error: content is empty. Give the full file content."
                if (content.length > 300_000) return "Error: the file is too long (limit about 300 KB)."
                var file = fileIn.trim().substringAfterLast('/').substringAfterLast('\\')
                if (file.isEmpty()) file = "index.html"
                file = file.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                if (!file.contains('.')) file += ".html"
                val ext = file.substringAfterLast('.', "").lowercase()
                val mime = when (ext) {
                    "html", "htm" -> "text/html"
                    "css" -> "text/css"
                    "js" -> "application/javascript"
                    "json" -> "application/json"
                    "svg" -> "image/svg+xml"
                    "md", "txt" -> "text/plain"
                    else -> return "Error: only html, css, js, json, svg, md and txt files are allowed in a website."
                }
                val bytes = content.toByteArray(Charsets.UTF_8)
                val err = siteWrite(name, file, bytes, mime)
                if (err.isNotEmpty()) return err
                val saved = "Saved $file (${bytes.size} bytes) in Downloads/AETHER/websites/$name/. Keep CSS inside <style> and JS inside <script> in index.html so the preview works."
                if (ext == "html" || ext == "htm") saved + " " + sitePreview(name) else saved + " Use action preview to open index.html in the browser."
            }
            else -> "Error: unknown action '$actionIn'. Use template, write, preview, list or hosting."
        }
    }

    private suspend fun browserAi(siteIn: String, questionIn: String): String {
        val s = siteIn.trim().lowercase()
        val url: String
        val label: String
        val appPkgs: List<String>
        when {
            s.contains("chatgpt") || s.contains("openai") || s == "gpt" -> { url = "https://chatgpt.com/"; label = "ChatGPT"; appPkgs = listOf("com.openai.chatgpt") }
            s.contains("claude") || s.contains("anthropic") -> { url = "https://claude.ai/new"; label = "Claude"; appPkgs = listOf("com.anthropic.claude") }
            s.contains("gemini") || s.contains("bard") -> { url = "https://gemini.google.com/app"; label = "Gemini"; appPkgs = listOf("com.google.android.apps.bard") }
            s.contains("grok") -> { url = "https://grok.com/"; label = "Grok"; appPkgs = listOf("ai.x.grok") }
            s.contains("deepseek") -> { url = "https://chat.deepseek.com/"; label = "DeepSeek"; appPkgs = listOf("com.deepseek.chat") }
            s.contains("perplexity") -> { url = "https://www.perplexity.ai/"; label = "Perplexity"; appPkgs = listOf("ai.perplexity.app.android") }
            s.contains("copilot") -> { url = "https://copilot.microsoft.com/"; label = "Copilot"; appPkgs = listOf("com.microsoft.copilot") }
            else -> return "Error: unsupported site '$siteIn'. Use chatgpt, claude, gemini, grok, deepseek, perplexity or copilot."
        }
        val question = questionIn.trim()
        if (question.isEmpty()) return "Error: the question is empty."
        val svc = acc ?: return accOrError() ?: "Error: the screen could not be read."
        // 1.13: open the real installed app first (ChatGPT app, Gemini app...), only use the browser when no app exists.
        val appPkg = appPkgs.firstOrNull { installed(it) }
        val where = if (appPkg != null) "the $label app" else "$label in the browser"
        if (!ask("Ask $label?", "Question:\n$question\n\nAETHER opens $where, types this question and reads the visible answer from the screen.")) {
            return "The user cancelled. Nothing was typed or sent."
        }
        if (appPkg != null) {
            val launch = try { context.packageManager.getLaunchIntentForPackage(appPkg) } catch (e: Exception) { null }
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                try { context.startActivity(launch) } catch (e: Exception) {}
                val endWait = System.currentTimeMillis() + 5000
                while (System.currentTimeMillis() < endWait && !svc.currentPackage().equals(appPkg, false)) delay(120)
                delay(700)
            }
        } else {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            val chrome = "com.android.chrome"
            if (installed(chrome)) view.setPackage(chrome)
            if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
            if (!start(view)) return "Error: no browser app was found. Install Chrome from the Play Store."
            delay(5000)
        }
        // Close a cookie banner if one is visible.
        tapAny(svc, listOf("Accept all", "Accept All", "I accept", "Allow all", "Got it"), emptyList())
        delay(1200)
        val before = svc.readScreen()
        // Focus the prompt box if the field is not already editable.
        if (svc.editables().isEmpty()) {
            tapAny(svc, listOf("Ask anything", "Message ChatGPT", "How can I help you today?", "Message Claude", "Write your message", "Type a message"), listOf("prompt-textarea"))
            delay(1000)
        }
        if (!typeInto(svc, question)) {
            return "$label is open in the browser, but the message box was not found. It may not be logged in, or the site layout may have changed. Log in to $label in Chrome and try again; the API key in Settings is the reliable way."
        }
        delay(700)
        val sent = svc.submitTyped() || tapAny(svc, listOf("Send", "Send message", "Send prompt", "Submit"), emptyList())
        if (!sent) tapAny(svc, listOf("Send", "Send message"), emptyList())
        delay(3500)
        val noise = listOf("ChatGPT", "Claude", "New chat", "Search chats", "Search", "Log in", "Sign up", "Log out", "Copy", "Edit", "Regenerate", "Share", "Read aloud", "Good response", "Bad response", "Stop", "Send", "Attach", "Settings", "Help", "Library", "Projects", "Recents", "Today", "Upgrade", "Get Plus", "Free plan", "Terms", "Privacy", "Accept all", "Reject all", "Voice")
        var answer = ""
        var waited = 0
        while (waited < 45000) {
            delay(3000)
            waited += 3000
            val screen = svc.readScreen()
            val lines = screen.lines().map { it.trim() }.filter { it.length >= 2 }
                .filter { l -> noise.none { l.equals(it, true) } && !l.startsWith("http") && !l.contains("chatgpt.com") && !l.contains("claude.ai") && !l.contains(question.take(40)) }
            val body = lines.filter { it.length >= 25 || it.endsWith(".") || it.endsWith("?") || it.endsWith("!") }.joinToString("\n").trim()
            if (body.length > 30 && body == answer) break
            if (body.length > answer.length) answer = body
            if (waited >= 9000 && answer.isEmpty() && before.contains("Log in", true) && (screen.contains("Log in", true) || screen.contains("Sign up", true))) {
                return "$label is open in the browser, but it looks like Yasin is not logged in (the page shows Log in / Sign up). Log in to $label in Chrome first, or use an API key in Settings (the reliable way)."
            }
        }
        if (answer.isEmpty()) return "The question was typed on $label, but no answer text was read from the screen within 45 seconds. The site layout may have changed or the page may still be loading. Check Chrome; the API key in Settings is the reliable way."
        return "Visible answer from $label (read from the browser screen; check the browser if something looks missing):\n" + answer.take(1800)
    }

    private fun mediaKey(code: Int) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (e: Exception) {
            // ignore media key errors
        }
    }

    // ---------- YouTube screen control (accessibility) ----------

    private fun ytNodeText(n: android.view.accessibility.AccessibilityNodeInfo): String =
        ((n.text?.toString().orEmpty()) + " " + (n.contentDescription?.toString().orEmpty())).trim()

    private fun ytSkipAd(svc: AssistantAccessibilityService): Boolean {
        val n = svc.find { x ->
            if (!x.isVisibleToUser) return@find false
            val t = ytNodeText(x).lowercase()
            t == "skip" || t.contains("skip ad") || t.contains("skip ads") || t.contains("skip advertisement") ||
                t.contains("skip video ads") || t.contains("বিজ্ঞাপন এড়িয়ে")
        }
        return n != null && svc.click(n)
    }

    /** True when a pause button is visible or a playback time like 0:12 / 3:45 is on screen. */
    private fun ytPlaying(svc: AssistantAccessibilityService): Boolean {
        val pause = svc.find { x ->
            if (!x.isVisibleToUser) return@find false
            val d = ytNodeText(x).lowercase()
            d == "pause" || d.contains("pause video") || d.startsWith("pause ") || d.contains("pause playback") || d == "বিরতি"
        }
        if (pause != null) return true
        val timeRe = Regex("\\b\\d{1,2}:\\d{2}\\s*/\\s*\\d{1,2}:\\d{2}\\b")
        return svc.find { x ->
            x.isVisibleToUser && (timeRe.containsMatchIn(ytNodeText(x)) || x.viewIdResourceName?.endsWith(":id/progress_bar") == true)
        } != null
    }

    private fun ytTitle(svc: AssistantAccessibilityService): String {
        val dm = context.resources.displayMetrics
        val topLimit = (dm.heightPixels * 0.38f).toInt()
        val bad = listOf("shorts", "trending", "subscribe", "share", "search", "skip", "ad", "views", "watch later")
        var best = ""
        for (n in svc.allNodes()) {
            if (!n.isVisibleToUser) continue
            val t = n.text?.toString()?.trim().orEmpty()
            if (t.length < 4 || t.length > 140) continue
            val low = t.lowercase()
            if (Regex("\\d:\\d").containsMatchIn(low)) continue
            if (low == "home" || low == "explore" || low == "library" || low == "notifications") continue
            if (bad.any { low == it || low.startsWith(it + " ") }) continue
            val r = android.graphics.Rect()
            n.getBoundsInScreen(r)
            if (r.top > topLimit || r.width() <= 0) continue
            if (r.width() > best.length * 3 && t.length > best.length) best = t
        }
        return best
    }

    /** Tap the first real video result (not an ad or a Shorts row). */
    private fun ytFindResult(svc: AssistantAccessibilityService, skip: Int): android.view.accessibility.AccessibilityNodeInfo? {
        val timeRe = Regex("\\b\\d{1,2}:\\d{2}\\b")
        val candidates = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        val seen = HashSet<String>()
        for (n in svc.allNodes()) {
            if (!n.isVisibleToUser) continue
            val txt = ytNodeText(n)
            if (txt.isEmpty()) continue
            val low = txt.lowercase()
            val looksVideo = timeRe.containsMatchIn(txt) || low.contains(" views") || low.contains("view ") ||
                low.contains(" ago") || low.contains("মত") || low.contains("ভিউ")
            if (!looksVideo) continue
            if (low == "ad" || low.startsWith("ad ") || low.contains("· ad") || low.contains("sponsored") ||
                low.contains("promoted") || low.contains("shorts") || low.contains("বিজ্ঞাপন")) continue
            var cur: android.view.accessibility.AccessibilityNodeInfo? = n
            var depth = 0
            while (cur != null && depth < 6 && !cur.isClickable) {
                cur = cur.parent
                depth++
            }
            if (cur == null || !cur.isClickable) continue
            val r = android.graphics.Rect()
            cur.getBoundsInScreen(r)
            if (r.width() <= 0 || r.height() <= 0 || r.top < 0) continue
            val key = "${r.left},${r.top},${r.right},${r.bottom}"
            if (seen.add(key)) candidates.add(cur)
        }
        return candidates.getOrNull(skip)
    }

    private suspend fun ytWaitForPlaying(svc: AssistantAccessibilityService, timeoutMs: Long = 12000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (ytSkipAd(svc)) {
                delay(700)
                continue
            }
            if (ytPlaying(svc)) return true
            delay(500)
        }
        return ytSkipAd(svc)
    }

    private suspend fun youtubeSearchAndPlay(svc: AssistantAccessibilityService, wordsIn: String): String {
        if (wordsIn.isBlank()) return "Error: give search words for YouTube."
        // 1.20.1: clean command words out of the search words before opening YouTube search.
        val words = com.yasin.assistant.util.YouTubeSearch.cleanQuery(wordsIn).ifBlank { wordsIn.trim() }
        val yt = "com.google.android.youtube"
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(words)))
        if (installed(yt)) view.setPackage(yt)
        if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
        if (!start(view)) return "Error: could not open YouTube search."
        // 1.19.11: poll for the first real result instead of a blind sleep; verify play by the Pause control.
        var first: android.view.accessibility.AccessibilityNodeInfo? = null
        val waitEnd = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < waitEnd) {
            svc.refresh()
            first = ytFindResult(svc, 0)
            if (first != null) break
            delay(320)
        }
        for (attempt in 0 until 2) {
            val node = if (attempt == 0 && first != null) first else { svc.refresh(); ytFindResult(svc, attempt) }
            if (node == null) break
            svc.click(node)
            if (ytWaitForPlaying(svc)) {
                val title = ytTitle(svc)
                return if (title.isNotBlank()) "Playing on YouTube: $title (checked: the pause button is visible)."
                else "The video is playing on YouTube (checked: the pause button is visible)."
            }
            // Try the next result: go back to the results list and poll until it is back.
            try { svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
            val backEnd = System.currentTimeMillis() + 4000
            while (System.currentTimeMillis() < backEnd) {
                svc.refresh()
                if (ytFindResult(svc, attempt + 1) != null) break
                delay(300)
            }
        }
        return "Error: I opened YouTube search for '$words' but could not confirm that a video is playing. I did not claim it played. Try again or tap a video by hand."
    }

    private fun ytFindControl(svc: AssistantAccessibilityService, words: List<String>): android.view.accessibility.AccessibilityNodeInfo? {
        return svc.find { x ->
            if (!x.isVisibleToUser) return@find false
            val d = ytNodeText(x).lowercase()
            words.any { w -> d == w || d.contains(w) }
        }
    }

    private suspend fun videoControl(actionIn: String, queryIn: String, secondsIn: Int): String {
        val action = actionIn.trim().lowercase().ifEmpty { "play_pause" }
        val query = queryIn.trim()
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val svc = acc
        return when (action) {
            "open", "youtube_search", "search", "play_video" -> {
                if (query.isEmpty()) return "Error: give a video link, a video file name in Downloads, or use action youtube_search with words."
                val isSearch = action == "youtube_search" || action == "search" || query.startsWith("youtube:", true) ||
                    (action == "play_video" && !query.startsWith("http", true) && !query.contains("."))
                if (isSearch) {
                    val words = query.removePrefix("youtube:").trim()
                    if (svc != null) return youtubeSearchAndPlay(svc, words)
                    // No accessibility: open search results and say plainly that tapping needs it.
                    val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(words)))
                    val yt = "com.google.android.youtube"
                    if (installed(yt)) view.setPackage(yt)
                    if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
                    if (!start(view)) return "Error: could not open YouTube search."
                    delay(2500)
                    return "Opened YouTube search for '$words'. I could not tap a video or check playback because " + accShortReason() + ". Open Settings > Phone setup to check it."
                }
                val url = if (query.startsWith("http://", true) || query.startsWith("https://", true)) query else ""
                if (url.isNotEmpty()) {
                    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    val yt = "com.google.android.youtube"
                    val isYt = url.contains("youtube.com", true) || url.contains("youtu.be", true)
                    if (isYt && installed(yt)) view.setPackage(yt)
                    if (view.resolveActivity(context.packageManager) == null) view.setPackage(null)
                    if (!start(view)) return "Error: could not open the video link."
                    delay(3500)
                    if (isYt && svc != null) {
                        val playing = ytWaitForPlaying(svc)
                        val title = ytTitle(svc)
                        return if (playing) "Playing on YouTube" + (if (title.isNotBlank()) ": $title" else "") + " (checked: the pause button is visible)."
                        else "Error: opened the YouTube link but could not confirm that the video is playing. It may be an ad or still loading."
                    }
                    return "Opened the video link in the video app or browser. Use play_pause, seek_forward, seek_back or volume_up / volume_down to control it."
                }
                // App name (for example "youtube", "tiktok", "gallery" or "photos"): open that app.
                val appTry = openApp(query)
                if (!appTry.startsWith("Error")) {
                    delay(800)
                    return "Opened $query. Use play_pause, seek_forward, seek_back or volume_up / volume_down to control the video."
                }
                // Local video file by name in Downloads.
                if (Build.VERSION.SDK_INT >= 29) {
                    var hit: Pair<String, Uri>? = null
                    try {
                        val cur = context.contentResolver.query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE),
                            MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?", arrayOf("%" + query + "%"), null
                        )
                        cur?.use { c ->
                            while (c.moveToNext() && hit == null) {
                                val name = c.getString(0) ?: ""
                                val mime = c.getString(2) ?: ""
                                if (mime.startsWith("video/") || mime.startsWith("audio/") || listOf(".mp4", ".mkv", ".webm", ".mov", ".m4v", ".3gp", ".mp3", ".m4a").any { name.lowercase().endsWith(it) }) {
                                    hit = name to ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(1))
                                }
                            }
                        }
                    } catch (e: Exception) {
                        // ignore query errors
                    }
                    val h = hit
                    if (h != null) {
                        val view = Intent(Intent.ACTION_VIEW).setDataAndType(h.second, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (start(view)) {
                            delay(2500)
                            return "Opened video file '${h.first}' from Downloads in the video player."
                        }
                        return "Found '${h.first}' in Downloads, but no video player app was found to open it."
                    }
                }
                "Error: no video link or video file named like '$query' was found in Downloads. Give a full http(s) link, a file name in Downloads/AETHER, or use action youtube_search with words."
            }
            "play_pause", "toggle", "play", "pause" -> {
                // Prefer the on-screen YouTube control so we can check the real state.
                if (svc != null) {
                    val wantPause = action == "pause" || (action != "play" && ytPlaying(svc))
                    val btn = if (wantPause) ytFindControl(svc, listOf("pause video", "pause")) else ytFindControl(svc, listOf("play video", "resume", "play"))
                    if (btn != null && svc.click(btn)) {
                        delay(900)
                        val playing = ytPlaying(svc)
                        return when (action) {
                            "pause" -> if (!playing) "Paused the video (checked)." else "Tapped pause, but the video still looks active. Check the screen."
                            "play" -> if (playing) "The video is playing (checked)." else "Tapped play, but playback did not start yet. It may be loading or an ad."
                            else -> if (playing) "The video is playing now." else "The video is paused now."
                        }
                    }
                }
                val key = when (action) {
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                mediaKey(key)
                delay(600)
                "Sent $action to the active media app." + (if (svc != null) " I could not find the on-screen play/pause button to check the state." else " Playback state was not checked because " + accShortReason() + ".")
            }
            "next", "previous", "prev" -> {
                if (svc != null) {
                    val words = if (action == "next") listOf("next video", "next") else listOf("previous video", "previous")
                    val btn = ytFindControl(svc, words)
                    if (btn != null && svc.click(btn)) {
                        delay(2000)
                        val ok = ytWaitForPlaying(svc)
                        val title = ytTitle(svc)
                        return if (ok) "Went to the ${if (action == "next") "next" else "previous"} video" + (if (title.isNotBlank()) ": $title" else "") + "."
                        else "Tapped ${action}, but could not confirm the new video is playing."
                    }
                }
                mediaKey(if (action == "next") KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                "Sent the ${if (action == "next") "next" else "previous"} media key."
            }
            "seek_forward", "forward", "seek_back", "back", "rewind" -> {
                val forward = action == "seek_forward" || action == "forward"
                val secs = if (secondsIn > 0) secondsIn else 10
                val steps = (secs / 10).coerceIn(1, 6)
                if (svc != null) {
                    try {
                        val dm = context.resources.displayMetrics
                        val x = dm.widthPixels * (if (forward) 0.85f else 0.15f)
                        val y = dm.heightPixels * 0.5f
                        repeat(steps) {
                            svc.tap(x, y)
                            delay(90)
                            svc.tap(x, y)
                            delay(350)
                        }
                        "Double-tapped the ${if (forward) "right" else "left"} side of the video $steps time(s) to seek ${if (forward) "forward" else "back"} (about ${steps * 10} seconds in YouTube-style players). Check the video."
                    } catch (e: Exception) {
                        mediaKey(if (forward) KeyEvent.KEYCODE_MEDIA_FAST_FORWARD else KeyEvent.KEYCODE_MEDIA_REWIND)
                        "Sent the media ${if (forward) "fast-forward" else "rewind"} key."
                    }
                } else {
                    mediaKey(if (forward) KeyEvent.KEYCODE_MEDIA_FAST_FORWARD else KeyEvent.KEYCODE_MEDIA_REWIND)
                    "Sent the media ${if (forward) "fast-forward" else "rewind"} key. Player support varies; for double-tap seek, turn on the accessibility service."
                }
            }
            "title", "current_title", "status", "info", "summarize" -> {
                if (svc == null) return accOrError() ?: "Error: the screen could not be read."
                ytSkipAd(svc)
                val playing = ytPlaying(svc)
                val title = ytTitle(svc)
                val screen = svc.readScreen().lines().take(25).joinToString(" | ")
                val head = "Current video title: " + title.ifBlank { "(title not found on screen)" } +
                    " · Playing: " + (if (playing) "yes (pause button visible)" else "not confirmed")
                if (action == "summarize") {
                    "$head\nVisible screen text: ${screen.take(1500)}\nUse this title and screen text (or screen_watch for a screenshot) to summarize the video for Yasin. Do not invent facts."
                } else head + "\nVisible screen text: ${screen.take(1200)}"
            }
            "volume_up" -> { am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); "Volume up." }
            "volume_down" -> { am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "Volume down." }
            "mute" -> { am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); "Media volume muted." }
            else -> "Error: unknown action '$actionIn'. Use open, youtube_search, play_pause, play, pause, next, previous, seek_forward, seek_back, title, summarize, volume_up, volume_down or mute."
        }
    }

    private fun saveCallNote(name: String, number: String, note: String): String {
        val n = note.trim()
        if (n.isEmpty()) return "Error: the note is empty."
        val store = CallStore(context)
        store.add(name.trim(), number.trim(), n)
        val recent = store.recentText(3)
        return "Call note saved. Recent call notes:\n$recent"
    }

    private suspend fun termuxRun(commandIn: String): String {
        val command = commandIn.trim()
        if (command.isEmpty()) return "Error: the command is empty."
        if (command.length > 500) return "Error: the command is too long (limit 500 characters)."
        if (!Prefs(context).termuxEnabled) return "Termux help is off. Yasin can turn it on in Settings > Termux (optional) first. Nothing was run."
        if (!installed("com.termux")) return "Error: Termux is not installed. Install Termux first, then turn the switch on in Settings > Termux (optional)."
        if (!ask("Run command in Termux?", "This command runs ON YASIN'S PHONE in Termux:\n\n$command\n\nIt can change files or run anything Termux can. Continue only if you trust this exact command.")) {
            return "The user cancelled. Nothing was run."
        }
        var sent = false
        try {
            val i = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", command))
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            }
            context.startService(i)
            sent = true
        } catch (e: Exception) {
            sent = false
        }
        delay(1200)
        launchPkg("com.termux")
        return if (sent) "Command sent to Termux: $command\nTermux is opening so Yasin can see the output. If Termux says external apps are not allowed (allow-external-apps), the command did NOT run: open Termux > Settings and allow external apps, or type the command by hand. AETHER cannot read Termux's output by itself."
        else "Termux is open, but the command could not be sent automatically (Termux blocks external apps by default). The command was NOT run; type it by hand in Termux: $command"
    }

    // ---------- Agents ----------

    private fun suggestInstruction(newInstruction: String, reason: String): String {
        val id = currentAgentId
            ?: return "Not saved: no team agent is running right now. Instructions can be suggested only by a running agent."
        val text = newInstruction.trim()
        if (text.length < 20) return "Error: the new instruction text is too short. Send the complete instructions."
        val cur = agentStore.load().firstOrNull { it.id == id } ?: return "Error: agent not found."
        if (text == cur.instruction.trim()) return "No change: this is already the current instruction."
        agentStore.addSuggestion(id, text, reason.ifBlank { "Suggested improvement after a task." })
        return "Suggestion saved for Yasin to review in the Agents tab. Instructions are NOT changed until he accepts."
    }

    /** 1.19: save a lesson / correction to the on-phone lessons store, only after the confirmation card. */
    private suspend fun rememberLesson(args: JSONObject): String {
        val text = com.yasin.assistant.util.LessonRules.clean(args.optString("text"))
        if (text.isEmpty()) return "Error: the lesson text is too short."
        val src = com.yasin.assistant.util.LessonRules.sourceOf(args.optString("source", "user"))
        return try {
            val repo = com.yasin.assistant.data.history.HistoryRepo(context)
            val existing = repo.lessons()
            if (com.yasin.assistant.util.LessonRules.duplicate(existing.map { it.text }, text)) return "Already saved: $text"
            repo.addLesson(args.optString("agent_id", currentAgentId ?: ""), text, src)
            "Saved to lessons: $text"
        } catch (e: Exception) {
            "Error: the lesson could not be saved right now."
        }
    }

    private suspend fun memorySave(args: JSONObject): String {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return "Error: memory text is empty."
        val src = args.optString("source").trim().ifEmpty { "chat" }
        return try {
            com.yasin.assistant.data.memory.MemoryRepo(context).save(text, src)
            "Saved to memory (only after your approval): $text"
        } catch (e: Exception) {
            "Error: memory could not be saved right now."
        }
    }

    private suspend fun memorySearch(query: String): String {
        return try {
            val list = com.yasin.assistant.data.memory.MemoryRepo(context).search(query)
            if (list.isEmpty()) "No memory found for '$query'."
            else "Memory matches (${list.size}):\n" + list.joinToString("\n") { "- ${it.fact} (${it.source})" }
        } catch (e: Exception) {
            "Error: memory could not be read right now."
        }
    }

    private fun rememberNote(note: String): String {
        val id = currentAgentId ?: return "Note not saved: no team agent is running right now. This tool works only inside an agent run."
        val clean = note.trim()
        if (clean.isEmpty()) return "Error: note is empty."
        agentStore.addMemory(id, clean)
        return "Saved to this agent's memory: $clean"
    }

    private fun createAgent(args: JSONObject): String {
        val name = args.optString("name").trim()
        val role = args.optString("role").trim().ifEmpty { "Helper" }
        val instruction = args.optString("instruction").trim()
        if (name.isEmpty() || instruction.isEmpty()) return "Error: name and instruction are required."
        val existing = agentStore.load()
        if (existing.any { it.name.equals(name, true) }) return "Error: an agent named '$name' already exists."
        val minutes = args.optInt("schedule_minutes", 0).coerceAtLeast(0)
        val appName = args.optString("app").trim()
        val agent = Agent(
            Agent.newId(), name, role, instruction, if (minutes >= 15) minutes else 0, false,
            preferredApp = appName
        )
        agentStore.save(existing + agent)
        val sched = if (agent.scheduleMinutes > 0) "every ${agent.scheduleMinutes} minutes" else "on demand"
        val appNote = if (appName.isBlank()) "any app" else appName
        return "Agent '$name' created (role: $role, app: $appNote, schedule: $sched). It is now in the Agents tab."
    }
}
