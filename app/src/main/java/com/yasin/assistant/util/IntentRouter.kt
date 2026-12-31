package com.yasin.assistant.util

/**
 * 1.16: deterministic routing for message and call commands (Bangla, Banglish, English).
 * Runs before any tap so "msg dite" can never become a call and raw remarks never become message text.
 * Pure Kotlin (no Android classes) so the unit test runs on a computer.
 */
object IntentRouter {

    enum class Kind { SEND, CALL, PLAY }

    /**
     * One task from the user's sentence. needsLlm = true when the target or the message body
     * is not clearly in the sentence (the model must fill it from context, but the kind is fixed).
     */
    data class Task(
        val kind: Kind,
        val app: String,
        val target: String,
        val message: String,
        val needsLlm: Boolean = false
    )

    private val APPS: List<Pair<String, List<String>>> = listOf(
        "WhatsApp" to listOf("whatsapp", "whats app", "whatsap", "wp", "হোয়াটসঅ্যাপ", "হোয়াটসআপ", "হোয়াটসএপ", "হোয়াটসাপ", "واتساپ"),
        "imo" to listOf("imo", "ইমো"),
        "Messenger" to listOf("messenger", "মেসেঞ্জার", "messenger"),
        "Telegram" to listOf("telegram", "টেলিগ্রাম", "tg"),
        "Instagram" to listOf("instagram", "insta", "ইনস্টাগ্রাম", "ইনস্টা"),
        "SMS" to listOf("sms", "খুদে বার্তা")
    )

    /** Phrases that mean "send a message". */
    private val SEND_RX = Regex(
        "\\bmsg\\b|\\bmessage\\b|\\bsms\\b|\\btext\\s+(koro|kor|dao|do|pathao|kore\\s+dao)\\b|" +
            "\\blikhe\\s*(pathao|dao|do|dite|den)\\b|\\bpathie\\s*(dao|do|den)\\b|\\bpathai\\s*(dao|do|den)\\b|" +
            "\\bsend\\s+(message|msg|koro|kor|kore\\s+dao|dao)\\b|\\bpathao\\b|\\bpatha\\b|" +
            "মেসেজ|মেসেজ\\s*(দাও|পাঠাও|কর)|মেসেজ\\s*দিও|লিখে\\s*(পাঠাও|দাও|দিও)|পাঠিয়ে\\s*(দাও|দিও)|পাঠাই\\s*(দাও|দিও)|বার্তা\\s*(দাও|পাঠাও)"
    )

    /** 1.17: play a song/video command words. */
    private val PLAY_VERB_RX = Regex(
        "\\b(charo|char\\s+dao|choolo|chalao|chaliye\\s+dao|chalay\\s+dao|chala\\s+dao|bajao|baja\\s+dao|bajai\\s+dao|bajie\\s+dao|sunao|shonao|shuna\\s+dao|play)\\b|" +
            "(চালাও|চালিয়ে\\s*দাও|চালু\\s*কর|চালু\\s*করে\\s*দাও|বাজাও|বাজিয়ে\\s*দাও|বাজা|শোনাও|শুনিয়ে\\s*দাও|ছাড়ো|ছেড়ে\\s*দাও)"
    )
    /** Song/video words that show a play verb is about media. */
    private val MEDIA_RX = Regex(
        "\\b(gan|gaan|gatha|git|song|songs|music|video|videos|youtube|yt)\\b|(গান|গানটা|গীতা|সঙ্গীত|মিউজিক|ভিডিও|ইউটিউব)"
    )

    /** Phrases that mean "make a phone call". */
    private val CALL_RX = Regex(
        "\\bcall\\b|\\bdial\\b|\\bring\\b|\\bphone\\s+(koro|kor|dao|do|dio|den)\\b|" +
            "\\bcall\\s*(dao|do|dio|koro|kor|den)\\b|\\bring\\s*(dao|do|dio|koro|kor)\\b|" +
            "কল\\s*(দাও|কর|দিও|করো|দিন)|ফোন\\s*(করো|কর|দাও|দিও)|রিং\\s*(দাও|দিও|কর)"
    )

