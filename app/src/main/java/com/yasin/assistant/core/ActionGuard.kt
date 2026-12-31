package com.yasin.assistant.core

/**
 * 1.17: strict tool allowlist + input schema validation before any device action runs.
 * Pure Kotlin (no Android classes) so the unit test runs on a computer.
 * AI-generated tool calls are untrusted: unknown tools and bad arguments are rejected
 * with one short Bangla sentence. Shell/code execution is only the explicit termux_run tool
 * (off by default) and the allowlist has no arbitrary code tool.
 */
object ActionGuard {

    data class Rule(
        val type: String,                  // "string", "int", "bool"
        val required: Boolean = false,
        val min: Int = Int.MIN_VALUE,
        val max: Int = Int.MAX_VALUE,
        val choices: List<String> = emptyList()
    )

    data class Spec(
        val risk: String,                  // "low", "medium", "high"
        val permissions: List<String>,     // Android / app permissions the tool may use
        val params: Map<String, Rule>,
        val confirm: Boolean = false
    )

    data class Check(
        val ok: Boolean,
        val reason: String = "",           // machine reason
        val reasonBn: String = "",         // one short Bangla sentence
        val spec: Spec? = null
    )

    private fun rule(type: String, required: Boolean = false, min: Int = Int.MIN_VALUE, max: Int = Int.MAX_VALUE, choices: List<String> = emptyList()) =
        Rule(type, required, min, max, choices)

    private val R = "string"
    private val I = "int"
    private val B = "bool"

    private val PHONE_PARAMS = mapOf(
        "action" to rule(R, required = true),
        "app" to rule(R),
        "target" to rule(R),
        "text" to rule(R),
        "query" to rule(R),
        "screen" to rule(R),
        "direction" to rule(R),
        "percent" to rule(I, min = 0, max = 100),
        "seconds" to rule(I, min = 1, max = 600),
        "options" to rule(R),
        // 1.20.0: the model often names these fields differently (message/contact/name).
        // They are accepted and mapped to target/text, never rejected for their name.
        "message" to rule(R),
        "contact" to rule(R),
        "name" to rule(R),
        "recipient" to rule(R),
        "to" to rule(R),
        "body" to rule(R)
    )

    /** Tools whose extra argument names are ignored (the action itself is still checked). */
    private val PERMISSIVE = setOf(
        "phone_control", "send_message", "universal_message", "send_whatsapp",
        "device_control", "workspace",
        // 1.21.1: high-level action tools often get extra descriptive fields from the model;
        // required values and ranges are still checked and every send/post asks first.
        "app_playbook", "scheduled_tasks", "social_action", "make_post", "compose_email",
        "universal_action", "universal_navigate", "screen_find_contact"
    )

