package com.yasin.assistant.core

/**
 * 1.19.4: no invented excuses and no "do it yourself" replies.
 * When a tool step fails, the reply must show the failing tool/step, the real English error
 * from the tool result, and one short Bangla line. Pure Kotlin, unit tested on a computer.
 */
object ExcuseGuard {

    data class Failure(val tool: String, val step: String, val error: String)

    /** Phrases that are only guesses or push the task back to Yasin. Never allowed in a reply. */
    private val FAKE_RX = listOf(
        Regex("(ইউটিউব|অ্যাপ|গান|ভিডিও).{0,30}(ওপেন|খুলতে|চালাতে|বাজাতে).{0,20}সমস্যা\\s*হ(চ্ছে|লো|বে)", RegexOption.IGNORE_CASE),
        Regex("(স্ক্রিন|পর্দা)\\s*(পড়ার|রিডিং).{0,25}সমস্যা", RegexOption.IGNORE_CASE),
        Regex("(অ্যাক্সেসিবিলিটি|accessibility).{0,25}(পারমিশন|অনুমতি)?.{0,25}(চেক|ঠিক|সমস্যা|দরকার|নেই)", RegexOption.IGNORE_CASE),
        Regex("(সেটিংস|settings)\\s*(থেকে|এ).{0,45}(ঠিক|চালু)\\s*করে\\s*(দিলে|দিন|দাও|দেও)", RegexOption.IGNORE_CASE),
        Regex("(তুমি|আপনি)\\s*একটু\\s*নিজে.{0,60}(চালিয়ে|খুলে|করে|দেখে|লিখে|পাঠিয়ে|নাও|নিন)", RegexOption.IGNORE_CASE),
        Regex("(do it yourself|do this yourself|you (can )?(play|open|send|type|tap|finish) (it|the song)? ?yourself)", RegexOption.IGNORE_CASE),
        Regex("আমি\\s*ঠিক\\s*করে\\s*(নিচ্ছি|দিচ্ছি|ফেলছি|আছি)", RegexOption.IGNORE_CASE),
        Regex("(কোন\\s*দিক|কোথা\\s*থেকে|কীভাবে)\\s*(ঠিক|সুধানো|বদলাব|করব)", RegexOption.IGNORE_CASE),
        Regex("(which part|what) should I (fix|change)", RegexOption.IGNORE_CASE),
        // 1.20.0: false promises with no action ("তোমার সব কাজ একদম গুছিয়ে করে দিচ্ছি").
        Regex("(সব\\s*কাজ|সবকিছু|সব\\s*হিসেব).{0,25}(গুছিয়ে|ঠিক\\s*করে|করে)\\s*(দিচ্ছি|দেব|দিয়ে\\s*দিচ্ছি|নিচ্ছি|সেরে\\s*ফেলছি)", RegexOption.IGNORE_CASE),
        Regex("(একদম\\s*গুছিয়ে|পারফেক্টলি.{0,20}(করে|সেরে)|গুছিয়ে\\s*(দিচ্ছি|নিচ্ছি))", RegexOption.IGNORE_CASE),
        Regex("(i('| wi)?ll (take care of|handle|fix) (everything|all of it|it all)|taking care of everything)", RegexOption.IGNORE_CASE),
        // 1.25.0 bug 2: invented account/settings switches. The app has no such enable switch and
        // ActionGuard rejections / a missing OMNIDESK connection are the real causes.
        Regex("(অ্যাকাউন্ট|সেটিংস|সেটিং|account|settings).{0,60}(অ্যানাবেল|এনাবেল|অনাবেল|চালু|available|enabled|enable).{0,30}(নেই|নয়|না|not|নাই)", RegexOption.IGNORE_CASE),
        Regex("(অ্যাকাউন্ট|সেটিংস|account|settings)[^.।\\n]{0,50}(নেই|নাই|নয়)[^.।\\n]{0,30}(টুল|ফিচার|ফাংশন|tool|feature)", RegexOption.IGNORE_CASE),
        Regex("(not|isn't|is not) (enabled|available) (in|on) (your |the )?(account|settings)", RegexOption.IGNORE_CASE),
        Regex("this (tool|feature) is (not|isn't) (enabled|available)", RegexOption.IGNORE_CASE)
    )

    /** True when the text claims a cause that was not checked, pushes the task back, or asks him to decide code work. */
    fun hasExcuse(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return FAKE_RX.any { it.containsMatchIn(t) }
    }

