package com.yasin.assistant.util

/**
 * 1.16: fuzzy contact / chat-row matching.
 * "Badsha" must match "Badsha M" (Imo shows the full name "Badsha M").
 * Pure Kotlin for the unit test.
 */
object ContactMatch {

    fun norm(s: String): String =
        s.lowercase().trim().replace(Regex("[\\s\\u00a0]+"), " ").trim(' ', '.', ',', '|')

    private fun boundaryAfter(name: String, qLen: Int): Boolean =
        name.length == qLen || !name[qLen].isLetterOrDigit()

    /** Group chats must not win over a real person when the query names a person. */
    private val GROUP_WORDS = listOf(
        "group", "গ্রুপ", "team", "টিম", "family", "ফ্যামিলি", "official", "community", "কমিউনিটি",
        "fans", "ফ্যান", "club", "ক্লাব", "notice", "নোটিশ", "batch", "ব্যাস", "members", "মেম্বার"
    )

    fun isGroupLike(name: String): Boolean {
        val n = norm(name)
        return GROUP_WORDS.any { n.contains(it) }
    }

    /** 0 = no match, 100 = exact. Higher is better. */
    fun score(queryIn: String, candidateIn: String): Int {
        val q = norm(queryIn)
        val c = norm(candidateIn)
        if (q.isEmpty() || c.isEmpty()) return 0
        val base = baseScore(q, c)
        // A group named like the person ("Badsha Fans Group") is pushed below the real "Badsha M".
        if (base > 0 && isGroupLike(c) && !isGroupLike(q)) return (base - 25).coerceAtLeast(0)
        return base
    }

    private fun baseScore(q: String, c: String): Int {
        if (c == q) return 100
        // "Badsha M" starts with "Badsha" -> strong match (90).
        if (c.startsWith(q) && boundaryAfter(c, q.length)) return 90
        // A full token of the candidate equals the query ("Md Badsha Hossain" vs "Badsha").
        val cTokens = c.split(' ')
        if (cTokens.any { it == q }) return 85
        // Candidate is a prefix of the query ("Badsha M" vs "Badsha M Rahman").
        if (q.startsWith(c) && boundaryAfter(q, c.length)) return 80
        if (cTokens.any { it.startsWith(q) && q.length >= 3 }) return 75
        if (q.startsWith(c) && c.length >= 3) return 70
        // Typo tolerance: compare the best token, then the whole names.
        val bestToken = cTokens.maxOfOrNull { similarity(q, it) } ?: 0.0
        val whole = similarity(q, c)
        val sim = maxOf(bestToken, whole)
        return if (sim >= 0.74) (55 + ((sim - 0.74) * 100).toInt()).coerceAtMost(69) else 0
    }

    /** Best matching candidate index, or -1 when nothing matches well enough. */
    fun bestIndex(query: String, candidates: List<String>): Int {
        var idx = -1
        var top = 0
        for (i in candidates.indices) {
            val s = score(query, candidates[i])
            if (s > top) { top = s; idx = i }
        }
        return idx
    }

    /** Lowercase letters and digits only, for forgiving comparisons. */
    private fun letters(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    private fun similarity(a: String, b: String): Double {
        val x = letters(a)
        val y = letters(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        val maxLen = maxOf(x.length, y.length)
        return 1.0 - levenshtein(x, y).toDouble() / maxLen
    }

    private fun levenshtein(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            for (j in 0..b.length) prev[j] = cur[j]
        }
        return prev[b.length]
    }
}
