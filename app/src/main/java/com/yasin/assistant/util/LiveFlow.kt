package com.yasin.assistant.util

/**
 * 1.19.11: live-call fast path and speech chunking (pure Kotlin, unit-testable).
 *
 * A short greeting or question needs no phone action. For those turns the live call sends a
 * short prompt and no tool list, so the model answers fast. Action requests keep every tool.
 * A spoken reply is split into sentences so the first sentence can start playing sooner.
 */
object LiveFlow {

    private val ACTION_RX = Regex(
        """(খোল|খুলে|চালু|বন্ধ\s*কর|বাজাও|বাজিয়ে|চালাও|চালিয়ে|পাঠাও|পাঠিয়ে|লিখে|দাও|দিও|করো|করে\s*দাও|""" +
            """খুঁজ|সার্চ|টাইপ|ট্যাপ|লাইক|কমেন্ট|শেয়ার|সাবস্ক্রাইব|ফলো|কল\s*কর|রিমাইন্ডার|অ্যালার্ম|""" +
            """ডাক|নামাও|বাড়াও|কমাও|জ্বালাও|নিভাও|লাগাও|হটাও|বদলাও|রাখ|চেক|সেট\s*কর|ওপেন|দেখাও|""" +
            """পড়ে|পড়\s*শোনাও|ছাড়ো|ছেড়ে|শোনাও|শুনাও|বাজা|চালা|ঘুম\s*করাও|বন্ধ|লক\s*কর|ভলিউম|""" +
            """টর্চ|ফ্ল্যাশ|ইউটিউব|youtube|গান|ভিডিও|মেসেজ|কল\s*দাও|রিং|রিপ্লাই|খুলে|খুলুন|""" +
            """\bopen\b|\bplay\b|\bsend\b|\bcall\b|\bsearch\b|\btap\b|\btype\b|\bset\b|\bturn\b|\bshow\b|\bclick\b|\byoutube\b|\bsong\b|\bvideo\b)""",
        RegexOption.IGNORE_CASE
    )

    /** True for a short greeting or general question that needs no phone action. */
    fun isSimpleChat(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 60) return false
        return !ACTION_RX.containsMatchIn(t)
    }

    /** Short spoken prompt for a fast live turn. Tools are still sent, so a short action command works. */
    fun shortPrompt(lang: String): String =
        "You are AETHER, on a live voice call with Yasin. Reply ONLY in Bangla (বাংলা), in one or two " +
            "short natural spoken sentences. No markdown, no lists, no emoji. Be warm, caring and honest. " +
            "You can use the tools for any action (open an app, play a song on YouTube, send a message, " +
            "turn on the flashlight and so on). Call the right tool before you answer an action request; " +
            "never say you cannot do something before you tried the tool. Never claim an action was done " +
            "unless the tool result verified it. If you do not know something, say so plainly. " +
            "When you are not sure what is on screen, read the screen first with phone_control action read, " +
            "use the real labels you see, check the screen after each step, and if a step fails try another way " +
            "instead of repeating the same call. A complaint or capability question (for example 'pathate parco nh') " +
            "is not a task: do not call a tool for it, say honestly that it is not possible yet and why."

    /** Split a spoken reply into sentences so the first audio can start before the rest is made. */
    fun splitSentences(textIn: String, maxLen: Int = 160): List<String> {
        val text = textIn.trim()
        if (text.isEmpty()) return emptyList()
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        for (ch in text) {
            if (ch == '\n' || ch == '।' || ch == '.' || ch == '?' || ch == '!' || ch == '…' || ch == ';') {
                if (ch != '…' || cur.isNotEmpty()) cur.append(ch)
                val s = cur.toString().trim()
                if (s.any { it.isLetterOrDigit() }) parts.add(s)
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
        }
        val tail = cur.toString().trim()
        if (tail.any { it.isLetterOrDigit() }) parts.add(tail)
        if (parts.isEmpty()) return listOf(text)
        // Merge tiny pieces into the next part and keep each part bounded.
        val out = ArrayList<String>()
        val buf = StringBuilder()
        for (p in parts) {
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(p)
            if (buf.length >= 12) {
                out.add(buf.toString().trim())
                buf.setLength(0)
            }
        }
        if (buf.isNotEmpty()) {
            if (out.isNotEmpty()) out[out.size - 1] = (out[out.size - 1] + " " + buf.toString().trim()).trim()
            else out.add(buf.toString().trim())
        }
        // Cap at 3 spoken pieces so a long answer is not chopped into many slow requests.
        if (out.size > 3) {
            val head = out.take(2)
            val rest = out.drop(2).joinToString(" ")
            return head + rest
        }
        return out.map { if (it.length > maxLen) it else it }
    }
}
