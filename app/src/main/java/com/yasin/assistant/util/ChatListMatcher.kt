package com.yasin.assistant.util

/**
 * 1.19: pure matching for screen_find_contact. Finds a chat name by reading the list rows and
 * matching fuzzily on Bangla or English (e.g. "বাচ্চা" should match "বাচ্চা", "Baccha", "baccha").
 * No Android classes so the logic is unit tested.
 */
object ChatListMatcher {

    /** Bangla letters -> simple Latin skeleton (enough for matching a typed English spelling). */
    private val BN_MAP: Map<Char, String> = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "ph", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
        '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y", 'ৎ' to "t", 'ং' to "ng", 'ঃ' to "h", 'ঁ' to "",
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri", 'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou",
        '\u09CD' to "", '\u09BC' to "", ' ' to ""
    )

    /** Lowercase, strip zero-width and extra spaces. */
    fun norm(s: String): String =
        s.replace("\u200b", "").replace("\u200c", "").replace("\u200d", "").replace("\ufeff", "")
            .trim().lowercase().replace(Regex("\\s+"), " ")

    /** Latin skeleton of a name: Bangla is transliterated, Latin kept, digits kept. */
    fun latin(s: String): String {
        val sb = StringBuilder()
        for (c in norm(s)) {
            when {
                c in BN_MAP -> sb.append(BN_MAP[c])
                c in 'a'..'z' || c in '0'..'9' -> sb.append(c)
                c.code > 127 -> { /* other scripts: skip */ }
                else -> {}
            }
        }
        return sb.toString()
    }

    /** Edit distance with early exit (used only on short names). */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Score 0..100 for one chat row name against the wanted name. */
    fun score(target: String, rowName: String): Int {
        val t = norm(target)
        if (t.isEmpty()) return 0
        // Row text may contain extra lines (last message preview); check the first line separately.
        val rawFirst = rowName.lineSequence().firstOrNull()?.trim().orEmpty()
        val r = norm(rowName)
        val first = norm(rawFirst)
        if (r.isEmpty() && first.isEmpty()) return 0
        if (t == r || t == first) return 100
        // 1.19.2: spelling without spaces/initials spacing ("BadshaM" vs "Badsha M") counts as a near match.
        val ct = t.filter { it.isLetterOrDigit() }
        val cr = first.filter { it.isLetterOrDigit() }.ifEmpty { r.filter { it.isLetterOrDigit() } }
        if (ct.isNotEmpty() && ct == cr) return 95
        val best = maxOf(scoreOne(t, r), scoreOne(t, first))
        // Latin skeleton compare: "বাচ্চা" vs "baccha".
        val lt = latin(t)
        val lr = latin(if (first.isNotEmpty()) first else r)
        if (lt.length >= 2 && lr.length >= 2) {
            val d = distance(lt, lr)
            val sim = (1f - d.toFloat() / maxOf(lt.length, lr.length).toFloat()).coerceIn(0f, 1f)
            val latinScore = (sim * 92f).toInt()
            return maxOf(best, latinScore)
        }
        return best
    }

    private fun scoreOne(t: String, candidate: String): Int {
        if (candidate.isEmpty()) return 0
        if (candidate == t) return 100
        if (candidate.startsWith(t) || candidate.contains(t)) return if (t.length >= 2) 88 else 0
        if (t.startsWith(candidate) && candidate.length >= 2) return 84
        // Small typo tolerance: allow 1 edit for 4+ letters, 2 edits for 7+ letters.
        val maxEdits = when {
            t.length >= 7 -> 2
            t.length >= 4 -> 1
            else -> 0
        }
        if (maxEdits > 0) {
            val d = distance(t, candidate)
            if (d <= maxEdits) return 80
        }
        return 0
    }

    /** Best row index for the target, or -1 when nothing reaches the threshold. */
    fun bestIndex(target: String, names: List<String>, threshold: Int = 72): Int {
        var best = -1
        var bestScore = 0
        names.forEachIndexed { i, n ->
            val s = score(target, n)
            if (s >= threshold && s > bestScore) { best = i; bestScore = s }
        }
        return best
    }

    /** 1.19.2: join text parts of one visual row (a name split over two nodes, e.g. "Badsha" + "M"). */
    fun joinRow(parts: List<String>): String =
        parts.map { norm(it).lineSequence().firstOrNull()?.trim().orEmpty() }
            .filter { it.isNotEmpty() }.joinToString(" ").replace(Regex("\\s+"), " ").trim()

    /** True when the visible rows are the same as the previous screen (end of list reached). */
    fun sameScreen(prev: List<String>, now: List<String>): Boolean {
        if (prev.isEmpty() || now.isEmpty()) return false
        return prev.map(::norm) == now.map(::norm)
    }
}
