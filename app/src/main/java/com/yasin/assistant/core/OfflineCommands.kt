package com.yasin.assistant.core
import com.yasin.assistant.core.OfflineCommand.Kind

/**
 * 1.20.6: offline command engine (pure Kotlin, no Android, no internet, no API key).
 * Runs BEFORE the LLM. Bangla, Banglish and English, with Bangla digits.
 * When a real detail is missing (recipient, number, message, time) it returns ASK with one short
 * question and never guesses.
 */
data class OfflineCommand(
    val kind: Kind,
    val arg: String = "",
    val target: String = "",
    val text: String = "",
    val percent: Int = -1,
    val hour: Int = -1,
    val minute: Int = -1,
    val minutes: Int = -1,
    val question: String = ""
) {
    enum class Kind {
        FLASHLIGHT_ON, FLASHLIGHT_OFF,
        VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE, VOLUME_UNMUTE, VOLUME_SET,
        BRIGHTNESS_SET,
        OPEN_APP, CAMERA, BACK, HOME, RECENTS, SCROLL_UP, SCROLL_DOWN,
        NOTIFICATIONS, QUICK_SETTINGS,
        SET_ALARM, SET_TIMER, TIME, DATE, BATTERY,
        DND_ON, DND_OFF, WIFI_SETTINGS, BLUETOOTH_SETTINGS,
        CALL, SMS, MESSAGE,
        NOTE, TASK, LOCK, ASK
    }
}

object OfflineCommands {
    private val APP_WORDS = listOf("whatsapp", "whats app", "imo", "telegram", "instagram", "insta", "messenger", "facebook", "fb")
    private val APP_CANON = mapOf(
        "whatsapp" to "WhatsApp", "whats app" to "WhatsApp", "imo" to "imo", "telegram" to "Telegram",
        "instagram" to "Instagram", "insta" to "Instagram", "messenger" to "Messenger",
        "facebook" to "Facebook", "fb" to "Facebook"
    )
    private val VERB_WORDS = setOf(
        "pathao", "patha", "pathie", "pathai", "send", "dao", "do", "dio", "den", "dite", "likho", "likhe", "lekho",
        "draft", "koro", "kor", "kore", "please", "plz", "ekta", "ekti", "aktu", "ektu",
        "পাঠাও", "পাঠা", "দাও", "দিও", "দিন", "লিখো", "লিখে", "করো", "কর", "প্লিজ", "একটা", "একটু"
    )
    private val STOP_WORDS = setOf("ke", "কে", "to", "for", "the", "a", "an", "e", "te", "tay", "এ", "তে", "তেই", "o", "ও", "একটু", "please", "plz")

    private fun asciiDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '০'..'৯' -> ('0' + (c - '০'))
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun norm(raw: String): String = asciiDigits(raw.lowercase()).replace('।', ' ').replace(Regex("\\s+"), " ").trim()

    private fun hasWord(t: String, vararg words: String): Boolean =
        words.any { w ->
            if (w.any { it.code > 127 }) t.contains(w)
            else Regex("(?<![a-z0-9])" + Regex.escape(w) + "(?![a-z0-9])").containsMatchIn(t)
        }

    private fun trimPunct(s: String): String = s.trim().trim('.', ',', '!', '?', '।', ':', ';', '"', '\'', '“', '”', '‘', '’')

    /**
     * 1.20.7: parsing works on lowercase text; this brings back the exact spelling the user typed
     * ("Badsha M", "Kemon Acho") so the approval card shows the real name, not "badsha m".
     */
    private fun restoreCase(value: String, raw: String): String {
        if (value.isBlank()) return value
        val rawTokens = raw.split(Regex("\\s+")).map { trimPunct(it) }.filter { it.isNotEmpty() }
        return value.split(' ').joinToString(" ") { part ->
            val key = part.lowercase()
            rawTokens.firstOrNull { it.lowercase() == key || asciiDigits(it.lowercase()) == key } ?: part
        }
    }

    fun parse(input: String): OfflineCommand? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        val t = norm(raw)
        if (t.isEmpty()) return null