    private val CLAUSE_SPLIT = Regex("\\s+(?:ar|aur|and|then|ebong|tarpor|তারপর|আর|এবং|ও)\\s+|\\s*,\\s*|\\s*;\\s*")
    private val CLAUSE_SPLIT_BN = Regex("\\s+(আর|এবং|তারপর|ও)\\s+")

    private val FILLERS = setOf(
        // Banglish verbs and particles around the command
        "msg", "message", "messages", "sms", "text", "send", "pathao", "patha", "pathie", "pathai", "dite", "den", "dao",
        "do", "dio", "koro", "kor", "kore", "likhe", "likho", "lekho", "bolo", "bolun", "bolen", "je", "j", "ekta", "ekti",
        "aktu", "ektu", "please", "plz", "aether", "ke", "k", "to", "for", "the", "a", "an", "me", "give", "e", "te", "tay",
        "te", "o", "na", "naa", "jano", "janan", "jodi", "bolo", "bol", "kor", "kar", "karor", "sathe", "sathe",
        // Connectors between two tasks (never part of a name or a message)
        "tarpor", "tarpore", "ar", "aur", "and", "then", "ebong", "por", "pore",
        // 1.17: filler and app words before a contact name (never part of the name or the message)
        "achaa", "acha", "accha", "wp", "teh", "hello", "are", "sun", "dekho", "oi", "tahole", "tohle", "tumi", "ekhon", "eita", "eta", "dada", "bhai", "suno", "oita", "kemon", "acho", "ki", "korcho", "bolo", "sunao",
        // Bangla particles
        "মেসেজ", "বার্তা", "পাঠাও", "পাঠিয়ে", "পাঠাই", "দাও", "দিও", "কর", "করো", "করে", "লিখে", "লিখো", "লেখো", "বলো", "বলুন",
        "বলেন", "যে", "একটা", "একটি", "একটু", "প্লিজ", "এথার", "কে", "ক", "তে", "টা", "টি", "আমার", "জন্য", "দিয়ে", "দিন",
        "ফোন", "কল", "রিং", "তারপর", "আর", "এবং", "ও", "পরে"
    )

    private val APP_PARTICLES = setOf("e", "te", "tay", "o", "এ", "তে", "তেই", "একটা", "একটি", "পরে")

    /**
     * Angry or meta remarks that are for AETHER, never message text.
     * Only clear phrases: a single common word (like "keno" or "tui") can sit inside a real message.
     */
    private val REMARK_PATTERNS = listOf(
        "ami tore bolci", "ami toke bolci", "ami tore bolchi", "আমি তোরে বলছি", "আমি তোকে বলছি",
        "nijeke scan", "নিজেকে স্ক্যান", "ki bolso", "ki bolcho", "কি বলসো", "কী বলছো", "tui ki", "তুই কি",
        "shudhu cholbe", "শুধু চলবে", "cholbe nh", "চলবে না", "hudai", "হুদাই", "eita kore dao", "এটা করে দাও",
        "ki korcho", "কি করছো", "কী করছো", "ki hocche", "কি হচ্ছে", "tui to", "তোরে বলছি"
    )

    fun isRemark(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return false
        return REMARK_PATTERNS.any { t == it || t.contains(it) }
    }