    private fun stripScreen(r: String): String {
        val cuts = listOf(r.indexOf(" Screen:"), r.indexOf("\nScreen:")).filter { it >= 0 }
        val cut = cuts.minOrNull() ?: return r.trim()
        return r.substring(0, cut).trim()
    }

    /**
     * Parse one tool result. Returns null on success or on "user cancelled".
     * Understands: "Error: ...", "Blocked: ...", "NOT CONFIRMED: ...",
     * "YouTube task FAILED at: <step>. ...", "YouTube FAILED at: like: failed (...) ...".
     */
    fun parseFailure(tool: String, resultIn: String): Failure? {
        val r = resultIn.trim()
        if (r.isEmpty()) return null
        // A status scan lists OLD errors as history; reading it is not a new failure.
        if (r.startsWith("নিজের স্ক্যান")) return null
        val failed = r.startsWith("Error", true) || r.startsWith("Blocked", true) ||
            r.startsWith("NOT CONFIRMED", true) || r.startsWith("YouTube FAILED", true) ||
            r.contains("FAILED at", true)
        if (!failed) return null
        // A completed YouTube run can still carry FAILED at only if a sub-step failed; ALL DONE means success.
        if (r.startsWith("YouTube ALL DONE", true) && !r.contains(": failed", true)) return null
        val head = stripScreen(r).replace(Regex("\\s+"), " ").trim()
        var step = ""
        var error = head
        Regex("YouTube task FAILED at:\\s*([^.\\n(]{1,60})").find(r)?.let { step = it.groupValues[1].trim() }
        if (step.isEmpty()) {
            Regex("YouTube FAILED at:\\s*([a-z_]+):\\s*failed\\s*\\(([^)]{1,160})\\)", RegexOption.IGNORE_CASE).find(r)?.let {
                step = it.groupValues[1].trim()
                error = "YouTube step '${it.groupValues[1]}' failed: ${it.groupValues[2].trim()}"
            }
        }
        if (step.isEmpty()) Regex("FAILED at:\\s*([a-z_]+)", RegexOption.IGNORE_CASE).find(r)?.let { step = it.groupValues[1].trim() }
        if (step.isEmpty()) Regex("YouTube FAILED at:\\s*(.{1,140})", RegexOption.IGNORE_CASE).find(r)?.let { step = it.groupValues[1].trim().take(60) }
        if (step.isEmpty()) step = deriveStep(tool, head)
        // Keep the tactic tag that sits after the Screen dump (text, id_or_desc, coordinate).
        val tag = Regex("FAILED at:\\s*[a-z_]+\\s*\\(([^)]{1,80})\\)", RegexOption.IGNORE_CASE).find(r)?.value
        if (tag != null && !error.contains(tag)) error = (error + " " + tag).take(520)
        if (error.isBlank()) error = head.ifBlank { "the tool returned a failure" }
        return Failure(tool, step.ifBlank { "step" }, error.take(520))
    }

    private fun deriveStep(tool: String, en: String): String {
        val low = en.lowercase()
        return when {
            // 1.25.0: OMNIDESK virtual computer failures get their own honest step.
            tool == "virtual_computer" || low.contains("virtual computer") || low.contains("omnidesk") -> "virtual_computer"
            low.contains("accessibility") -> "accessibility"
            low.contains("no chat named") || low.contains("chat '") || low.contains("chat \"") || low.contains("did not open") -> "open_chat"
            low.contains("no send button") || low.contains("text is still in the box") || low.contains("not verified") -> "verify_send"
            low.contains("message box") || low.contains("could not type") || low.contains("could not be cleared") -> "type_message"
            low.contains("find_chat") || low.contains("could not find '") -> "find_chat"
            low.contains("youtube search") || low.contains("no youtube search results") -> "search"
            low.contains("watch screen") || low.contains("open video") -> "open_video"
            low.contains("did not start") || low.contains("pause control") -> "play"
            else -> tool.ifBlank { "step" }
        }
    }

