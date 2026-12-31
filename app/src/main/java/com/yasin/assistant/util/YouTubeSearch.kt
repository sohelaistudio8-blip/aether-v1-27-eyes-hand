package com.yasin.assistant.util

/**
 * 1.19.3: pure YouTube search-entry and search-field picker.
 * The home screen has a magnifier with content-desc "Search YouTube" and a mic with "Voice search".
 * The mic must NEVER be picked. Also detects the voice-search overlay so it can be closed with Back.
 */
object YouTubeSearch {

    data class Node(
        val text: String = "",
        val desc: String = "",
        val id: String = "",
        val clickable: Boolean = false,
        val editable: Boolean = false,
        val className: String = "",
        val left: Int = 0,
        val top: Int = 0,
        val right: Int = 0,
        val bottom: Int = 0
    ) {
        val valid: Boolean get() = right > left && bottom > top
        val centerY: Int get() = (top + bottom) / 2
    }

    private val VOICE_WORDS = listOf(
        "voice", "mic", "microphone", "speak", "say", "listening", "ভয়েস", "মাইক", "বলুন"
    )

    private val SEARCH_DESC_EXACT = setOf("search youtube", "search youtube app", "search", "খুঁজুন", "search youtube music")
    private val SEARCH_ID_LEAVES = setOf("search_icon", "menu_search", "search_button", "search", "search_bar", "search_btn", "yt_search")

    private fun low(s: String) = s.trim().lowercase()

    /** True when the node is a microphone / voice search control. It must never be tapped. */
    fun isVoiceNode(n: Node): Boolean {
        val s = (n.desc + " " + n.text + " " + n.id + " " + n.className).lowercase()
        if (VOICE_WORDS.any { s.contains(it) }) return true
        return false
    }

    fun isSearchId(id: String): Boolean {
        val rid = low(id)
        if (rid.isEmpty()) return false
        val leaf = rid.substringAfterLast('/').substringAfterLast(':')
        return leaf in SEARCH_ID_LEAVES
    }

    /** Priority 1 = best (desc "Search YouTube" / icon id), 2 = desc "Search", 3 = text label, 0 = not a search entry. */
    fun searchEntryPriority(n: Node): Int {
        if (!n.valid || n.editable || isVoiceNode(n)) return 0
        val d = low(n.desc)
        val t = low(n.text)
        if (d == "search youtube" || d == "search youtube app" || d == "search youtube music") return 1
        if (isSearchId(n.id) && (d.isEmpty() || d.contains("search") || d.contains("খুঁজ"))) return 1
        if (d == "search" || d == "খুঁজুন") return 2
        if (d.startsWith("search ") && !d.contains("youtube music") && !isVoiceNode(n)) return 2
        if (t == "search" || t == "search youtube" || t == "খুঁজুন") return 3
        return 0
    }

    /**
     * Ranked indices of search-entry candidates (best first). Empty when none.
     * Every returned node is safe (never a voice/mic control).
     */
    fun rankSearchEntries(nodes: List<Node>): List<Int> {
        val scored = ArrayList<Triple<Int, Int, Int>>() // index, priority, -top
        nodes.forEachIndexed { i, n ->
            val p = searchEntryPriority(n)
            if (p > 0) scored.add(Triple(i, p, -n.top))
        }
        // Priority 1 is best: ascending priority, then topmost (largest -top is smallest top).
        return scored.sortedWith(compareBy<Triple<Int, Int, Int>> { it.second }.thenBy { it.third }).map { it.first }
    }

    /** Index of the first ranked search entry, or null. */
    fun pickSearchEntry(nodes: List<Node>): Int? = rankSearchEntries(nodes).firstOrNull()

    /** Index of the search EditText on the search screen (the only editable field there). */
    fun pickSearchField(nodes: List<Node>): Int? {
        val idx = nodes.indexOfFirst { it.valid && it.editable && !isVoiceNode(it) }
        if (idx >= 0) return idx
        return nodes.indexOfFirst { it.valid && (it.className.contains("EditText") || it.className.contains("SearchView")) && !isVoiceNode(it) }.takeIf { it >= 0 }
    }

    /**
     * True only for the real YouTube voice-search overlay ("Listening…", "Try saying").
     * A home-screen mic node with desc "Voice search" is NOT an overlay.
     */
    fun isVoiceOverlay(lines: List<String>): Boolean {
        return lines.any { raw ->
            val l = low(raw)
            if (l.isEmpty()) return@any false
            l == "listening..." || l == "listening…" || l == "listening" || l.startsWith("try saying")
        }
    }