    /**
     * 1.20.1: complaint, question or capability talk about AETHER's own work
     * ("to msg to pathate parco nh", "তুমি মেসেজ পাঠাতে পারো না?", "এটা হয় না").
     * Such a sentence is chat, never a send/call/play task, and never a contact name.
     */
    private val CAPABILITY_RX = listOf(
        Regex("\\b(patha\\w*|kort\\w*|kor\\w*|dew\\w*|dit\\w*|khul\\w*|khol\\w*|chala\\w*|baja\\w*|shun\\w*|sun\\w*|likh\\w*|bol\\w*|khoj\\w*|dekha\\w*|send|type)\\b.{0,20}\\b(paro|parco|parce|parbe|parchen|parci|parlina|parcina|parona|pare|par)\\b"),
        Regex("\\b(paro|parco|parce|parbe|parchen|parci|parlina|parcina|parona|pare)\\b\\s*(na|nh|nai|ni|naa)?\\b"),
        Regex("(পাঠা|কর|খুল|চালা|বাজা|শুনা|লিখ|খুঁজ|দেখা|বলা)\\S*\\s*(পারো|পারে|পারি|পারছ|পারলাম|পারবেন|পারোনি|পারিনি|পারছি)"),
        Regex("(পারো|পারে|পারছ|পারলাম|পারবেন|পারোনি|পারিনি)\\s*(না|নি|নেই)?"),
        Regex("\\b(msg|message|pathao|send|kaj|কাজ|মেসেজ)\\b.{0,20}\\b(hoy\\s*na|hoyni|hocche\\s*na|hocchena|hobe\\s*na|hoi\\s*ni)\\b"),
        Regex("(মেসেজ|কাজ|পাঠানো).{0,15}(হয়\\s*না|হয়নি|হচ্ছে\\s*না|হবে\\s*না)"),
        Regex("(এটা|এটি|ইটা|eta|eita|এই|ei)\\s+(হয়\\s*না|হয়নি|হচ্ছে\\s*না|হবে\\s*না|hoy\\s*na|hoyni|hocche\\s*na)"),
        Regex("\\b(hoyna|hoy\\s*na|hocche\\s*na|hocchena|hobe\\s*na|hoi\\s*ni|kaj\\s*kore\\s*na)\\b"),
        Regex("\\b(it|this|that|eta|eita)\\s+(does\\s*not|doesn't|is\\s*not|isn't|won't|will\\s*not)\\s+work\\b")
    )

    fun isComplaint(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return false
        return CAPABILITY_RX.any { it.containsMatchIn(t) }
    }

    /** Words that show a "name" is really a complaint or command sentence, not a chat or contact. */
    private val FAKE_TARGET_WORDS = setOf(
        "msg", "message", "messages", "sms", "pathate", "pathao", "patha", "pathie", "pathai", "parco", "paro",
        "parbo", "parbe", "parce", "parci", "parlam", "parona", "parcina", "parlina", "korte", "koro", "kor", "kore",
        "dao", "dio", "nh", "nai", "ni", "hoy", "hocche", "hobe", "hoyni", "kaj", "keno", "kivabe", "tumi", "tui",
        "পাঠাতে", "পারো", "পারছি", "পারলাম", "করতে", "হয়", "হয়নি", "হচ্ছে", "কাজ", "কেন", "কিভাবে", "তুমি", "তুই"
    )

    /** 1.20.1: true when the "recipient" is really a complaint/command sentence (never search a chat for it). */
    fun looksLikeFakeTarget(target: String): Boolean {
        val t = target.trim().lowercase()
        if (t.isEmpty()) return false
        val tokens = t.split(Regex("[\\s,.;:!?।]+|(?:\\s+)")).filter { it.isNotEmpty() }
        if (tokens.any { it in FAKE_TARGET_WORDS }) return true
        return CAPABILITY_RX.any { it.containsMatchIn(t) }
    }

    /** Whole-sentence remarks are chat, not a message/call task. */
    private fun isRemarkCommand(text: String): Boolean = isRemark(text)

    /** Question words that start a clause: "ki msg pathao?", "what did you send?" are chat, not a command. */
    private val QUESTION_WORDS = setOf(
        "ki", "কি", "কী", "keno", "কেন", "kivabe", "কীভাবে", "কিভাবে", "kothay", "কোথায়", "kobe", "কবে",
        "what", "why", "how", "when", "who", "where", "which"
    )

    private fun isQuestion(clause: String): Boolean {
        val first = clause.trim().lowercase().split(Regex("[\\s,]+")).firstOrNull()?.trim(*PUNCT) ?: return false
        return first in QUESTION_WORDS
    }

    /** The app named in the sentence, or "" when none is named. */
    fun detectApp(text: String): String {
        val t = " " + text.lowercase().replace(Regex("\\s+"), " ") + " "
        for ((app, words) in APPS) {
            for (w in words) {
                if (w.any { it.code > 127 }) {
                    if (t.contains(w)) return app
                } else {
                    val rx = Regex("(?<![a-z0-9])" + Regex.escape(w) + "(?![a-z0-9])")
                    if (rx.containsMatchIn(t)) return app
                }
            }
        }
        return ""
    }