        // ---- time / date / battery (plain questions) ----
        if (hasWord(t, "battery", "চার্জ") || t.contains("ব্যাটারি") || t.contains("battery")) {
            return OfflineCommand(Kind.BATTERY)
        }
        if (t.contains("what time") || t.contains("time koto") || t.contains("ki time") || t.contains("time bolo") ||
            t.contains("somoy koto") || t.contains("shomoy koto") || t.contains("কয়টা বাজে") || t.contains("কটা বাজে") ||
            t.contains("সময় কত") || t.contains("সময় বলে") || t == "time" || t == "সময়" || t == "কয়টা"
        ) return OfflineCommand(Kind.TIME)
        if (t.contains("what date") || t.contains("today date") || t.contains("date koto") || t.contains("date bolo") ||
            t.contains("aj ki tarikh") || t.contains("ajker tarikh") || t.contains("aj ki bar") || t.contains("what day") ||
            t.contains("আজ কী তারিখ") || t.contains("আজকের তারিখ") || t.contains("আজ কি তারিখ") || t.contains("আজ কী বার") ||
            t.contains("তারিখ কত") || t.contains("তারিখ বলে") || t == "date" || t == "তারিখ"
        ) return OfflineCommand(Kind.DATE)

        // ---- flashlight ----
        if (hasWord(t, "flashlight", "torch", "flash") || t.contains("টর্চ") || t.contains("ফ্ল্যাশলাইট") || t.contains("লাইট")) {
            val off = hasWord(t, "off", "bondho", "bondh", "nibhao", "nibe", "off koro") || t.contains("বন্ধ") || t.contains("নিভাও") || t.contains("নিভা")
            val on = hasWord(t, "on", "chalu", "chalao", "jalo", "jhalo") || t.contains("চালু") || t.contains("জ্বালাও") || t.contains("জ্বালা")
            return when {
                off && !on -> OfflineCommand(Kind.FLASHLIGHT_OFF)
                on && !off -> OfflineCommand(Kind.FLASHLIGHT_ON)
                else -> OfflineCommand(Kind.ASK, question = "টর্চ অন করব না অফ করব?")
            }
        }

        // ---- volume ----
        if (hasWord(t, "volume", "sound") || t.contains("ভলিউম") || t.contains("সাউন্ড") || t.contains("শব্দ")) {
            if (hasWord(t, "unmute") || t.contains("আনমিউট")) return OfflineCommand(Kind.VOLUME_UNMUTE)
            if (hasWord(t, "mute") || t.contains("মিউট") || t.contains("চুপ")) return OfflineCommand(Kind.VOLUME_MUTE)
            val pct = Regex("(\\d{1,3})\\s*%?").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (pct != null && (t.contains("%") || hasWord(t, "set", "percent", "kore", "koro") || t.contains("পার্সেন্ট"))) {
                return if (pct in 0..100) OfflineCommand(Kind.VOLUME_SET, percent = pct)
                else OfflineCommand(Kind.ASK, question = "ভলিউম ০ থেকে ১০০ এর মধ্যে বলুন।")
            }
            if (hasWord(t, "up", "barao", "barhao", "badhao", "barha") || t.contains("বাড়াও") || t.contains("বাড়া") || t.contains("up koro")) return OfflineCommand(Kind.VOLUME_UP)
            if (hasWord(t, "down", "komao", "kamo", "kom") || t.contains("কমাও") || t.contains("কমা") || t.contains("কম")) return OfflineCommand(Kind.VOLUME_DOWN)
            return OfflineCommand(Kind.ASK, question = "ভলিউম বাড়াব, কমাব, নাকি কত পার্সেন্ট চাই?")
        }

        // ---- brightness ----
        if (hasWord(t, "brightness") || t.contains("ব্রাইটনেস") || t.contains("উজ্জ্বলতা")) {
            val pct = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (pct != null && pct in 0..100) return OfflineCommand(Kind.BRIGHTNESS_SET, percent = pct)
            if (hasWord(t, "up", "barao", "barhao") || t.contains("বাড়াও")) return OfflineCommand(Kind.BRIGHTNESS_SET, percent = -2)
            if (hasWord(t, "down", "komao") || t.contains("কমাও")) return OfflineCommand(Kind.BRIGHTNESS_SET, percent = -3)
            return OfflineCommand(Kind.ASK, question = "ব্রাইটনেস কত পার্সেন্ট চান? ০ থেকে ১০০ বলুন।")
        }