    // ---------- 1.20.1: command sentence -> real YouTube search words ----------

    /** Command and filler words that must never sit in a YouTube query. */
    private val QUERY_FILLERS = setOf(
        // Banglish command words
        "aether", "please", "plz", "youtube", "yt", "open", "kholo", "khulo", "khule", "kholun", "khol",
        "ekta", "ekti", "aktu", "ektu", "akta", "akti", "charo", "char", "chalao", "chaliye", "chalay",
        "chala", "bajao", "baja", "bajai", "bajie", "sunao", "shonao", "shuna", "play", "dao", "do",
        "dio", "de", "daw", "den", "koro", "kor", "kore", "korte", "chalu", "lagao", "e", "te", "tay",
        "o", "ta", "ti", "the", "a", "an", "me", "for", "to", "on", "in", "i", "want", "hear", "listen",
        // Bangla command words
        "এথার", "প্লিজ", "ইউটিউব", "ইউটিউবে", "ইউটিউবের", "খুলে", "খোলো", "খুলুন", "খোল", "একটা", "একটি",
        "একটু", "ছাড়ো", "ছাড়", "ছেড়ে", "চালাও", "চালিয়ে", "চালু", "বাজাও", "বাজিয়ে", "বাজা", "শোনাও",
        "শুনাও", "শুনিয়ে", "প্লে", "দাও", "দিও", "দে", "কর", "করো", "করে", "জন্য", "আমার", "একবার",
        "আবার", "এখন", "পারলে", "হবে", "যাবে", "teh", "giye", "gaye", "abr", "abar",
        "comment", "koment", "shundor", "sundor", "মন্তব্য", "কমেন্ট", "সুন্দর", "গিয়ে"
    )

    /** Media nouns dropped from the end when real words are already there ("sad trending song" -> "sad trending"). */
    private val TRAILING_MEDIA = setOf("song", "songs", "gan", "gaan", "gatha", "git", "gita", "music", "video", "videos", "গান", "গানটা", "গানটি", "ভিডিও", "ভিডিওটা", "মিউজিক")

    /**
     * 1.20.1: real search words from a full command sentence.
     * "YouTube khule akta sad trending song charo" -> "sad trending".
     */
    fun cleanQuery(raw: String): String {
        val quoted = Regex("[\"“”‘’']([^\"“”‘’']{2,120})[\"“”‘’']").find(raw)
        if (quoted != null) return quoted.groupValues[1].trim()
        // 1.20.9: drop the comment/like part of the sentence before taking title words.
        val cutRx = Regex("(?i)\\b(comment|koment|shundor|sundor)\\b|মন্তব্য|কমেন্ট|সুন্দর")
        val cutAt = cutRx.find(raw)?.range?.first
        val base = if (cutAt != null && cutAt > 0) raw.substring(0, cutAt) else raw
        val words = ArrayList<String>()
        for (tok in Regex("\\S+").findAll(base)) {
            val t = tok.value.trim('.', ',', '?', '!', ':', ';', '।', '"', '\'').trim()
            if (t.isEmpty()) continue
            if (t.lowercase() in QUERY_FILLERS) continue
            words.add(t)
        }
        // Drop a trailing media noun only when at least two real words stay (keep "sad song" intact).
        while (words.size >= 3 && words.last().lowercase() in TRAILING_MEDIA) words.removeAt(words.size - 1)
        return words.joinToString(" ").trim()
    }

    /**
     * 1.20.1: query candidates for automatic retry. Cleaned query first, then a music-style
     * variant and a shorter fallback, so AETHER tries again by itself instead of asking Yasin.
     */
    fun queryCandidates(raw: String, max: Int = 3): List<String> {
        // 1.20.9: the user's own title words only. No invented "song" suffix and no shortened
        // 2-word variant (that opened wrong videos and Shorts for numbered titles).
        val clean = cleanQuery(raw)
        val out = LinkedHashSet<String>()
        if (clean.isNotEmpty()) out.add(clean)
        val fallback = raw.trim()
        if (out.isEmpty() && fallback.isNotEmpty()) out.add(fallback)
        return out.take(max)
    }

    /** Short tag for the FAILED line: which search entry was tapped. */
    fun entryTag(n: Node): String {
        val d = low(n.desc)
        return when {
            d.isNotEmpty() -> "desc:$d"
            n.id.isNotEmpty() -> "id:" + n.id.substringAfterLast('/')
            n.text.isNotEmpty() -> "text:${low(n.text)}"
            else -> "node"
        }
    }
}