    /** True when the sentence is a message/call command (not a general chat question). */
    fun kindsIn(text: String): List<Kind> {
        val t = text.lowercase()
        val out = ArrayList<Kind>()
        if (SEND_RX.containsMatchIn(t)) out.add(Kind.SEND)
        if (CALL_RX.containsMatchIn(t)) out.add(Kind.CALL)
        if (isPlayCommand(t)) out.add(Kind.PLAY)
        return out
    }

    /** 1.17: true when the sentence asks to play a song or video. */
    fun isPlayCommand(text: String): Boolean {
        val raw = text.trim()
        if (raw.isEmpty()) return false
        if (isRemark(raw)) return false
        val low = raw.lowercase()
        // A send or call command is never a play command ("song ta pathao" is a send).
        if (SEND_RX.containsMatchIn(low) || CALL_RX.containsMatchIn(low)) return false
        if (!PLAY_VERB_RX.containsMatchIn(low)) return false
        if (MEDIA_RX.containsMatchIn(low)) return true
        // English "play <something>" is a play command even with no media word ("play Arijit")
        if (Regex("^\\s*play\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return true
        // A play verb with a real title left ("Shape of You play koro") is also a play command.
        return playTitle(raw).isNotEmpty()
    }

    /** Words that are never part of a song title. */
    private val PLAY_FILLERS = setOf(
        "aether", "please", "plz", "ekta", "ekti", "aktu", "ektu", "akta", "akti", "kholo", "khulo", "khule", "kholun", "khol", "kholte", "gan", "gaan", "gatha", "git", "song", "songs", "youtube", "ইউটিউবে", "ইউটিউবের", "খুলে", "খোলো", "খুলুন",
        "music", "video", "youtube", "yt", "e", "te", "tay", "o", "ta", "টা", "টি", "একটা", "একটি", "একটু", "প্লিজ",
        "এথার", "গান", "গানটা", "গানটি", "ভিডিও", "ভিডিওটা", "ইউটিউবে", "ইউটিউব", "মিউজিক", "এ", "তে", "তেই",
        "charo", "chalao", "bajao", "sunao", "shonao", "play", "chaliye", "chalay", "chala", "bajie", "bajai", "char",
        "dao", "do", "dio", "de", "koro", "kor", "kore", "chalu", "chalu", "daw", "den", "jodi", "please",
        "চালাও", "চালিয়ে", "দাও", "চালু", "কর", "করে", "বাজাও", "বাজিয়ে", "শোনাও", "শুনিয়ে", "ছাড়ো", "ছেড়ে", "দিও", "দে",
        "একবার", "আবার", "এখন", "আমার", "জন্য", "একটাই", "পারলে", "প্লে", "করো", "হবে", "যাবে",
        "i", "want", "to", "hear", "listen", "me", "the", "on", "in"
    )

    /** Extracts the song/video title from a play command. Empty when only the verb/media word was given. */
    fun playTitle(clause: String): String {
        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{2,120})[\"“”‘’']").find(clause)
        if (quoted != null) return quoted.groupValues[1].trim()
        val out = ArrayList<String>()
        for (tok in Regex("\\S+").findAll(clause)) {
            val raw = tok.value.trim(*PUNCT, ':')
            if (raw.isEmpty()) continue
            val low = raw.lowercase()
            if (raw in PLAY_FILLERS || low in PLAY_FILLERS) continue
            if (isAppWord(low)) continue
            out.add(raw)
        }
        val s = out.joinToString(" ").trim()
        return if (s.equals("song", true) || s.equals("gan", true)) "" else s
    }

    private fun hasTrigger(s: String): Boolean {
        val low = s.lowercase()
        return SEND_RX.containsMatchIn(low) || CALL_RX.containsMatchIn(low) || isPlayCommand(low)
    }

    /**
     * Split into clauses so "X ke msg dao ar Y ke call dao" keeps the spoken order.
     * A piece with no trigger (for example ", ami aschi" after a comma) is joined back to the
     * previous clause so a message body is never cut.
     */
    private fun clauses(text: String): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val parts = if (CLAUSE_SPLIT.containsMatchIn(t)) t.split(CLAUSE_SPLIT) else t.split(CLAUSE_SPLIT_BN)
        val out = ArrayList<String>()
        for (raw in parts) {
            val p = raw.trim()
            if (p.isEmpty()) continue
            if (out.isNotEmpty() && !hasTrigger(p)) {
                out[out.size - 1] = out[out.size - 1] + ", " + p
            } else {
                out.add(p)
            }
        }
        return out
    }

