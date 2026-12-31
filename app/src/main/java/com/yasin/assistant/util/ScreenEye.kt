package com.yasin.assistant.util

/**
 * 1.20.6: the "eyes" rules for reading a chat list from the accessibility tree. Pure Kotlin.
 *
 * - top bar / tab labels (WhatsApp, Chats, Search, Updates, Settings ...) are chrome, never a row name
 * - names are compared on a normalized form (case, spacing, zero-width, Bangla digits)
 * - exact match wins, then token/prefix match, then fuzzy match
 * - Bangla and English spellings of the same name compare through the Latin skeleton
 */
object ScreenEye {
    const val MATCH_THRESHOLD = 74

    /** Labels that belong to the top bar / tabs / buttons, not to a chat row. */
    private val CHROME = setOf(
        "whatsapp", "chats", "chat", "search", "updates", "calls", "communities", "community",
        "settings", "status", "camera", "new chat", "archived", "more options", "more",
        "menu", "you", "select chat", "unread", "favourite", "favorites", "groups",
        "whatsapp business", "meta ai", "ai chat", "aether", "new group", "new broadcast",
        "linked devices", "starred messages", "payments", "edit", "done", "cancel", "close",
        "back", "all", "inbox", "messages", "message", "direct", "direct messages",
        "telegram", "imo", "messenger", "instagram", "facebook", "sms",
        "হোয়াটসঅ্যাপ", "চ্যাট", "সার্চ", "খুঁজুন", "আপডেট", "কল", "কমিউনিটি", "সেটিংস",
        "স্ট্যাটাস", "নতুন চ্যাট", "আর্কাইভ", "আরও", "বার্তা", "মেসেজ", "ইনবক্স"
    )

    private val TIME_RX = Regex("^(\\d{1,2}[:.]\\d{2})?(\\s*(am|pm|এএম|পিএম))?$|^(yesterday|today|gisterday|গতকাল|আজ|কাল)$|^\\d+\\s*(m|min|h|d|w|ঘ|মি|দিন|ঘণ্টা|মিনিট)$")

    fun norm(s: String): String = ChatListMatcher.norm(s)

    /** True when a text is app chrome (top bar, tab, button, timestamp), not a chat name. */
    fun isChrome(text: String): Boolean {
        val n = norm(text)
        if (n.isEmpty()) return true
        if (n in CHROME) return true
        if (TIME_RX.matches(n)) return true
        if (n.length > 70) return true
        return false
    }

    /** Clean one row candidate: first non-blank line, trimmed. Empty when it is chrome. */
    fun rowName(raw: String): String {
        val first = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (first.isEmpty()) return ""
        return if (isChrome(first)) "" else first
    }

    /** Name score 0..100: exact > same letters (no spaces/case) > prefix/token > fuzzy Latin skeleton. */
    fun score(target: String, row: String): Int {
        val t = norm(target)
        val r = norm(row.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { row })
        if (t.isEmpty() || r.isEmpty()) return 0
        if (isChrome(r)) return 0
        if (t == r) return 100
        val lt = t.filter { it.isLetterOrDigit() }
        val lr = r.filter { it.isLetterOrDigit() }
        if (lt.isNotEmpty() && lt == lr) return 96
        // Whole tokens: "Badsha" vs "Badsha M" (first token equal).
        val tt = t.split(Regex("\\s+"))
        val rt = r.split(Regex("\\s+"))
        if (tt.firstOrNull() == rt.firstOrNull() && tt.first().length >= 3) return 92
        if (rt.any { it == t } && t.length >= 3) return 90
        if (r.startsWith(t) && t.length >= 3) return 86
        // Latin skeleton: "বাদশাহ এম" -> "badshah em" vs "Badsha M" -> "badsha m".
        val sl = latinScore(t, r)
        val base = maxOf(ChatListMatcher.score(target, row), ContactMatch.score(target, row))
        return maxOf(base, sl)
    }

    private fun latinScore(target: String, row: String): Int {
        val a = latinSkeleton(target)
        val b = latinSkeleton(row)
        if (a.length < 2 || b.length < 2) return 0
        if (a == b) return 94
        val d1 = ChatListMatcher.distance(a, b)
        val simWhole = 1f - d1.toFloat() / maxOf(a.length, b.length).toFloat()
        // Compare first tokens too ("badsha" vs "badshah").
        val at = a.split(' ').firstOrNull().orEmpty()
        val bt = b.split(' ').firstOrNull().orEmpty()
        val simFirst = if (at.length >= 3 && bt.length >= 3) {
            val d2 = ChatListMatcher.distance(at, bt)
            1f - d2.toFloat() / maxOf(at.length, bt.length).toFloat()
        } else 0f
        val sim = maxOf(simWhole, simFirst)
        return if (sim >= 0.80f) (sim * 95f).toInt().coerceAtMost(94) else 0
    }

    /** Latin skeleton with single spaces kept, so token comparison works. */
    private fun latinSkeleton(sIn: String): String {
        val s = norm(sIn)
        val sb = StringBuilder()
        var lastSpace = true
        for (c in s) {
            if (c == ' ') {
                if (!lastSpace) { sb.append(' '); lastSpace = true }
                continue
            }
            val mapped: String = when {
                c in 'a'..'z' || c in '0'..'9' -> c.toString()
                else -> {
                    val l = ChatListMatcher.latin(c.toString())
                    if (l.isEmpty() && c.code < 128) "" else l
                }
            }
            if (mapped.isNotEmpty()) { sb.append(mapped); lastSpace = false }
        }
        return sb.toString().trim()
    }

    /** Best row index for target. Exact (100/96) wins; then highest score >= threshold; topmost on tie. */
    fun bestIndex(target: String, rows: List<String>, threshold: Int = MATCH_THRESHOLD): Int {
        var best = -1
        var bestScore = 0
        var secondScore = 0
        rows.forEachIndexed { i, r ->
            val s = score(target, r)
            if (s >= threshold) {
                if (s > bestScore) { secondScore = bestScore; bestScore = s; best = i }
                else if (s > secondScore) secondScore = s
            }
        }
        // An exact match anywhere always wins over a fuzzy one.
        val exact = rows.indexOfFirst { score(target, it) >= 96 }
        if (exact >= 0) return exact
        // Confidence gate: an ambiguous fuzzy match (e.g. "Badsha" vs both
        // "Badsha M" and "Badsha Khan" at 92) must not guess-tap a chat.
        if (best >= 0 && bestScore - secondScore < 8) return -1
        return best
    }

    /** Honest short list of names the eyes really saw. */
    fun seenList(names: List<String>, limit: Int = 12): String =
        names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(limit).joinToString(", ")
}
