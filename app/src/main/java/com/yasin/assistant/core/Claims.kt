package com.yasin.assistant.core

/**
 * 1.17: no fake success. Pure Kotlin guard that catches a reply claiming a device action
 * (played, sent, called, commented, liked) when the tool result for this turn did not verify it.
 */
object Claims {

    private val PLAY_RX = Regex(
        "(চালিয়ে\\s*দিয়েছি|চালিয়ে\\s*দিলাম|চালু\\s*করে\\s*দিয়েছি|বাজছে|বাজিয়ে\\s*দিয়েছি|বাজানো\\s*শুরু|playing\\s+now|now\\s+playing|started\\s+playing|is\\s+playing|song\\s+is\\s+on|playing\\s+it)",
        RegexOption.IGNORE_CASE
    )
    private val NEGATION_RX = Regex(
        "(চালাতে\\s*পারিনি|চালানো\\s*হয়নি|বাজছে\\s*না|বাজানো\\s*যায়নি|not\\s+playing|could\\s+not\\s+play|couldn't\\s+play|did\\s+not\\s+play|failed)",
        RegexOption.IGNORE_CASE
    )
    private val SENT_RX = Regex(
        "(পাঠিয়ে\\s*দিয়েছি|পাঠিয়ে\\s*দিলাম|মেসেজ\\s*দেওয়া\\s*হয়েছে|message\\s+sent|sent\\s+the\\s+(whatsapp|imo|telegram|messenger|instagram|sms|\\w+\\s+)?message|sent\\s+(it|the\\s+message)|whatsapp\\s+message\\s+sent|imo\\s+message\\s+sent)",
        RegexOption.IGNORE_CASE
    )
    private val SENT_NEG_RX = Regex(
        "(পাঠানো\\s*যায়নি|পাঠাতে\\s*পারিনি|পাঠানো\\s*হয়নি|not\\s+sent|was\\s+not\\s+sent|could\\s*not\\s+send|couldn't\\s+send|not\\s+confirmed|sending\\s+failed|failed\\s+to\\s+send)",
        RegexOption.IGNORE_CASE
    )
    private val OPENED_RX = Regex("(খুলে\\s*দিয়েছি|খুলে\\s*দিলাম|opened\\s+the\\s+app|app\\s+is\\s+open)", RegexOption.IGNORE_CASE)
    private val OPENED_NEG_RX = Regex("(খোলা\\s*যায়নি|খুলতে\\s*পারিনি|could\\s*not\\s+open|couldn't\\s+open|failed\\s+to\\s+open)", RegexOption.IGNORE_CASE)
    private val REMIND_RX = Regex("(রিমাইন্ডার\\s*সেট\\s*করে\\s*দিয়েছি|রিমাইন্ডার\\s*দিয়ে\\s*দিয়েছি|reminder\\s+is\\s+set|reminder\\s+set)", RegexOption.IGNORE_CASE)
    private val REMIND_NEG_RX = Regex("(রিমাইন্ডার\\s*সেট\\s*হয়নি|reminder\\s+was\\s+not\\s+set|reminder\\s+not\\s+set)", RegexOption.IGNORE_CASE)

    fun claimsPlayed(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // Negated sentences are honest, not a claim.
        val cleaned = NEGATION_RX.replace(t, " ")
        return PLAY_RX.containsMatchIn(cleaned)
    }

    fun claimsSent(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // 1.21.1: a failure report ("NOT CONFIRMED ...") is honest, never a success claim.
        if (t.startsWith("NOT CONFIRMED", true) || t.startsWith("Error", true)) return false
        val cleaned = SENT_NEG_RX.replace(t, " ")
        return SENT_RX.containsMatchIn(cleaned)
    }

    fun claimsOpened(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return OPENED_RX.containsMatchIn(OPENED_NEG_RX.replace(t, " "))
    }

    fun claimsReminded(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return REMIND_RX.containsMatchIn(REMIND_NEG_RX.replace(t, " "))
    }

    /**
     * Returns an honest replacement when the reply claims something the tools did not verify.
     * verified holds tags: "play", "send", "call", "comment", "like", "subscribe".
     */
    fun guard(textIn: String, verified: Set<String>, bn: Boolean): String {
        val text = textIn.trim()
        if (text.isEmpty()) return text
        if (claimsPlayed(text) && "play" !in verified) {
            return if (bn) "গানটা এখনো চালানো হয়নি—যাচাই না করে বাজছে বলব না।"
            else "The song is not playing yet. I will not say it plays until it is verified."
        }
        if (claimsSent(text) && "send" !in verified) {
            return if (bn) "মেসেজটা পাঠানো হয়নি—যাচাই করা যায়নি, তাই পাঠিয়েছি বলব না।"
            else "The message was not verified as sent, so I will not say it was sent."
        }
        if (claimsOpened(text) && "open_app" !in verified) {
            return if (bn) "অ্যাপটা খুলেছে যাচাই করা যায়নি, তাই খুলে দিয়েছি বলব না।"
            else "The app opening was not verified, so I will not say it was opened."
        }
        if (claimsReminded(text) && "reminder" !in verified) {
            return if (bn) "রিমাইন্ডার সেট হয়েছে যাচাই করা যায়নি, তাই নিশ্চিত বলব না।"
            else "The reminder was not verified, so I will not say it was set."
        }
        return text
    }

    /** Tags verified by one tool result string. */
    fun verifiedTags(tool: String, result: String): Set<String> {
        val out = HashSet<String>()
        val r = result
        if (r.contains("play: done (verified")) out.add("play")
        if (r.contains("comment: done (verified")) out.add("comment")
        if (r.contains("like: done (verified")) out.add("like")
        if (r.contains("subscribe: done (verified")) out.add("subscribe")
        if (r.contains("(verified", true) || r.startsWith("Message sent", true)) out.add("send")
        // 1.21.1: a failure string that carries the screen dump never counts as verified.
        val failed = r.startsWith("Error", true) || r.startsWith("NOT CONFIRMED", true) || r.startsWith("The user cancelled", true)
        if (failed) { out.remove("send"); out.remove("play"); out.remove("call") }
        if (!failed && (r.startsWith("Message sent", true) || r.contains("(verified", true))) out.add("send")
        if (r.startsWith("Call started", true) || r.startsWith("Calling", true)) out.add("call")
        if (tool == "set_reminder" && r.startsWith("Reminder set", true)) out.add("reminder")
        if (tool == "open_app" && r.startsWith("Opened", true)) out.add("open_app")
        if (tool == "open_url" && r.startsWith("Opened", true)) out.add("open_app")
        return out
    }
}