    /**
     * Classify a sentence into ordered tasks. Returns an empty list for ordinary chat,
     * questions and angry remarks. A clause with both kinds is kept in the spoken order.
     */
    fun classify(textIn: String): List<Task> {
        val text = textIn.trim()
        if (text.isEmpty()) return emptyList()
        if (isRemarkCommand(text)) return emptyList()
        val out = ArrayList<Task>()
        for (clause in clauses(text)) {
            if (isQuestion(clause)) continue
            // 1.20.1: a complaint or capability question is chat, never a send/call/play task.
            if (isComplaint(clause)) continue
            val low = clause.lowercase()
            val sendHits = SEND_RX.findAll(low).toList()
            val callHits = CALL_RX.findAll(low).toList()
            if (sendHits.isNotEmpty() && callHits.isNotEmpty()) {
                // Both kinds in one clause: keep the order spoken. Names/bodies go to the model (needsLlm).
                val triggers = ArrayList<Pair<Int, Kind>>()
                sendHits.forEach { triggers.add(it.range.first to Kind.SEND) }
                callHits.forEach { triggers.add(it.range.first to Kind.CALL) }
                val sorted = triggers.distinctBy { it.first }.sortedBy { it.first }
                var start = 0
                for (i in sorted.indices) {
                    val end = if (i + 1 < sorted.size) sorted[i + 1].first else clause.length
                    if (end > start) {
                        val sub = clause.substring(start, end).trim()
                        if (sub.isNotEmpty()) out.addAll(parseClause(sub, forceNeedsLlm = true))
                    }
                    start = end
                }
            } else {
                out.addAll(parseClause(clause, forceNeedsLlm = false))
            }
        }
        return out
    }

    private fun parseClause(clause: String, forceNeedsLlm: Boolean = false): List<Task> {
        val low = clause.lowercase()
        val sendHit = SEND_RX.find(low)
        val callHit = CALL_RX.find(low)
        val kind: Kind
        val hit: MatchResult
        when {
            sendHit != null && callHit != null -> {
                if (sendHit.range.first <= callHit.range.first) {
                    kind = Kind.SEND; hit = sendHit
                } else {
                    kind = Kind.CALL; hit = callHit
                }
            }
            sendHit != null -> { kind = Kind.SEND; hit = sendHit }
            callHit != null -> { kind = Kind.CALL; hit = callHit }
            else -> {
                // 1.17: play / song commands route locally to the verified YouTube flow.
                if (isPlayCommand(clause)) {
                    val title = playTitle(clause)
                    return listOf(Task(Kind.PLAY, "YouTube", title, "", needsLlm = forceNeedsLlm || title.isEmpty()))
                }
                return emptyList()
            }
        }
        val app = detectApp(clause)
        val target = extractTarget(clause, hit.range.first)
        var message = if (kind == Kind.SEND) extractMessage(clause, hit.range.first, hit.range.last + 1, target) else ""
        // 1.20.6: "jekono kichu" / "যেকোনো কিছু লেখো" is not a real message body.
        // AETHER writes a suitable message itself; the approval card shows the exact text before send.
        if (kind == Kind.SEND && isGenericMessage(message)) {
            message = composeAnyMessage(target)
            return listOf(Task(kind, app, target, message, needsLlm = forceNeedsLlm || target.isEmpty()))
        }
        val needsLlm = forceNeedsLlm || target.isEmpty() || (kind == Kind.SEND && message.isEmpty())
        return listOf(Task(kind, app, target, message, needsLlm))
    }

    /** 1.20.6: words that mean "any message", not a real message text. */
    private val GENERIC_MESSAGE_WORDS = setOf(
        "jekono", "jekono", "jekunu", "jekono", "jecheno", "kichu", "kicu", "anything", "something", "whatever",
        "anything", "monmoto", "motomot", "mon", "khushi", "khushi", "moto",
        "যেকোনো", "যেকোন", "যেকোনো কিছু", "কিছু", "যা", "খুশি", "মত", "মন", "মতো", "যেমন", "যা মনে আসে"
    )