        // ---- DND ----
        if (hasWord(t, "dnd") || t.contains("do not disturb") || t.contains("disturb") || t.contains("ডিস্টার্ব") || t.contains("বিরক্ত")) {
            val off = hasWord(t, "off", "bondho", "bondh") || t.contains("বন্ধ") || t.contains("চালু করো না")
            return OfflineCommand(if (off) Kind.DND_OFF else Kind.DND_ON)
        }

        // ---- wifi / bluetooth settings ----
        if (hasWord(t, "wifi", "bluetooth") || t.contains("ওয়াইফাই") || t.contains("ওয়াই-ফাই") || t.contains("ব্লুটুথ")) {
            if (t.contains("bluetooth") || t.contains("ব্লুটুথ")) return OfflineCommand(Kind.BLUETOOTH_SETTINGS)
            return OfflineCommand(Kind.WIFI_SETTINGS)
        }

        // ---- lock ----
        if ((hasWord(t, "lock") || t.contains("লক")) && (hasWord(t, "phone", "screen", "koro", "kor", "dao", "do") || t.contains("ফোন") || t.contains("স্ক্রিন") || t.contains("করো"))) {
            return OfflineCommand(Kind.LOCK)
        }

        // ---- camera ----
        if (hasWord(t, "camera") || t.contains("ক্যামেরা")) {
            val openVerb = hasWord(t, "open", "kholo", "khulo", "kholun", "koro", "chalu") || t.contains("খোলো") || t.contains("খুলো") || t.contains("খুলুন") || t.contains("চালু")
            if (openVerb || t == "camera" || t == "ক্যামেরা") return OfflineCommand(Kind.CAMERA)
        }

        // ---- navigation ----
        if (hasWord(t, "back") && (hasWord(t, "koro", "kor", "dao", "do", "jao", "jabe", "press", "button") || t.contains("পিছনে") || t.contains("ফিরে যাও"))) return OfflineCommand(Kind.BACK)
        if (t.contains("go back") || t.contains("back koro") || t.contains("back dao") || t.contains("পিছনে যাও") || t.contains("ফিরে যাও")) return OfflineCommand(Kind.BACK)
        if (hasWord(t, "home") && (hasWord(t, "koro", "kor", "dao", "do", "jao", "jabe", "open", "press", "button") || t.contains("যাও") || t.contains("হোম")) || t == "home" || t == "হোম") return OfflineCommand(Kind.HOME)
        if (hasWord(t, "recents", "recent") || t.contains("রিসেন্ট")) return OfflineCommand(Kind.RECENTS)

        // ---- scroll ----
        if (hasWord(t, "scroll") || t.contains("স্ক্রল")) {
            if (hasWord(t, "up", "upor", "upore") || t.contains("উপরে") || t.contains("ওপরে")) return OfflineCommand(Kind.SCROLL_UP)
            if (hasWord(t, "down", "niche", "niche", "nicho") || t.contains("নিচে")) return OfflineCommand(Kind.SCROLL_DOWN)
            return OfflineCommand(Kind.ASK, question = "উপরে না নিচে স্ক্রল করব?")
        }

        // ---- notifications / quick settings ----
        if (t.contains("quick settings") || t.contains("কুইক সেটিংস")) return OfflineCommand(Kind.QUICK_SETTINGS)
        if (hasWord(t, "notification", "notifications") || t.contains("নোটিফিকেশন")) {
            if (hasWord(t, "shade", "open", "kholo", "khulo", "dekhao", "bar", "pull", "show") || t.contains("খোল") || t.contains("দেখাও") || t.contains("বার")) {
                return OfflineCommand(Kind.NOTIFICATIONS)
            }
        }