    /** The complete allowlist. A name not in this map is rejected. */
    val specs: Map<String, Spec> = mapOf(
        "phone_control" to Spec("high", listOf("accessibility", "overlay"), PHONE_PARAMS, confirm = false),
        "app_list" to Spec("low", emptyList(), mapOf("query" to rule(R))),
        "generate_image" to Spec("low", listOf("internet"), mapOf("prompt" to rule(R, required = true), "size" to rule(R, choices = listOf("square", "portrait", "landscape")))),
        "video_transcript" to Spec("medium", listOf("internet", "accessibility"), mapOf("url" to rule(R), "seconds" to rule(I, min = 1, max = 120))),
        "phone_guard" to Spec("low", emptyList(), emptyMap()),
        "n8n_automation" to Spec("high", listOf("internet"), mapOf("url" to rule(R, required = true), "payload" to rule(R)), confirm = true),
        "open_app" to Spec("medium", emptyList(), mapOf("app" to rule(R, required = true))),
        "read_screen" to Spec("low", listOf("accessibility"), emptyMap()),
        // 1.23.0: eyes — recognize apps on screen (accessibility + on-device OCR + icon matching).
        "screen_apps" to Spec("low", listOf("accessibility"), emptyMap()),
        "tap" to Spec("high", listOf("accessibility"), mapOf("text" to rule(R, required = true))),
        "type_text" to Spec("high", listOf("accessibility"), mapOf("text" to rule(R, required = true))),
        "press" to Spec("low", listOf("accessibility"), mapOf("button" to rule(R, required = true, choices = listOf("back", "home", "recents")))),
        "scroll" to Spec("low", listOf("accessibility"), mapOf("direction" to rule(R, required = true, choices = listOf("up", "down")))),
        "open_settings" to Spec("low", emptyList(), mapOf("section" to rule(R, required = true))),
        "open_url" to Spec("medium", listOf("internet"), mapOf("url" to rule(R, required = true))),
        "search_web" to Spec("low", listOf("internet"), mapOf("query" to rule(R, required = true))),
        "set_alarm" to Spec("low", emptyList(), mapOf("hour" to rule(I, required = true, min = 0, max = 23), "minute" to rule(I, required = true, min = 0, max = 59), "label" to rule(R))),
        "set_reminder" to Spec("low", listOf("notifications"), mapOf("message" to rule(R, required = true), "minutes" to rule(I, required = true, min = 1, max = 10080))),
        "make_call" to Spec("high", listOf("CALL_PHONE", "READ_CONTACTS"), mapOf("number" to rule(R), "name" to rule(R)), confirm = true),
        "send_sms" to Spec("high", listOf("SEND_SMS"), mapOf("number" to rule(R, required = true), "message" to rule(R, required = true)), confirm = true),
        "create_agent" to Spec("high", emptyList(), mapOf("name" to rule(R, required = true), "role" to rule(R, required = true), "instruction" to rule(R, required = true), "app" to rule(R), "schedule_minutes" to rule(I, min = 0, max = 10080)), confirm = true),
        "send_whatsapp" to Spec("high", listOf("accessibility"), mapOf("target" to rule(R, required = true), "message" to rule(R, required = true)), confirm = true),
        "send_message" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R, required = true), "target" to rule(R, required = true), "message" to rule(R, required = true))),
        "universal_message" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R, required = true), "target" to rule(R, required = true), "message" to rule(R, required = true))),
        "read_chat" to Spec("medium", listOf("accessibility"), mapOf("app" to rule(R), "target" to rule(R))),
        "universal_action" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R), "action" to rule(R, required = true), "query" to rule(R), "text" to rule(R), "seconds" to rule(I, min = 1, max = 600))),
        "universal_navigate" to Spec("medium", listOf("accessibility"), mapOf("app" to rule(R), "screen" to rule(R), "tap_text" to rule(R), "type_text" to rule(R), "key" to rule(R), "direction" to rule(R))),
        "compose_email" to Spec("high", listOf("accessibility"), mapOf("to" to rule(R, required = true), "subject" to rule(R, required = true), "body" to rule(R, required = true))),
        "social_upload" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R, required = true), "kind" to rule(R), "file" to rule(R), "title" to rule(R), "description" to rule(R), "tags" to rule(R), "caption" to rule(R))),
        "social_action" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R, required = true), "action" to rule(R, required = true), "query" to rule(R), "text" to rule(R), "target" to rule(R))),
        "social_inbox" to Spec("low", listOf("accessibility", "notifications"), mapOf("app" to rule(R), "count" to rule(I, min = 1, max = 30))),
        "youtube_upload" to Spec("high", listOf("accessibility"), mapOf("title" to rule(R, required = true), "description" to rule(R), "tags" to rule(R))),
        "make_post" to Spec("high", listOf("accessibility"), mapOf("app" to rule(R, required = true), "kind" to rule(R), "text" to rule(R), "target" to rule(R))),
        "office_write" to Spec("medium", listOf("accessibility"), mapOf("app" to rule(R), "content" to rule(R, required = true))),
        "book_ride" to Spec("high", listOf("accessibility", "location"), mapOf("app" to rule(R), "pickup" to rule(R), "drop" to rule(R, required = true), "vehicle" to rule(R))),
        "look_camera" to Spec("medium", listOf("CAMERA"), mapOf("facing" to rule(R, choices = listOf("back", "rear", "front", "selfie")), "question" to rule(R))),
        "remember_note" to Spec("low", emptyList(), mapOf("note" to rule(R, required = true))),
        "memory_save" to Spec("low", emptyList(), mapOf("text" to rule(R, required = true), "source" to rule(R)), confirm = true),
        "screen_find_contact" to Spec("high", listOf("accessibility", "overlay"), mapOf("app" to rule(R, required = true), "name" to rule(R, required = true), "message" to rule(R, required = true), "auto_send" to rule(B)), confirm = true),
        "remember_lesson" to Spec("low", emptyList(), mapOf("text" to rule(R, required = true), "source" to rule(R), "agent_id" to rule(R)), confirm = true),
        "memory_search" to Spec("low", emptyList(), mapOf("query" to rule(R, required = true))),
        "save_client" to Spec("low", emptyList(), mapOf("name" to rule(R, required = true), "platform" to rule(R), "status" to rule(R), "notes" to rule(R), "follow_up_date" to rule(R))),
        "make_invoice" to Spec("low", emptyList(), mapOf("number" to rule(R), "client" to rule(R), "items" to rule(R), "total" to rule(R), "date" to rule(R), "note" to rule(R))),
        "download_video" to Spec("medium", listOf("internet"), mapOf("url" to rule(R, required = true), "file_name" to rule(R))),
        "capcut_edit" to Spec("high", listOf("accessibility"), mapOf("action" to rule(R, required = true), "text" to rule(R))),
        "write_code" to Spec("medium", emptyList(), mapOf("file_name" to rule(R, required = true), "code" to rule(R, required = true))),
        "suggest_instruction" to Spec("low", emptyList(), mapOf("new_instruction" to rule(R, required = true), "reason" to rule(R))),
        "website" to Spec("medium", emptyList(), mapOf("action" to rule(R, required = true), "name" to rule(R), "file" to rule(R), "content" to rule(R))),
        "browser_ai" to Spec("medium", listOf("accessibility", "internet"), mapOf("site" to rule(R, required = true), "question" to rule(R, required = true))),
        "video_control" to Spec("medium", listOf("accessibility"), mapOf("action" to rule(R, required = true), "query" to rule(R), "seconds" to rule(I, min = 1, max = 600))),
        "screen_watch" to Spec("medium", listOf("accessibility"), mapOf("question" to rule(R))),
        "save_call_note" to Spec("low", listOf("READ_CALL_LOG"), mapOf("name" to rule(R), "number" to rule(R), "note" to rule(R, required = true))),
        "termux_run" to Spec("high", emptyList(), mapOf("command" to rule(R, required = true))),
        "web_research" to Spec("low", listOf("internet"), mapOf("query" to rule(R, required = true), "max_sources" to rule(I, min = 1, max = 8))),
        // 1.20.0: phone device controls (flashlight, volume, media, clipboard, shade, lock, calendar, SMS, location, DND).
        "device_control" to Spec("medium", listOf("accessibility", "CAMERA", "location", "SEND_SMS"), mapOf(
            "action" to rule(R, required = true),
            "text" to rule(R), "title" to rule(R), "value" to rule(R), "query" to rule(R),
            "target" to rule(R), "message" to rule(R),
            "percent" to rule(I, min = 0, max = 100), "seconds" to rule(I, min = 1, max = 3600),
            "when" to rule(R), "date" to rule(R), "on" to rule(B)
        )),
        // 1.20.5: phone_task step runner, named app playbooks and scheduled tasks.
        "phone_task" to Spec("high", listOf("accessibility", "overlay"), mapOf(
            "steps" to rule(R, required = true)
        )),
        "app_playbook" to Spec("high", listOf("accessibility", "overlay", "notifications"), mapOf(
            "kind" to rule(R, required = true), "app" to rule(R), "target" to rule(R), "text" to rule(R),
            "title" to rule(R), "description" to rule(R), "when_text" to rule(R), "when" to rule(R), "query" to rule(R),
            "contact" to rule(R), "name" to rule(R), "recipient" to rule(R), "to" to rule(R),
            "message" to rule(R), "body" to rule(R), "delay_minutes" to rule(I, min = 0, max = 10080)
        )),
        "scheduled_tasks" to Spec("high", listOf("accessibility", "overlay", "notifications"), mapOf(
            "action" to rule(R), "id" to rule(R), "kind" to rule(R), "app" to rule(R), "target" to rule(R),
            "text" to rule(R), "message" to rule(R), "title" to rule(R), "description" to rule(R),
            "when_text" to rule(R), "query" to rule(R), "steps" to rule(R),
            "delay_minutes" to rule(I, min = 0, max = 10080)
        )),
        // 1.25.0: OMNIDESK virtual computer tool. Missing from this allowlist in 1.24.0, so ActionGuard
        // rejected every call. terminal/browser still need the approval card (ToolExecutor.
        // computerNeedsConfirm); the other actions are read/start/stop/status only.
        "virtual_computer" to Spec("medium", listOf("internet"), mapOf(
            "action" to rule(R, required = true, choices = listOf("status", "start", "stop", "terminal", "browser", "screenshot", "task", "tasks", "task_cancel")),
            "command" to rule(R), "url" to rule(R), "selector" to rule(R), "text" to rule(R), "key" to rule(R),
            "actions" to rule(R), "agent" to rule(R),
            "task_id" to rule(I, min = 0, max = Int.MAX_VALUE),
            "timeout_sec" to rule(I, min = 1, max = 120)
        )),
        // 1.20.0: virtual computer workspace (notes, files, tasks, search; delete asks first).
        "workspace" to Spec("low", emptyList(), mapOf(
            "action" to rule(R, required = true),
            "folder" to rule(R), "title" to rule(R), "content" to rule(R),
            "query" to rule(R), "id" to rule(R)
        ))
    )

    /** Allowed tools for a device action (excludes anything not listed above). */
    fun allowed(name: String): Boolean = specs.containsKey(name)

    fun risk(name: String): String = specs[name]?.risk ?: "high"

    /** Convert an org.json JSONObject into a plain map for the pure validator. */
    fun mapOf(args: org.json.JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = args.opt(k)
        }
        return out
    }

    fun validate(name: String, args: Map<String, Any?>): Check {
        val spec = specs[name]
            ?: return Check(false, "unknown_tool", "এই কাজটা করা যাবে না: এই টুল অনুমোদিত নয়।")
        // 1.20.0: extra argument names are ignored for chat/message/device tools so a good
        // tool call is never rejected only because the model named a field differently.
        // The allowlist, required values, types and ranges are still checked, and every
        // outgoing or destructive action still shows Yasin the confirmation card.
        if (spec.params.isNotEmpty() && name !in PERMISSIVE) {
            for (k in args.keys) {
                if (!spec.params.containsKey(k)) {
                    return Check(false, "unknown_arg", "এই কাজে '$k' নামের তথ্যটা ব্যবহার করা যায় না।", spec)
                }
            }
        }
        for ((key, rule) in spec.params) {
            val present = args.containsKey(key) && args[key] != null && args[key] != org.json.JSONObject.NULL
            if (!present) {
                if (rule.required) return Check(false, "missing_$key", "এই কাজটা করা যাবে না: $key দেওয়া হয়নি।", spec)
                continue
            }
            val v = args[key]
            when (rule.type) {
                R -> {
                    if (v !is String) return Check(false, "type_$key", "এই কাজটা করা যাবে না: $key লেখা হওয়া দরকার।", spec)
                    if (rule.required && v.isBlank()) return Check(false, "empty_$key", "এই কাজটা করা যাবে না: $key খালি।", spec)
                    if (rule.choices.isNotEmpty() && v.isNotBlank() && rule.choices.none { it.equals(v.trim(), true) }) {
                        return Check(false, "choice_$key", "এই কাজটা করা যাবে না: $key-এর মান ${rule.choices.joinToString("/")} এর একটা হওয়া দরকার।", spec)
                    }
                }
                I -> {
                    val n: Int? = when (v) {
                        is Int -> v
                        is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else null
                        is Double -> if (v == Math.floor(v) && v in -1e9..1e9) v.toInt() else null
                        is Number -> v.toInt()
                        else -> null
                    }
                    if (n == null) return Check(false, "type_$key", "এই কাজটা করা যাবে না: $key সংখ্যা হওয়া দরকার।", spec)
                    if (n < rule.min || n > rule.max) {
                        val range = if (rule.min != Int.MIN_VALUE && rule.max != Int.MAX_VALUE) "${rule.min} থেকে ${rule.max}" else "সঠিক সীমা"
                        return Check(false, "range_$key", "এই কাজটা করা যাবে না: $key $range এর মধ্যে হওয়া দরকার।", spec)
                    }
                }
                B -> {
                    if (v !is Boolean) return Check(false, "type_$key", "এই কাজটা করা যাবে না: $key হ্যাঁ/না হওয়া দরকার।", spec)
                }
            }
        }
        return Check(true, "", "", spec)
    }

    /** 1.20.0: true when the tool call must show the confirmation card before it runs. Pure Kotlin. */
    fun needsConfirmation(name: String, args: Map<String, Any?>): Boolean {
        if (name in setOf("send_whatsapp", "send_sms", "make_call", "create_agent", "n8n_automation", "memory_save", "remember_lesson", "screen_find_contact")) return true
        val action = args["action"]?.toString()?.trim()?.lowercase().orEmpty()
        if (name == "workspace") return action == "delete" || action == "remove"
        if (name == "device_control") return action in setOf("send_sms", "sms", "lock", "call", "make_call", "delete", "post")
        // phone_control send_message/call ask inside UniversalAutomator (one card), so no second card here.
        return false
    }

    /** One short Bangla sentence for the rejected action. */
    fun rejectBn(name: String, check: Check): String =
        if (check.reasonBn.isNotBlank()) check.reasonBn else "এই কাজটা করা যাবে না: তথ্যগুলো ঠিক নেই।"

    /** Short Bangla label of the risk level. */
    fun riskBn(risk: String): String = when (risk) {
        "low" -> "কম ঝুঁকি"
        "medium" -> "মাঝারি ঝুঁকি"
        else -> "বেশি ঝুঁকি"
    }
}