    /** True when the message body is only "anything / যেকোনো কিছু" style words. */
    fun isGenericMessage(msg: String): Boolean {
        val t = msg.trim().lowercase().replace(Regex("[\\s,.;:!?।]+"), " ").trim()
        if (t.isEmpty()) return false
        if (t.contains("যেকোনো কিছু") || t.contains("যেমন খুশি") || t.contains("যা মনে আসে") || t.contains("mon moto") || t.contains("monmoto")) return true
        val toks = t.split(' ').filter { it.isNotEmpty() }
        if (toks.isEmpty() || toks.size > 4) return false
        return toks.all { it in GENERIC_MESSAGE_WORDS }
    }

    /** 1.20.6: a short, suitable message written by AETHER. The approval card always shows it first. */
    fun composeAnyMessage(target: String = "", lang: String = "bn"): String {
        val name = target.trim().takeIf { it.isNotEmpty() && it.length <= 24 && !looksLikeFakeTarget(it) && !isGroupLikeToken(it) }
        return if (lang == "bn") {
            if (name != null) "আসসালামু আলাইকুম $name, কেমন আছেন? বেশ কিছুদিন কথা হয়নি। সময় পেলে একটু জানাবেন।"
            else "আসসালামু আলাইকুম, কেমন আছেন? বেশ কিছুদিন কথা হয়নি। সময় পেলে একটু জানাবেন।"
        } else {
            if (name != null) "Hello $name, how are you? It has been a while. Let me know when you have a moment."
            else "Hello, how are you? It has been a while. Let me know when you have a moment."
        }
    }

    private fun isGroupLikeToken(s: String): Boolean = ContactMatch.isGroupLike(s)

    /** Contact name before "ke" / "কে" or after "to". */
    private fun extractTarget(clause: String, triggerAt: Int): String {
        val tokens = Regex("\\S+").findAll(clause).map { Triple(it.value, it.range.first, it.range.last) }.toList()
        // 1. "<name> ke" / "<name> কে": the particle nearest before the trigger.
        val particles = listOf("ke", "কে")
        var bestIdx = -1
        for (i in tokens.indices) {
            val w = tokens[i].first.trim(*PUNCT).lowercase()
            if (w in particles && tokens[i].second <= triggerAt) bestIdx = i
        }
        if (bestIdx > 0) {
            val name = ArrayList<String>()
            var j = bestIdx - 1
            while (j >= 0 && name.size < 4) {
                val raw = tokens[j].first.trim(*PUNCT)
                if (raw.isEmpty()) break
                val low = raw.lowercase()
                if (low in FILLERS || isAppWord(low)) {
                    if (name.isEmpty()) { j--; continue } else break
                }
                name.add(0, cleanToken(raw))
                j--
            }
            val s = name.joinToString(" ").trim()
            if (s.isNotEmpty()) return s
        }
        // 1b. "call dao Badsha M ke": the name and particle come after the trigger.
        if (bestIdx < 0) {
            val pIdx = tokens.indexOfFirst { tk -> tk.second > triggerAt && tk.first.trim(*PUNCT).lowercase() in particles }
            if (pIdx > 0) {
                val trigIdx = tokens.indexOfFirst { it.second >= triggerAt }
                val name = ArrayList<String>()
                var j = pIdx - 1
                while (j > trigIdx && name.size < 4) {
                    val raw = tokens[j].first.trim(*PUNCT)
                    val low = raw.lowercase()
                    if (raw.isEmpty() || low in FILLERS || isAppWord(low)) break
                    name.add(0, cleanToken(raw))
                    j--
                }
                val s = name.joinToString(" ").trim()
                if (s.isNotEmpty()) return s
            }
        }
        // 2. "to <name>" / "for <name>" after the trigger.
        for (i in tokens.indices) {
            val w = tokens[i].first.trim(*PUNCT).lowercase()
            if ((w == "to" || w == "for") && tokens[i].second >= triggerAt) {
                val name = ArrayList<String>()
                var j = i + 1
                while (j < tokens.size && name.size < 4) {
                    val raw = tokens[j].first.trim(*PUNCT)
                    val low = raw.lowercase()
                    if (raw.isEmpty() || low in FILLERS || isAppWord(low) || low in APP_PARTICLES) break
                    name.add(cleanToken(raw))
                    j++
                }
                if (name.isNotEmpty()) return name.joinToString(" ")
            }
        }
        return ""
    }