        // ---- alarm ----
        if (hasWord(t, "alarm") || t.contains("অ্যালার্ম") || t.contains("এলার্ম")) {
            val hm = Regex("(\\d{1,2})\\s*[:.]\\s*(\\d{1,2})").find(t)
            var hour = hm?.groupValues?.get(1)?.toIntOrNull() ?: -1
            var minute = hm?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (hour < 0) {
                val h = Regex("(\\d{1,2})\\s*(am|pm|ta|tay|টায়|টার|টো|টাই)\\b").find(t)
                hour = h?.groupValues?.get(1)?.toIntOrNull() ?: -1
            }
            if (hour < 0) return OfflineCommand(Kind.ASK, question = "কয়টায় অ্যালার্ম দেব? যেমন: 7:30")
            val pm = t.contains("pm") || t.contains("রাত") || t.contains("বিকাল") || t.contains("বিকেল") || t.contains("সন্ধ্যা")
            val am = t.contains("am") || t.contains("সকাল") || t.contains("ভোর")
            if (pm && hour in 1..11) hour += 12
            if (am && hour == 12) hour = 0
            if (hour !in 0..23 || minute !in 0..59) return OfflineCommand(Kind.ASK, question = "সময়টা ঠিক নেই। যেমন: 7:30")
            return OfflineCommand(Kind.SET_ALARM, hour = hour, minute = minute)
        }

        // ---- timer ----
        if (hasWord(t, "timer") || t.contains("টাইমার")) {
            val num = Regex("(\\d{1,4})").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (num == null || num <= 0) return OfflineCommand(Kind.ASK, question = "কত মিনিটের টাইমার দেব?")
            val isHour = t.contains("hour") || t.contains("ঘণ্টা") || t.contains("ঘন্টা")
            val isSec = t.contains("second") || t.contains("sec") || t.contains("সেকেন্ড")
            val mins = when {
                isHour -> num * 60
                isSec -> ((num + 59) / 60).coerceAtLeast(1)
                else -> num
            }
            if (mins > 10080) return OfflineCommand(Kind.ASK, question = "টাইমার ৭ দিনের বেশি দিতে পারব না। কত মিনিট?")
            return OfflineCommand(Kind.SET_TIMER, minutes = mins)
        }

        // ---- open app ----
        parseOpenApp(raw, t)?.let { return it }

        // ---- note / task ----
        parseNoteOrTask(raw, t)?.let { return it }

        // ---- call ----
        parseCall(raw, t)?.let { return it }

        // ---- sms ----
        parseSms(raw, t)?.let { return it }

        // ---- message (app named or clear send verb) ----
        parseMessage(raw, t)?.let { return it }

