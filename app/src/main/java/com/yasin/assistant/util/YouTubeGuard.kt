package com.yasin.assistant.util

/**
 * 1.20.9: pure guards for the YouTube comment/like flow.
 * - Title matching works across Bangla script and Banglish (romanized), and numbers must match.
 * - Shorts/Reels detection so no comment/like is ever done inside a Shorts player.
 * - A command parser that keeps Yasin's exact title words (never translates or invents a name).
 * - A title-based Bangla comment writer for "shundor akta comment koro" style commands.
 * No Android classes so the unit tests run on a computer.
 */
object YouTubeGuard {

    private val BN_DIGITS = mapOf(
        '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
        '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
    )

    /** Bangla letters -> rough Latin so "দুনিয়া টাকার গোলাম" matches "Duniya Takar Golam". */
    private val BN_LATIN: Map<Char, String> = mapOf(
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "ph", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
        'ৎ' to "t", 'ং' to "ng", 'ঁ' to "", 'ঃ' to "h",
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u", 'ঋ' to "ri",
        'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri",
        'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou", '্' to "", 'ঽ' to ""
    )

    /** Bangla script (or Bangla digits) to Latin letters and digits. Other text is kept lowercase. */
    fun romanize(s: String): String {
        // Precomposed letters that are two code points in the source are handled as strings first.
        val pre = s.lowercase()
            .replace("ড়", "r").replace("ঢ়", "rh").replace("য়", "y")
        val sb = StringBuilder()
        for (ch in pre) {
            when {
                ch in BN_DIGITS -> sb.append(BN_DIGITS[ch])
                BN_LATIN.containsKey(ch) -> sb.append(BN_LATIN[ch])
                ch.isLetterOrDigit() && ch.code < 128 -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun norm(s: String): String {
        // Precomposed letters that are two code points in the source are handled as strings first.
        val pre = s.lowercase()
            .replace("ড়", "r").replace("ঢ়", "rh").replace("য়", "y")
        val sb = StringBuilder()
        for (ch in pre) {
            when {
                ch in BN_DIGITS -> sb.append(BN_DIGITS[ch])
                ch.isLetterOrDigit() -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun tokens(s: String): List<String> =
        norm(s).split(" ").filter { it.isNotEmpty() && (it.length >= 2 || it.all { c -> c.isDigit() }) }

    private fun romanTokens(s: String): List<String> =
        romanize(s).split(" ").filter { it.isNotEmpty() && (it.length >= 2 || it.all { c -> c.isDigit() }) }

    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val max = maxOf(a.length, b.length)
        if (max == 0) return 0.0
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            for (j in 0..b.length) prev[j] = cur[j]
        }
        return 1.0 - prev[b.length].toDouble() / max
    }

    private fun tokenMatches(q: String, titleNorm: List<String>, titleRoman: List<String>): Boolean {
        val ql = q.lowercase()
        if (ql.all { it.isDigit() }) {
            // A number in the title must match the same number.
            return titleNorm.any { it == ql } || titleRoman.any { it == ql }
        }
        if (titleNorm.any { it == ql || it.startsWith(ql) || (ql.length >= 3 && it.length >= 3 && ql.startsWith(it)) }) return true
        val qr = romanize(ql).replace(" ", "")
        if (qr.isEmpty()) return false
        return titleRoman.any { tr ->
            tr == qr || tr.startsWith(qr) || (qr.length >= 3 && tr.length >= 3 && qr.startsWith(tr)) ||
                similarity(qr, tr) >= 0.8
        }
    }

    /** 0.0 .. 1.0: how many title words are in the query text. Any number in the query must match. */
    fun titleScore(query: String, text: String): Double {
        val q = tokens(query)
        if (q.isEmpty() || text.isBlank()) return 0.0
        val tn = tokens(text)
        val tr = romanTokens(text)
        var hits = 0
        for (w in q) {
            if (tokenMatches(w, tn, tr)) hits++ else if (w.all { it.isDigit() }) return 0.0
        }
        return hits.toDouble() / q.size
    }

    /** True when the text is the video the user asked for. Numbers must match; at least 60% of words. */
    fun titleMatches(query: String, text: String): Boolean {
        if (query.isBlank()) return true
        if (text.isBlank()) return false
        val q = tokens(query)
        if (q.isEmpty()) return true
        val need = if (q.size <= 2) q.size else kotlin.math.ceil(q.size * 0.6).toInt()
        return titleScore(query, text) * q.size >= need - 0.0001
    }

    fun titleMatchesAny(query: String, texts: List<String>): Boolean =
        texts.any { it.isNotBlank() && titleMatches(query, it) }

    /** Best matching title index, or -1 when no title holds at least half the query words. */
    fun bestTitleIndex(query: String, titles: List<String>): Int {
        if (query.isBlank()) return -1
        var best = -1
        var bestScore = 0.0
        for (i in titles.indices) {
            val s = titleScore(query, titles[i])
            if (s > bestScore) { bestScore = s; best = i }
        }
        if (best < 0) return -1
        val q = tokens(query)
        val need = if (q.size <= 2) q.size else kotlin.math.ceil(q.size * 0.6).toInt()
        return if (bestScore * q.size >= need - 0.0001) best else -1
    }

    /** Longest visible label that best matches the query (for the comment text and errors). */
    fun bestTitleText(query: String, texts: List<String>): String {
        var best = ""
        var bestScore = 0.0
        for (t in texts) {
            val s = titleScore(query, t)
            if (s > bestScore && t.length > best.length) { bestScore = s; best = t }
        }
        return if (bestScore >= 0.5) best.trim() else query.trim()
    }

    // ---------- Shorts / Reels guard ----------

    fun isShortsLabel(label: String): Boolean {
        val l = label.trim().lowercase()
        if (l.isEmpty()) return false
        return l == "shorts" || l == "শর্টস" || l == "short" ||
            l.startsWith("shorts ") || l.endsWith(" shorts") || l.contains("shorts video") ||
            l.contains("short video")
    }

    /**
     * True when the screen looks like a Shorts/Reels player: a top-area "Shorts" label or a
     * reel/shorts player view id. [topLabels] must only hold labels from the top of the screen.
     */
    fun isShorts(topLabels: List<String>, ids: List<String>): Boolean {
        for (id in ids) {
            val i = id.lowercase()
            if (i.contains("reel") || i.contains("shorts")) return true
        }
        return topLabels.any { isShortsLabel(it) }
    }

    // ---------- Comment text ----------

    private val FIXED_GENERIC = listOf(
        "খুব সুন্দর পর্ব", "খুব সুন্দর", "অনেক সুন্দর", "সুন্দর", "শুন্দর",
        "shundor akta comment", "sundor akta comment", "shundor comment", "sundor comment",
        "comment koro", "comment likho", "koment koro", "comment", "koment", "a comment",
        "সুন্দর একটা কমেন্ট", "একটা কমেন্ট", "comments", "comment dao", "comment dio"
    )

    /** True for a generic "write a nice comment" request, never a real comment sentence. */
    fun isGenericComment(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.length < 8) return true
        if (t in FIXED_GENERIC) return true
        if (Regex("(?i)\\b(comment|koment)\\s+(koro|kor|dao|do|dio|likho|lekho|likhe|de|den)\\b").containsMatchIn(t)) return true
        if (t.contains("shundor akta comment") || t.contains("sundor akta comment") ||
            t.contains("সুন্দর একটা কমেন্ট") || t.contains("একটা কমেন্ট")) return true
        return false
    }

    /**
     * A short, natural Bangla comment about the real video title. No links, no spam, no false claims.
     * Uses a few different sentence shapes so the same fixed line is never posted everywhere.
     */
    fun composeComment(title: String, seed: String = ""): String {
        val t = title.replace(Regex("\\s+"), " ").trim().trim('"', '\'', '“', '”').take(72)
        if (t.isEmpty()) return "দারুণ ভিডিও! দেখে অনেক ভালো লাগলো, ধন্যবাদ।"
        val variants = listOf(
            "দারুণ লেগেছে! \"$t\" দেখে অনেক ভালো লাগলো। ধন্যবাদ।",
            "\"$t\" — অসাধারণ! আরও এমন ভিডিও আশা করি।",
            "খুব ভালো লাগলো \"$t\"। চালিয়ে যান, শুভকামনা।",
            "\"$t\" দেখে মুগ্ধ হলাম। এমন সুন্দর কাজ আরও চাই।"
        )
        val h = (title.hashCode() + seed.hashCode()).let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }
        return variants[h % variants.size]
    }

    /** The final comment: a real given sentence stays; a generic request gets a title-based comment. */
    fun resolveComment(commentText: String, title: String, seed: String = ""): String {
        val t = commentText.trim()
        return if (isGenericComment(t)) composeComment(title, seed) else t
    }

    // ---------- Command parser ----------

    data class Ask(val query: String, val options: String, val text: String, val raw: String)

    private val YT_RX = Regex("(?i)\\byoutube\\b|\\byt\\b|ইউটিউব")
    private val COMMENT_RX = Regex("(?i)\\bcomment\\b|\\bkoment\\b|মন্তব্য|কমেন্ট")
    private val LIKE_RX = Regex("(?i)\\blike\\b|লাইক")
    private val SUB_RX = Regex("(?i)\\bsubscribe\\b|সাবস্ক্রাইব")
    private val CUT_RX = Regex("(?i)\\b(?:comment|koment|like|subscribe|shundor|sundor|sundor|bhalo|valo)\\b|মন্তব্য|কমেন্ট|লাইক|সাবস্ক্রাইব|সুন্দর|ভালো")

    private val LEAD = setOf(
        "e", "te", "tay", "o", "on", "the", "a", "an", "to", "এ", "তে", "তেই", "ে", "giye", "gaye", "gia",
        "khule", "kholo", "khulo", "kholun", "open", "খুলে", "খোলো", "খুলুন", "খোল", "গিয়ে",
        "abr", "abar", "please", "plz", "aether", "এথার",
        "video", "vidio", "ভিডিও", "একটা", "একটি", "ekta", "ekti", "aktu", "ektu", "একটু", "ta", "টা", "টি"
    )
    private val TAIL = setOf(
        "teh", "te", "e", "tay", "o", "তে", "এ", "ে", "টা", "টি", "video", "vidio", "ভিডিও", "ta", "the", "a", "an"
    )

    private fun cleanTitlePart(s: String): String {
        val cut = CUT_RX.find(s)?.range?.first ?: s.length
        val head = s.substring(0, cut).trim()
        if (head.isEmpty()) return ""
        val toks = head.split(Regex("\\s+"))
            .map { it.trim('.', ',', ':', ';', '!', '?', '।', '"', '\'', '“', '”', '‘', '’', '(', ')') }
            .filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var started = false
        for (tok in toks) {
            val l = tok.lowercase()
            if (!started && l in LEAD) continue
            started = true
            out.add(tok)
        }
        while (out.isNotEmpty() && out.last().lowercase() in TAIL) out.removeAt(out.size - 1)
        while (out.isNotEmpty() && out.first().lowercase() in LEAD) out.removeAt(0)
        return out.joinToString(" ").trim()
    }

    /**
     * Recognises "YouTube e giye <title> teh comment/like koro" style commands and keeps the
     * user's title words exactly as typed. Returns null for any other sentence (model path).
     */
    fun parseAsk(raw: String): Ask? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val m = YT_RX.find(t) ?: return null
        // A real command verb is needed: "amar comment ta dekho" is a read request, not a comment task.
        val verb = "(?i)\\b(koro|kor|kore|dao|do|dio|de|den|likho|lekho|likhe|pathao)\\b"
        val bnVerb = "(করো|কর|দাও|দিও|লিখো|লেখো|পাঠাও)"
        val wantsComment = COMMENT_RX.containsMatchIn(t) && (
            Regex("(?i)\\b(comment|koment)\\b[^.!?।]{0,28}" + verb).containsMatchIn(t) ||
                Regex("(মন্তব্য|কমেন্ট)[^।]{0,24}" + bnVerb).containsMatchIn(t) ||
                t.lowercase().contains("shundor akta comment") || t.lowercase().contains("sundor akta comment") ||
                t.contains("সুন্দর একটা কমেন্ট")
            )
        val wantsLike = LIKE_RX.containsMatchIn(t) && (
            Regex("(?i)\\blike\\b[^.!?।]{0,24}" + verb).containsMatchIn(t) ||
                Regex("লাইক[^।]{0,20}" + bnVerb).containsMatchIn(t)
            )
        val wantsSub = SUB_RX.containsMatchIn(t) && (
            Regex("(?i)\\bsubscribe\\b[^.!?।]{0,24}" + verb).containsMatchIn(t) ||
                Regex("সাবস্ক্রাইব[^।]{0,20}" + bnVerb).containsMatchIn(t)
            )
        if (!wantsComment && !wantsLike && !wantsSub) return null
        // A "send a message on YouTube" sentence is a message task, not a comment task.
        if (IntentRouter.isComplaint(t)) return null
        if (Regex("(?i)\\b(msg|message|sms)\\b").containsMatchIn(t)) return null

        var query = cleanTitlePart(t.substring(m.range.last + 1))
        if (query.isEmpty()) query = cleanTitlePart(t.substring(0, m.range.first))
        if (query.isEmpty()) return null
        if (query.length > 100) query = query.take(100).trim()

        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{3,180})[\"“”‘’']").find(t)
        val text = quoted?.groupValues?.get(1)?.trim().orEmpty()
        val opts = ArrayList<String>()
        if (wantsLike) opts.add("like")
        if (wantsSub) opts.add("subscribe")
        if (wantsComment) opts.add("comment")
        return Ask(query, opts.joinToString(","), text, t)
    }
}