    /** Message body: quoted text, text after ":" or after "bolo/lekho/je", else the leftover words. */
    private fun extractMessage(clause: String, triggerStart: Int, triggerEnd: Int, target: String): String {
        // 1. Quoted.
        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{2,300})[\"“”‘’']").find(clause)
        if (quoted != null) return cleanMessage(quoted.groupValues[1])
        // 2. After a colon.
        val colon = clause.indexOf(':')
        if (colon >= 0) {
            val s = clause.substring(colon + 1).trim()
            if (s.isNotEmpty()) return cleanMessage(s)
        }
        // 3. After a "say" marker: bolo / bolun / likho / likhe / that / saying / message is.
        // "je" is NOT a marker: "ami je aschi" must stay "ami aschi" (je is a filler in step 4).
        val markerRx = Regex("(?i)(?:\\b(?:bolo|bolun|bolen|likho|lekho|likhe|that|saying|message\\s+is)\\b|বলো|বলুন|লিখো|লেখো|লিখে)\\s*[:\u0964]?\\s*")
        val low = clause.lowercase()
        val markers = markerRx.findAll(low).filter { it.range.first >= triggerStart && it.value.trim().isNotEmpty() }.toList()
        if (markers.isNotEmpty()) {
            val m = markers.last()
            var body = clause.substring(m.range.last + 1).trim()
            body = stripHead(stripTail(body))
            if (body.isNotEmpty() && !body.equals(target, true)) return cleanMessage(body)
        }
        // 4. Leftover words after the trigger, minus the target, app names and fillers.
        val after = clause.substring(minOf(triggerEnd, clause.length)).trim()
        val rest = ArrayList<String>()
        for (tok in Regex("\\S+").findAll(after)) {
            val raw = tok.value.trim(*PUNCT, ':')
            if (raw.isEmpty()) continue
            val l = raw.lowercase()
            if (l in FILLERS || isAppWord(l) || l in APP_PARTICLES) continue
            if (target.isNotEmpty() && target.lowercase().split(" ").all { l == it || l == it.replace(Regex("[^\\p{L}\\p{N}]"), "") }) continue
            if (l == "ke" || l == "কে") continue
            rest.add(raw)
        }
        val joined = rest.joinToString(" ").trim()
        return if (joined.length >= 2) cleanMessage(joined) else ""
    }

    /** Drop command verbs left at the start of the body ("likhe pathao ami aschi" -> "ami aschi"). */
    private fun stripHead(s: String): String {
        val verbs = setOf("pathao", "patha", "pathie", "pathai", "dao", "do", "dio", "dite", "den", "koro", "kor", "kore", "পাঠাও", "দাও", "দিও", "দিতে", "দিন", "কর", "করো")
        val toks = s.trim().split(Regex("\\s+")).toMutableList()
        while (toks.isNotEmpty() && toks[0].trim(*PUNCT, ':').lowercase() in verbs) toks.removeAt(0)
        return toks.joinToString(" ").trim()
    }

    private fun stripTail(s: String): String {
        var r = s.trim().trimEnd('.', '।', '!', ',', ';')
        val tail = Regex("(?i)\\s+(please|plz|pathao\\s*dao|pathao|dao|do|dio|পাঠাও|দাও|প্লিজ)$")
        r = tail.replace(r, "").trim()
        return r.trimEnd('.', '।', '!', ',', ';')
    }

    private fun cleanToken(raw: String): String = raw.trim(*PUNCT, ':', ';')

    private fun cleanMessage(raw: String): String =
        raw.trim().trim(*PUNCT, ':').replace(Regex("\\s+"), " ").trim()

    private fun isAppWord(low: String): Boolean {
        for ((_, words) in APPS) for (w in words) if (low == w || (w.length > 3 && low == w + "e")) return true
        return false
    }

    private val PUNCT = charArrayOf('.', ',', '?', '!', '"', '\'', '“', '”', '‘', '’', '(', ')', '।', ':', ';')
}