        return null
    }

    private fun parseOpenApp(raw: String, t: String): OfflineCommand? {
        fun clean(s: String): String = trimPunct(s).replace(Regex("\\s+(please|plz|ekhon|এখন|প্লিজ|do|dao|koro|kor|করো|কর|দাও)$"), "").trim()
        // "open YouTube", "kholo settings", "চালু করো calculator"
        val lead = Regex("^(open|kholo|khulo|kholun|chalu koro|chalu kor|খোলো|খুলো|খোল|খুলুন|চালু করো|চালু কর)\\s+(.+)$").find(t)
        if (lead != null) {
            val app = clean(lead.groupValues[2])
            if (app.isNotEmpty() && app.length <= 40 && !containsCommandWord(app)) return OfflineCommand(Kind.OPEN_APP, arg = app)
        }
        // "YouTube kholo", "settings khulo", "calculator open koro", "ক্যামেরা খোলো" (camera handled above)
        val trail = Regex("^(.{2,40}?)\\s+(kholo|khulo|kholun|khol|open koro|open kor|open|খোলো|খুলো|খুলুন|খোল|চালু করো|চালু কর)$").find(t)
        if (trail != null) {
            val app = clean(trail.groupValues[1])
            if (app.isNotEmpty() && !containsCommandWord(app) && !hasWord(app, "msg", "message", "call", "sms")) return OfflineCommand(Kind.OPEN_APP, arg = app)
        }
        val appWord = Regex("^(.{2,30}?)\\s+(app|অ্যাপ)\\s*(kholo|khulo|open|खोलो|খোলো|খুলুন|চালু করো|চালু কর)$").find(t)
        if (appWord != null) {
            val app = clean(appWord.groupValues[1])
            if (app.isNotEmpty()) return OfflineCommand(Kind.OPEN_APP, arg = app)
        }
        return null
    }

    private fun containsCommandWord(s: String): Boolean =
        hasWord(s, "msg", "message", "call", "sms", "alarm", "timer", "note", "task", "volume", "brightness") ||
            s.contains("মেসেজ") || s.contains("কল") || s.contains("অ্যালার্ম")

    private fun parseNoteOrTask(raw: String, t: String): OfflineCommand? {
        val noteLead = Regex("^(note|নোট|likhe rakho|likhe rakh|mone rakho|মনে রাখো|লিখে রাখো|লিখে রাখ)\\s*(koro|kor|করো|কর|dao|do)?\\s*[:\\-]?\\s*(.*)$").find(t)
        if (noteLead != null) {
            val text = trimPunct(noteLead.groupValues[3])
            if (text.isEmpty()) return OfflineCommand(Kind.ASK, question = "কী নোট করে রাখব?")
            return OfflineCommand(Kind.NOTE, text = restoreCase(text, raw))
        }
        if (t.startsWith("note:") || t.startsWith("নোট:")) {
            val body = trimPunct(t.substringAfter(':'))
            if (body.isEmpty()) return OfflineCommand(Kind.ASK, question = "কী নোট করে রাখব?")
            return OfflineCommand(Kind.NOTE, text = restoreCase(body, raw))
        }
        val taskLead = Regex("^(task|notun kaj|নতুন কাজ|কাজ যোগ|কাজ লিখে রাখো)\\s*(koro|kor|add|যোগ করো|যোগ কর|likho|লিখো)?\\s*[:\\-]?\\s*(.*)$").find(t)
        if (taskLead != null) {
            val body = trimPunct(taskLead.groupValues[3])
            if (body.isEmpty()) return OfflineCommand(Kind.ASK, question = "কী কাজ যোগ করব?")
            if (body == "kore dao" || body == "হয়ে গেছে" || body == "na" || body == "না") return null
            return OfflineCommand(Kind.TASK, text = restoreCase(body, raw))
        }
        return null
    }

    private fun extractTarget(tokens: List<String>): List<String> {
        val out = ArrayList<String>()
        for (tok in tokens) {
            val w = trimPunct(tok)
            if (w.isEmpty()) continue
            val low = w.lowercase()
            if (low in STOP_WORDS || low in VERB_WORDS || APP_WORDS.any { low == it } || APP_CANON.containsKey(low)) continue
            if (low == "call" || low == "phone" || low == "ring" || low == "sms" || low == "msg" || low == "message") continue
            if (w.contains("কল") || w.contains("ফোন")) continue
            out.add(w)
        }
        return out
    }

    private fun parseCall(raw: String, t: String): OfflineCommand? {
        val callWord = hasWord(t, "call", "dial") || t.contains("কল") || t.contains("ফোন করো") || t.contains("ফোন দাও") ||
            t.contains("ring dao") || Regex("\\bphone\\s+(koro|kor|dao|do|dio|den|lagao|lagabe|kore dao)\\b").containsMatchIn(t)
        if (!callWord) return null
        if (hasWord(t, "log", "history", "guard", "scan", "settings", "apps", "info", "details", "number")) return null
        // Get the part around the call verb.
        val before = ArrayList<String>()
        val after = ArrayList<String>()
        val tokens = t.split(' ')
        val idx = tokens.indexOfFirst { tok ->
            val w = trimPunct(tok)
            w == "call" || w == "dial" || w == "কল" || w == "ফোন" || w == "ring" || w == "phone"
        }
        if (idx < 0) return null
        // Name before "ke/কে" before the verb: "Badsha ke call dao"
        val keIdx = tokens.indexOfLast { trimPunct(it).lowercase() in setOf("ke", "কে") && it.length <= 3 || trimPunct(it).lowercase() == "কে" }
        if (keIdx in 1 until idx) {
            for (j in maxOf(0, keIdx - 3) until keIdx) before.add(tokens[j])
        }
        // Name after the verb: "call dao Badsha ke" / "call Badsha" / "phone koro Badsha M ke"
        if (before.isEmpty()) {
            val stop = tokens.withIndex().firstOrNull { (i, tok) -> i > idx && trimPunct(tok).lowercase() in setOf("ke", "কে") }?.index ?: -1
            trailing@ for (j in idx + 1 until tokens.size) {
                val w = trimPunct(tokens[j])
                val low = w.lowercase()
                if (low in VERB_WORDS || low in STOP_WORDS) continue
                if (low == "ko" || low == "koro" || low == "kor") continue
                if (APP_WORDS.any { low == it }) continue
                if (stop > 0 && j > stop) break
                after.add(w)
            }
        }
        val targetTokens = if (before.isNotEmpty()) before else after
        // Phone number anywhere: digits, +, spaces; Bangla digits already converted.
        val num = Regex("(\\+?\\d[\\d\\-\\s]{5,17})").find(t)?.value?.trim()?.replace(Regex("[\\s\\-]"), "")
        var target = if (num != null && num.filter { it.isDigit() }.length >= 6) num else extractTarget(targetTokens).joinToString(" ").trim()
        target = target.replace(Regex("\\s+"), " ").trim()
        val badTarget = target.lowercase() in setOf("me", "amake", "আমাকে", "him", "tare", "তারে", "koro", "dao", "do", "")
        if (badTarget) return OfflineCommand(Kind.ASK, question = "কাকে কল দেব? নাম বা নম্বর বলুন।")
        if (target.isEmpty()) return OfflineCommand(Kind.ASK, question = "কাকে কল দেব? নাম বা নম্বর বলুন।")
        if (hasWord(t, "dao", "do", "koro", "kor", "dio", "দাও", "করো", "কর", "দিও") || target.isNotEmpty()) {
            return OfflineCommand(Kind.CALL, target = restoreCase(target, raw))
        }
        return null
    }

    private fun parseSms(raw: String, t: String): OfflineCommand? {
        val smsWord = hasWord(t, "sms")
        val textWord = hasWord(t, "text") && hasWord(t, "message", "msg", "koro", "kor", "dao", "do", "pathao") || t.contains("মেসেজ") && t.contains("sms")
        if (!smsWord && !textWord && !t.contains("এসএমএস")) return null
        if (hasWord(t, "read") || hasWord(t, "check")) return null
        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{1,300})[\"“”‘’']").find(raw)?.groupValues?.get(1)?.trim()
        val afterColon = raw.substringAfter(':', "").trim().takeIf { it.isNotEmpty() }
        val body = quoted ?: afterColon
        val head = if (body != null) raw.lowercase().substringBefore(':').let { if (quoted != null) raw.lowercase().replace(quoted.lowercase(), " ") else it } else raw.lowercase()
        val headNorm = norm(head)
        val num = Regex("(\\+?\\d[\\d\\-\\s]{5,17})").find(asciiDigits(head))?.value?.trim()?.replace(Regex("[\\s\\-]"), "")
        var target = ""
        if (num != null && num.filter { it.isDigit() }.length >= 6) target = num
        if (target.isEmpty()) {
            val toks = headNorm.split(' ')
            val ke = toks.indexOfFirst { trimPunct(it) == "ke" || it == "কে" }
            target = if (ke > 0) {
                val pre = ArrayList<String>()
                for (j in maxOf(0, ke - 3) until ke) {
                    val w = trimPunct(toks[j]).lowercase()
                    if (w == "sms" || w == "text" || w in VERB_WORDS) continue
                    pre.add(trimPunct(toks[j]))
                }
                pre.joinToString(" ").trim()
            } else ""
        }
        var message = body.orEmpty()
        if (message.isEmpty()) {
            // "sms Badsha kemon acho" / "Badsha ke sms kemon acho": words after ke / after target
            val toks = asciiDigits(raw).trim().split(Regex("\\s+"))
            val lower = norm(raw).split(' ')
            val marker = lower.indexOfFirst { it == "sms" || it == "এসএমএস" || it == "text" }
            val ke = lower.indexOfFirst { trimPunct(it) == "ke" || it == "কে" }
            var start = -1
            if (ke >= 0) start = ke + 1
            else if (marker >= 0) {
                // skip "sms koro Badsha" target tokens
                start = marker + 1
                while (start < lower.size && (trimPunct(lower[start]) in VERB_WORDS || trimPunct(lower[start]) in STOP_WORDS)) start++
                if (target.isNotEmpty()) {
                    val parts = target.split(' ').size
                    start += parts
                }
            }
            if (start in 0 until toks.size) message = toks.subList(start, toks.size).joinToString(" ").trim()
            if (message.lowercase() in VERB_WORDS || message.lowercase() == "koro" || message.lowercase() == "dao") message = ""
        }
        if (target.isEmpty() && num == null) {
            // "sms koro 017... hi": second token could be number
            val toks = norm(raw).split(' ')
            val ti = toks.indexOfFirst { it.matches(Regex("\\+?\\d{6,15}")) }
            if (ti >= 0) {
                target = toks[ti]
                if (message.isEmpty()) message = toks.drop(ti + 1).filter { trimPunct(it) !in VERB_WORDS }.joinToString(" ")
            }
        }
        if (target.isEmpty()) return OfflineCommand(Kind.ASK, question = "কাকে SMS দেব? নম্বর বা নাম বলুন।")
        message = cleanMessage(message)
        if (message.isEmpty()) return OfflineCommand(Kind.ASK, question = "SMS-এ কী লিখব?")
        return OfflineCommand(Kind.SMS, target = restoreCase(target, raw), text = restoreCase(message, raw))
    }

    private fun cleanMessage(s: String): String =
        trimPunct(s).replace(Regex("\\s+"), " ").trim().let { m ->
            var out = m
            for (w in listOf("pathao", "patha", "dao", "do", "dio", "send koro", "send", "পাঠাও", "দাও", "দিও")) {
                if (out.lowercase().endsWith(" $w")) out = out.substring(0, out.length - w.length - 1).trim()
            }
            out.trim().trimEnd('.', '।', '!')
        }

    private fun parseMessage(raw: String, t: String): OfflineCommand? {
        val appHit = APP_WORDS.firstOrNull { w -> hasWord(t, w) }
        val msgWord = hasWord(t, "msg", "message", "messages") || t.contains("মেসেজ") || t.contains("বার্তা")
        val sendVerb = hasWord(t, "pathao", "patha", "pathie", "send", "dao", "do", "dio", "draft", "likho", "likhe", "lekho", "koro", "kor") ||
            t.contains("পাঠাও") || t.contains("দাও") || t.contains("পাঠিয়ে") || t.contains("লিখে") || t.contains("লিখো") || t.contains("করো")
        if (!msgWord && appHit == null) return null
        // Ordinary chat like "মেসেজ টা পেয়েছি" has no send verb: let the model answer it.
        if (!sendVerb && appHit == null) return null
        if (appHit == null && !msgWord) return null
        // A message command needs a real target. Extract everything around "ke/কে" and app words.
        val lower = asciiDigits(raw.lowercase()).replace('।', ' ').replace(Regex("\\s+"), " ").trim()
        val tokens = lower.split(' ')
        val app = appHit?.let { APP_CANON[it] } ?: if (msgWord && hasWord(t, "send", "pathao", "dao", "do", "koro", "kor")) "WhatsApp" else ""
        if (app.isEmpty()) return OfflineCommand(Kind.ASK, question = "কোন অ্যাপে মেসেজ দেব? WhatsApp, imo, Telegram, Instagram না Messenger?")
        val keIdx = tokens.indexOfFirst { trimPunct(it) == "ke" || it == "কে" }
        val toIdx = tokens.indexOfFirst { trimPunct(it) == "to" || trimPunct(it) == "for" }
        var target = ""
        if (keIdx > 0) {
            val pre = ArrayList<String>()
            for (j in maxOf(0, keIdx - 3) until keIdx) {
                val w = trimPunct(tokens[j])
                val low = w.lowercase()
                if (low in VERB_WORDS || low in STOP_WORDS || APP_WORDS.any { low == it }) continue
                if (low == "msg" || low == "message" || low == "মেসেজ" || low == "বার্তা") continue
                pre.add(w)
            }
            target = pre.joinToString(" ")
        }
        if (target.isEmpty() && toIdx in 0..tokens.size - 2) {
            val post = ArrayList<String>()
            for (j in toIdx + 1 until minOf(tokens.size, toIdx + 4)) {
                val w = trimPunct(tokens[j])
                val low = w.lowercase()
                if (low in VERB_WORDS || low in STOP_WORDS || low == "msg" || low == "message" || APP_WORDS.any { low == it }) break
                post.add(w)
            }
            target = post.joinToString(" ")
        }
        if (target.isEmpty() && appHit != null) {
            // "whatsapp Badsha hi" (no ke): token right after the app word is the name if it is not a verb.
            val ai = tokens.indexOfFirst { trimPunct(it) == appHit }
            if (ai >= 0 && ai + 1 < tokens.size) {
                val w1 = trimPunct(tokens[ai + 1])
                if (w1.lowercase() !in VERB_WORDS && w1.lowercase() !in STOP_WORDS && w1.lowercase() !in setOf("msg", "message", "e", "te")) {
                    target = w1
                }
            }
        }
        // Message body: quoted, after ':', after say marker, else after "ke/কে" or after the target.
        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{1,300})[\"“”‘’']").find(raw)?.groupValues?.get(1)?.trim()
        var text = ""
        if (quoted != null) text = quoted
        if (text.isEmpty()) {
            val ci = raw.indexOf(':')
            if (ci >= 0) text = raw.substring(ci + 1).trim()
        }
        if (text.isEmpty()) {
            val marker = Regex("(?i)(?:\\b(?:bolo|bolun|likho|lekho|likhe|that|saying|text)\\b|বলো|লিখো|লেখো|লিখে)\\s*[:]?\\s*").findAll(asciiDigits(raw)).lastOrNull()
            if (marker != null) text = asciiDigits(raw).substring(marker.range.last + 1).trim()
        }
        if (text.isEmpty()) {
            val start = when {
                keIdx >= 0 -> keIdx + 1
                target.isNotEmpty() -> {
                    val ti = tokens.indexOfFirst { trimPunct(it) == target.split(' ').firstOrNull() }
                    if (ti >= 0) ti + target.split(' ').size else -1
                }
                else -> -1
            }
            if (start in 0 until tokens.size) {
                val rest = ArrayList<String>()
                for (j in start until tokens.size) {
                    val w = trimPunct(tokens[j])
                    val low = w.lowercase()
                    if (low in VERB_WORDS || low in STOP_WORDS && low != "ke" || low == "msg" || low == "message" || APP_WORDS.any { low == it }) continue
                    rest.add(w)
                }
                text = rest.joinToString(" ")
            }
        }
        text = cleanMessage(text)
        if (target.isEmpty()) return OfflineCommand(Kind.ASK, question = "কাকে মেসেজ দেব? নাম বলুন।")
        if (target.lowercase() in setOf("me", "amake", "আমাকে")) return OfflineCommand(Kind.ASK, question = "কাকে মেসেজ দেব? নাম বলুন।")
        if (text.isEmpty()) return OfflineCommand(Kind.ASK, question = "${restoreCase(target, raw)}-কে কী লিখব? মেসেজের লেখাটা বলুন।")
        return OfflineCommand(Kind.MESSAGE, arg = app, target = restoreCase(target, raw), text = restoreCase(text, raw))
    }

    /**
     * 1.25.0 bug 3: "tomar iccha nijer intelligence use koro" and similar lines mean "write the
     * message yourself". They must never trigger the "কী লিখব?" question again.
     */
    fun wantsAssistantToWrite(raw: String): Boolean {
        val t = norm(raw).replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return false
        val phrases = listOf(
            "tomar iccha", "tomar ichha", "tomar icha", "tomar mon chay", "tomar mon chaay",
            "nijer intelligence", "nijer buddhi", "nijer budhi", "nijer bichar", "nijer theke likho",
            "tumi likho", "tumi likhe dao", "tumi likhe din", "tumi thik koro", "tui likho",
            "apnar iccha", "apner iccha", "your choice", "your wish", "use your intelligence",
            "write it yourself", "you write it", "you decide what to write", "anything you like",
            "তোমার ইচ্ছা", "তোমার ইচ্ছে", "আপনার ইচ্ছা", "নিজের বুদ্ধি", "নিজের বুদ্ধি খাটাও",
            "তুমি লিখ", "তুমি ঠিক কর", "নিজে লিখ", "নিজেই লিখ", "তুমিই ঠিক কর", "তোমার মতো লিখ"
        )
        return phrases.any { t.contains(it) }
    }
}