    private fun banglaLine(f: Failure): String {
        val low = (f.step + " " + f.error + " " + f.tool).lowercase()
        return when {
            // 1.25.0: the real ActionGuard rejection and the real missing OMNIDESK connection, in Bangla.
            f.tool == "virtual_computer" && f.step == "action_guard" ->
                "এই টুলটি ActionGuard-এর অনুমোদিত তালিকায় ছিল না, তাই ভার্চুয়াল কম্পিউটারের কাজটা চলেনি।"
            f.step == "action_guard" ->
                "ActionGuard এই টুল কলটি গ্রহণ করেনি (তথ্য বা অনুমতি মেলেনি)। উপরে ইংরেজি লাইনে আসল কারণ দেওয়া আছে, সেটাই সঠিক কারণ।"
            low.contains("virtual computer") || low.contains("virtual_computer") || low.contains("omnidesk") ->
                if (low.contains("not connected") || low.contains("url") || low.contains("token")) {
                    "ভার্চুয়াল কম্পিউটার এখনো কোনো সার্ভারে জোড়া নেই। Virtual Computer স্ক্রিনে সার্ভারের URL ও টোকেন দাও, তারপর আবার চেষ্টা করো।"
                } else {
                    "ভার্চুয়াল কম্পিউটারের কাজটি ব্যর্থ হয়েছে। উপরের ইংরেজি কারণটাই আসল কারণ, অন্য কোনো কারণ বানানো হয়নি।"
                }
            low.contains("accessibility") -> "ফোন নিয়ন্ত্রণ (অ্যাক্সেসিবিলিটি) এখন সত্যিই কাজ করছে না। উপরের ইংরেজি কারণটাই আসল কারণ।"
            low.contains("youtube") || low.contains("video") || low.contains("play") || f.step == "search" || f.step == "open_video" || f.step == "play" ->
                "ইউটিউবে গানের ধাপ '${f.step}' ব্যর্থ হয়েছে। উপরের ইংরেজি কারণটাই আসল কারণ।"
            low.contains("send") || low.contains("chat") || low.contains("whatsapp") || low.contains("imo") || low.contains("message") ->
                "মেসেজ পাঠানোর ধাপ '${f.step}' ব্যর্থ হয়েছে। উপরের ইংরেজি কারণটাই আসল কারণ।"
            else -> "কাজের ধাপ '${f.step}' ব্যর্থ হয়েছে। উপরের ইংরেজি কারণটাই আসল কারণ।"
        }
    }

    /** Final reply for a failed step: tool + step, real English error, one short Bangla line. */
    fun report(f: Failure): String {
        val step = f.step.ifBlank { "step" }
        val en = f.error.replace(Regex("\\s+"), " ").trim().take(450).ifBlank { "the tool returned a failure" }
        return "কাজটা হয়নি — tool: ${f.tool.ifBlank { "tool" }}, step: $step\nEnglish: $en\nবাংলা: ${banglaLine(f)}"
    }

    /** Report ready for any tool result string (used by the deterministic local routes). */
    fun reportFor(tool: String, result: String): String? = parseFailure(tool, result)?.let { report(it) }

    /**
     * Guard the model's final text:
     *  - a failed last tool call always becomes the factual report (never the model's guess);
     *  - any invented excuse, "do it yourself" line, "আমি ঠিক করে নিচ্ছি" or "কোন দিক ঠিক করব"
     *    becomes an honest line built only from facts of this turn.
     */
    fun guard(textIn: String, lastFailure: Failure?, verified: Set<String>, toolRan: Boolean): String {
        val text = textIn.trim()
        if (lastFailure != null) {
            // If another tool in the same turn verified the task, keep the model's text unless it is an excuse.
            val verifiedSame = (lastFailure.step == "play" && "play" in verified) ||
                (lastFailure.step == "verify_send" && "send" in verified) ||
                (lastFailure.step == "find_chat" && "send" in verified)
            val alreadyReport = text.contains("English:", true) && !hasExcuse(text)
            if (!verifiedSame && !alreadyReport) return report(lastFailure)
        }
        if (!hasExcuse(text)) return text
        return if (toolRan) {
            "কাজটা হয়নি — tool: last, step: last\nEnglish: the last tool result did not verify the task.\nবাংলা: শেষ টুলের ফল যাচাই করা যায়নি, তাই কাজটা হয়নি।"
        } else {
            "কাজটা হয়নি।\nEnglish: no tool was run for this request, so there is no result to report.\nবাংলা: এই অনুরোধে কোনো টুল চালানো হয়নি, তাই কাজটা হয়নি।"
        }
    }

    /** True for a tool result that did not complete the task (used to decide the whole-flow retry). */
    fun isFailureResult(result: String): Boolean = parseFailure("tool", result) != null
}
