package com.yasin.assistant.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import com.yasin.assistant.service.AssistantAccessibilityService
import kotlinx.coroutines.delay

/**
 * One all-in-one phone controller. Works in ANY app through the accessibility service:
 * open app, read screen, tap, type, scroll, search, navigate, back/home/recents, open URL,
 * play/like/comment/subscribe/follow/share/save, send message, change brightness, read chats.
 * Fast: the accessibility tree is cached and every step waits for the exact node instead of
 * sleeping. Nothing is sent without approval, except an explicit "send this message" command
 * (autoSend = true) or an assigned auto-reply agent.
 */
class UniversalAutomator(
    private val context: Context,
    private val ask: suspend (String, String) -> Boolean
) {

    private data class AppHint(
        val label: String,
        val packages: List<String>,
        val inbox: List<String> = emptyList(),
        val inboxIds: List<String> = emptyList(),
        val search: List<String> = emptyList(),
        val searchIds: List<String> = emptyList(),
        val inputIds: List<String> = emptyList(),
        val send: List<String> = emptyList(),
        val sendIds: List<String> = emptyList()
    )

    companion object {
        private val SEND_WORDS = listOf("Send", "পাঠান", "Enviar", "Senden", "Envoyer", "SEND", "Send message", "Post", "পোস্ট")
        private val SEARCH_WORDS = listOf("Search", "খুঁজুন", "Search messages", "Search chats", "Search people", "Search Messenger", "Suche", "Rechercher")
        private val INPUT_HINTS = listOf("Message", "message", "Write a message", "Type a message", "Send a message", "Aa", "Start a chat", "Message...", "Write message", "Type a message...", "বার্তা", "মেসেজ")
        private val SEND_DESC_WORDS = listOf("send", "send message", "send now", "পাঠান", "arrow", "paper plane", "paperplane", "send arrow", "submit")
        /** Never open these rows by mistake when sending a message. */
        private val BLOCKED_CHAT_ROWS = listOf("meta ai", "metaai", "ai chat", "aether")

        /** 1.19.11: extra search-bar ids seen in current WhatsApp / Telegram / imo layouts. */
        private val EXTRA_SEARCH_IDS = listOf("my_search_bar", "search_input", "search_src_text", "menuitem_search")

        /** Extra package names for OEM and system apps that must always be found. */
        val SYSTEM_ALIASES: Map<String, List<String>> = mapOf(
            "imanager" to listOf("com.vivo.abe", "com.iqoo.secure", "com.vivo.appstore", "com.vivo.imanager"),
            "i manager" to listOf("com.vivo.abe", "com.iqoo.secure", "com.vivo.imanager"),
            "phone manager" to listOf("com.iqoo.secure", "com.vivo.abe", "com.vivo.imanager", "com.coloros.safecenter", "com.miui.securitycenter"),
            "imo" to listOf("com.imo.android.imoim", "com.imo.android.imoimlite", "com.imo.android.imo"),
            "imo chat" to listOf("com.imo.android.imoim"),
            "pathao" to listOf("com.pathao.user", "com.pathao.driver", "com.pathao.riders", "com.pathao"),
            "pathao rider" to listOf("com.pathao.driver", "com.pathao.riders", "com.pathao.user"),
            "messages" to listOf("com.google.android.apps.messaging", "com.android.mms", "com.vivo.messaging", "com.samsung.android.messaging"),
            "phone" to listOf("com.android.dialer", "com.google.android.dialer", "com.vivo.dialer"),
            "files" to listOf("com.google.android.documentsui", "com.android.documentsui", "com.vivo.filemanager"),
            "gallery" to listOf("com.vivo.gallery", "com.google.android.apps.photos", "com.coloros.gallery3d"),
            "camera" to listOf("com.vivo.camera", "com.android.camera", "com.google.android.GoogleCamera"),
            "google" to listOf("com.google.android.googlequicksearchbox"),
            "play store" to listOf("com.android.vending"),
            "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
            "instagram" to listOf("com.instagram.android", "com.instagram.lite"),
            "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
            "youtube" to listOf("com.google.android.youtube", "com.google.android.apps.youtube.music"),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "messenger" to listOf("com.facebook.orca", "com.facebook.orca.extra.producer"),
            "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus"),
            "x" to listOf("com.twitter.android", "com.x.android"),
            "twitter" to listOf("com.twitter.android", "com.x.android"),
            "linkedin" to listOf("com.linkedin.android"),
            "gmail" to listOf("com.google.android.gm"),
            "chrome" to listOf("com.android.chrome"),
            "capcut" to listOf("com.lemon.lvoverseas", "com.lemon.lv"),
            "settings" to listOf("com.android.settings")
        )

        private val HINTS: List<AppHint> = listOf(
            AppHint(
                "TikTok", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
                inbox = listOf("Inbox", "Messages", "Direct messages", "Chats", "বার্তা", "মেসেজ", "ইনবক্স"),
                inboxIds = listOf("inbox", "messages", "top_tab_inbox", "tv_inbox", "bottom_tab_inbox"),
                search = SEARCH_WORDS + listOf("Search TikTok", "Search people"),
                searchIds = listOf("search", "search_btn", "search_icon", "et_search", "search_title"),
                inputIds = listOf("message", "msg", "input", "edit", "message_input", "chat_input", "et_message"),
                send = SEND_WORDS,
                sendIds = listOf("send", "btn_send", "send_btn", "send_button", "im_send", "sendMsg", "iv_send")
            ),
            AppHint(
                "X", listOf("com.twitter.android", "com.x.android"),
                inbox = listOf("Messages", "Chat", "Direct messages", "Inbox", "মেসেজ"),
                inboxIds = listOf("messages", "chats", "dm", "inbox"),
                search = SEARCH_WORDS + listOf("Search X", "Search people"),
                searchIds = listOf("search", "search_toolbar", "search_box", "search_input"),
                inputIds = listOf("message", "msg", "edit", "input", "composer", "dm_input", "message_composer"),
                send = SEND_WORDS + listOf("Send "),
                sendIds = listOf("send", "dm_send", "send_button", "composer_send", "btn_send")
            ),
            AppHint(
                "Instagram", listOf("com.instagram.android", "com.instagram.lite"),
                inbox = listOf("Direct", "Messages", "Inbox", "Direct messages", "ডাইরেক্ট", "মেসেজ"),
                inboxIds = listOf("direct_inbox", "inbox", "direct", "messages"),
                search = listOf("Search", "খুঁজুন", "Search people", "Search messages", "New message", "Create", "নতুন মেসেজ"),
                searchIds = listOf("search", "search_edit_text", "search_box", "recipient_search", "new_message", "direct_search"),
                inputIds = listOf("message", "msg", "input", "edit", "message_input", "direct_message", "row_thread_composer_edittext"),
                send = SEND_WORDS + listOf("Send message"),
                sendIds = listOf("send", "send_button", "btn_send", "direct_send", "row_thread_composer_button_send")
            ),
            AppHint(
                "Messenger", listOf("com.facebook.orca"),
                inbox = listOf("Chats", "Messages", "Inbox", "মেসেজ"),
                inboxIds = listOf("inbox", "chats", "tab_chats", "messages"),
                search = listOf("Search", "খুঁজুন", "Search Messenger", "Search people"),
                searchIds = listOf("search", "search_box", "search_edit_text", "search_bar", "search_edit"),
                inputIds = listOf("message", "msg", "edit", "input", "composer", "message_edit_text", "edit_text"),
                send = SEND_WORDS,
                sendIds = listOf("send", "send_button", "btn_send", "composer_send", "send_button_container")
            ),
            AppHint(
                "imo", listOf("com.imo.android.imoim", "com.imo.android.imoimlite", "com.imo.android.imo"),
                inbox = listOf("Chats", "Messages", "Chat", "মেসেজ", "বার্তা"),
                inboxIds = listOf("chats", "tab_chats", "messages", "im_tab_chat"),
                search = listOf("Search", "খুঁজুন", "Search chats", "Search people"),
                searchIds = listOf("search", "search_box", "search_edit_text", "search_bar", "menu_search", "searchEditText"),
                inputIds = listOf("message", "msg", "input", "edit", "chat_input", "edit_text", "msg_input", "composer"),
                send = SEND_WORDS,
                sendIds = listOf("send", "btn_send", "send_btn", "send_button", "btnSend", "iv_send", "sendButton", "send_msg")
            ),
            AppHint(
                "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b"),
                inbox = listOf("Chats", "New chat", "Search", "খুঁজুন"),
                inboxIds = listOf("menuitem_search", "search", "chats"),
                search = listOf("Search", "খুঁজুন"),
                searchIds = listOf("menuitem_search", "search", "search_edit_text", "search_bar", "search_text"),
                inputIds = listOf("entry", "message", "msg", "input", "edit", "composer"),
                send = SEND_WORDS,
                sendIds = listOf("send", "send_button", "btn_send", "send_msg")
            ),
            AppHint(
                "LinkedIn", listOf("com.linkedin.android"),
                inbox = listOf("Messaging", "Messages", "Inbox", "Chats", "মেসেজ"),
                inboxIds = listOf("messaging", "m_messaging", "messages", "inbox", "messaging_tab"),
                search = SEARCH_WORDS + listOf("Search messages", "Search people"),
                searchIds = listOf("search", "search_bar", "search_box", "messaging_search", "search_edit_text", "search_input"),
                inputIds = listOf("message", "msg", "input", "edit", "message_input", "composer", "type_message", "edit_text"),
                send = SEND_WORDS,
                sendIds = listOf("send", "send_button", "btn_send", "send_message", "composer_send")
            ),
            AppHint(
                "Telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus"),
                inbox = listOf("Chats", "Search"),
                inboxIds = listOf("search", "menu_search", "chats", "search_bar"),
                search = listOf("Search", "খুঁজুন"),
                searchIds = listOf("search", "menu_search", "search_bar", "search_box"),
                inputIds = listOf("message", "msg", "input", "edit", "message_field", "chat_message_field", "composer"),
                send = SEND_WORDS,
                sendIds = listOf("send", "send_button", "btn_send", "send_msg")
            ),
            AppHint(
                "SMS", listOf("com.google.android.apps.messaging", "com.android.mms", "com.vivo.messaging", "com.samsung.android.messaging"),
                inbox = listOf("Start chat", "New conversation", "Chat", "নতুন"),
                inboxIds = listOf("start_chat", "new_conversation", "fab", "compose"),
                search = SEARCH_WORDS,
                searchIds = listOf("search", "search_btn", "menu_search"),
                inputIds = listOf("compose_message_text", "message", "msg", "input", "edit", "embedded_text_editor"),
                send = SEND_WORDS + listOf("Send SMS", "এসএমএস পাঠান"),
                sendIds = listOf("send_message_button", "send", "send_button", "sms_send")
            )
        )

        private val GENERIC = AppHint("App", emptyList(), search = SEARCH_WORDS, send = SEND_WORDS)

        private fun hintFor(appIn: String): AppHint {
            val a = appIn.trim().lowercase()
            return HINTS.firstOrNull { h ->
                h.packages.any { it.equals(a, true) || it.lowercase().endsWith("." + a.trimStart('.')) } ||
                    h.label.lowercase() == a || a.contains(h.label.lowercase()) ||
                    (h.label == "X" && (a == "twitter" || a == "x (twitter)" || a == "x dm"))
            } ?: GENERIC
        }
    }

    private fun nodeText(n: AccessibilityNodeInfo): String =
        try { (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).lowercase() } catch (e: Throwable) { "" }

    private fun nodeHint(n: AccessibilityNodeInfo): String =
        try {
            (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty() + " " +
                n.hintText?.toString().orEmpty() + " " + n.viewIdResourceName.orEmpty() + " " + n.className?.toString().orEmpty()).lowercase()
        } catch (e: Throwable) { "" }

    private fun isEditable(n: AccessibilityNodeInfo): Boolean =
        try {
            n.isEditable || n.className?.toString().orEmpty().contains("EditText") || n.className?.toString().orEmpty().contains("TextField")
        } catch (e: Throwable) { false }

    private fun visible(nodes: List<AccessibilityNodeInfo>): List<AccessibilityNodeInfo> =
        nodes.filter { try { it.isVisibleToUser } catch (e: Throwable) { false } }

    private fun findWord(svc: AssistantAccessibilityService, words: List<String>, excluded: List<String> = emptyList()): AccessibilityNodeInfo? {
        val nodes = visible(svc.allNodes())
        for (w in words) {
            val q = w.lowercase()
            val hit = nodes.firstOrNull { n ->
                try {
                    !isEditable(n) && nodeText(n).contains(q) && excluded.none { nodeText(n).contains(it.lowercase()) }
                } catch (e: Throwable) { false }
            }
            if (hit != null) return hit
        }
        return null
    }

    private fun findId(svc: AssistantAccessibilityService, ids: List<String>): AccessibilityNodeInfo? {
        if (ids.isEmpty()) return null
        val nodes = visible(svc.allNodes())
        for (id in ids) {
            val q = id.lowercase()
            val hit = nodes.firstOrNull { n ->
                val rid = try { n.viewIdResourceName.orEmpty().lowercase() } catch (e: Throwable) { "" }
                rid.isNotEmpty() && (rid.endsWith(":id/$q") || rid.endsWith("/$q") || rid.contains(q))
            }
            if (hit != null) return hit
        }
        return null
    }

    private fun textFields(svc: AssistantAccessibilityService): List<AccessibilityNodeInfo> =
        visible(svc.allNodes()).filter {
            try { isEditable(it) && !it.isPassword } catch (e: Throwable) { false }
        }

    private fun isSearchField(n: AccessibilityNodeInfo): Boolean =
        try {
            com.yasin.assistant.util.SearchField.isSearchField(
                n.hintText?.toString(), n.contentDescription?.toString(), n.viewIdResourceName, n.text?.toString()
            )
        } catch (e: Throwable) { false }

    /** Self-healing: when the fixed rules miss the search button, try the learned one, then ask the AI. */
    private suspend fun healSearch(s: AssistantAccessibilityService, hint: AppHint): AccessibilityNodeInfo? {
        val store = context.getSharedPreferences("aether_heal", Context.MODE_PRIVATE)
        val key = "search_" + hint.label
        val risky = Regex("call|send|pay|delete|video|voice|কল|পাঠা|মুছ", RegexOption.IGNORE_CASE)
        fun rid(n: AccessibilityNodeInfo) = n.viewIdResourceName.orEmpty()
        fun desc(n: AccessibilityNodeInfo) = n.contentDescription?.toString().orEmpty().take(30)
        return try {
            s.refresh()
            // Only ids, short button descriptions and class names are sent, never message text.
            val nodes = visible(s.allNodes())
                .filter { it.isClickable && it.packageName?.toString() != context.packageName }
                .filter { !risky.containsMatchIn(rid(it) + " " + desc(it)) }
                .take(40)
            if (nodes.isEmpty()) return null
            var pick = nodes.firstOrNull { rid(it).isNotEmpty() && rid(it) == store.getString(key, null) }
            if (pick == null) {
                val list = nodes.mapIndexed { i, n -> "$i: ${rid(n)} | ${desc(n)} | ${n.className}" }.joinToString("\n")
                val messages = org.json.JSONArray().put(
                    org.json.JSONObject().put("role", "user").put(
                        "content",
                        "Which item opens SEARCH in ${hint.label}? Reply with its number only, or -1.\n$list"
                    )
                )
                val reply = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.yasin.assistant.net.AiRouter.chat(com.yasin.assistant.data.Prefs(context), messages, org.json.JSONArray())
                }
                pick = reply.content.trim().toIntOrNull()?.let { nodes.getOrNull(it) }
            }
            val button = pick ?: return null
            val id = rid(button)
            if (!s.click(button)) return null
            val field = pollValue(2000) { s.refresh(); searchBox(s, hint)?.takeIf { isSearchField(it) } }
            // Remember only what really opened a search field; forget what did not.
            if (field != null && id.isNotEmpty()) store.edit().putString(key, id).apply()
            if (field == null) store.edit().remove(key).apply()
            field
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AETHER_HEAL", "heal failed: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun messageBox(svc: AssistantAccessibilityService, hint: AppHint): AccessibilityNodeInfo? {
        val fields = textFields(svc).filterNot { isSearchField(it) }
        if (fields.isEmpty()) return null
        val byId = fields.lastOrNull { n ->
            val rid = try { n.viewIdResourceName.orEmpty().lowercase() } catch (e: Throwable) { "" }
            hint.inputIds.any { rid.contains(it.lowercase()) }
        }
        if (byId != null) return byId
        val byHint = fields.lastOrNull { n ->
            val h = nodeHint(n)
            INPUT_HINTS.any { h.contains(it.lowercase()) }
        }
        return byHint ?: fields.last()
    }

    /** Search box: a text field that is not the bottom message box. */
    private fun searchBox(svc: AssistantAccessibilityService, hint: AppHint, exclude: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
        textFields(svc).firstOrNull { it !== exclude && isSearchField(it) }?.let { return it }
        // 1.16.1: never pick the chat message box as the search box (a call/message task must not type into it).
        val mb = messageBox(svc, hint)
        val fields = textFields(svc).filter { it !== exclude && it !== mb }
        if (fields.isEmpty()) return null
        val byHint = fields.firstOrNull { n ->
            val h = nodeHint(n)
            h.contains("search") || h.contains("খুঁজ") || hint.search.any { it.length > 3 && h.contains(it.lowercase()) }
        } ?: fields.firstOrNull { n ->
            val rid = try { n.viewIdResourceName.orEmpty().lowercase() } catch (e: Throwable) { "" }
            hint.searchIds.any { rid.contains(it.lowercase()) }
        }
        if (byHint != null) return byHint
        return fields.firstOrNull { it !== messageBox(svc, hint) } ?: fields.first()
    }

    /** 1.19.3: the Screen: line in errors is the FULL text dump (no take()), so the failed step can be seen. */
    private fun briefScreen(svc: AssistantAccessibilityService): String =
        svc.readScreen().replace("\n", " | ")

    private fun accMissing(svc: AssistantAccessibilityService?): String? {
        if (svc != null) return null
        // 1.19.6: real readiness (connected / enabled-but-connecting / off), bounded retries, logged tries.
        val (live, dec) = com.yasin.assistant.util.ensureAccessibility(context, "automator")
        if (live != null) return null
        val reason = com.yasin.assistant.util.AccessibilityReadiness.reasonEn(dec.probe, dec.tries, dec.waitedMs)
        if (dec.state == com.yasin.assistant.util.AccessibilityReadiness.OFF) {
            return "Error: the accessibility service is off. " + com.yasin.assistant.util.AccessibilityReadiness.reasonBn(dec.probe, dec.tries, dec.waitedMs)
        }
        return "Error: $reason. AETHER will try again by itself; do not ask Yasin to toggle anything."
    }

    /** 1.20.6: Stop/Cancel switch. Every loop and step checks this before it acts. */
    private fun stopped(): Boolean = com.yasin.assistant.util.RunControl.isStopped()
    private fun stopLine(): String = com.yasin.assistant.util.RunControl.stoppedResult()

    /** Find the real package for any app, including system and OEM apps (iManager, Phone Manager, imo). */
    fun resolvePackage(appIn: String): String? {
        val pm = context.packageManager
        val raw = appIn.trim()
        if (raw.isEmpty()) return null
        val low = raw.lowercase()
        fun launchable(p: String): Boolean = try { pm.getLaunchIntentForPackage(p) != null } catch (e: Exception) { false }
        fun exists(p: String): Boolean = try { pm.getApplicationInfo(p, 0); true } catch (e: Exception) { false }
        // 1. Hint packages.
        for (p in hintFor(raw).packages) if (launchable(p)) return p
        // 2. System aliases (imo, iManager / Phone Manager, Pathao...).
        val aliasKey = SYSTEM_ALIASES.keys.firstOrNull { low == it || low == "$it app" || low.contains(it) }
        if (aliasKey != null) for (p in SYSTEM_ALIASES[aliasKey].orEmpty()) if (launchable(p)) return p
        // 3. Typed package name.
        if (raw.contains(".")) {
            if (launchable(raw)) return raw
            if (exists(raw)) {
                // no launcher: find another app in the same family
                val prefix = raw.substringBeforeLast('.')
                try {
                    @Suppress("DEPRECATION")
                    val all = pm.getInstalledApplications(0)
                    all.firstOrNull { it.packageName.startsWith(prefix) && launchable(it.packageName) }?.let { return it.packageName }
                } catch (e: Exception) {}
            }
        }
        // 4. Launcher labels and package names.
        try {
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            val apps = pm.queryIntentActivities(main, 0)
            val exact = apps.firstOrNull { it.loadLabel(pm).toString().equals(raw, true) }
            val partial = exact
                ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(raw, true) }
                ?: apps.firstOrNull { it.activityInfo.packageName.contains(low, true) }
                ?: apps.firstOrNull { low.length > 3 && it.loadLabel(pm).toString().lowercase().replace(" ", "").contains(low.replace(" ", "")) }
            if (partial != null) return partial.activityInfo.packageName
        } catch (e: Exception) {}
        // 5. All installed apps (system apps without a launcher icon too).
        try {
            @Suppress("DEPRECATION")
            val all = pm.getInstalledApplications(0)
            val hit = all.firstOrNull {
                pm.getApplicationLabel(it).toString().equals(raw, true) ||
                    pm.getApplicationLabel(it).toString().contains(raw, true) ||
                    it.packageName.contains(low, true)
            }
            if (hit != null) {
                if (launchable(hit.packageName)) return hit.packageName
                try {
                    val i = pm.getLaunchIntentForPackage(hit.packageName)
                    if (i != null) return hit.packageName
                } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
        return null
    }

    private fun labelOf(pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    /** Open any app and wait until it is really in front. Returns null on success or an error line. */
    fun openAppSync(appIn: String): String? {
        val raw = appIn.trim()
        if (raw.isEmpty()) return "Error: app name is empty."
        val pkg = resolvePackage(raw)
            ?: return "Error: '$raw' was not found in the installed app list on this phone."
        if (ToolExecutor.isBlockedPackage(pkg)) return "Blocked: for safety, AETHER cannot use banking or payment apps."
        val launch = try { context.packageManager.getLaunchIntentForPackage(pkg) } catch (e: Exception) { null }
            ?: return "Error: '${labelOf(pkg)}' is installed but has no open screen."
        if (pkg == "com.android.settings") {
            // Settings has no launcher intent on some phones; open the main settings intent.
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(launch)
            null
        } catch (e: Exception) {
            "Error: could not open ${labelOf(pkg)} (${e.javaClass.simpleName})."
        }
    }

    private suspend fun openAndWait(hint: AppHint, appIn: String): String? {
        val pkg = resolvePackage(appIn)
        if (pkg != null && hint.packages.none { it == pkg }) {
            val h2 = HINTS.firstOrNull { it.packages.contains(pkg) }
            if (h2 != null) return openAndWait(h2, appIn)
        }
        val err = openAppSync(appIn)
        if (err != null) return err
        if (pkg == null) return null
        // Wait until the app is really in front (max 3.5 s) instead of a fixed sleep.
        val svc = AssistantAccessibilityService.instance
        if (svc != null) {
            val end = System.currentTimeMillis() + 3500
            while (System.currentTimeMillis() < end) {
                if (svc.currentPackage() == pkg) break
                delay(80)
            }
            delay(120)
        } else {
            delay(1200)
        }
        return null
    }

    /** 1.18 adaptive polling: check every ~80 ms up to the step's bounded timeout. */
    private suspend fun pollUntil(step: String, check: () -> Boolean): Boolean {
        if (stopped()) return false
        val end = System.currentTimeMillis() + com.yasin.assistant.util.FlowPolicy.timeoutMs(step)
        while (System.currentTimeMillis() < end) {
            if (stopped()) return false
            if (check()) return true
            delay(com.yasin.assistant.util.FlowPolicy.POLL_MS)
        }
        return !stopped() && check()
    }

    /** 1.18 shared popup dismisser: update / rate / not now / ad close / cookie / skip / allow. */
    private suspend fun dismissPopups(svc: AssistantAccessibilityService) {
        try {
            val end = System.currentTimeMillis() + 900
            while (System.currentTimeMillis() < end) {
                svc.refresh()
                val hit = visible(svc.allNodes()).firstOrNull { n ->
                    try {
                        if (isEditable(n) || !n.isClickable) return@firstOrNull false
                        val t = n.text?.toString().orEmpty()
                        val d = n.contentDescription?.toString().orEmpty()
                        com.yasin.assistant.util.FlowPolicy.isPopupLabel(t) || com.yasin.assistant.util.FlowPolicy.isPopupLabel(d)
                    } catch (e: Throwable) { false }
                } ?: continue
                svc.click(hit)
                delay(com.yasin.assistant.util.FlowPolicy.POLL_MS)
            }
        } catch (e: Exception) {}
    }

    /** 1.18: clipboard paste path for Bangla, emoji and long text. Returns true only if the text landed. */
    private suspend fun pasteViaClipboard(svc: AssistantAccessibilityService, node: AccessibilityNodeInfo, text: String): Boolean {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("AETHER", text))
            svc.refresh()
            var f = messageBoxOrField(svc) ?: node
            svc.setText(f, "")
            delay(80)
            svc.refresh()
            f = messageBoxOrField(svc) ?: f
            try { f.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            try { f.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) } catch (e: Throwable) {}
            var paste: AccessibilityNodeInfo? = null
            val end = System.currentTimeMillis() + 900
            while (System.currentTimeMillis() < end && paste == null) {
                delay(com.yasin.assistant.util.FlowPolicy.POLL_MS)
                svc.refresh()
                paste = visible(svc.allNodes()).firstOrNull { n ->
                    try {
                        if (isEditable(n)) return@firstOrNull false
                        val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).lowercase()
                        t == "paste" || t == "পেস্ট" || t == "পেস্ট করুন" || t.contains("paste")
                    } catch (e: Throwable) { false }
                }
            }
            if (paste == null) return false
            svc.click(paste)
            // Wait until the full pasted text shows in the box.
            pollUntil("send") {
                svc.refresh()
                com.yasin.assistant.util.TextChunks.landed(text, messageBoxOrField(svc)?.text?.toString())
            }
            svc.refresh()
            com.yasin.assistant.util.TextChunks.landed(text, messageBoxOrField(svc)?.text?.toString())
        } catch (e: Exception) {
            false
        }
    }

    /** 1.20.1: select the whole field text (for cut/paste/replace routes). */
    private fun selectAllText(node: AccessibilityNodeInfo, extra: Int = 2) {
        try {
            val len = (node.text?.toString().orEmpty().length + extra).coerceAtLeast(8)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, android.os.Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
            })
        } catch (e: Throwable) {}
    }

    private fun clipboardSet(text: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("AETHER", text))
        } catch (e: Throwable) {}
    }

    private fun clipboardText(): String? = try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
    } catch (e: Throwable) { null }

    private fun findMenuLabel(svc: AssistantAccessibilityService, labels: List<String>): AccessibilityNodeInfo? =
        visible(svc.allNodes()).firstOrNull { n ->
            try {
                if (isEditable(n)) return@firstOrNull false
                val t = n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                labels.any { it.equals(t, true) || it.equals(d, true) }
            } catch (e: Throwable) { false }
        }

    /**
     * 1.20.1: ONE reliable clear helper for every app (message box, search box, YouTube search).
     * Routes in order: ACTION_SET_TEXT "" twice, select-all + cut, select-all + paste empty,
     * long-press menu Select all -> Cut. Returns true only when the field is really empty.
     */
    private suspend fun clearField(
        svc: AssistantAccessibilityService,
        pick: () -> AccessibilityNodeInfo?,
        routes: MutableList<String>
    ): Boolean {
        fun cur(): AccessibilityNodeInfo? = try { pick() } catch (e: Throwable) { null }
        fun txt(): String = try { cur()?.text?.toString().orEmpty() } catch (e: Throwable) { "" }
        if (txt().isBlank()) return true
        // 1. Set empty text on fresh nodes.
        if (routes.none { it == "set_text_empty" }) routes.add("set_text_empty")
        repeat(2) {
            val n = cur() ?: return@repeat
            try { n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            try { svc.setText(n, "") } catch (e: Throwable) {}
            delay(120)
            try { svc.refresh() } catch (e: Throwable) {}
            if (txt().isBlank()) return true
        }
        // 2. Select all + cut (old draft goes to the clipboard; saved clip is restored by the typer).
        if (routes.none { it == "select_all_cut" }) routes.add("select_all_cut")
        run {
            val n = cur() ?: return@run
            try { n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            selectAllText(n)
            delay(70)
            try { n.performAction(AccessibilityNodeInfo.ACTION_CUT) } catch (e: Throwable) {}
            delay(160)
            try { svc.refresh() } catch (e: Throwable) {}
            if (txt().isBlank()) return true
        }
        // 3. Select all + paste an empty clip (works where SET_TEXT is ignored).
        if (routes.none { it == "select_all_paste_empty" }) routes.add("select_all_paste_empty")
        run {
            val saved = clipboardText()
            clipboardSet("")
            val n = cur() ?: return@run
            try { n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            selectAllText(n)
            delay(60)
            try { n.performAction(AccessibilityNodeInfo.ACTION_PASTE) } catch (e: Throwable) {}
            delay(160)
            try { svc.refresh() } catch (e: Throwable) {}
            if (saved != null) clipboardSet(saved)
            if (txt().isBlank()) return true
        }
        // 4. Long-press menu: Select all, then Cut.
        if (routes.none { it == "menu_select_all_cut" }) routes.add("menu_select_all_cut")
        run {
            val n = cur() ?: return@run
            try { n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) } catch (e: Throwable) {}
            val sel = pollValue(900) {
                svc.refresh()
                findMenuLabel(svc, listOf("Select all", "Select All", "সব নির্বাচন", "সব সিলেক্ট করুন"))
            }
            if (sel != null) {
                svc.click(sel)
                delay(220)
                svc.refresh()
                val cut = pollValue(900) { svc.refresh(); findMenuLabel(svc, listOf("Cut", "কাট", "কেটে নিন")) }
                if (cut != null) {
                    svc.click(cut)
                    delay(200)
                    svc.refresh()
                }
            }
            if (txt().isBlank()) return true
        }
        return txt().isBlank()
    }

    /**
     * 1.20.1: ONE reliable typing helper used for every text field in every app.
     * It clears old text with [clearField], then tries: set whole text, select-all + set,
     * select-all + clipboard paste, chunked set. verify() decides success from the real field text.
     */
    private suspend fun robustType(
        svc: AssistantAccessibilityService,
        nodeIn: AccessibilityNodeInfo?,
        text: String,
        pick: () -> AccessibilityNodeInfo?,
        verify: (String) -> Boolean,
        routes: MutableList<String>,
        clearFirst: Boolean = true
    ): Boolean {
        fun now(): String = try { pick()?.text?.toString().orEmpty() } catch (e: Throwable) { "" }
        if (verify(now())) return true
        val savedClip = clipboardText()
        var node = nodeIn ?: pick()
        for (attempt in 0 until 3) {
            try { svc.refresh() } catch (e: Throwable) {}
            var cur = pick() ?: node ?: return false
            try { svc.tapNode(cur) } catch (e: Throwable) {}
            try { cur.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            delay(140)
            try { svc.refresh() } catch (e: Throwable) {}
            if (clearFirst) clearField(svc, pick, routes)
            cur = pick() ?: cur
            // A. Set the whole text in one action (replaces any leftover text).
            if (routes.none { it == "set_text" }) routes.add("set_text")
            try { svc.setText(cur, text) } catch (e: Throwable) {}
            delay(160)
            try { svc.refresh() } catch (e: Throwable) {}
            if (verify(now())) { if (savedClip != null) clipboardSet(savedClip); return true }
            // B. Select all, then set the whole text over the selection.
            if (routes.none { it == "select_all_set_text" }) routes.add("select_all_set_text")
            cur = pick() ?: cur
            try { cur.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            selectAllText(cur)
            delay(60)
            try { svc.setText(cur, text) } catch (e: Throwable) {}
            delay(160)
            try { svc.refresh() } catch (e: Throwable) {}
            if (verify(now())) { if (savedClip != null) clipboardSet(savedClip); return true }
            // C. Select all, then paste the text from the clipboard (Bangla/emoji and picky fields).
            if (routes.none { it == "clipboard_paste" }) routes.add("clipboard_paste")
            cur = pick() ?: cur
            clipboardSet(text)
            try { cur.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
            selectAllText(cur)
            delay(60)
            try { cur.performAction(AccessibilityNodeInfo.ACTION_PASTE) } catch (e: Throwable) {}
            delay(200)
            try { svc.refresh() } catch (e: Throwable) {}
            if (verify(now())) { if (savedClip != null) clipboardSet(savedClip); return true }
            // D. Chunked set for long text (some fields drop characters in a single set).
            if (text.length > 60) {
                if (routes.none { it == "chunks" }) routes.add("chunks")
                cur = pick() ?: cur
                try { svc.setText(cur, "") } catch (e: Throwable) {}
                delay(60)
                val built = StringBuilder()
                for (c in com.yasin.assistant.util.TextChunks.split(text)) {
                    built.append(c)
                    try { svc.refresh() } catch (e: Throwable) {}
                    val f = pick() ?: cur
                    try { svc.setText(f, built.toString()) } catch (e: Throwable) {}
                    delay(80)
                }
                try { svc.refresh() } catch (e: Throwable) {}
                if (verify(now())) { if (savedClip != null) clipboardSet(savedClip); return true }
            }
            node = pick() ?: node
            delay(200)
        }
        if (savedClip != null) clipboardSet(savedClip)
        return verify(now())
    }

    /**
     * 1.18: focus a field with a real tap and type the text reliably (now through the 1.20.1 helper).
     */
    private suspend fun typeFast(svc: AssistantAccessibilityService, nodeIn: AccessibilityNodeInfo, text: String): Boolean =
        robustType(
            svc, nodeIn, text,
            pick = { messageBoxOrField(svc) },
            verify = { com.yasin.assistant.util.TextChunks.landed(text, it) },
            routes = ArrayList()
        )

    private fun messageBoxOrField(svc: AssistantAccessibilityService): AccessibilityNodeInfo? =
        textFields(svc).lastOrNull { it.isFocused } ?: textFields(svc).lastOrNull()

    /** 1.20.0: the search box text as currently shown on screen (search field or focused field). */
    private fun searchTextNow(svc: AssistantAccessibilityService, hint: AppHint): String {
        return try {
            searchBox(svc, hint)?.text?.toString()
                ?: textFields(svc).firstOrNull { it.isFocused }?.text?.toString()
                ?: ""
        } catch (e: Throwable) { "" }
    }

    /**
     * 1.20.0/1.20.1: type into the real search box and verify the text landed.
     * Uses the shared robustType helper: clear (many routes), tap+focus, set text, select-all + set,
     * clipboard paste, chunked set; re-finds the field after a new window appears.
     */
    private suspend fun typeIntoSearchBox(svc: AssistantAccessibilityService, hint: AppHint, nodeIn: AccessibilityNodeInfo, text: String): Boolean =
        robustType(
            svc, nodeIn, text,
            pick = { searchBox(svc, hint) },
            verify = { com.yasin.assistant.util.SearchField.typingLanded(text, it) },
            routes = ArrayList()
        )

    /**
     * 1.15 send: find the send arrow (view id, text "Send"/"পাঠান", aria/content-desc "Send", the
     * ImageButton right of the message box), else press the IME action on the input field, else tap
     * a coordinate on the bottom-right of the input bar. Never gives up before all paths are tried.
     */
    private suspend fun tapSend(svc: AssistantAccessibilityService, hint: AppHint, box: AccessibilityNodeInfo?): Boolean {
        val end = System.currentTimeMillis() + 1600
        while (true) {
            // 1. Send by view id (click walks up to the nearest clickable ancestor).
            val byId = findId(svc, hint.sendIds)
            if (byId != null && svc.click(byId)) return true
            // 2. Send by text ("Send", "পাঠান" ...).
            val btn = findWord(svc, hint.send + listOf("Send", "পাঠান", "SEND"))
            if (btn != null && svc.click(btn)) return true
            // 3. aria / content-desc "Send" ("send", "send message", "arrow", "paper plane") on any node.
            val byDesc = find { n ->
                try {
                    if (!n.isVisibleToUser || isEditable(n)) return@find false
                    val d = n.contentDescription?.toString().orEmpty().lowercase()
                    d.isNotEmpty() && d.length < 40 && SEND_DESC_WORDS.any { d == it || d.startsWith(it + " ") || (it.length > 4 && d.contains(it)) }
                } catch (e: Throwable) { false }
            }
            if (byDesc != null && svc.click(byDesc, 0.93f, 0.94f)) return true
            // 4. The clickable ImageButton right of the message box.
            if (box != null) {
                val r = android.graphics.Rect()
                try { box.getBoundsInScreen(r) } catch (e: Throwable) {}
                if (r.width() > 0) {
                    val nodes = visible(svc.allNodes()).filter {
                        try { it.isClickable && !isEditable(it) } catch (e: Throwable) { false }
                    }
                    val near = nodes.mapNotNull { n ->
                        try {
                            val nr = android.graphics.Rect()
                            n.getBoundsInScreen(nr)
                            if (nr.centerY() in (r.top - 140)..(r.bottom + 140) && nr.left >= r.centerX()) {
                                val d = kotlin.math.abs(nr.centerY() - r.centerY()) + kotlin.math.abs(nr.centerX() - r.right) + kotlin.math.abs(nr.width() * nr.height())
                                Triple(n, d, nr.width() * nr.height())
                            } else null
                        } catch (e: Throwable) { null }
                    }.filter { it.third > 0 }.minByOrNull { it.second }
                    if (near != null && svc.click(near.first, 0.93f, 0.94f)) return true
                }
            }
            if (System.currentTimeMillis() >= end) break
            delay(90)
        }
        // 5. Press the IME action (keyboard enter / send) on the input field.
        try { if (svc.submitTyped()) return true } catch (e: Throwable) {}
        // 6. Coordinate tap on the bottom-right of the input bar, on a fresh root.
        try {
            svc.refresh()
            val dm = context.resources.displayMetrics
            val b = messageBox(svc, hint) ?: box
            if (b != null) {
                val r = android.graphics.Rect()
                b.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    val x = ((r.right + (dm.widthPixels - r.right) * 0.45f)).coerceIn(dm.widthPixels * 0.55f, dm.widthPixels - 20f)
                    if (svc.tap(x, r.centerY().toFloat())) return true
                }
            }
            // 7. Last guess: bottom-right corner of the screen (input bar send area).
            return svc.tap(dm.widthPixels * 0.93f, dm.heightPixels * 0.94f)
        } catch (e: Throwable) {
            return false
        }
    }

    /** Exact button text (so "Message" never taps the "Messages" tab). */
    private fun findExact(svc: AssistantAccessibilityService, words: List<String>): AccessibilityNodeInfo? {
        val nodes = visible(svc.allNodes())
        for (w in words) {
            val q = w.lowercase()
            val hit = nodes.firstOrNull { n ->
                try {
                    if (isEditable(n)) return@firstOrNull false
                    val t = n.text?.toString()?.trim().orEmpty().lowercase()
                    val d = n.contentDescription?.toString()?.trim().orEmpty().lowercase()
                    t == q || d == q
                } catch (e: Throwable) { false }
            }
            if (hit != null) return hit
        }
        return null
    }

    /** After tapping a chat row: wait for the chat box. If a profile page opened (imo), tap "Message". */
    private suspend fun openRowToChat(s: AssistantAccessibilityService, hint: AppHint, row: AccessibilityNodeInfo, exclude: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
        val waitBox = s.waitFor(2400) { n ->
            try { isEditable(n) && !n.isPassword && n.isVisibleToUser && n !== row && n !== exclude } catch (e: Throwable) { false }
        }
        var mb = waitBox?.let { messageBox(s, hint) }
        if (mb != null) return mb
        // 1.16 imo: a contact profile opens first; tap the exact "Message" button. Never stop on the profile.
        val msgBtn = findExact(s, listOf("Message", "Send message", "Chat", "মেসেজ", "বার্তা"))
            ?: findWord(s, listOf("Message", "মেসেজ", "Send message"), excluded = listOf("messages", "message box", "মেসেজসমূহ"))
        if (msgBtn != null && !isEditable(msgBtn) && s.click(msgBtn)) {
            mb = s.waitFor(3000) { n ->
                try { isEditable(n) && !n.isPassword && n.isVisibleToUser && n !== row && n !== exclude } catch (e: Throwable) { false }
            }?.let { messageBox(s, hint) }
        }
        return mb
    }

    /**
     * 1.16: a real chat row for the contact, with fuzzy matching ("Badsha" finds "Badsha M").
     * Never Meta AI or a non-matching row. Best score wins, then topmost.
     */
    private fun findVisibleChatRow(svc: AssistantAccessibilityService, target: String): AccessibilityNodeInfo? {
        if (target.trim().isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        for ((node, nm) in visibleChatRows(svc)) {
            try {
                val low = nm.lowercase()
                if (low.isEmpty() || nm.length > 90) continue
                if (BLOCKED_CHAT_ROWS.any { low.contains(it) }) continue
                val score = maxOf(
                    com.yasin.assistant.util.ContactMatch.score(target, nm),
                    com.yasin.assistant.util.ChatListMatcher.score(target, nm),
                    com.yasin.assistant.util.ScreenEye.score(target, nm)
                )
                if (score >= 70 && score > bestScore) { bestScore = score; best = node }
            } catch (e: Throwable) {}
        }
        return best
    }

    /** True when the opened chat header (top of screen) really shows the contact name (fuzzy, Bangla or English). */
    private fun chatHeaderMatches(svc: AssistantAccessibilityService, target: String): Boolean {
        val dm = context.resources.displayMetrics
        val topLimit = (dm.heightPixels * 0.30f).toInt()
        val texts = ArrayList<String>()
        fun hit(s: String): Boolean = s.isNotBlank() && (
            com.yasin.assistant.util.ContactMatch.score(target, s) >= 70 ||
                com.yasin.assistant.util.ChatListMatcher.score(target, s) >= 72)
        for (n in visible(svc.allNodes())) {
            try {
                if (isEditable(n)) continue
                val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).trim()
                if (t.isEmpty()) continue
                val r = android.graphics.Rect()
                n.getBoundsInScreen(r)
                if (r.top !in 0..topLimit || r.height() <= 0) continue
                val first = t.lineSequence().firstOrNull().orEmpty().trim()
                if (hit(t) || hit(first)) return true
                texts.add(first.ifEmpty { t })
            } catch (e: Throwable) {}
        }
        // 1.19.2: a header name split over nodes ("Badsha" + "M") or with status text (time, online).
        if (texts.size >= 2) {
            val joined = com.yasin.assistant.util.ChatListMatcher.joinRow(texts.distinct().take(5))
            val cleaned = joined.replace(Regex("[0-9:\\u09E6-\\u09EF]+"), " ")
                .replace("online", " ").replace("last seen", " ").replace("typing", " ")
                .replace(Regex("\\s+"), " ").trim()
            if (hit(joined) || hit(cleaned)) return true
        }
        return false
    }

    /** 1.19.11: one read-only cache of contact names so matching is instant after the first lookup. */
    @Volatile private var contactNameCache: List<String>? = null

    private fun allContactNames(): List<String> {
        contactNameCache?.let { return it }
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
        val names = ArrayList<String>()
        try {
            val uri = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val proj = arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            context.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                val limit = System.currentTimeMillis() + 1800
                while (c.moveToNext() && System.currentTimeMillis() < limit) {
                    val n = c.getString(0)?.trim().orEmpty()
                    if (n.isNotEmpty()) names.add(n)
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        val out = names.distinct()
        contactNameCache = out
        return out
    }

    /** Read-only phone contact lookup: full display name matching the fuzzy target (e.g. "Badsha" -> "Badsha M"). */
    private fun contactDisplayName(target: String): String? {
        if (target.isBlank()) return null
        val names = allContactNames()
        if (names.isEmpty()) return null
        val idx = com.yasin.assistant.util.ContactMatch.bestIndex(target, names)
        return if (idx >= 0 && com.yasin.assistant.util.ContactMatch.score(target, names[idx]) >= 75) names[idx] else null
    }

    /** Read-only phone contact number for a call fallback. */
    private fun contactNumber(target: String): String? {
        if (target.isBlank()) return null
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val proj = arrayOf(
                android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            var bestScore = 0
            var bestNum: String? = null
            context.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                val limit = System.currentTimeMillis() + 1800
                while (c.moveToNext() && System.currentTimeMillis() < limit) {
                    val n = c.getString(0)?.trim().orEmpty()
                    val num = c.getString(1)?.trim().orEmpty()
                    if (n.isEmpty() || num.isEmpty()) continue
                    val s = com.yasin.assistant.util.ContactMatch.score(target, n)
                    if (s > bestScore) { bestScore = s; bestNum = num }
                }
            }
            if (bestScore >= 75) bestNum else null
        } catch (e: Exception) { null }
    }

    private fun bubbleVisible(svc: AssistantAccessibilityService, message: String): Boolean {
        val q = message.trim().take(24).lowercase()
        if (q.isEmpty()) return false
        return visible(svc.allNodes()).any { n ->
            try {
                !isEditable(n) && (n.text?.toString().orEmpty().lowercase().contains(q))
            } catch (e: Throwable) { false }
        }
    }

    // ---------- 1.19 screen_find_contact: read and scroll the chat list, no search ----------

    /** Visible chat rows as (node, first line name), top to bottom. */
    private fun visibleChatRows(svc: AssistantAccessibilityService): List<Pair<AccessibilityNodeInfo, String>> {
        val dm = context.resources.displayMetrics
        class Item(val node: AccessibilityNodeInfo, val name: String, val left: Int, val centerY: Int, val top: Int)
        val items = ArrayList<Item>()
        for (n in visible(svc.allNodes())) {
            try {
                if (isEditable(n)) continue
                val t = n.text?.toString().orEmpty().trim()
                val d = n.contentDescription?.toString().orEmpty().trim()
                val rawLine = t.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { d.lineSequence().firstOrNull()?.trim().orEmpty() }
                if (rawLine.isEmpty()) continue
                // 1.20.6: the eyes read the whole tree, but top bar / tab / button labels
                // (WhatsApp, Chats, Search, Updates ...) are never a chat row name.
                val name = com.yasin.assistant.util.ScreenEye.rowName(rawLine)
                if (name.isEmpty() || name.length > 70) continue
                if (BLOCKED_CHAT_ROWS.any { name.lowercase().contains(it) }) continue
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                if (r.width() <= 0 || r.height() <= 0 || r.top < 0) continue
                // Skip the status bar and the app title bar at the very top.
                if (r.top < dm.heightPixels * 0.055f) continue
                if (r.top > dm.heightPixels * 0.94f) continue
                items.add(Item(n, name, r.left, r.centerY(), r.top))
            } catch (e: Throwable) {}
        }
        val out = ArrayList<Triple<AccessibilityNodeInfo, String, Int>>()
        for (it in items) out.add(Triple(it.node, it.name, it.top))
        // 1.19.2: join name parts on the same visual row ("Badsha" + "M" in two TextViews).
        val sorted = items.sortedWith(compareBy<Item> { it.centerY }.thenBy { it.left })
        var i = 0
        while (i < sorted.size) {
            var j = i + 1
            while (j < sorted.size && kotlin.math.abs(sorted[j].centerY - sorted[i].centerY) <= 60) j++
            if (j - i in 2..6) {
                val group = sorted.subList(i, j).sortedBy { it.left }
                val joined = com.yasin.assistant.util.ChatListMatcher.joinRow(group.take(4).map { it.name })
                if (joined.isNotEmpty() && joined.length <= 90 && BLOCKED_CHAT_ROWS.none { joined.lowercase().contains(it) }) {
                    out.add(Triple(group.first().node, joined, group.minOf { it.top }))
                }
            }
            i = j
        }
        // Top to bottom.
        return out.sortedBy { it.third }.map { it.first to it.second }
    }

    /** 1.21.1: find a chat by reading and scrolling the real chat list (no search box needed, e.g. imo). */
    private suspend fun scanListForChat(s: AssistantAccessibilityService, target: String, maxScrolls: Int = 24): AccessibilityNodeInfo? {
        suspend fun scan(up: Boolean, max: Int): AccessibilityNodeInfo? {
            var prev: List<String> = emptyList()
            var count = 0
            while (count <= max) {
                if (stopped()) return null
                s.refresh()
                val rows = visibleChatRows(s)
                val names = rows.map { it.second }
                val idx = com.yasin.assistant.util.ScreenEye.bestIndex(target, names)
                if (idx >= 0 && idx < rows.size) return rows[idx].first
                if (com.yasin.assistant.util.ChatListMatcher.sameScreen(prev, names)) break
                if (names.isNotEmpty()) prev = names
                if (count == max) break
                s.swipe(up = up)
                count++
                val before = names
                pollUntil("send") {
                    s.refresh()
                    val now = visibleChatRows(s).map { it.second }
                    now.isNotEmpty() && !com.yasin.assistant.util.ChatListMatcher.sameScreen(before, now)
                }
            }
            return null
        }
        // First look at the current rows without scrolling.
        s.refresh()
        val here = visibleChatRows(s)
        val idx = com.yasin.assistant.util.ScreenEye.bestIndex(target, here.map { it.second })
        if (idx >= 0 && idx < here.size) return here[idx].first
        return scan(up = true, max = maxScrolls) ?: scan(up = false, max = maxScrolls)
    }

    /**
     * 1.19 screen_find_contact: scroll the real chat list, read visible names, match fuzzily (Bangla or English),
     * open the chat, then hand off to the verified send flow. Reports honestly when the list ends without a match.
     */
    suspend fun findContactAndSend(appIn: String, nameIn: String, message: String, autoSend: Boolean = false): String {
        if (stopped()) return stopLine()
        val name = nameIn.trim()
        if (name.isEmpty()) return "Error: contact name is empty."
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor(appIn)
        val openErr = openAndWait(hint, appIn)
        if (openErr != null) return openErr
        dismissPopups(s)
        // 1.19.2: the chat may already be open on screen (header shows the contact name). Send there.
        if (chatHeaderMatches(s, name) && messageBox(s, hint) != null) {
            return sendMessage(appIn, name, message, autoSend)
        }
        val inbox = findId(s, hint.inboxIds) ?: findWord(s, hint.inbox, excluded = listOf("message", "মেসেজ"))
        if (inbox != null && s.click(inbox)) pollUntil("send") { s.refresh(); visibleChatRows(s).isNotEmpty() }

        // 1.20.6 eyes: read every row of the list while scrolling down to the end,
        // then scroll back up to the top and read again. Never stop at the first screen.
        val seen = ArrayList<String>()
        fun remember(names: List<String>) {
            for (n in names) {
                val key = n.trim().lowercase()
                if (key.isNotEmpty() && seen.size < 120 && seen.none { it.trim().lowercase() == key }) seen.add(n)
            }
        }
        var scrolls = 0
        suspend fun scanList(up: Boolean, maxScrolls: Int): AccessibilityNodeInfo? {
            var prev: List<String> = emptyList()
            var count = 0
            while (count <= maxScrolls) {
                if (stopped()) return null
                s.refresh()
                val rows = visibleChatRows(s)
                val names = rows.map { it.second }
                remember(names)
                val idx = com.yasin.assistant.util.ScreenEye.bestIndex(name, names)
                if (idx >= 0 && idx < rows.size) return rows[idx].first
                if (com.yasin.assistant.util.ChatListMatcher.sameScreen(prev, names)) break
                if (names.isNotEmpty()) prev = names
                if (count == maxScrolls) break
                s.swipe(up = up)
                count++; scrolls++
                val before = names
                pollUntil("send") {
                    s.refresh()
                    val now = visibleChatRows(s).map { it.second }
                    now.isNotEmpty() && !com.yasin.assistant.util.ChatListMatcher.sameScreen(before, now)
                }
            }
            return null
        }
        var found = scanList(up = true, maxScrolls = 24)
        if (found == null && !stopped()) found = scanList(up = false, maxScrolls = 24)
        if (stopped()) return stopLine()
        if (found == null) {
            // Fallback only after the whole list was really read: the app's own search icon / search field.
            var sf = searchBox(s, hint)
            if (sf == null) {
                val sBtn = findId(s, hint.searchIds)
                    ?: findWord(s, hint.search, excluded = listOf("message", "মেসেজ", "messages"))
                if (sBtn != null && s.click(sBtn)) sf = pollValue(1800) { s.refresh(); searchBox(s, hint) }
            }
            if (sf != null && typeFast(s, sf, name)) {
                try { s.submitTyped() } catch (e: Throwable) {}
                found = pollValue(2600) { s.refresh(); findVisibleChatRow(s, name) }
                if (found == null) {
                    val fullName = contactDisplayName(name)
                    if (fullName != null && !fullName.equals(name, true)) {
                        val f2 = searchBox(s, hint) ?: pollValue(1200) { s.refresh(); searchBox(s, hint) }
                        if (f2 != null && typeFast(s, f2, fullName)) {
                            try { s.submitTyped() } catch (e: Throwable) {}
                            found = pollValue(2600) { s.refresh(); findVisibleChatRow(s, name) }
                        }
                    }
                }
            }
        }
        if (stopped()) return stopLine()
        if (found == null) {
            val seenText = com.yasin.assistant.util.ScreenEye.seenList(seen)
            return "Error: '$name' চ্যাট তালিকায় পাওয়া যায়নি। পুরো তালিকা নিচে এবং আবার উপরে স্ক্রল করে পড়া হয়েছে (${scrolls} বার স্ক্রল), কিছু পাঠানো হয়নি। তালিকায় দেখা নাম: ${seenText.ifEmpty { "(কোনো নাম পড়া যায়নি)" }}. ${failedAt("find_contact", listOf("list_read", "list_scroll"))}"
        }
        // Open the matched row and check the chat header before sending.
        dismissPopups(s)
        s.refresh()
        var box = if (s.click(found)) pollBox(s, hint, 2600, found) else null
        if (box == null) {
            val msgBtn = findExact(s, listOf("Message", "Send message", "Chat", "মেসেজ", "বার্তা"))
                ?: findWord(s, listOf("Message", "মেসেজ", "Send message"), excluded = listOf("messages", "message box", "মেসেজসমূহ"))
            if (msgBtn != null && !isEditable(msgBtn) && s.click(msgBtn)) box = pollBox(s, hint, 3000, found)
        }
        if (box == null || !chatHeaderMatches(s, name)) {
            return "Error: '$name' চ্যাটটি খোলা যায়নি বা হেডারে নামটি মেলেনি। কিছু পাঠানো হয়নি। Screen: ${briefScreen(s)} ${failedAt("open_chat")}"
        }
        // Hand off to the verified 1.19 send flow (it sees the open chat and its header).
        return sendMessage(appIn, name, message, autoSend)
    }

    // ---------- 1.19 verified send flow + three-strategy helpers ----------

    private suspend fun <T> pollValue(timeoutMs: Long, check: () -> T?): T? {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (stopped()) return null
            try { check()?.let { return it } } catch (e: Throwable) {}
            if (System.currentTimeMillis() >= end) return null
            delay(com.yasin.assistant.util.FlowPolicy.POLL_MS)
        }
    }

    private suspend fun pollBox(svc: AssistantAccessibilityService, hint: AppHint, timeoutMs: Long, exclude: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? =
        pollValue(timeoutMs) {
            svc.refresh()
            messageBox(svc, hint)?.takeIf { b ->
                try { b !== exclude && b.isVisibleToUser } catch (e: Throwable) { false }
            }
        }

    private fun failedAt(step: String, tried: List<String> = listOf("text", "id_or_desc", "coordinate")): String =
        com.yasin.assistant.util.FlowPolicy.failedLine(step, tried)

    /**
     * 1.19: tap the send arrow with three real strategies on freshly read nodes.
     * text (label or IME action) -> id_or_desc -> coordinate (right of the box, above the IME).
     */
    /** 1.19.2: snapshot the screen as pure nodes so SendControl can pick the send button. */
    private fun pureSendTree(svc: AssistantAccessibilityService): Pair<List<com.yasin.assistant.util.SendControl.Node>, List<AccessibilityNodeInfo>> {
        val pures = ArrayList<com.yasin.assistant.util.SendControl.Node>()
        val reals = ArrayList<AccessibilityNodeInfo>()
        for (n in visible(svc.allNodes())) {
            try {
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                if (r.width() <= 0 || r.height() <= 0) continue
                pures.add(com.yasin.assistant.util.SendControl.Node(
                    text = n.text?.toString().orEmpty(),
                    desc = n.contentDescription?.toString().orEmpty(),
                    id = n.viewIdResourceName.orEmpty(),
                    clickable = n.isClickable,
                    editable = isEditable(n),
                    left = r.left, top = r.top, right = r.right, bottom = r.bottom,
                    className = n.className?.toString().orEmpty()
                ))
                reals.add(n)
            } catch (e: Throwable) {}
        }
        return pures to reals
    }

    private fun pickSendNow(svc: AssistantAccessibilityService, box: AccessibilityNodeInfo?): Pair<com.yasin.assistant.util.SendControl.Pick?, AccessibilityNodeInfo?> {
        if (box == null) return null to null
        val br = android.graphics.Rect()
        try { box.getBoundsInScreen(br) } catch (e: Throwable) { return null to null }
        if (br.width() <= 0 || br.height() <= 0) return null to null
        val (pures, reals) = pureSendTree(svc)
        val pick = com.yasin.assistant.util.SendControl.pickSendNode(
            pures, com.yasin.assistant.util.SendControl.Box(br.left, br.top, br.right, br.bottom)
        ) ?: return null to null
        return pick to reals.getOrNull(pick.index)
    }

    /** 1.19.2: poll the FRESH tree (after typing + IME shown) up to timeoutMs for a real send control. */
    private suspend fun pollSendNode(svc: AssistantAccessibilityService, hint: AppHint, box: AccessibilityNodeInfo?, timeoutMs: Long): Pair<com.yasin.assistant.util.SendControl.Pick?, AccessibilityNodeInfo?> {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (stopped()) return null to null
            svc.refresh()
            val hit = pickSendNow(svc, messageBox(svc, hint) ?: box)
            if (hit.first != null) return hit
            if (System.currentTimeMillis() >= end) return null to null
            delay(120)
        }
    }

    /**
     * 1.19.2: tap the send arrow on a freshly read tree.
     * Picks the real send control (content-desc / view id / text / rightmost clickable square right of the pill),
     * polls up to 2.6 s because WhatsApp shows the arrow only after text is typed.
     * IME enter is used ONLY when the field declares IME_ACTION_SEND (never newline).
     * Last resort: right edge of the box row at the box's vertical centre minus a small inset.
     */
    private suspend fun tapSendStrategies(svc: AssistantAccessibilityService, hint: AppHint, box: AccessibilityNodeInfo?): Pair<Boolean, List<String>> {
        val tried = ArrayList<String>()
        svc.refresh()
        val dm = context.resources.displayMetrics
        val kbTop = try { svc.imeTop() } catch (e: Throwable) { 0 }
        // 1. Real send control on the box row (fresh tree, polled).
        val (pick, node) = pollSendNode(svc, hint, box, 2600)
        if (pick != null && node != null) {
            tried.add(if (pick.labeled) "id_or_desc" else "coordinate")
            if (svc.click(node)) return true to tried
        }
        // 2. Keyboard enter only for a single-line field (WhatsApp / imo multi-line Enter adds a newline).
        val b2 = messageBox(svc, hint) ?: box
        val inputType = try { b2?.inputType ?: 0 } catch (e: Throwable) { 0 }
        if (com.yasin.assistant.util.SendControl.imeEnterIsSafe(inputType)) {
            tried.add("text")
            try { if (svc.submitTyped()) return true to tried } catch (e: Throwable) {}
        }
        // 3. Coordinate: right edge of the box row at the box vertical centre minus a small inset.
        tried.add("coordinate")
        svc.refresh()
        val b3 = messageBox(svc, hint) ?: box
        if (b3 != null) {
            try {
                val r = android.graphics.Rect(); b3.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && r.bottom > 0) {
                    val (fx, fy) = com.yasin.assistant.util.SendControl.fallbackPoint(
                        com.yasin.assistant.util.SendControl.Box(r.left, r.top, r.right, r.bottom),
                        dm.widthPixels, dm.heightPixels, kbTop
                    )
                    if (svc.tap(fx.toFloat(), fy.toFloat())) return true to tried
                }
            } catch (e: Throwable) {}
        }
        val y = if (kbTop in 1 until dm.heightPixels) (kbTop - 30).toFloat().coerceAtLeast(dm.heightPixels * 0.5f) else dm.heightPixels * 0.94f
        return svc.tap(dm.widthPixels * 0.93f, y) to tried
    }

    /**
     * 1.19 verified send flow: adaptive waits, popup dismisser, node re-read after the keyboard opens,
     * box cleared fully, typing checked, send arrow found above the IME, three send strategies,
     * and proof (new bubble or new tick) before reporting sent. Failure ends with the exact FAILED line.
     */
    suspend fun sendMessage(appIn: String, targetIn: String, message: String, autoSend: Boolean = false): String {
        val target = targetIn.trim()
        if (stopped()) return stopLine()
        if (appIn.isBlank()) return "Error: app name is empty."
        if (target.isEmpty()) return "Error: recipient name is empty."
        if (message.isBlank()) return "Error: message text is empty."
        if (com.yasin.assistant.util.IntentRouter.isRemark(message)) {
            return "Error: the text is a remark for AETHER, not a message to send. Nothing was sent. Do not type it into any message box."
        }
        // 1.20.1: a complaint or command sentence ("pathate parco nh") is never a chat/contact name.
        if (com.yasin.assistant.util.IntentRouter.looksLikeFakeTarget(target)) {
            return "Error: '$target' is not a chat or contact name; it reads like a complaint or command, not a recipient. I did not search any chat and nothing was sent."
        }
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor(appIn)
        // 1.19: find_contact opens the chat first; do not relaunch the app then (that could leave the chat).
        var opened = chatHeaderMatches(s, target) && messageBox(s, hint) != null
        if (!opened) {
            val openErr = openAndWait(hint, appIn)
            if (openErr != null) return openErr
            dismissPopups(s)
            // 1. Inbox / chats tab when visible; poll until the list or a chat box shows.
            val inbox = findId(s, hint.inboxIds) ?: findWord(s, hint.inbox, excluded = listOf("message", "মেসেজ"))
            if (inbox != null && s.click(inbox)) {
                pollUntil("send") { s.refresh(); findVisibleChatRow(s, target) != null || chatHeaderMatches(s, target) || searchBox(s, hint) != null }
            }
            // 2. Already inside the right chat?
            opened = chatHeaderMatches(s, target) && messageBox(s, hint) != null
        }

        // Tap a chat row, poll for the real message box, handle profile-first apps (imo), and verify the header.
        suspend fun openRow(row: AccessibilityNodeInfo, exclude: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
            dismissPopups(s)
            s.refresh()
            if (!s.click(row)) return null
            var box = pollBox(s, hint, 2600, row)
            if (box == null) {
                val msgBtn = findExact(s, listOf("Message", "Send message", "Chat", "মেসেজ", "বার্তা"))
                    ?: findWord(s, listOf("Message", "মেসেজ", "Send message"), excluded = listOf("messages", "message box", "মেসেজসমূহ"))
                if (msgBtn != null && !isEditable(msgBtn) && s.click(msgBtn)) box = pollBox(s, hint, 3000, row)
            }
            if (box == null || box === exclude || !chatHeaderMatches(s, target)) return null
            return box
        }

        // 3. Read the visible chat list first. Never search before looking at the rows on screen.
        if (!opened) {
            s.refresh()
            var row = findVisibleChatRow(s, target)
            if (row == null) {
                dismissPopups(s)
                row = pollValue(1600) { s.refresh(); findVisibleChatRow(s, target) }
            }
            if (row != null) {
                if (openRow(row) != null) opened = true
                else {
                    try { s.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                    pollUntil("send") { s.refresh(); findVisibleChatRow(s, target) != null || searchBox(s, hint) != null || chatHeaderMatches(s, target) }
                }
            }
        }
        // 4. Search only when the contact is not visible in the list.
        // 1.19.11: retry 3 times (refresh + dismiss popups + extra search ids + Back from a chat).
        if (!opened) {
            var sf: AccessibilityNodeInfo? = null
            for (attempt in 0 until 3) {
                dismissPopups(s)
                s.refresh()
                sf = searchBox(s, hint)
                if (sf != null) break
                // Inside a chat? Go back to the chat list first.
                if (messageBox(s, hint) != null) {
                    try { s.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Throwable) {}
                    pollUntil("send") { s.refresh(); searchBox(s, hint) != null || findVisibleChatRow(s, target) != null }
                    s.refresh()
                    sf = searchBox(s, hint)
                    if (sf != null) break
                }
                val sBtn = findId(s, hint.searchIds + EXTRA_SEARCH_IDS)
                    ?: findWord(s, hint.search, excluded = listOf("message", "মেসেজ", "messages"))
                if (sBtn != null && s.click(sBtn)) {
                    sf = pollValue(1600) { s.refresh(); searchBox(s, hint) }
                    if (sf != null) break
                }
                delay(200)
            }
            if (sf == null) sf = healSearch(s, hint)
            if (sf == null) {
                // 1.21.1: imo has no search box. Read and scroll the real chat list instead.
                val scanned = scanListForChat(s, target)
                if (scanned != null) {
                    val searchField = searchBox(s, hint)
                    s.refresh()
                    val boxOpen = openRow(scanned, searchField)
                    if (boxOpen == null) {
                        return "Error: the chat '$target' did not open in ${hint.label}, or its header does not show that name. Nothing was sent. Screen: ${briefScreen(s)} ${failedAt("open_chat")}"
                    }
                    opened = true
                } else {
                    return "Error: could not find '$target' in ${hint.label}: no search box was found after 3 tries and scrolling the whole chat list did not find it. Nothing was sent. Screen: ${briefScreen(s)} ${failedAt("find_chat", listOf("list_read", "list_scroll"))}"
                }
            }
            if (!opened) {
                // 1.20.0: tap+focus, set text, verify, paste/retry/refind — never trust an unverified set.
                if (sf != null && !typeIntoSearchBox(s, hint, sf, target)) {
                    return "Error: could not type '$target' in the ${hint.label} search box. Nothing was sent. Screen: ${briefScreen(s)} ${failedAt("find_chat", listOf("set_text", "paste", "refind_window", "wait_retry"))}"
                }
                try { s.submitTyped() } catch (e: Throwable) {}
                var matched = pollValue(2400) { s.refresh(); findVisibleChatRow(s, target) }
                // imo fallback: search the full phone contact name (read-only) when the short name is not listed.
                if (matched == null) {
                    val fullName = contactDisplayName(target)
                    if (fullName != null && !fullName.equals(target, true)) {
                        val f2 = searchBox(s, hint) ?: pollValue(1200) { s.refresh(); searchBox(s, hint) }
                        if (f2 != null && typeIntoSearchBox(s, hint, f2, fullName)) {
                            try { s.submitTyped() } catch (e: Throwable) {}
                            matched = pollValue(2400) { s.refresh(); findVisibleChatRow(s, target) }
                        }
                    }
                }
                if (matched == null) {
                    // 1.21.1: search showed nothing (or imo has none): try the real list before giving up.
                    val scanned = scanListForChat(s, target)
                    if (scanned != null) {
                        val sfNow = searchBox(s, hint)
                        s.refresh()
                        val boxOpen = openRow(scanned, sfNow)
                        if (boxOpen != null) opened = true
                    }
                }
                if (!opened && matched != null) {
                    val searchField = searchBox(s, hint)
                    s.refresh()
                    val boxOpen = openRow(matched, searchField)
                    if (boxOpen == null) {
                        return "Error: the chat '$target' did not open in ${hint.label}, or its header does not show that name. Nothing was sent. Screen: ${briefScreen(s)} ${failedAt("open_chat")}"
                    }
                    opened = true
                }
            }
            if (!opened) {
                return "Error: no chat named '$target' was found in ${hint.label}. I did not open or message any other chat. Nothing was sent. ${failedAt("find_chat")}"
            }
        }
        // 5. Clear the box fully, re-read nodes after the keyboard opens, type, and check the real box text.
        dismissPopups(s)
        s.refresh()
        val box = messageBox(s, hint)
            ?: return "Error: the chat '$target' is open in ${hint.label} but the message box was not found. Nothing was sent. ${failedAt("type_message")}"
        // Tap the box first so the keyboard opens, then re-read the node fresh.
        s.tapNode(messageBox(s, hint) ?: box)
        pollUntil("send") { s.refresh(); messageBox(s, hint) != null }
        val boxNow = pollBox(s, hint, 900) ?: box
        // 1.20.1: robust clear + type. Capture the old draft, clear it with many routes
        // (SET_TEXT, select-all+cut, empty paste, long-press Select all -> Cut), then overwrite it
        // even if a route failed, and verify the box shows ONLY the new message (no old draft,
        // no double text). Only then is the message allowed to go out.
        val pre = messageBox(s, hint) ?: boxNow
        val oldText = try { pre.text?.toString().orEmpty() } catch (e: Throwable) { "" }
        val typeRoutes = ArrayList<String>()
        val typedOk = robustType(
            s, boxNow, message,
            pick = { messageBox(s, hint) },
            verify = { com.yasin.assistant.util.SendControl.boxExactlyHasMessage(it, message, oldText) },
            routes = typeRoutes,
            clearFirst = true
        )
        s.refresh()
        val typed = messageBox(s, hint)?.text?.toString().orEmpty()
        val clean = typedOk && com.yasin.assistant.util.SendControl.boxExactlyHasMessage(typed, message, oldText)
        if (!clean) {
            val left = if (oldText.isNotBlank() && typed.contains(oldText.trim(), true)) "yes" else "no"
            val tried = (typeRoutes + triedFromTyping(message)).distinct()
            return "Error: the message text did not appear cleanly in the ${hint.label} message box (old text left: $left). Nothing was sent. Screen: ${briefScreen(s)} ${failedAt("type_message", tried)}"
        }
        if (stopped()) return stopLine()
        if (!autoSend) {
            if (!ask("Send ${hint.label} message?", "${hint.label} → $target\n$message")) {
                return "The user cancelled. The message is typed in ${hint.label} but NOT sent."
            }
        }
        if (stopped()) return stopLine()
        // 6. Snapshot the thread, then tap send with three strategies and wait for real proof.
        s.refresh()
        val beforeTexts = HashSet<String>()
        for (n in visible(s.allNodes())) {
            try {
                // 1.19.2: skip editable nodes. The typed message sits in the EditText already;
                // if its text went into beforeTexts, the new sent bubble would never be seen.
                if (isEditable(n)) continue
                n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { beforeTexts.add(it) }
                n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { beforeTexts.add(it) }
            } catch (e: Throwable) {}
        }
        fun tickCount(): Int {
            var c = 0
            for (n in visible(s.allNodes())) {
                try {
                    if (isEditable(n)) continue
                    val t = n.text?.toString()?.trim().orEmpty()
                    val d = n.contentDescription?.toString()?.trim().orEmpty()
                    // 1.19: count real tick nodes; a new tick means the count went up (same text tick from old messages does not fool it).
                    if (com.yasin.assistant.util.NodeFinder.isTick(t) || com.yasin.assistant.util.NodeFinder.isTick(d)) c++
                } catch (e: Throwable) {}
            }
            return c
        }
        val beforeTicks = tickCount()
        fun boxRectOf(n: AccessibilityNodeInfo?): com.yasin.assistant.util.SendControl.Box? {
            if (n == null) return null
            return try {
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) com.yasin.assistant.util.SendControl.Box(r.left, r.top, r.right, r.bottom) else null
            } catch (e: Throwable) { null }
        }
        fun proof(): Triple<Boolean, Boolean, Boolean> {
            s.refresh()
            val mbNow = messageBox(s, hint)
            val cur = mbNow?.text?.toString().orEmpty()
            // 1.19.4: box cleared proof uses the shared SendControl helper (same rule as the unit tests).
            val boxEmpty = com.yasin.assistant.util.SendControl.boxCleared(cur, message) && !cur.trim().equals(target, true)
            val inputBox = boxRectOf(mbNow ?: boxNow)
            var newBubble = false
            for (n in visible(s.allNodes())) {
                try {
                    if (isEditable(n)) continue
                    val t = n.text?.toString()?.trim().orEmpty()
                    val d = n.contentDescription?.toString()?.trim().orEmpty()
                    if (t.isEmpty() && d.isEmpty()) continue
                    val nb = boxRectOf(n)
                    // 1.21.1: a real new bubble must sit outside the input row and hold the message text.
                    if (com.yasin.assistant.util.SendControl.isNewSentBubble(t, nb, inputBox, message, beforeTexts) ||
                        com.yasin.assistant.util.SendControl.isNewSentBubble(d, nb, inputBox, message, beforeTexts)) {
                        newBubble = true
                        break
                    }
                } catch (e: Throwable) {}
            }
            return Triple(boxEmpty, newBubble, tickCount() > beforeTicks)
        }
        val first = tapSendStrategies(s, hint, messageBox(s, hint) ?: boxNow)
        var clicked = first.first
        val tried = first.second.toMutableList()
        // 1.21.1: ONLY a real new message bubble proves the send. Box-empty or a new tick alone is not enough.
        fun successText(v: Triple<Boolean, Boolean, Boolean>): String? = if (v.second)
            "Message sent to '$target' on ${hint.label} (verified: a new message bubble appeared in the thread)."
        else null
        val done1 = pollValue(3500) { proof().let { if (it.second) it else null } }
        if (done1 != null) return successText(done1)!!
        // 7. Second round only if the text is STILL in the box (never double-send a cleared box).
        s.refresh()
        val boxAlreadyCleared = com.yasin.assistant.util.SendControl.boxCleared(
            messageBox(s, hint)?.text?.toString().orEmpty(), message
        )
        var secondTapped = false
        if (!boxAlreadyCleared) {
            val (pick2, node2) = pollSendNode(s, hint, messageBox(s, hint), 1800)
            if (pick2 != null && node2 != null && s.click(node2)) {
                secondTapped = true
                val tag = if (pick2.labeled) "id_or_desc" else "coordinate"
                if (!tried.contains(tag)) tried.add(tag)
            }
            if (!secondTapped) {
                val dm = context.resources.displayMetrics
                val kbTop = try { s.imeTop() } catch (e: Throwable) { 0 }
                val b2 = messageBox(s, hint)
                if (b2 != null) {
                    try {
                        val r = android.graphics.Rect(); b2.getBoundsInScreen(r)
                        if (r.width() > 0 && r.height() > 0) {
                            val (fx, fy) = com.yasin.assistant.util.SendControl.fallbackPoint(
                                com.yasin.assistant.util.SendControl.Box(r.left, r.top, r.right, r.bottom),
                                dm.widthPixels, dm.heightPixels, kbTop
                            )
                            if (s.tap(fx.toFloat(), fy.toFloat())) secondTapped = true
                        }
                    } catch (e: Throwable) {}
                }
                if (!secondTapped) secondTapped = try { s.tapRatio(0.93f, 0.94f) } catch (e: Throwable) { false }
                if (secondTapped) { if (!tried.contains("coordinate")) tried.add("coordinate") }
            }
        }
        if (secondTapped) clicked = true
        val done2 = pollValue(2400) { proof().let { if (it.second) it else null } }
        if (done2 != null) return successText(done2)!!
        // 8. Honest failure with the exact FAILED line.
        val finalProof = proof()
        val tail = failedAt("verify_send", tried.distinct())
        return if (finalProof.first)
            "NOT CONFIRMED: the text left the box in ${hint.label} but no new message bubble was seen in the chat, so the send is not verified. Nothing is claimed as sent. Screen: ${briefScreen(s)} $tail"
        else if (clicked)
            "NOT CONFIRMED: AETHER tapped send in ${hint.label}, but the text is still in the box or the chat could not be read, so the send is not verified. Screen: ${briefScreen(s)} $tail"
        else
            "Error: no send button could be tapped in ${hint.label}. The text is still in the box. Screen: ${briefScreen(s)} $tail"
    }

    /** 1.19: which typing routes were tried, for the FAILED line. */
    private fun triedFromTyping(message: String): List<String> =
        if (com.yasin.assistant.util.TextChunks.needsClipboard(message)) listOf("clipboard", "set_text", "chunks")
        else listOf("set_text", "chunks", "clipboard")

    /** 1.18 send flow kept only as a fallback reference; the verified 1.19 flow above is used. */
    private suspend fun sendMessageLegacy(appIn: String, targetIn: String, message: String, autoSend: Boolean = false): String {
        val target = targetIn.trim().trim('`', '"', '\'').trim()
        if (appIn.isBlank()) return "Error: app name is empty."
        if (target.isEmpty()) return "Error: recipient name is empty."
        if (message.isBlank()) return "Error: message text is empty."
        // 1.16: an angry or meta remark for AETHER is never message text.
        if (com.yasin.assistant.util.IntentRouter.isRemark(message)) {
            return "Error: the text is a remark for AETHER, not a message to send. Nothing was sent. Do not type it into any message box."
        }
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor(appIn)
        val openErr = openAndWait(hint, appIn)
        if (openErr != null) return openErr
        // 1. Open the inbox / messages area when one is visible.
        val inbox = findId(s, hint.inboxIds) ?: findWord(s, hint.inbox, excluded = listOf("message", "মেসেজ"))
        if (inbox != null && svc.click(inbox)) delay(350)
        // 2. 1.16: already inside the right chat (header shows the contact name)? Use it at once.
        var chatBox: AccessibilityNodeInfo? = null
        var opened = false
        if (chatHeaderMatches(s, target)) {
            val mb0 = messageBox(s, hint)
            if (mb0 != null) { chatBox = mb0; opened = true }
        }
        // 3. Read the VISIBLE chat list first. Never search before looking at the rows on screen.
        var visibleRow = if (opened) null else findVisibleChatRow(s, target)
        if (visibleRow == null) {
            delay(450)
            visibleRow = findVisibleChatRow(s, target)
        }
        if (visibleRow != null) {
            svc.click(visibleRow)
            val mb = openRowToChat(s, hint, visibleRow)
            if (mb != null && chatHeaderMatches(s, target)) {
                chatBox = mb
                opened = true
            } else {
                // Wrong row or not a chat: go back and use the search box.
                try { svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                delay(300)
            }
        }
        // 3. Search only when the contact is not visible in the list.
        if (!opened) {
            var searchField = searchBox(s, hint)
            if (searchField == null) {
                val sBtn = findId(s, hint.searchIds) ?: findWord(s, hint.search)
                if (sBtn != null && svc.click(sBtn)) {
                    delay(300)
                    searchField = s.waitFor(1400) { n ->
                        try { isEditable(n) && !n.isPassword && n.isVisibleToUser } catch (e: Throwable) { false }
                    }
                }
            }
            if (searchField == null) {
                return "Error: could not find '$target' in ${hint.label} and no search box was found. Nothing was sent. Screen: ${briefScreen(s)}"
            }
            if (!typeIntoSearchBox(s, hint, searchField, target)) {
                return "Error: could not type '$target' in the ${hint.label} search box. Nothing was sent. Screen: ${briefScreen(s)}"
            }
            delay(220)
            s.submitTyped()
            s.waitFor(2400) { _ -> findVisibleChatRow(s, target) != null }
            var matched = findVisibleChatRow(s, target)
            // 1.16 imo fallback: if the chat list name is not found, look up the full phone contact name
            // (read-only) and search that ("Badsha" -> "Badsha M").
            if (matched == null) {
                val fullName = contactDisplayName(target)
                if (fullName != null && !fullName.equals(target, true)) {
                    val f2 = searchBox(s, hint)
                        ?: s.waitFor(1200) { n -> try { isEditable(n) && !n.isPassword && n.isVisibleToUser } catch (e: Throwable) { false } }
                    if (f2 != null && typeIntoSearchBox(s, hint, f2, fullName)) {
                        delay(220)
                        s.submitTyped()
                        s.waitFor(2400) { _ -> findVisibleChatRow(s, target) != null }
                        searchField = f2
                        matched = findVisibleChatRow(s, target)
                    }
                }
            }
            if (matched == null) {
                return "Error: no chat named '$target' was found in ${hint.label}. I did not open or message any other chat. Nothing was sent."
            }
            svc.click(matched)
            chatBox = openRowToChat(s, hint, matched, searchField) ?: messageBox(s, hint)
            if (chatBox == null || chatBox === searchField) {
                return "Error: the chat '$target' did not open in ${hint.label}. Nothing was sent. Screen: ${briefScreen(s)}"
            }
            // Verify the opened chat header name before typing. Never send into the wrong chat.
            if (!chatHeaderMatches(s, target)) {
                return "Error: the opened chat in ${hint.label} does not show the name '$target' in the header, so I did not type or send anything. Screen: ${briefScreen(s)}"
            }
            opened = true
        }
        val box = chatBox ?: messageBox(s, hint)
            ?: return "Error: the chat '$target' is open in ${hint.label} but the message box was not found. Nothing was sent."
        // Guard: never type the contact name into the message box. Clear any old draft first.
        if (box.text?.toString()?.trim().equals(target, true)) {
            svc.setText(box, "")
            delay(100)
        }
        // 4. Type the message in one go (replaces any old draft), verify, then send.
        val box2 = messageBox(s, hint) ?: box
        svc.tapNode(box2)
        delay(140)
        svc.setText(box2, "")
        delay(80)
        svc.setText(box2, message)
        delay(200)
        var typed = messageBox(s, hint)?.text?.toString().orEmpty()
        if (!typed.contains(message.take(30).trim(), true)) {
            val box3 = messageBox(s, hint) ?: box2
            svc.setText(box3, message)
            delay(200)
            typed = messageBox(s, hint)?.text?.toString().orEmpty()
        }
        val typedOk = typed.contains(message.take(30).trim(), true) && message.take(10).isNotBlank() && !typed.trim().equals(target, true)
        if (!typedOk) {
            return "Error: the message text did not appear in the ${hint.label} message box. Nothing was sent. Screen: ${briefScreen(s)}"
        }
        if (!autoSend) {
            if (!ask("Send ${hint.label} message?", "${hint.label} → $target\n$message")) {
                return "The user cancelled. The message is typed in ${hint.label} but NOT sent."
            }
        }
        // Snapshot of the thread before sending, so a new bubble / new timestamp / tick can be proven.
        val beforeTexts = HashSet<String>()
        for (n in visible(svc.allNodes())) {
            try {
                n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { beforeTexts.add(it) }
                n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { beforeTexts.add(it) }
            } catch (e: Throwable) {}
        }
        // 5. Send: arrow / id / aria "Send" / right of the box -> IME action -> coordinate tap.
        val boxAfter = messageBox(s, hint) ?: box2
        var clicked = tapSend(s, hint, boxAfter)
        // Wait up to 3.5 s for proof: box empty, or the message bubble, or a new bubble/tick in the thread.
        fun verified(): Triple<Boolean, Boolean, Boolean> {
            val cur = messageBox(s, hint)?.text?.toString().orEmpty()
            val boxEmpty = !cur.contains(message.take(20).trim(), true) || message.take(10).isBlank()
            var newBubble = false
            var tick = false
            for (n in visible(svc.allNodes())) {
                try {
                    if (isEditable(n)) continue
                    val t = n.text?.toString()?.trim().orEmpty()
                    val d = n.contentDescription?.toString()?.trim().orEmpty()
                    // 1.16.1: only a NEW bubble or a NEW tick proves the send (an old same-text bubble does not).
                    if (t.isNotEmpty() && t !in beforeTexts && t.contains(message.take(12).trim(), true)) newBubble = true
                    val tickNode = com.yasin.assistant.util.NodeFinder.isTick(t) || com.yasin.assistant.util.NodeFinder.isTick(d)
                    if (tickNode && t !in beforeTexts && d !in beforeTexts) tick = true
                } catch (e: Throwable) {}
            }
            return Triple(boxEmpty, newBubble, tick)
        }
        var boxEmpty = false
        var bubble = false
        var tick = false
        val end = System.currentTimeMillis() + 3500
        while (System.currentTimeMillis() < end) {
            delay(130)
            val v = verified()
            boxEmpty = v.first; bubble = v.second; tick = v.third
            if (bubble || tick) break
        }
        if (bubble) return "Message sent to '$target' on ${hint.label} (verified: a new message bubble appeared in the thread)."
        // Second round: one more IME action and a coordinate tap on the input bar.
        if (!boxEmpty) {
            try { s.submitTyped() } catch (e: Throwable) {}
            svc.tapRatio(0.93f, 0.94f)
            val end2 = System.currentTimeMillis() + 2200
            while (System.currentTimeMillis() < end2) {
                delay(130)
                val v = verified()
                boxEmpty = v.first; bubble = v.second; tick = v.third
                if (bubble || tick) break
            }
            clicked = true
        }
        if (bubble) return "Message sent to '$target' on ${hint.label} (verified: a new message bubble appeared in the thread)."
        // Box empty alone is NOT proof that the message was sent: report it honestly as unconfirmed.
        return if (boxEmpty)
            "NOT CONFIRMED: AETHER tapped send in ${hint.label} and the text left the box, but no new message bubble or tick was seen in the thread, so the send is not verified. Screen: ${briefScreen(s)}"
        else if (clicked)
            "NOT CONFIRMED: AETHER tapped send in ${hint.label}, but the text is still in the box or the thread could not be read, so the send is not verified. Screen: ${briefScreen(s)}"
        else
            "AETHER could not confirm the send in ${hint.label}. The text may still be in the box. Screen: ${briefScreen(s)}"
    }

    /**
     * 1.16 CALL flow (WhatsApp, imo and other chat apps): open the chat or contact, tap the call icon,
     * wait for the real call screen (Calling / Ringing / 00:0) and verify. NEVER types into a message box.
     */
    suspend fun callInApp(appIn: String, targetIn: String): String {
        if (stopped()) return stopLine()
        val target = targetIn.trim()
        if (target.isEmpty()) return "Error: contact name is empty."
        if (com.yasin.assistant.util.IntentRouter.looksLikeFakeTarget(target)) {
            return "Error: '$target' is not a contact name; it reads like a complaint or command. I did not call or search anyone."
        }
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor(appIn)
        if (appIn.isNotBlank()) {
            val openErr = openAndWait(hint, appIn)
            if (openErr != null) return openErr
        }
        // 1. Already inside the right chat?
        var inChat = chatHeaderMatches(s, target)
        if (!inChat) {
            val inbox = findId(s, hint.inboxIds) ?: findWord(s, hint.inbox, excluded = listOf("message", "মেসেজ"))
            if (inbox != null && s.click(inbox)) delay(350)
            var row = findVisibleChatRow(s, target)
            if (row == null) { delay(450); row = findVisibleChatRow(s, target) }
            if (row != null) {
                s.click(row)
                delay(900)
                inChat = chatHeaderMatches(s, target)
                if (!inChat) {
                    // imo profile page: tap the exact Message button to reach the chat
                    val msgBtn = findExact(s, listOf("Message", "Send message", "Chat", "মেসেজ"))
                    if (msgBtn != null && s.click(msgBtn)) { delay(800); inChat = chatHeaderMatches(s, target) }
                }
            }
        }
        // 2. Search when the contact is not in the visible list.
        if (!inChat) {
            var searchField = searchBox(s, hint)
            if (searchField == null) {
                val sBtn = findId(s, hint.searchIds) ?: findWord(s, hint.search)
                if (sBtn != null && s.click(sBtn)) {
                    delay(320)
                    searchField = s.waitFor(1400) { n ->
                        try { isEditable(n) && !n.isPassword && n.isVisibleToUser } catch (e: Throwable) { false }
                    }
                }
            }
            if (searchField != null && typeFast(s, searchField, target)) {
                delay(220)
                s.submitTyped()
                s.waitFor(2400) { _ -> findVisibleChatRow(s, target) != null }
                var matched = findVisibleChatRow(s, target)
                if (matched == null) {
                    val fullName = contactDisplayName(target)
                    if (fullName != null && !fullName.equals(target, true)) {
                        val f2 = searchBox(s, hint) ?: searchField
                        if (typeFast(s, f2, fullName)) {
                            delay(220); s.submitTyped()
                            s.waitFor(2400) { _ -> findVisibleChatRow(s, target) != null }
                            matched = findVisibleChatRow(s, target)
                        }
                    }
                }
                if (matched != null) {
                    s.click(matched)
                    delay(950)
                    inChat = chatHeaderMatches(s, target)
                    if (!inChat) {
                        val msgBtn = findExact(s, listOf("Message", "Send message", "Chat", "মেসেজ"))
                        if (msgBtn != null && s.click(msgBtn)) { delay(800); inChat = true }
                    }
                    if (inChat) {
                        // profile pages (imo) show a Call button directly; chat headers show a phone icon.
                    }
                }
            }
        }
        // 3. Tap the call icon (profile "Call" / "Voice call" / "Audio call" or the header phone icon).
        val callNode = find { n ->
            try {
                if (!n.isVisibleToUser || isEditable(n)) return@find false
                val t = n.text?.toString()?.trim().orEmpty().lowercase()
                val d = n.contentDescription?.toString()?.trim().orEmpty().lowercase()
                val rid = n.viewIdResourceName.orEmpty().lowercase()
                val label = if (t.isNotEmpty()) t else d
                (label == "call" || label == "voice call" || label == "audio call" || label == "কল" ||
                    label == "ভয়েস কল" || label == "অডিও কল" || label == "call now") ||
                    (n.isClickable && (rid.contains("call_btn") || rid.contains("voice_call") || rid.contains("audio_call") || rid.endsWith("/call") || rid.contains("callbutton") || rid.contains("btn_call") || rid.contains("phone_call"))) ||
                    (n.isClickable && (d == "call" || d == "voice call" || d == "audio call"))
            } catch (e: Throwable) { false }
        }
        if (callNode != null) {
            s.click(callNode, 0.93f, 0.08f)
            delay(700)
        }
        // 4. Verify the real call screen (Calling / Ringing / 00:0 / End call).
        val onCall = s.waitFor(6500) { n ->
            try {
                if (!n.isVisibleToUser) return@waitFor false
                val t = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).lowercase()
                t.contains("calling") || t.contains("ringing") || t.contains("dialing") || t.contains("00:0") ||
                    t.contains("end call") || t.contains("hang up") || t.contains("কল চলছে") || t.contains("হ্যাং আপ")
            } catch (e: Throwable) { false }
        }
        if (onCall != null) {
            return "Call started to '$target' on ${hint.label} (verified: the call screen shows Calling/Ringing)."
        }
        // 5. Fallback: the real phone number from contacts, through the phone dialer.
        val num = contactNumber(target)
        if (num != null) {
            val canCall = context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val action = if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val ok = try {
                context.startActivity(Intent(action, Uri.parse("tel:" + Uri.encode(num))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) { false }
            if (ok) return "Call opened for '$target' ($num) in the phone dialer (the app call button was not found in ${hint.label})."
        }
        return "Error: the call button was not found for '$target' in ${hint.label} and no phone number matched. Nothing was dialed. Screen: ${briefScreen(s)}"
    }

    private fun isYtChrome(t: String): Boolean {
        val l = t.trim().lowercase()
        if (l.isEmpty()) return true
        return l in setOf(
            "all", "shorts", "videos", "home", "subscriptions", "you", "search", "filter", "latest", "popular", "live",
            "music", "gaming", "news", "sports", "learning", "podcasts", "fashion", "beauty", "explore", "trending",
            "skip ads", "skip ad", "ad", "sponsored", "go back", "home", "shorts", "create"
        )
    }

    private fun ytLabels(n: AccessibilityNodeInfo): List<String> = try {
        listOfNotNull(n.contentDescription?.toString(), n.text?.toString()).filter { it.isNotBlank() }
    } catch (e: Throwable) { emptyList() }

    /** 1.16.1: a Pause control in the mini-player bar (bottom of screen) does not prove the main video plays. */
    private fun ytPauseVisible(s: AssistantAccessibilityService): Boolean {
        val h = context.resources.displayMetrics.heightPixels
        return visible(s.allNodes()).any { n ->
            try {
                if (isEditable(n)) return@any false
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                r.top < (h * 0.78f).toInt() && ytLabels(n).any { com.yasin.assistant.util.YouTubeCheck.isPauseControl(it) }
            } catch (e: Throwable) { false }
        }
    }

    /** 1.19.3: elapsed time in the player area (top ~55% of the screen) parsed to seconds. */
    private fun ytClock(s: AssistantAccessibilityService): Int? {
        val h = context.resources.displayMetrics.heightPixels
        val found = ArrayList<Triple<Int, Int, Int>>()
        for (n in visible(s.allNodes())) {
            try {
                if (isEditable(n)) continue
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                if (r.top < 0 || r.top > h * 0.55f) continue
                val t = n.text?.toString()?.trim().orEmpty()
                val sec = com.yasin.assistant.util.YouTubeCheck.clockSeconds(t) ?: continue
                found.add(Triple(sec, r.top, r.left))
            } catch (e: Throwable) {}
        }
        return found.minWithOrNull(compareBy<Triple<Int, Int, Int>> { it.second }.thenBy { it.third })?.first
    }

    /** 1.19.3: poll a fast playing check, then one elapsed-time proof before giving up. */
    private suspend fun pollPlayProof(s: AssistantAccessibilityService, timeoutMs: Long, playingNow: () -> Boolean): String? {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (stopped()) return null
            s.refresh()
            if (playingNow()) return "pause control"
            if (System.currentTimeMillis() >= end) return ytPlayingProof(s)
            delay(150)
        }
    }

    /**
     * 1.19.3: playing proof. The video counts as playing only when the player is open AND the Pause
     * control is visible OR the elapsed time really moves (re-read after ~1.5 s).
     */
    private suspend fun ytPlayingProof(s: AssistantAccessibilityService): String? {
        s.refresh()
        if (ytPauseVisible(s)) return "Pause control is visible"
        val c1 = ytClock(s) ?: return null
        delay(1500)
        s.refresh()
        if (ytPauseVisible(s)) return "Pause control is visible"
        val c2 = ytClock(s) ?: return null
        return if (c2 != c1) "elapsed time is moving ($c1 s -> $c2 s)" else null
    }

    /** A mini player bar is on screen (media control low on the screen, no watch-screen Like/Subscribe row). */
    private fun ytMiniPresent(s: AssistantAccessibilityService): Boolean {
        val dm = context.resources.displayMetrics
        val hasWatch = visible(s.allNodes()).any { n ->
            try {
                !isEditable(n) && ytLabels(n).any {
                    com.yasin.assistant.util.YouTubeCheck.isLikeButton(it) || com.yasin.assistant.util.YouTubeCheck.isLiked(it) ||
                        com.yasin.assistant.util.YouTubeCheck.isSubscribeButton(it) || com.yasin.assistant.util.YouTubeCheck.isSubscribed(it)
                }
            } catch (e: Throwable) { false }
        }
        if (hasWatch) return false
        return visible(s.allNodes()).any { n ->
            try {
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                val l = ytLabels(n).joinToString(" ").lowercase()
                r.top > dm.heightPixels * 0.55 && r.width() > 0 && l.isNotEmpty() &&
                    (l.contains("mini") || com.yasin.assistant.util.YouTubeCheck.isPauseControl(l) || com.yasin.assistant.util.YouTubeCheck.isPlayControl(l) || l.contains("next video") || l.contains("skip next"))
            } catch (e: Throwable) { false }
        }
    }

    /** 1.16.1: close a mini player and VERIFY it is gone (close X, then back, up to 2 tries). */
    private suspend fun closeMiniPlayer(s: AssistantAccessibilityService) {
        try {
            for (tryNo in 0 until 3) {
                s.refresh()
                if (!ytMiniPresent(s)) return
                val closeX = find { n ->
                    try {
                        if (!n.isVisibleToUser || isEditable(n)) return@find false
                        val l = (n.contentDescription?.toString().orEmpty() + " " + n.text?.toString().orEmpty()).trim().lowercase()
                        l == "close" || l == "close miniplayer" || l == "close mini player" || l == "মিনি প্লেয়ার বন্ধ করুন"
                    } catch (e: Throwable) { false }
                }
                if (closeX != null && s.click(closeX)) delay(600)
                else {
                    s.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    delay(700)
                }
            }
        } catch (e: Throwable) {}
    }

    /**
     * 1.16 YouTube: search, pick the best title match, open the watch screen, verify playing, then
     * like / subscribe / comment with a real state check after every step. Never claims a step it
     * did not verify. options = comma list: like,subscribe,comment (comment text comes from text).
     */
    /**
     * 1.20.6: while a YouTube ad plays, keep checking: tap Skip as soon as it is visible,
     * and close the Sponsored / feedback panel with its own X. Stops as soon as no ad is on screen.
     */
    /**
     * 1.20.7: tap ONLY a real Skip button, at the centre of its own box, only on a clickable button node.
     * Never tap the ad body, the video area, the ad link, a preview card, an image or the Sponsored area.
     * The target is re-checked on a fresh tree just before the tap. If Skip is not there, only wait.
     */
    private fun adButtonBox(n: AccessibilityNodeInfo, dm: android.util.DisplayMetrics): android.graphics.Rect? {
        return try {
            if (isEditable(n) || !n.isVisibleToUser) return null
            val r = android.graphics.Rect()
            n.getBoundsInScreen(r)
            if (r.width() <= 0 || r.height() <= 0) return null
            // A Skip button is small. A big box is the player/ad body, never a button.
            if (r.width() > dm.widthPixels * 0.45f || r.height() > dm.heightPixels * 0.16f) return null
            // It must be clickable itself or have a clickable parent within 3 levels.
            var clickable = false
            var cur: AccessibilityNodeInfo? = n
            var lvl = 0
            while (cur != null && lvl < 4) {
                if (try { cur.isClickable } catch (e: Throwable) { false }) { clickable = true; break }
                cur = try { cur.parent } catch (e: Throwable) { null }
                lvl++
            }
            if (!clickable) return null
            r
        } catch (e: Throwable) { null }
    }

    private fun isSkipButtonLabel(n: AccessibilityNodeInfo): Boolean {
        val labels = ytLabels(n)
        if (labels.isEmpty()) return false
        if (labels.size > 1) {
            // The node carries two different texts: it is a container, not the Skip button itself.
            val a = labels[0].trim().lowercase(); val b = labels[1].trim().lowercase()
            if (a != b) return false
        }
        val l = labels.first().trim().lowercase()
        // Links, site labels and panel words are never the Skip button.
        if (l.contains("http") || l.contains("www") || l.contains(".com") || l.contains("visit") || l.contains("learn more") ||
            l.contains("sponsored") || l.contains("feedback") || l.contains("site") || l.contains("download")) return false
        return com.yasin.assistant.util.YouTubeAd.isSkipLabel(l)
    }

    private fun isPanelCloseLabel(n: AccessibilityNodeInfo): Boolean {
        val labels = ytLabels(n).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (labels.isEmpty()) return false
        val desc = try { n.contentDescription?.toString().orEmpty().trim().lowercase() } catch (e: Throwable) { "" }
        val hit = labels.any { com.yasin.assistant.util.YouTubeAd.isCloseLabel(it) } ||
            desc == "close" || desc == "dismiss" || desc == "close ad" || desc == "hide ad"
        if (!hit) return false
        // Must be a real small button, not a text line inside the ad.
        if (labels.any { it.length > 16 }) return false
        return true
    }

    private suspend fun skipAdsAndPanels(vc: AssistantAccessibilityService): Boolean {
        var acted = false
        val dm = context.resources.displayMetrics
        for (round in 0 until 24) {
            if (stopped()) return acted
            vc.refresh()
            val nodes = visible(vc.allNodes())
            // 1. Real Skip button only.
            var tappedSkip = false
            for (n in nodes) {
                if (!isSkipButtonLabel(n)) continue
                val box = adButtonBox(n, dm) ?: continue
                val cx = box.centerX().toFloat(); val cy = box.centerY().toFloat()
                // Re-read the tree and prove a Skip button with the same box is still there.
                vc.refresh()
                val again = visible(vc.allNodes()).firstOrNull { x ->
                    isSkipButtonLabel(x) && adButtonBox(x, dm)?.let { r ->
                        kotlin.math.abs(r.centerX() - box.centerX()) <= 24 && kotlin.math.abs(r.centerY() - box.centerY()) <= 24
                    } == true
                }
                if (again == null) continue
                // Tap the centre of the button box with a real gesture; click action as fallback.
                val ok = try { vc.tap(cx, cy) } catch (e: Throwable) { false } || vc.click(again)
                if (ok) { acted = true; tappedSkip = true; delay(550); break }
            }
            if (tappedSkip) continue
            // 2. Sponsored / feedback panel: close ONLY its own nearby small X button.
            val panels = nodes.filter { n ->
                try { !isEditable(n) && n.isVisibleToUser && ytLabels(n).any { com.yasin.assistant.util.YouTubeAd.isPanelText(it) } } catch (e: Throwable) { false }
            }
            var closedPanel = false
            for (panel in panels) {
                val pr = android.graphics.Rect(); try { panel.getBoundsInScreen(pr) } catch (e: Throwable) { continue }
                if (pr.width() <= 0 || pr.height() <= 0) continue
                val pcx = pr.centerX().toFloat(); val pcy = pr.centerY().toFloat()
                var best: AccessibilityNodeInfo? = null
                var bestBox: android.graphics.Rect? = null
                var bestD = Float.MAX_VALUE
                for (n in nodes) {
                    if (!isPanelCloseLabel(n)) continue
                    val r = adButtonBox(n, dm) ?: continue
                    // The X must be a small square, not a wide bar.
                    if (r.width() > dm.widthPixels * 0.22f || r.height() > dm.widthPixels * 0.22f) continue
                    val dx = r.centerX() - pcx; val dy = r.centerY() - pcy
                    val d = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (d < 420f * dm.density && d < bestD) { bestD = d; best = n; bestBox = r }
                }
                if (best != null && bestBox != null) {
                    val ok = try { vc.tap(bestBox.centerX().toFloat(), bestBox.centerY().toFloat()) } catch (e: Throwable) { false } || vc.click(best)
                    if (ok) { acted = true; closedPanel = true; delay(450); break }
                }
            }
            if (closedPanel) continue
            // 3. Still an ad but no button yet: wait and check again. Never tap anything else.
            val adLike = nodes.any { n ->
                try { ytLabels(n).any { l ->
                    val x = l.trim().lowercase()
                    com.yasin.assistant.util.YouTubeAd.isSkipLabel(x) || com.yasin.assistant.util.YouTubeAd.isPanelText(x) || x == "ad" || x == "ads" || x.startsWith("ad ·") || x == "advertisement"
                } } catch (e: Throwable) { false }
            }
            if (adLike && round < 20) { delay(600); continue }
            break
        }
        return acted
    }

    suspend fun youtubeFlow(query: String, commentText: String, optionsIn: String, seconds: Int, autoSend: Boolean = false): String {
        if (stopped()) return stopLine()
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        // 1.20.1: clean the command sentence to real search words and try other queries by itself
        // (cleaned query, music-style variant, shorter fallback). Never stop at the first bad query
        // and never ask Yasin to name the song again.
        val list = com.yasin.assistant.util.YouTubeSearch.queryCandidates(query)
            .ifEmpty { listOf(query.trim()).filter { it.isNotEmpty() } }
            .ifEmpty { listOf("") }
        var last = ""
        for ((i, q) in list.withIndex()) {
            if (stopped()) return stopLine()
            if (i > 0) {
                // Fresh tree and a short wait before the next search path; reopen the search screen if needed.
                try {
                    val s = AssistantAccessibilityService.instance
                    s?.refresh()
                    delay(350)
                    s?.refresh()
                } catch (e: Throwable) {}
            }
            val r = youtubeFlowOnce(q, commentText, optionsIn, seconds, autoSend)
            if (!com.yasin.assistant.core.ExcuseGuard.isFailureResult(r)) return r
            last = r
        }
        // Fresh retry of the first cleaned query once (1.19.4 whole-flow retry), then report the real error.
        try {
            val s = AssistantAccessibilityService.instance
            s?.refresh()
            delay(400)
            s?.refresh()
        } catch (e: Throwable) {}
        val firstQ = list.first()
        val retry = youtubeFlowOnce(firstQ, commentText, optionsIn, seconds, autoSend)
        if (!com.yasin.assistant.core.ExcuseGuard.isFailureResult(retry)) return retry
        return retry.ifBlank { last }
    }

    private suspend fun youtubeFlowOnce(query: String, commentText: String, optionsIn: String, seconds: Int, autoSend: Boolean = false): String {
        if (stopped()) return stopLine()
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val vc = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor("youtube")
        val openErr = openAndWait(hint, "youtube")
        if (openErr != null) return "YouTube task FAILED at: open_app ($openErr)"
        // 1.19.4: verify the real foreground package (not just a launch tap); reopen once if it is not in front.
        var fg = try { vc.currentPackage() } catch (e: Throwable) { "" }
        if (fg != "com.google.android.youtube") {
            delay(700)
            val again = openAndWait(hint, "youtube")
            if (again != null) return "YouTube task FAILED at: open_app ($again)"
            delay(600)
            fg = try { vc.currentPackage() } catch (e: Throwable) { "" }
        }
        if (fg != "com.google.android.youtube") {
            return "YouTube task FAILED at: open_app. YouTube is not in front; the phone shows '$fg' instead (expected com.google.android.youtube). Screen: ${briefScreen(vc)}"
        }
        dismissPopups(vc)
        vc.refresh()
        val opts = optionsIn.lowercase()
        val wantLike = opts.contains("like")
        val wantSub = opts.contains("subscribe") || opts.contains("sub")
        val wantComment = opts.contains("comment") || commentText.isNotBlank()
        val lines = ArrayList<String>()
        closeMiniPlayer(vc)
        // 1.16.1: never continue on top of a stale mini player video.
        if (ytMiniPresent(vc)) return "YouTube task FAILED at: close mini player. A mini player stayed on screen, so the video was not opened. Screen: ${briefScreen(vc)}"
        // 2. Search and pick the best title match.
        if (query.isNotBlank()) {
            // 1.19.3: the search entry picker knows "Search YouTube" (magnifier) and never taps "Voice search" (mic).
            fun ytNodeSnapshot(): Pair<List<com.yasin.assistant.util.YouTubeSearch.Node>, List<AccessibilityNodeInfo>> {
                val pures = ArrayList<com.yasin.assistant.util.YouTubeSearch.Node>()
                val reals = ArrayList<AccessibilityNodeInfo>()
                for (n in visible(vc.allNodes())) {
                    try {
                        val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                        if (r.width() <= 0 || r.height() <= 0) continue
                        pures.add(
                            com.yasin.assistant.util.YouTubeSearch.Node(
                                text = n.text?.toString().orEmpty(),
                                desc = n.contentDescription?.toString().orEmpty(),
                                id = n.viewIdResourceName.orEmpty(),
                                clickable = n.isClickable,
                                editable = isEditable(n),
                                className = n.className?.toString().orEmpty(),
                                left = r.left, top = r.top, right = r.right, bottom = r.bottom
                            )
                        )
                        reals.add(n)
                    } catch (e: Throwable) {}
                }
                return pures to reals
            }
            fun ytSearchField(): AccessibilityNodeInfo? {
                val snap = ytNodeSnapshot()
                val idx = com.yasin.assistant.util.YouTubeSearch.pickSearchField(snap.first) ?: return null
                return snap.second.getOrNull(idx)
            }
            fun voiceOverlayOpen(): Boolean {
                val lines = ArrayList<String>()
                for (n in visible(vc.allNodes())) {
                    try {
                        val l = (n.text?.toString()?.trim().orEmpty() + " " + n.contentDescription?.toString()?.trim().orEmpty()).trim()
                        if (l.isNotEmpty()) lines.add(l)
                    } catch (e: Throwable) {}
                }
                return com.yasin.assistant.util.YouTubeSearch.isVoiceOverlay(lines)
            }
            val searchTried = ArrayList<String>()
            var field: AccessibilityNodeInfo? = ytSearchField()
            if (field == null) {
                // Fresh snapshot on each attempt; skip nodes already tried (by tag).
                val triedTags = HashSet<String>()
                for (attempt in 0 until 3) {
                    vc.refresh()
                    val fresh = ytNodeSnapshot()
                    val ranked = com.yasin.assistant.util.YouTubeSearch.rankSearchEntries(fresh.first)
                    val idx = ranked.firstOrNull { i ->
                        val pure = fresh.first.getOrNull(i)
                        pure != null && com.yasin.assistant.util.YouTubeSearch.entryTag(pure) !in triedTags
                    } ?: break
                    val node = fresh.second.getOrNull(idx) ?: break
                    val pure = fresh.first.getOrNull(idx) ?: break
                    if (voiceOverlayOpen()) {
                        vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                        delay(450)
                    }
                    val tag = com.yasin.assistant.util.YouTubeSearch.entryTag(pure)
                    triedTags.add(tag)
                    searchTried.add(tag)
                    if (vc.click(node)) field = pollValue(2800) { vc.refresh(); ytSearchField() }
                    if (field != null) break
                    // The tap did not open the search screen: press Back and retry with the next strategy.
                    vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    delay(500)
                    vc.refresh()
                    field = ytSearchField()
                    if (field != null) break
                }
            }
            // 1.20.6: search box not found -> back/home, reopen YouTube, tap the search icon again.
            if (field == null) {
                for (r in 0 until 2) {
                    if (stopped()) return stopLine()
                    vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); delay(350)
                    vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); delay(350)
                    openAndWait(hint, "youtube"); delay(800)
                    dismissPopups(vc); vc.refresh()
                    field = ytSearchField()
                    if (field != null) break
                    val fresh = ytNodeSnapshot()
                    val idx = com.yasin.assistant.util.YouTubeSearch.rankSearchEntries(fresh.first).firstOrNull()
                    if (idx != null) {
                        val node = fresh.second.getOrNull(idx)
                        if (node != null && vc.click(node)) field = pollValue(2800) { vc.refresh(); ytSearchField() }
                        if (field != null) break
                    }
                }
            }
            // Other way: no search box at all -> open the YouTube search results directly with the words.
            var viaSearchUrl = false
            if (field == null) {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
                        .setPackage("com.google.android.youtube")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    viaSearchUrl = true
                } catch (e: Exception) {
                    // fall through to the honest error below
                }
            }
            if (field == null && !viaSearchUrl) {
                val tried = if (searchTried.isEmpty()) listOf("search_field") else searchTried.distinct()
                return "Error: the YouTube search box was not found and the search link could not open. Nothing was played. Tried: ${(tried + "search_icon").distinct()}. Screen: ${briefScreen(vc)} ${failedAt("search", tried)}"
            }
            // 1.20.1: shared clear + type helper; verify the real search field shows the words.
            if (field != null) {
                val ytRoutes = ArrayList<String>()
                val typed = robustType(
                    vc, field, query,
                    pick = { vc.refresh(); ytSearchField() },
                    verify = { com.yasin.assistant.util.SearchField.typingLanded(query, it) },
                    routes = ytRoutes,
                    clearFirst = true
                )
                if (!typed) {
                    return "Error: could not type the search words on YouTube after trying ${ytRoutes.joinToString(", ")}. Nothing was played. Screen: ${briefScreen(vc)} ${failedAt("search", ytRoutes.distinct())}"
                }
            }
            // 1.20.1: submit the search with several paths, not one blind IME call: keyboard action,
            // visible suggestion, explicit Search button, then IME action again.
            pollUntil("search") { vc.refresh(); try { vc.imeTop() > 0 } catch (e: Throwable) { false } }
            val submits = ArrayList<String>()
            val dm = context.resources.displayMetrics
            fun ytCandidateLabel(n: AccessibilityNodeInfo): String {
                val t = try { n.text?.toString()?.trim().orEmpty() } catch (e: Throwable) { "" }
                if (t.isNotEmpty()) return t
                return try { n.contentDescription?.toString()?.trim().orEmpty() } catch (e: Throwable) { "" }
            }
            fun collectCandidates(): List<AccessibilityNodeInfo> {
                vc.refresh()
                return visible(vc.allNodes()).filter { n ->
                    try {
                        if (isEditable(n)) return@filter false
                        val t = ytCandidateLabel(n)
                        val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                        // 1.21.1: real result titles can be short (2+ chars) and may sit in contentDescription.
                        t.length in 2..160 && !isYtChrome(t) && r.top > dm.heightPixels * 0.12 && r.bottom < dm.heightPixels * 0.90 && r.width() > 0 &&
                            !t.lowercase().let { it == "shorts" || it == "sponsored" || it.contains("sponsored") || it.contains(" sponsored") }
                    } catch (e: Throwable) { false }
                }.sortedBy { n -> try { val r = android.graphics.Rect(); n.getBoundsInScreen(r); r.top } catch (e: Throwable) { 0 } }
            }
            fun findSuggestion(): AccessibilityNodeInfo? = visible(vc.allNodes()).firstOrNull { n ->
                try {
                    if (isEditable(n) || !n.isVisibleToUser) return@firstOrNull false
                    val t = n.text?.toString()?.trim().orEmpty()
                    val q = query.take(24)
                    t.length in 2..120 && t.contains(q, true) && t != "Search" && t != "খুঁজুন" && !isYtChrome(t)
                } catch (e: Throwable) { false }
            }
            var candidates: List<AccessibilityNodeInfo> = emptyList()
            if (viaSearchUrl) {
                delay(900)
                candidates = pollValue(4800) { vc.refresh(); collectCandidates().takeIf { it.isNotEmpty() } } ?: emptyList()
            }
            if (!viaSearchUrl) {
            // Path 1: keyboard search action (IME enter / search button).
            submits.add("ime_enter")
            try { vc.submitTyped() } catch (e: Throwable) {}
            candidates = pollValue(3000) { collectCandidates().takeIf { it.isNotEmpty() } } ?: emptyList()
            // Path 2: tap the visible suggestion that holds the search words.
            if (candidates.isEmpty()) {
                val sug = findSuggestion()
                if (sug != null && vc.click(sug)) {
                    submits.add("suggestion")
                    candidates = pollValue(3200) { collectCandidates().takeIf { it.isNotEmpty() } } ?: emptyList()
                }
            }
            // Path 3: explicit Search / খুঁজুন button on screen (never the editable field).
            if (candidates.isEmpty()) {
                val btn = visible(vc.allNodes()).firstOrNull { n ->
                    try {
                        if (isEditable(n) || !n.isVisibleToUser || !n.isClickable) return@firstOrNull false
                        val t = n.text?.toString()?.trim().orEmpty().lowercase()
                        val d = n.contentDescription?.toString()?.trim().orEmpty().lowercase()
                        (t == "search" || t == "খুঁজুন" || d == "search" || d == "search youtube" || d == "খুঁজুন") &&
                            !d.contains("voice") && !d.contains("মাইক") && !d.contains("mic")
                    } catch (e: Throwable) { false }
                }
                if (btn != null && vc.click(btn)) {
                    submits.add("search_button")
                    candidates = pollValue(3200) { collectCandidates().takeIf { it.isNotEmpty() } } ?: emptyList()
                }
            }
            // Path 4: focus the field again and send the IME action again, then poll longer.
            if (candidates.isEmpty()) {
                val f2 = ytSearchField()
                if (f2 != null) {
                    try { f2.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (e: Throwable) {}
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        try { f2.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) } catch (e: Throwable) {}
                        submits.add("ime_action")
                    }
                }
                candidates = pollValue(3600) { collectCandidates().takeIf { it.isNotEmpty() } } ?: emptyList()
            }
            }
            if (candidates.isEmpty()) {
                val tried = if (viaSearchUrl) listOf("search_link") else if (submits.isEmpty()) listOf("ime_enter", "suggestion", "search_button") else submits.distinct()
                return "Error: no YouTube search results appeared for '$query' (typed: ${if (viaSearchUrl) "no, search link used" else "yes"}; submit tried: $tried). Nothing was played. Screen: ${briefScreen(vc)} ${failedAt("search", tried)}"
            }
            closeMiniPlayer(vc)
            if (ytMiniPresent(vc)) return "YouTube task FAILED at: close mini player. A mini player stayed on the results page, so the video was not opened. Screen: ${briefScreen(vc)}"
            val titles = candidates.map { ytCandidateLabel(it) }.distinct()
            // 1.20.9: open ONLY the result whose title best matches Yasin's words. Never a random
            // first result and never a blind coordinate tap (those opened wrong videos).
            val bestIdx = com.yasin.assistant.util.YouTubeGuard.bestTitleIndex(query, titles)
            if (bestIdx < 0) {
                return "Error: no YouTube search result matched the title '$query'. Nothing was opened. Results: ${titles.take(6).joinToString(" | ")}. ${failedAt("search", listOf("title_match"))}"
            }
            val chosenTitle = titles[bestIdx]
            val titleNode = candidates.firstOrNull { ytCandidateLabel(it) == chosenTitle }
            val openedTap = titleNode != null && vc.click(titleNode)
            if (!openedTap) {
                return "Error: the best matching result '$chosenTitle' for '$query' could not be tapped. Nothing was played. Screen: ${briefScreen(vc)} ${failedAt("search", listOf("title_match"))}"
            }
        }
        // 2. Wait for the real watch screen (player control + Like / Subscribe / comment row).
        // 1.16.1: a watch screen needs a real player control or the Like/Subscribe buttons, not any title word "like".
        fun watchReady(): Boolean = visible(vc.allNodes()).any { n ->
            try {
                if (isEditable(n)) return@any false
                ytLabels(n).any { l ->
                    val t = l.lowercase().trim()
                    com.yasin.assistant.util.YouTubeCheck.isPauseControl(l) || com.yasin.assistant.util.YouTubeCheck.isPlayControl(l) ||
                        com.yasin.assistant.util.YouTubeCheck.isLikeButton(l) || com.yasin.assistant.util.YouTubeCheck.isSubscribeButton(l) ||
                        com.yasin.assistant.util.YouTubeCheck.isSubscribed(l) || t.contains("add a comment") || t == "comments" || t == "মন্তব্য"
                }
            } catch (e: Throwable) { false }
        }
        // 1.20.9: target-video guards. Every tap/type/like/comment first proves the screen is the
        // real watch page of the requested video (title match, not a Shorts/Reels player).
        fun ytTopLabels(): List<String> {
            val h = context.resources.displayMetrics.heightPixels
            val out = ArrayList<String>()
            for (n in visible(vc.allNodes())) {
                try {
                    if (isEditable(n)) continue
                    val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                    if (r.top >= 0 && r.top < h * 0.24f) {
                        val t = n.text?.toString().orEmpty().trim(); val d = n.contentDescription?.toString().orEmpty().trim()
                        if (t.isNotEmpty()) out.add(t)
                        if (d.isNotEmpty()) out.add(d)
                    }
                } catch (e: Throwable) {}
            }
            return out
        }
        fun shortsNow(): Boolean {
            val ids = ArrayList<String>()
            for (n in visible(vc.allNodes())) {
                try { n.viewIdResourceName?.let { if (it.isNotEmpty()) ids.add(it) } } catch (e: Throwable) {}
            }
            return com.yasin.assistant.util.YouTubeGuard.isShorts(ytTopLabels(), ids)
        }
        fun watchTexts(): List<String> = visible(vc.allNodes()).mapNotNull { n ->
            try {
                if (isEditable(n)) null else ytLabels(n).joinToString(" ").trim().takeIf { it.isNotEmpty() }
            } catch (e: Throwable) { null }
        }
        fun titleMatchesNow(): Boolean {
            if (query.isBlank()) return true
            if (com.yasin.assistant.util.YouTubeGuard.titleMatchesAny(query, watchTexts())) return true
            // The title can be split over two nodes; join the top half text and compare once more.
            val h = context.resources.displayMetrics.heightPixels
            val top = StringBuilder()
            for (n in visible(vc.allNodes())) {
                try {
                    if (isEditable(n)) continue
                    val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                    if (r.top >= 0 && r.top < h * 0.55f) {
                        val l = ytLabels(n).joinToString(" ")
                        if (l.isNotBlank()) top.append(l).append(' ')
                    }
                } catch (e: Throwable) {}
            }
            return top.isNotBlank() && com.yasin.assistant.util.YouTubeGuard.titleMatches(query, top.toString())
        }
        suspend fun reopenBySearch(): Boolean {
            if (stopped()) return false
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
                    .setPackage("com.google.android.youtube")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                return false
            }
            delay(1600)
            dismissPopups(vc)
            vc.refresh()
            val end = System.currentTimeMillis() + 4500
            var clicked = false
            while (System.currentTimeMillis() < end && !stopped()) {
                vc.refresh()
                val h = context.resources.displayMetrics.heightPixels
                val nodes = visible(vc.allNodes()).filter { n ->
                    try {
                        if (isEditable(n)) return@filter false
                        val t = n.text?.toString()?.trim().orEmpty()
                        val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                        t.length in 8..140 && !isYtChrome(t) && r.top > h * 0.12 && r.top < h * 0.90 && r.width() > 0
                    } catch (e: Throwable) { false }
                }
                val titles = nodes.map { it.text?.toString()?.trim().orEmpty() }.distinct()
                val idx = com.yasin.assistant.util.YouTubeGuard.bestTitleIndex(query, titles)
                if (idx >= 0) {
                    val chosen = titles[idx]
                    val node = nodes.firstOrNull { it.text?.toString()?.trim() == chosen }
                    if (node != null && vc.click(node)) { clicked = true; break }
                }
                delay(250)
            }
            if (!clicked) return false
            val opened = pollValue(4500) { vc.refresh(); if (watchReady()) true else null } ?: false
            if (!opened) return false
            delay(450)
            vc.refresh()
            return !shortsNow() && titleMatchesNow()
        }
        suspend fun ensureTarget(step: String): String? {
            if (query.isBlank()) return null
            for (attempt in 0 until 2) {
                if (stopped()) return stopLine()
                vc.refresh()
                if (shortsNow()) {
                    // A Shorts/Reels player is open: never comment or like here. Go back, then search again.
                    try { vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                    delay(650); vc.refresh()
                    if (watchReady() && !shortsNow() && titleMatchesNow()) return null
                    if (reopenBySearch()) return null
                    continue
                }
                if (watchReady() && titleMatchesNow()) return null
                if (watchReady() && !titleMatchesNow()) {
                    // A slow watch page may show the title a moment later; wait briefly before backing out.
                    val tOk = pollValue(2500) { vc.refresh(); if (!shortsNow() && titleMatchesNow()) true else null } ?: false
                    if (tOk) return null
                }
                if (!watchReady()) {
                    val w = pollValue(2200) { vc.refresh(); if (watchReady()) true else null } ?: false
                    if (w && !shortsNow()) {
                        if (titleMatchesNow()) return null
                        val tOk = pollValue(2500) { vc.refresh(); if (!shortsNow() && titleMatchesNow()) true else null } ?: false
                        if (tOk) return null
                    }
                }
                // Another video or another screen: back first, then reopen the exact title from search.
                try { vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                delay(650); vc.refresh()
                if (shortsNow()) {
                    try { vc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                    delay(450); vc.refresh()
                }
                if (watchReady() && !shortsNow() && titleMatchesNow()) return null
                if (reopenBySearch()) return null
            }
            if (stopped()) return stopLine()
            return "YouTube task FAILED at: $step. The screen is not the target video (title does not match '$query' or a Shorts player is open); nothing was tapped. Screen: ${briefScreen(vc)}"
        }
        // 1.19: watch screen with three strategies (text title, id_or_desc play/row, coordinate) and adaptive polling.
        var okWatch = pollValue(4500) { vc.refresh(); if (watchReady()) true else null } ?: false
        val openTried = ArrayList<String>()
        if (!okWatch) {
            openTried.add("id_or_desc")
            val row = visible(vc.allNodes()).firstOrNull { n ->
                try {
                    if (isEditable(n) || !n.isClickable || !n.isVisibleToUser) return@firstOrNull false
                    val d = n.contentDescription?.toString().orEmpty()
                    val t = n.text?.toString().orEmpty()
                    d.contains(query, true) || t.contains(query, true)
                } catch (e: Throwable) { false }
            }
            if (row != null && vc.click(row)) okWatch = pollValue(3000) { vc.refresh(); if (watchReady()) true else null } ?: false
        }
        if (!okWatch) {
            openTried.add("coordinate")
            vc.tapRatio(0.5f, 0.36f)
            okWatch = pollValue(3500) { vc.refresh(); if (watchReady()) true else null } ?: false
        }
        if (!okWatch) return "YouTube task FAILED at: open video. The watch screen (player, Like, Subscribe) did not appear, so nothing else was done. Screen: ${briefScreen(vc)} ${failedAt("open_video", openTried)}"
        // 1.20.9: prove this is the requested video (title) and not a Shorts player before any tap.
        ensureTarget("open_video")?.let { return it }
        if (stopped()) return stopLine()
        // 1.20.6: an ad may play first. Skip it as soon as Skip appears, and close Sponsored panels.
        val adSkipped = skipAdsAndPanels(vc)
        if (stopped()) return stopLine()
        if (adSkipped) lines.add("ads: skipped/closed")
        // 3. Verify playing with three strategies (already playing / text Play / id_or_desc / coordinate).
        fun anyPlayControl(): Boolean = visible(vc.allNodes()).any { n ->
            try { !isEditable(n) && n.isVisibleToUser && (ytLabels(n).any { com.yasin.assistant.util.YouTubeCheck.isPlayControl(it) } || n.contentDescription?.toString().orEmpty().lowercase().let { it == "play video" || it == "play" }) } catch (e: Throwable) { false }
        }
        // 1.19.3: playing = Pause control visible OR the elapsed time really moves (re-read after ~1.5 s).
        var playProof: String? = pollValue(2200) { vc.refresh(); if (ytPauseVisible(vc)) "Pause control is visible" else null }
        if (playProof == null) playProof = ytPlayingProof(vc)
        var playing = playProof != null
        val playTried = ArrayList<String>()
        if (!playing) {
            ensureTarget("play")?.let { return it }
            playTried.add("text")
            val playBtn = find { n ->
                try { n.isVisibleToUser && !isEditable(n) && ytLabels(n).any { com.yasin.assistant.util.YouTubeCheck.isPlayControl(it) } } catch (e: Throwable) { false }
            }
            if (playBtn != null && vc.click(playBtn)) {
                delay(800)
                playProof = pollValue(3000) { vc.refresh(); if (ytPauseVisible(vc)) "Pause control is visible" else null }
                if (playProof == null) playProof = ytPlayingProof(vc)
                playing = playProof != null
            }
        }
        if (!playing) {
            playTried.add("id_or_desc")
            val byDesc = visible(vc.allNodes()).firstOrNull { n ->
                try { !isEditable(n) && n.isVisibleToUser && n.contentDescription?.toString().orEmpty().trim().lowercase().let { it == "play video" || it == "play" || it == "প্লে" } } catch (e: Throwable) { false }
            }
            if (byDesc != null && vc.click(byDesc)) {
                delay(800)
                playProof = pollValue(3000) { vc.refresh(); if (ytPauseVisible(vc)) "Pause control is visible" else null }
                if (playProof == null) playProof = ytPlayingProof(vc)
                playing = playProof != null
            }
        }
        if (!playing) {
            playTried.add("coordinate")
            val dm = context.resources.displayMetrics
            vc.tap(dm.widthPixels * 0.5f, dm.heightPixels * 0.30f)
            delay(800)
            playProof = pollValue(3000) { vc.refresh(); if (ytPauseVisible(vc)) "Pause control is visible" else null }
            if (playProof == null) playProof = ytPlayingProof(vc)
            playing = playProof != null
        }
        if (!playing) return "YouTube task FAILED at: play. The video did not start (no Pause control and elapsed time is not moving), so nothing else was done. Screen: ${briefScreen(vc)} ${failedAt("play", playTried)}"
        lines.add("play: done (verified: ${playProof ?: "Pause control is visible"})")
        fun anyLabel(pred: (String) -> Boolean): Boolean = visible(vc.allNodes()).any { n ->
            try { !isEditable(n) && ytLabels(n).any(pred) } catch (e: Throwable) { false }
        }
        var lastGuardError: String? = null
        // 4. Like: only the real Like button on THIS video; no Shorts, no coordinate guesses.
        if (wantLike) {
            var done = anyLabel { com.yasin.assistant.util.YouTubeCheck.isLiked(it) }
            if (done) {
                lines.add("like: done (verified: the button already shows Liked on this video)")
            } else {
                val tried = ArrayList<String>()
                var tries = 0
                while (!done && tries < 3) {
                    if (stopped()) return stopLine()
                    val tErr = ensureTarget("like")
                    if (tErr != null) { lastGuardError = tErr; break }
                    tries++
                    vc.refresh()
                    val n = visible(vc.allNodes()).firstOrNull { x ->
                        try {
                            !isEditable(x) && x.isVisibleToUser && x.isEnabled &&
                                ytLabels(x).any { com.yasin.assistant.util.YouTubeCheck.isLikeButton(it) }
                        } catch (e: Throwable) { false }
                    }
                    tried.add("like_button")
                    if (n == null) { delay(500); continue }
                    val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                    if (r.width() <= 0 || r.height() <= 0) { delay(400); continue }
                    vc.click(n)
                    delay(350)
                    done = pollUntil("like") { vc.refresh(); anyLabel { com.yasin.assistant.util.YouTubeCheck.isLiked(it) } }
                }
                lines.add(
                    if (done) "like: done (verified: the button is now Liked)"
                    else if (lastGuardError != null) "like: failed (target video check failed before tapping Like: $lastGuardError)"
                    else "like: " + com.yasin.assistant.util.FlowPolicy.failedLine("like", tried)
                )
            }
        }
        // 5. Subscribe (same target guard before every tap).
        if (wantSub) {
            var done = anyLabel { com.yasin.assistant.util.YouTubeCheck.isSubscribed(it) }
            var tries = 0
            val tried = ArrayList<String>()
            while (!done && tries < 3) {
                if (stopped()) return stopLine()
                val subErr = ensureTarget("subscribe")
                if (subErr != null) { lines.add("subscribe: failed (target video check failed: $subErr)"); break }
                tries++
                vc.refresh()
                val n = visible(vc.allNodes()).firstOrNull { x ->
                    try { !isEditable(x) && x.isVisibleToUser && ytLabels(x).any { it.lowercase().let { l -> com.yasin.assistant.util.YouTubeCheck.isSubscribeButton(l) || l.trim() == "subscribe to channel" || l.startsWith("subscribe to ") } } } catch (e: Throwable) { false }
                }
                when (tries) {
                    1 -> { tried.add("text"); if (n != null) vc.click(n, 0.86f, 0.60f) }
                    2 -> {
                        tried.add("id_or_desc")
                        val byDesc = find { x -> try { !isEditable(x) && x.isVisibleToUser && x.isClickable && ytLabels(x).any { it.lowercase().let { l -> com.yasin.assistant.util.YouTubeCheck.isSubscribeButton(l) || l.startsWith("subscribe to ") } } } catch (e: Throwable) { false } }
                        if (byDesc != null) vc.click(byDesc, 0.86f, 0.60f)
                    }
                    else -> { tried.add("coordinate"); vc.tapRatio(0.86f, 0.60f) }
                }
                done = pollUntil("subscribe") { vc.refresh(); anyLabel { com.yasin.assistant.util.YouTubeCheck.isSubscribed(it) } }
            }
            if (!lines.any { it.startsWith("subscribe: failed") }) lines.add(
                if (done) "subscribe: done (verified: the button is now Subscribed)"
                else "subscribe: " + com.yasin.assistant.util.FlowPolicy.failedLine("subscribe", tried)
            )
        }
        // 6. Comment (1.20.9): never scroll on the watch page, always verify the target video first,
        // use a real Bangla comment about the title, a real enabled Send button, and verify the post.
        if (wantComment) {
            var posted = false
            var lastReason = "unknown"
            var guardFailed = false
            val titleForComment = com.yasin.assistant.util.YouTubeGuard.bestTitleText(query, watchTexts())
            val finalComment = com.yasin.assistant.util.YouTubeGuard.resolveComment(commentText, titleForComment, query)
            if (stopped()) return stopLine()
            val tErr0 = ensureTarget("comment")
            if (tErr0 != null) {
                guardFailed = true
                lastReason = tErr0
            }
            fun commentTargetNode(): AccessibilityNodeInfo? = visible(vc.allNodes()).firstOrNull { x ->
                try {
                    if (isEditable(x) || !x.isVisibleToUser) return@firstOrNull false
                    ytLabels(x).any {
                        val l = it.lowercase().trim()
                        l.startsWith("add a comment") || l == "comment..." || l == "comment…" ||
                            l == "comments" || l.startsWith("comments ") || l.startsWith("comments ·") ||
                            l == "comment" || l == "comment." || l == "মন্তব্য" || l == "মন্তব্য যোগ করুন" ||
                            l.startsWith("মন্তব্য ") || l == "কমেন্ট" || l == "কমেন্ট করুন"
                    }
                } catch (e: Throwable) { false }
            }
            var openAttempts = 0
            var sheetOpen = false
            var box: AccessibilityNodeInfo? = null
            if (!guardFailed) {
                while (openAttempts < 3 && !sheetOpen) {
                    if (stopped()) return stopLine()
                    openAttempts++
                    vc.refresh()
                    val targetNode = commentTargetNode()
                    if (targetNode == null) {
                        lastReason = "the comment button/comment preview bar was not found on the video page (no scrolling on a watch page)"
                        delay(700)
                        continue
                    }
                    val tr = android.graphics.Rect(); targetNode.getBoundsInScreen(tr)
                    if (tr.width() > 0 && tr.height() > 0) vc.tap(tr.centerX().toFloat(), tr.centerY().toFloat()) else vc.click(targetNode)
                    // The comment sheet needs a moment; poll for the editable box (no scroll, no other tap).
                    val found = pollValue(4500) { vc.refresh(); visible(vc.allNodes()).lastOrNull { x -> try { isEditable(x) && !x.isPassword && x.isVisibleToUser } catch (e: Throwable) { false } } }
                    if (found != null) { box = found; sheetOpen = true; break }
                    lastReason = "the comment sheet did not open after tapping the comment button"
                }
            }
            if (!guardFailed && !sheetOpen) {
                // lastReason already says why the comment sheet did not open.
            } else if (!guardFailed && box != null) {
                vc.setText(box, ""); delay(90)
                if (!typeFast(vc, box, finalComment)) {
                    lastReason = "could not type the comment"
                } else {
                    delay(300)
                    vc.refresh()
                    val typedNow = try { visible(vc.allNodes()).lastOrNull { isEditable(it) }?.text?.toString().orEmpty() } catch (e: Throwable) { "" }
                    if (!typedNow.contains(finalComment.trim().take(24), true)) {
                        lastReason = "the fresh comment text did not land in the box"
                    } else {
                        // Real, visible, enabled Send/Post button beside the comment box. Never a disabled/invisible node.
                        val sendNode = visible(vc.allNodes())
                            .filter { x ->
                                try {
                                    if (isEditable(x) || !x.isVisibleToUser || !x.isEnabled) return@filter false
                                    val labs = ytLabels(x).map { it.lowercase().trim() }.filter { it.isNotEmpty() }
                                    if (labs.isEmpty() || labs.size > 2) return@filter false
                                    labs.any { it == "send" || it == "post" || it == "পাঠান" || it == "পোস্ট" || it == "send comment" || it == "post comment" }
                                } catch (e: Throwable) { false }
                            }
                            .sortedWith(compareBy<AccessibilityNodeInfo> { if (try { it.isClickable } catch (e: Throwable) { false }) 0 else 1 }
                                .thenByDescending { try { val r0 = android.graphics.Rect(); it.getBoundsInScreen(r0); r0.centerY() } catch (e: Throwable) { 0 } })
                            .firstOrNull()
                        val tried = ArrayList<String>()
                        var sentTap = false
                        val dmK = context.resources.displayMetrics
                        val kbTop = try { vc.imeTop() } catch (e: Exception) { 0 }
                        var covered = false
                        if (sendNode != null) {
                            try {
                                val rc = android.graphics.Rect(); sendNode.getBoundsInScreen(rc)
                                covered = kbTop > 0 && com.yasin.assistant.util.FlowPolicy.coveredByKeyboard(rc.top, rc.bottom, dmK.heightPixels, kbTop)
                            } catch (e: Throwable) {}
                        }
                        if (covered) {
                            tried.add("ime_send")
                            sentTap = try { vc.submitTyped() } catch (e: Exception) { false }
                        }
                        if (!sentTap && sendNode != null) {
                            tried.add("send_button")
                            val rc = android.graphics.Rect(); sendNode.getBoundsInScreen(rc)
                            sentTap = if (rc.width() > 0 && rc.height() > 0) vc.tap(rc.centerX().toFloat(), rc.centerY().toFloat()) else vc.click(sendNode)
                        }
                        if (!sentTap) {
                            lastReason = "the enabled Send button was not found beside the comment box"
                        } else {
                            // Verify: the box is empty AND the comment is visible in the list (or "Just now").
                            val q = finalComment.trim().take(18).lowercase()
                            var cleared = false
                            var shown = false
                            val end = System.currentTimeMillis() + com.yasin.assistant.util.FlowPolicy.timeoutMs("comment")
                            while (System.currentTimeMillis() < end && !stopped()) {
                                vc.refresh()
                                val editables = visible(vc.allNodes()).filter { x -> try { isEditable(x) && x.isVisibleToUser } catch (e: Throwable) { false } }
                                val boxTextNow = editables.joinToString(" ") { it.text?.toString().orEmpty() }
                                cleared = !boxTextNow.contains(q, true)
                                val labels = watchTexts().map { it.lowercase() }
                                val justNow = labels.any { it == "just now" || it == "now" || it == "এখনই" || it == "এইমাত্র" }
                                shown = labels.any { it.contains(q) } || (cleared && justNow)
                                if (cleared && shown) break
                                delay(250)
                            }
                            if (cleared && shown) {
                                posted = true
                                lines.add("comment: done (verified: the comment is posted and the box is empty)")
                            } else {
                                lastReason = when {
                                    !cleared && !shown -> "the comment text is still in the box and not in the list after tapping Send"
                                    !cleared -> "the box still holds the comment text after tapping Send"
                                    else -> "the box cleared but the comment is not visible in the list"
                                }
                            }
                        }
                    }
                }
            } else {
                lastReason = "unknown"
            }
            if (!guardFailed && !posted) {
                lines.add("comment: failed (comment was NOT posted: $lastReason)")
            } else if (guardFailed) {
                lines.add("comment: failed (comment was NOT posted: target video check failed: $lastReason)")
            }
        }
        if (lines.isEmpty()) lines.add("play: done (no other step was requested)")
        val failed = lines.filter { it.contains(": failed") }
        val head = if (failed.isEmpty()) "YouTube ALL DONE (every step verified)." else "YouTube FAILED at: " + failed.joinToString("; ") + ". The other steps above say what worked."
        return head + "\n" + lines.joinToString("\n") + "\nScreen: " + briefScreen(vc)
    }

    /** Read the last messages visible on the current chat screen (or open the app chat first). */
    suspend fun readChat(appIn: String, targetIn: String): String {
        if (stopped()) return stopLine()
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        if (appIn.isNotBlank()) {
            val hint = hintFor(appIn)
            val openErr = openAndWait(hint, appIn)
            if (openErr != null) return openErr
            val target = targetIn.trim()
            if (target.isNotEmpty()) {
                val inbox = findId(s, hint.inboxIds) ?: findWord(s, hint.inbox, excluded = listOf("message", "মেসেজ"))
                if (inbox != null && svc.click(inbox)) delay(500)
                val field = searchBox(s, hint)
                if (field != null && typeFast(s, field, target)) {
                    delay(220)
                    s.submitTyped()
                    val row = s.waitFor(2500) { n ->
                        try { !isEditable(n) && (n.text?.toString() ?: "").contains(target, true) } catch (e: Throwable) { false }
                    }
                    if (row != null) { svc.click(row); delay(900) }
                }
            }
        }
        val text = svc.readScreen().trim()
        if (text.isEmpty()) return "Error: the screen is empty or could not be read after retries. The app may be loading."
        return "Chat screen text (top to bottom, newest near the end):\n" + text
    }

    /** Like, comment, follow, subscribe, follow, share, save, scroll, watch or play a named video. */
    suspend fun universalAction(appIn: String, actionIn: String, query: String, text: String, seconds: Int, autoSend: Boolean = false): String {
        if (stopped()) return stopLine()
        val action = actionIn.trim().lowercase().replace(" ", "_")
        val hint = hintFor(appIn)
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        if (appIn.isNotBlank()) {
            val openErr = openAndWait(hint, appIn)
            if (openErr != null) return openErr
        }
        // 1.19: search and open the best result with three strategies (text, id_or_desc, coordinate).
        if (query.isNotBlank()) {
            dismissPopups(s)
            val sBtn = findId(s, hint.searchIds) ?: findWord(s, hint.search)
            if (sBtn != null) {
                s.click(sBtn)
                pollUntil("search") { s.refresh(); searchBox(s, hint) != null }
            }
            val field = pollValue(1800) { s.refresh(); searchBox(s, hint) } ?: searchBox(s, hint)
                ?: return "Error: could not find the search box in ${hint.label}. The screen shows: ${briefScreen(s)} ${failedAt("search")}"
            if (!typeFast(s, field, query)) return "Error: could not type the search words. The screen shows: ${briefScreen(s)} ${failedAt("search")}"
            try { s.submitTyped() } catch (e: Throwable) {}
            val skipWords = listOf("shorts", "ad", "sponsored", "promoted")
            fun findMatch(): AccessibilityNodeInfo? {
                val nodes = visible(s.allNodes())
                // text strategy: a visible title that contains the query
                val byText = nodes.firstOrNull { n ->
                    try {
                        val t = (n.text?.toString() ?: "").trim()
                        t.length > 3 && !isEditable(n) && n !== field && n.isVisibleToUser && t.contains(query, true) && skipWords.none { t.contains(it, true) }
                    } catch (e: Throwable) { false }
                }
                if (byText != null) return byText
                // id_or_desc strategy: content description or a clickable video/image row
                return nodes.firstOrNull { n ->
                    try {
                        val d = (n.contentDescription?.toString() ?: "").trim()
                        n.isVisibleToUser && !isEditable(n) && n !== field &&
                            (d.contains(query, true) || (n.isClickable && (n.className?.toString().orEmpty().contains("ImageView") || n.className?.toString().orEmpty().contains("VideoView"))))
                    } catch (e: Throwable) { false }
                }
            }
            var openedResult = false
            val match = pollValue(3200) { s.refresh(); findMatch() }
            if (match != null) {
                val t = (match.text?.toString() ?: match.contentDescription?.toString() ?: "").trim()
                if (svc.click(match)) openedResult = true
                if (!openedResult) {
                    val again = findMatch() ?: match
                    val r = android.graphics.Rect(); again.getBoundsInScreen(r)
                    if (r.width() > 0 && r.height() > 0) openedResult = svc.tap(r.centerX().toFloat(), r.centerY().toFloat())
                }
                if (!openedResult) {
                    val dm2 = context.resources.displayMetrics
                    openedResult = svc.tap(dm2.widthPixels * 0.5f, dm2.heightPixels * 0.36f)
                }
            }
            if (!openedResult) {
                return "Error: no result for '$query' could be opened in ${hint.label}. Screen: ${briefScreen(s)} ${failedAt("open_result")}"
            }
            pollUntil("search") { s.refresh(); visible(s.allNodes()).any { n -> try { !isEditable(n) && n !== match && n.isVisibleToUser && (n.text?.toString().orEmpty().length > 3) } catch (e: Throwable) { false } } }
        }
        when (action) {
            "scroll" -> {
                svc.swipe(up = true)
                delay(450)
                return "Scrolled down in ${hint.label}. The screen shows: ${briefScreen(s)}"
            }
            "watch", "play", "play_video" -> {
                val secs = seconds.coerceIn(2, 600)
                // 1.19: play with three strategies (text, id_or_desc, coordinate) and poll for the Pause control.
                fun playingNow(): Boolean = visible(s.allNodes()).any { n ->
                    try {
                        if (isEditable(n)) return@any false
                        val d = n.contentDescription?.toString().orEmpty().lowercase()
                        d.contains("pause") || ytLabels(n).any { com.yasin.assistant.util.YouTubeCheck.isPauseControl(it) }
                    } catch (e: Throwable) { false }
                }
                // 1.19.3: Pause control OR moving elapsed time proves playing.
                var proof0: String? = pollValue(1600) { s.refresh(); if (playingNow()) "pause control" else null }
                if (stopped()) return stopLine()
                if (proof0 == null) { proof0 = ytPlayingProof(s); if (stopped()) return stopLine() }
                var playing = proof0 != null
                var playHow = proof0.orEmpty()
                val tried = ArrayList<String>()
                if (!playing) {
                    if (stopped()) return stopLine()
                    tried.add("text")
                    val play = findWord(s, listOf("Play", "Resume", "চালান"))
                    if (play != null && s.click(play)) {
                        delay(700)
                        val pr = pollPlayProof(s, 2200) { playingNow() }
                        if (stopped()) return stopLine()
                        if (pr != null) { playing = true; playHow = pr }
                    }
                }
                if (!playing) {
                    if (stopped()) return stopLine()
                    tried.add("id_or_desc")
                    val byDesc = visible(s.allNodes()).firstOrNull { n ->
                        try {
                            !isEditable(n) && n.isVisibleToUser && (n.contentDescription?.toString() ?: "").trim().lowercase().let { it == "play video" || it == "play" || it == "প্লে" }
                        } catch (e: Throwable) { false }
                    }
                    if (byDesc != null && s.click(byDesc)) {
                        delay(700)
                        val pr = pollPlayProof(s, 2200) { playingNow() }
                        if (stopped()) return stopLine()
                        if (pr != null) { playing = true; playHow = pr }
                    }
                }
                if (!playing) {
                    if (stopped()) return stopLine()
                    tried.add("coordinate")
                    val dm = context.resources.displayMetrics
                    s.tap(dm.widthPixels * 0.5f, dm.heightPixels * 0.30f)
                    delay(700)
                    val pr = pollPlayProof(s, 2200) { playingNow() }
                    if (stopped()) return stopLine()
                    if (pr != null) { playing = true; playHow = pr }
                }
                if (stopped()) return stopLine()
                if (!playing) return "Error: the video did not start in ${hint.label} (no Pause control and elapsed time is not moving). Screen: ${briefScreen(s)} ${failedAt("play", tried)}"
                delay(secs * 1000L)
                if (stopped()) return stopLine()
                return "Playing in ${hint.label} (verified: $playHow) and waited ${secs} seconds. The screen shows: ${briefScreen(s)}"
            }
            "read", "read_screen" -> return "Screen text in ${hint.label}:\n" + svc.readScreen()
            "comment" -> {
                if (text.isBlank()) return "Error: comment text is empty."
                if (!autoSend && !ask("Post comment on ${hint.label}?", "${hint.label} comment:\n$text")) {
                    return "The user cancelled. Nothing was posted."
                }
                val cbtn = findWord(s, listOf("Comment", "Comments", "মন্তব্য", "Add a comment", "Write a comment", "Add comment"))
                    ?: find { n -> (n.contentDescription?.toString() ?: "").lowercase().let { it.contains("comment") || it.contains("মন্তব্য") } }
                if (cbtn != null && svc.click(cbtn)) pollUntil("send") { s.refresh(); textFields(s).isNotEmpty() }
                val box = textFields(s).lastOrNull()
                if (box == null) return "Error: the comment box was not found in ${hint.label}. The screen shows: ${briefScreen(s)} ${failedAt("type_comment")}"
                if (!typeFast(s, box, text)) return "Error: could not type the comment. The screen shows: ${briefScreen(s)} ${failedAt("type_comment")}"
                val tap = tapSendStrategies(s, hint, textFields(s).lastOrNull() ?: box)
                val cleared = pollUntil("send") {
                    s.refresh()
                    val left = textFields(s).lastOrNull()?.text?.toString().orEmpty()
                    !left.contains(text.take(20).trim(), true)
                }
                return if (cleared) "Comment posted in ${hint.label} (verified: the text left the comment box)."
                else if (tap.first) "NOT CONFIRMED: tapped Post in ${hint.label}, but the comment text is still in the box. Check the screen: ${briefScreen(s)} ${failedAt("send_comment", tap.second)}"
                else "Error: the comment is typed, but the Post/Send button could not be tapped. The screen shows: ${briefScreen(s)} ${failedAt("send_comment", tap.second)}"
            }
            "like", "follow", "subscribe", "share", "save", "bookmark" -> {
                val words = when (action) {
                    "like" -> listOf("Like", "লাইক", "Love")
                    "follow" -> listOf("Follow", "ফলো")
                    "subscribe" -> listOf("Subscribe", "সাবস্ক্রাইব")
                    "share" -> listOf("Share", "শেয়ার", "Send to", "Repost")
                    else -> listOf("Save", "Bookmark", "সেভ")
                }
                val doneWords = when (action) {
                    "like" -> listOf("Liked", "Unlike", "লাইকড")
                    "follow" -> listOf("Following", "Unfollow", "ফলোয়িং")
                    "subscribe" -> listOf("Subscribed", "Unsubscribe", "সাবস্ক্রাইবড")
                    "save", "bookmark" -> listOf("Saved", "Saved to", "সেভড")
                    else -> emptyList()
                }
                if (!autoSend && !ask("${action.replaceFirstChar { it.uppercase() }} on ${hint.label}?", "${action.replaceFirstChar { it.uppercase() }} ${if (query.isNotBlank()) "($query)" else "the open item"} in ${hint.label}")) {
                    return "The user cancelled. Nothing was done."
                }
                val bad = listOf("following", "followers", "liked", "likes", "subscribed", "subscribers", "saved", "saving", "unsave", "unfollow", "unsubscribe")
                fun doneState(): Boolean = doneWords.isNotEmpty() && visible(s.allNodes()).any { n ->
                    try {
                        if (isEditable(n) || !n.isVisibleToUser) return@any false
                        val lab = ytLabels(n).map { it.trim().lowercase() }
                        val d = n.contentDescription?.toString().orEmpty().trim().lowercase()
                        lab.any { l -> doneWords.any { w -> l == w.lowercase() || l.startsWith(w.lowercase() + " ") } } ||
                            doneWords.any { w -> d == w.lowercase() || d.startsWith(w.lowercase() + " ") }
                    } catch (e: Throwable) { false }
                }
                fun findActionNode(): AccessibilityNodeInfo? {
                    val byText = findWord(s, words)?.let { n ->
                        try { if (!isEditable(n) && bad.none { (n.text?.toString() ?: "").lowercase().startsWith(it) }) n else null } catch (e: Throwable) { null }
                    }
                    if (byText != null) return byText
                    return visible(s.allNodes()).firstOrNull { n ->
                        try {
                            val d = (n.contentDescription?.toString() ?: "").lowercase()
                            val t = (n.text?.toString() ?: "").lowercase()
                            n.isClickable && !isEditable(n) && n.isVisibleToUser &&
                                words.any { d == it.lowercase() || d.startsWith(it.lowercase() + " ") } && bad.none { t.startsWith(it) }
                        } catch (e: Throwable) { false }
                    }
                }
                val tried = ArrayList<String>()
                var tapped = false
                var node = findActionNode()
                if (doneState()) return "$action was already done in ${hint.label} (verified: the button shows the done state)."
                // Strategy 1: text label.
                tried.add("text")
                if (node != null && svc.click(node)) tapped = true
                if (tapped && doneWords.isNotEmpty()) pollUntil("like") { s.refresh(); doneState() }
                // Strategy 2: id or content description on a fresh layout.
                if (!tapped || (doneWords.isNotEmpty() && !doneState())) {
                    s.refresh()
                    tried.add("id_or_desc")
                    node = findActionNode()
                    if (node != null && svc.click(node)) {
                        tapped = true
                        if (doneWords.isNotEmpty()) pollUntil("like") { s.refresh(); doneState() }
                    }
                }
                // Strategy 3: coordinate on the found button bounds.
                if ((!tapped || (doneWords.isNotEmpty() && !doneState())) && node != null) {
                    tried.add("coordinate")
                    try {
                        val r = android.graphics.Rect(); node.getBoundsInScreen(r)
                        if (r.width() > 0 && r.height() > 0 && svc.tap(r.centerX().toFloat(), r.centerY().toFloat())) {
                            tapped = true
                            if (doneWords.isNotEmpty()) pollUntil("like") { s.refresh(); doneState() }
                        }
                    } catch (e: Throwable) {}
                }
                if (tapped && doneWords.isEmpty()) {
                    delay(500)
                    return "Tapped ${action} in ${hint.label}. Screen: ${briefScreen(s)}"
                }
                return if (tapped && doneState()) "Done: tapped ${action} in ${hint.label} (verified: the button shows the done state)."
                else if (tapped) "Error: tapped ${action} in ${hint.label}, but the button did not change to the done state. Screen: ${briefScreen(s)} ${failedAt(action, tried)}"
                else "Error: could not tap ${action} in ${hint.label}. Screen: ${briefScreen(s)} ${failedAt(action, tried)}"
            }
            else -> return "Error: unknown action '$actionIn'. Use like, comment, subscribe, follow, share, save, scroll, watch, play, read."
        }
    }

    /** 1.19.3: the app must really be in front; re-open it once when recents / shade / another app took over. */
    private suspend fun ensureAppForeground(s: AssistantAccessibilityService, appIn: String): String? {
        if (appIn.isBlank()) return null
        val want = resolvePackage(appIn) ?: return null
        if (s.currentPackage() == want) return null
        openAppSync(appIn)
        val end = System.currentTimeMillis() + 2800
        while (System.currentTimeMillis() < end && s.currentPackage() != want) delay(110)
        if (s.currentPackage() == want) return null
        return "Error: '$appIn' is not in front (the phone shows '${s.currentPackage()}'). No step was done. Screen: ${briefScreen(s)} ${failedAt("open_app")}"
    }

    /** 1.19.3: notification shade, quick settings, recents or the launcher is in front (not an app page). */
    private fun isSystemOrHome(pkg: String): Boolean {
        val p = pkg.lowercase()
        if (com.yasin.assistant.util.ScreenText.isSystemWindow(p)) return true
        if (p.contains("launcher")) return true
        return p in setOf("com.android.home", "com.miui.home", "com.huawei.home", "com.vivo.home", "com.bbk.home")
    }

    /**
     * 1.19.3: Settings steps. Instead of blind swipes, type the row name into the Settings search field
     * and tap the matching result. Returns null on success or a short reason.
     */
    private suspend fun settingsSearchTap(s: AssistantAccessibilityService, query: String): String? {
        if (!s.currentPackage().equals("com.android.settings", true)) return "the phone is not in Settings (it shows '${s.currentPackage()}')"
        val q = query.trim()
        if (q.isEmpty()) return "empty search"
        fun findField(): AccessibilityNodeInfo? = textFields(s).firstOrNull { n ->
            try {
                if (!n.isVisibleToUser) return@firstOrNull false
                val h = nodeHint(n)
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                h.contains("search") || h.contains("খোঁজ") || h.contains("খুঁজ") || r.top < context.resources.displayMetrics.heightPixels * 0.30
            } catch (e: Throwable) { false }
        }
        var field = findField()
        if (field == null) {
            val openBtn = findWord(s, listOf("Search settings", "Search", "খুঁজুন", "সেটিংস খুঁজুন"), excluded = listOf("search youtube"))
                ?: find { n ->
                    try {
                        n.isVisibleToUser && !isEditable(n) && n.isClickable &&
                            (n.contentDescription?.toString().orEmpty().lowercase().contains("search") || n.viewIdResourceName.orEmpty().lowercase().contains("search"))
                    } catch (e: Throwable) { false }
                }
            if (openBtn != null && s.click(openBtn)) field = pollValue(1800) { s.refresh(); findField() }
        }
        if (field == null) return "the Settings search field was not found"
        if (!typeFast(s, field, q)) return "could not type '$q' in the Settings search field"
        try { s.submitTyped() } catch (e: Throwable) {}
        val hit = pollValue(2800) {
            s.refresh()
            if (!s.currentPackage().equals("com.android.settings", true)) return@pollValue null
            visible(s.allNodes()).firstOrNull { n ->
                try {
                    if (isEditable(n) || !n.isVisibleToUser) return@firstOrNull false
                    val t = n.text?.toString()?.trim().orEmpty()
                    val d = n.contentDescription?.toString()?.trim().orEmpty()
                    if (t.isEmpty()) return@firstOrNull false
                    val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                    val below = r.top > context.resources.displayMetrics.heightPixels * 0.14 && r.width() > 0 && r.height() > 0
                    t.length <= 80 && below && (t.contains(q, true) || d.contains(q, true))
                } catch (e: Throwable) { false }
            }
        }
        if (hit == null) return "no Settings search result matched '$q'"
        if (!s.click(hit)) return "the Settings search result '$q' could not be tapped"
        delay(600)
        s.refresh()
        return null
    }

    /** Open any app, go to a screen, tap text, type, press back/home/recents, swipe, or read the screen. */
    suspend fun navigate(appIn: String, screenIn: String, tapText: String, typeText: String, key: String, direction: String): String {
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        if (appIn.isNotBlank()) {
            val openErr = openAndWait(hintFor(appIn), appIn)
            if (openErr != null) return openErr
            // 1.19.3: verify the app is really in front before any step (recents/shade/another app is not).
            ensureAppForeground(s, appIn)?.let { return it }
        }
        val screen = screenIn.trim().lowercase()
        if (screen.isNotEmpty()) {
            val words = when (screen) {
                "profile", "me", "my profile" -> listOf("Profile", "Me", "প্রোফাইল", "My profile", "Account")
                "inbox", "messages", "chats", "dm" -> listOf("Messages", "Inbox", "Chats", "Messaging", "Direct", "মেসেজ", "বার্তা")
                "notifications", "alerts" -> listOf("Notifications", "নোটিফিকেশন")
                "settings" -> listOf("Settings", "সেটিংস")
                "home" -> listOf("Home", "হোম")
                "search" -> listOf("Search", "খুঁজুন")
                else -> listOf(screenIn.trim())
            }
            val n = findWord(s, words) ?: findId(s, listOf(screen))
            if (n != null) { svc.click(n); delay(650) }
            else if (screen !in listOf("home")) {
                if (s.currentPackage().equals("com.android.settings", true)) {
                    // 1.19.3: Settings has no direct id for rows like "About phone"; use its search field.
                    val fail = settingsSearchTap(s, screenIn.trim())
                    if (fail != null) return "Error: '$screenIn' was not found on the Settings screen and Settings search failed ($fail). The screen shows: ${briefScreen(s)} ${failedAt("settings_search")}"
                } else {
                    return "Error: '$screenIn' was not found on the screen in ${if (appIn.isNotBlank()) appIn else "the open app"}. The screen shows: ${briefScreen(s)} ${failedAt("find_step")}"
                }
            }
        }
        if (tapText.isNotBlank()) {
            val n = s.waitFor(1200) { x ->
                try {
                    val t = x.text?.toString()?.trim().orEmpty()
                    val d = x.contentDescription?.toString()?.trim().orEmpty()
                    t.contains(tapText, true) || d.contains(tapText, true)
                } catch (e: Throwable) { false }
            }
            if (n == null) {
                if (s.currentPackage().equals("com.android.settings", true)) {
                    val fail = settingsSearchTap(s, tapText.trim())
                    if (fail != null) return "Error: text '$tapText' was not found on the Settings screen and Settings search failed ($fail). The screen shows: ${briefScreen(s)} ${failedAt("settings_search")}"
                } else {
                    return "Error: text '$tapText' was not found on the screen. The screen shows: ${briefScreen(s)} ${failedAt("tap_text")}"
                }
            } else {
                if (!svc.click(n)) return "Error: could not tap '$tapText'. The screen shows: ${briefScreen(s)} ${failedAt("tap_text")}"
                delay(550)
            }
        }
        if (typeText.isNotBlank()) {
            if (isSystemOrHome(s.currentPackage())) return "Error: the screen in front is not an app page (it is '${s.currentPackage()}'). AETHER did not type anything. Screen: ${briefScreen(s)}"
            val f = svc.findEditable() ?: textFields(s).lastOrNull()
            if (f == null) return "Error: no text field is focused or visible. The screen shows: ${briefScreen(s)} ${failedAt("type_text")}"
            if (f.isPassword) return "Error: password fields are refused."
            if (!typeFast(s, f, typeText)) return "Error: could not type the text. The screen shows: ${briefScreen(s)} ${failedAt("type_text")}"
            delay(200)
        }
        val k = key.trim().lowercase()
        if (k.isNotEmpty()) {
            val ok = when (k) {
                "back" -> svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                "home" -> svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                "recents" -> svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
                "enter", "search" -> svc.submitTyped()
                else -> false
            }
            if (!ok) return "Error: key '$key' is not supported or the action failed. Use back, home, recents, enter or search."
            delay(500)
        }
        val d = direction.trim().lowercase()
        if (d.isNotEmpty()) {
            val up = d == "up" || d == "down"
            val ok = svc.swipe(up = up)
            if (!ok) return "Error: the swipe did not work. The screen shows: ${briefScreen(s)}"
            delay(420)
        }
        val text = svc.readScreen().trim()
        return "Done. Screen in ${if (appIn.isNotBlank()) appIn else "the open app"}: " + text.ifEmpty { "(empty)" }
    }

    /** Change screen brightness (0-100 percent). Needs the Modify system settings permission. */
    fun setBrightness(percentIn: Int): String {
        val p = percentIn.coerceIn(1, 100)
        return try {
            if (!Settings.System.canWrite(context)) {
                return "Error: brightness control permission is off. Open AETHER Settings > Phone setup and tap 'Allow brightness control', then try again."
            }
            val value = (p * 255 / 100).coerceIn(1, 255)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            val ok = Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            if (ok) "Brightness set to $p% (verified: system brightness is now $value/255)." else "Error: the phone refused the brightness change."
        } catch (e: Exception) {
            "Error: could not change brightness (${e.javaClass.simpleName})."
        }
    }

    /** Tap a visible text on the current screen. Never taps in Recents, the shade or quick settings. */
    suspend fun tapText(text: String): String {
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val pkg = s.currentPackage()
        if (isSystemOrHome(pkg)) {
            return "Error: the screen in front is not an app page (it is '$pkg', e.g. Recents, the notification shade or home). AETHER did not tap anything. Open the app again, then tap. Screen: ${briefScreen(s)} ${failedAt("tap_text")}"
        }
        val n = s.waitFor(1200) { x ->
            try {
                val t = x.text?.toString()?.trim().orEmpty()
                val d = x.contentDescription?.toString()?.trim().orEmpty()
                t.equals(text, true) || d.equals(text, true) || t.contains(text, true) || d.contains(text, true)
            } catch (e: Throwable) { false }
        }
        if (n == null) {
            if (pkg.equals("com.android.settings", true)) {
                // 1.19.3: Settings rows that need scrolling / are not visible are found through Settings search.
                val fail = settingsSearchTap(s, text.trim())
                if (fail == null) { delay(350); return "Tapped '$text' (opened with Settings search)." }
                return "Error: '$text' is not on the Settings screen and Settings search failed ($fail). The screen shows: ${briefScreen(s)} ${failedAt("settings_search")}"
            }
            return "Error: '$text' is not on the screen. The screen shows: ${briefScreen(s)} ${failedAt("tap_text")}"
        }
        return if (svc.click(n)) { delay(350); "Tapped '$text'." } else "Error: '$text' could not be tapped. The screen shows: ${briefScreen(s)} ${failedAt("tap_text")}"
    }

    /** Type into the focused or last visible field. */
    suspend fun typeText(text: String): String {
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        if (isSystemOrHome(s.currentPackage())) return "Error: the screen in front is not an app page (it is '${s.currentPackage()}'). AETHER did not type anything. Screen: ${briefScreen(s)}"
        val f = s.findEditable() ?: textFields(s).lastOrNull()
            ?: return "Error: no text field is visible. The screen shows: ${briefScreen(s)} ${failedAt("type_text")}"
        if (f.isPassword) return "Error: password fields are refused."
        return if (typeFast(s, f, text)) "Typed the text." else "Error: could not type the text. The screen shows: ${briefScreen(s)} ${failedAt("type_text")}"
    }

    /** 1.20.5: type into the visible field that matches label (phone_task field:Label=value). Secret fields are refused. */
    suspend fun typeIntoField(labelIn: String, text: String): String {
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val label = labelIn.trim().lowercase()
        if (com.yasin.assistant.util.PhoneTask.isSecretLabel(labelIn)) return "Refused: password, PIN, OTP and card fields are never typed."
        fun pick(): AccessibilityNodeInfo? {
            val fields = try { s.editables() } catch (e: Throwable) { emptyList() }
            fun match(n: AccessibilityNodeInfo): Boolean {
                val hay = (nodeText(n) + " " + (try { n.viewIdResourceName.orEmpty() } catch (e: Throwable) { "" })).lowercase()
                return label.isNotEmpty() && hay.contains(label)
            }
            return fields.firstOrNull { match(it) } ?: fields.firstOrNull { it.isFocused } ?: fields.lastOrNull()
        }
        val f = pick() ?: return "Error: no text field for '$labelIn' is visible. Screen: ${briefScreen(s)}"
        if (f.isPassword) return "Refused: password fields are never typed."
        val ok = robustType(
            s, f, text,
            pick = { pick() ?: f },
            verify = { com.yasin.assistant.util.TextChunks.landed(text, it) || it.trim() == text.trim() },
            routes = ArrayList()
        )
        return if (ok) "Typed into '$labelIn'." else "Error: could not type into '$labelIn'. Screen: ${briefScreen(s)}"
    }

    /** 1.20.5: type into the focused or last visible field (used by phone_task type/search). Returns true when the text landed. */
    suspend fun typeNow(text: String): Boolean {
        val svc = AssistantAccessibilityService.instance ?: return false
        if (isSystemOrHome(svc.currentPackage())) return false
        val f = svc.findEditable() ?: textFields(svc).lastOrNull() ?: return false
        if (f.isPassword) return false
        return typeFast(svc, f, text)
    }

    /** 1.20.5: submit the text in the focused search field (Enter/Search). */
    fun submitNow(): Boolean {
        val svc = AssistantAccessibilityService.instance ?: return false
        return svc.submitTyped()
    }

    /** Search inside an app: open app, tap search, type, submit, read the results. */
    suspend fun searchInApp(appIn: String, query: String): String {
        if (stopped()) return stopLine()
        val svc = AssistantAccessibilityService.instance
        accMissing(svc)?.let { return it }
        val s = svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected."
        val hint = hintFor(appIn)
        if (appIn.isNotBlank()) {
            val openErr = openAndWait(hint, appIn)
            if (openErr != null) return openErr
        }
        var field = searchBox(s, hint)
        if (field == null) {
            val sBtn = findId(s, hint.searchIds) ?: findWord(s, hint.search)
            if (sBtn != null && svc.click(sBtn)) {
                delay(350)
                field = s.waitFor(1500) { n ->
                    try { isEditable(n) && !n.isPassword && n.isVisibleToUser } catch (e: Throwable) { false }
                }
            }
        }
        if (field == null) return "Error: the search box was not found in ${hint.label}. The screen shows: ${briefScreen(s)}"
        if (!typeFast(s, field, query)) return "Error: could not type the search words. The screen shows: ${briefScreen(s)}"
        delay(220)
        s.submitTyped()
        delay(1200)
        return "Search results in ${hint.label}:\n" + svc.readScreen()
    }

    /** Open a web link in the browser (Chrome first when installed). */
    fun openUrl(urlIn: String, chromeFirst: Boolean = true): String {
        var u = urlIn.trim()
        if (u.isEmpty()) return "Error: URL is empty."
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (chromeFirst) {
            try {
                val pm = context.packageManager
                if (pm.getLaunchIntentForPackage("com.android.chrome") != null) i.setPackage("com.android.chrome")
                if (i.resolveActivity(pm) == null) i.setPackage(null)
            } catch (e: Exception) { i.setPackage(null) }
        }
        return try {
            if (i.resolveActivity(context.packageManager) == null) "Error: no browser app found." else {
                context.startActivity(i); "Opened $u."
            }
        } catch (e: Exception) {
            "Error: could not open the link (${e.javaClass.simpleName})."
        }
    }

    /**
     * ONE all-in-one tool for any app and any task. action:
     * open, read, tap, type, scroll, search, navigate, back, home, recents, open_url,
     * brightness, play, watch, like, comment, subscribe, follow, share, save, send_message,
     * read_chat. Extra fields: app, target, text, query, screen, direction, percent, seconds.
     */
    suspend fun control(
        actionIn: String,
        appIn: String,
        target: String,
        text: String,
        query: String,
        screen: String,
        direction: String,
        percent: Int,
        seconds: Int,
        autoSend: Boolean = false,
        options: String = ""
    ): String {
        if (stopped()) return stopLine()
        val action = actionIn.trim().lowercase().replace(" ", "_")
        return when (action) {
            "open", "open_app" -> {
                val err = openAppSync(appIn)
                if (err != null) return err
                val pkg = resolvePackage(appIn)
                val svc = AssistantAccessibilityService.instance
                if (svc != null && pkg != null) {
                    val end = System.currentTimeMillis() + 3000
                    while (System.currentTimeMillis() < end && svc.currentPackage() != pkg) delay(110)
                    delay(250)
                } else delay(900)
                val p = if (pkg != null) labelOf(pkg) else appIn
                val front = svc?.currentPackage().orEmpty()
                return if (pkg != null && front == pkg) {
                    "Opened $p and it is in front. Screen: ${briefScreenOr(svc)}"
                } else {
                    "Error: opened $p but it is not in front (foreground: ${front.ifBlank { "unknown" }}). Screen: ${briefScreenOr(svc)}"
                }
            }
            "read", "read_screen" -> {
                val svc = AssistantAccessibilityService.instance
                accMissing(svc)?.let { return it }
                val t = (svc ?: AssistantAccessibilityService.instance ?: return "Error: accessibility service is not connected.").readScreen()
                if (stopped()) return stopLine()
                // 1.20.7: blank / loading page -> honest failure, never spinner forever.
                return if (t.trim().isEmpty()) "পেজে কিছু পড়া যাচ্ছে না (পেজ সাদা, লোড হচ্ছে বা লুকানো)। / Page not readable: nothing could be read from the screen after a short wait (blank, loading or hidden page)." else "Screen text:\n" + t
            }
            "tap" -> return tapText(if (query.isNotBlank()) query else if (target.isNotBlank()) target else text)
            "type" -> return typeText(if (text.isNotBlank()) text else query)
            "scroll" -> {
                val svc = AssistantAccessibilityService.instance
                accMissing(svc)?.let { return it }
                val up = direction.trim().equals("down", true) || direction.isBlank()
                val ok = (svc ?: AssistantAccessibilityService.instance)?.swipe(up) ?: false
                delay(350)
                return if (ok) "Scrolled ${if (up) "down" else "up"}. Screen: ${briefScreenOr(svc)}" else "Error: could not scroll."
            }
            "search" -> return searchInApp(appIn, if (query.isNotBlank()) query else text)
            "navigate", "go" -> return navigate(appIn, screen, if (target.isNotBlank()) target else text, "", "", direction)
            "back", "home", "recents", "key" -> {
                val svc = AssistantAccessibilityService.instance
                accMissing(svc)?.let { return it }
                val k = if (action == "key") (direction.ifBlank { text }).trim().lowercase() else action
                val code = when (k) {
                    "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
                    "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                    "recents" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
                    else -> return "Error: key must be back, home or recents."
                }
                val ok = (svc ?: AssistantAccessibilityService.instance)?.globalAction(code) ?: false
                delay(300)
                return if (ok) "Pressed $k." else "Error: could not press $k."
            }
            "open_url", "browser" -> return openUrl(if (query.isNotBlank()) query else if (text.isNotBlank()) text else target)
            "clear_notifications", "clear_notification", "notifications_clear", "delete_notifications" -> {
                // 1.13: cancel notifications through the notification listener, then clear the shade.
                val cancelled = try { com.yasin.assistant.service.MessageListenerService.clearAllNow() } catch (e: Exception) { -1 }
                val svc = AssistantAccessibilityService.instance
                if (svc == null) {
                    return if (cancelled > 0) "Cancelled $cancelled notifications through notification access."
                    else "Error: notification access is off and the shade could not be opened. Do not open any random app page."
                }
                try { svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) } catch (e: Exception) {}
                delay(500)
                val clearWords = listOf("Clear all", "Clear All", "Clear", "সব মুছুন", "সব মুছে ফেলুন", "মুছে ফেলুন", "Clear notifications")
                val btn = findWord(svc, clearWords, excluded = listOf("clear all data", "clear storage", "clear cache"))
                val tapped = btn != null && svc.click(btn)
                if (tapped) delay(550)
                val after = svc.readScreen()
                try { svc.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (e: Exception) {}
                val flat = after.replace("\n", " | ").take(260)
                val note = if (cancelled > 0) " Also cancelled $cancelled notifications directly." else ""
                return if (tapped) "Tapped Clear all on the notification shade.$note Remaining screen: $flat"
                else "Opened the notification shade.$note No Clear all button was found (some notifications are ongoing and Android cannot remove them). Do not read any random app page instead. Screen: $flat"
            }
            "brightness", "set_brightness" -> return setBrightness(if (percent > 0) percent else text.filter { it.isDigit() }.toIntOrNull() ?: 50)
            "send_message", "message" -> return if (appIn.contains("imo", true)) findContactAndSend(appIn, target.ifBlank { query }, text, autoSend) else sendMessage(appIn, target, text, autoSend)
            "find_contact", "screen_find_contact" -> return findContactAndSend(appIn, target.ifBlank { query }, text, autoSend)
            "call", "make_call", "voice_call", "audio_call" -> return callInApp(appIn, target.ifBlank { query })
            "youtube", "youtube_do" -> return youtubeFlow(query, text, options, seconds, autoSend)
            "read_chat" -> return readChat(appIn, target)
            "like", "comment", "subscribe", "follow", "share", "save", "bookmark", "watch", "play", "play_video", "scroll_and_read" -> {
                return universalAction(appIn, action.replace("_and_read", ""), query, text, seconds, autoSend)
            }
            else -> return "Error: unknown action '$actionIn'. Use open, read, tap, type, scroll, search, navigate, back, home, recents, open_url, brightness, play, watch, like, comment, subscribe, follow, share, save, send_message or read_chat."
        }
    }

    private fun briefScreenOr(svc: AssistantAccessibilityService?): String =
        if (svc == null) "(accessibility service off)" else svc.readScreen().replace("\n", " | ")

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val svc = AssistantAccessibilityService.instance ?: return null
        return svc.find(predicate)
    }
}
