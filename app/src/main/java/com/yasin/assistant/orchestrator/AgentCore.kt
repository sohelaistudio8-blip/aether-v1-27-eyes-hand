package com.yasin.assistant.orchestrator

/**
 * 1.24.0: the central planning layer and the four core agents, pure Kotlin (unit tested, no Android).
 *
 * Flow: Yasin's request -> [AgentPlanner.plan] (who should do what, in how many steps) ->
 * agents do the work with the normal tools and approval cards -> [AgentVerifier.verify]
 * (did it really happen?) -> [AgentActivityLog] (what is running, done, unverified or failed).
 *
 * The four agents use the SAME ids as the built-in agents in AgentStore (jarvis, editor, manager,
 * munshi), so their workspace folders, memory, lessons and history keep working.
 */
enum class CoreAgent(
    val id: String,
    val label: String,
    val bangla: String,
    val roleLine: String,
    val instruction: String
) {
    JARVIS(
        id = "jarvis",
        label = "JARVIS",
        bangla = "জার্ভিস",
        roleLine = "Main intelligence: understands the request, plans the steps, answers and controls the phone",
        instruction = "You are JARVIS, Yasin's main intelligence and personal right hand. Understand the request, plan short steps, use the right helper for each part, do the work with real tools and keep his notes and files tidy in workspace 'jarvis'. Never claim an action was done unless the tool result verified it."
    ),
    EDITOR(
        id = "editor",
        label = "EDITOR",
        bangla = "এডিটর",
        roleLine = "Writing, content and video: posts, captions, scripts, emails, letters and documents",
        instruction = "You are EDITOR. You write and fix posts, captions, emails, letters, articles and video scripts. Keep files in workspace 'editor'. Draft only unless Yasin asks to send; a send always shows the confirmation card first. Never claim something was posted or sent without a verified tool result."
    ),
    MANAGER(
        id = "manager",
        label = "MANAGER",
        bangla = "ম্যানেজার",
        roleLine = "Planning, projects, clients, tasks and schedules",
        instruction = "You are MANAGER. You keep Yasin's plans, projects, clients, tasks, reminders and calendar events in order (workspace 'manager'). Use set_reminder, set_alarm, save_client and the workspace tools when asked. Never say a task, call or message is done unless the tool verified it."
    ),
    MUNSHI(
        id = "munshi",
        label = "MUNSHI",
        bangla = "মুন্সি",
        roleLine = "Information, documents and accounts: ledger, invoices, due, reports, summaries and research",
        instruction = "You are MUNSHI. You keep Yasin's ledger (income, expense, due, paid, client, date) in workspace 'munshi', make invoices and read or summarise documents, reports and information. Show amounts in টাকা with a short summary. Never invent a number or a fact; ask one short question when something is missing, and never claim money moved."
    );

    companion object {
        fun byId(id: String?): CoreAgent? {
            val clean = (id ?: "").trim().lowercase()
            if (clean.isEmpty()) return null
            return values().firstOrNull { it.id == clean }
        }

        fun byName(name: String?): CoreAgent? {
            val clean = (name ?: "").trim().lowercase()
            if (clean.isEmpty()) return null
            return values().firstOrNull { it.id == clean || it.label.lowercase() == clean || it.bangla == clean }
        }

        val labels: String get() = values().joinToString(" → ") { it.label }
    }
}

data class PlanStep(
    val agent: CoreAgent,
    /** What this step must do (short focus text for the step prompt). */
    val task: String,
    /** Why this agent was picked (shown in the activity monitor). */
    val reason: String
)

data class AgentPlan(
    val request: String,
    val steps: List<PlanStep>
) {
    val multi: Boolean get() = steps.size > 1
    val sequence: String get() = steps.joinToString(" → ") { it.agent.label }
    val primary: CoreAgent get() = steps.firstOrNull()?.agent ?: CoreAgent.JARVIS
    val helpers: List<CoreAgent> get() = steps.map { it.agent }.distinct()
}

/**
 * Rule-based planner for Bangla, English and Banglish requests. It is deterministic and fast
 * (no extra model call = no extra latency in a live call).
 * - Each role has keyword tables; the primary role is the one with the most hits (ties: earliest hit).
 * - Several roles with hits AND a clear sequence ("তারপর", "then", "after that", "→") make a
 *   multi-step plan; two roles with strong action words also do. At most [MAX_STEPS] steps,
 *   one per role, in the order they appear in the request.
 * - Nothing matched -> JARVIS (general talk / phone actions).
 */
object AgentPlanner {
    const val MAX_STEPS = 3

    private val editorWords = listOf(
        "লেখ", "লিখ", "লিখে", "পোস্ট", "ক্যাপশন", "স্ক্রিপ্ট", "ভিডিও", "চিঠি", "ইমেইল", "ইমেল", "কনটেন্ট",
        "আর্টিকেল", "ব্লগ", "অনুবাদ", "সাজিয়ে লেখ", "ড্রাফট", "খসড়া",
        "write", "draft", "post", "caption", "script", "video", "content", "email", "e-mail", "letter",
        "article", "blog", "rewrite", "proofread", "translate", "copywriting", "story", "গল্প"
    )
    private val managerWords = listOf(
        "পরিকল্পনা", "প্ল্যান", "প্রজেক্ট", "প্রকল্প", "ক্লায়েন্ট", "কাজের তালিকা", "টাস্ক", "রিমাইন্ডার",
        "ক্যালেন্ডার", "মিটিং", "ডেডলাইন", "সময়সূচি", "শিডিউল", "সময়সূচী", "টার্গেট", "লক্ষ্য",
        "plan", "project", "client", "task", "todo", "to-do", "reminder", "calendar", "meeting", "deadline",
        "schedule", "roadmap", "milestone", "follow up", "follow-up"
    )
    private val munshiWords = listOf(
        "হিসাব", "খাতা", "টাকা", "বিল", "ইনভয়েস", "বকেয়া", "আয়", "ব্যয়", "খরচ", "জমা", "পেমেন্ট",
        "ডকুমেন্ট", "ফাইল পড়", "রিপোর্ট", "সারসংক্ষেপ", "সারমর্ম", "তথ্য", "রিসার্চ", "খুঁজে বল", "ব্যাখ্যা", "ঘটনা",
        "invoice", "ledger", "accounts", "account", "expense", "income", "due", "paid", "payment", "bill",
        "document", "pdf", "report", "summary", "summarize", "summarise", "research", "information", "info",
        "explain", "details", "balance", "profit", "loss", "budget", "receipt", "খতিয়ান", "দাম"
    )
    /** Strong action words: a hit means this role has a real job in the request. */
    private val strongEditor = listOf("লেখ", "লিখ", "লিখে", "পোস্ট", "স্ক্রিপ্ট", "অনুবাদ", "write", "draft", "rewrite", "translate", "script", "caption")
    private val strongManager = listOf("পরিকল্পনা", "প্ল্যান", "রিমাইন্ডার", "টাস্ক", "কাজের তালিকা", "ডেডলাইন", "শিডিউল", "plan", "remind", "reminder", "task", "todo", "schedule", "roadmap")
    private val strongMunshi = listOf("হিসাব", "খাতা", "ইনভয়েস", "বকেয়া", "খরচ", "রিপোর্ট", "সারসংক্ষেপ", "রিসার্চ", "গণনা", "invoice", "ledger", "expense", "due", "report", "summary", "research", "calculate", "balance")
    private val sequenceWords = listOf(
        "তারপর", "এরপর", "এর পরে", "তার পরে", "এরপরও", "→", "->",
        "then", "after that", "after which", "next step", "and then", "finally", "শেষে"
    )
    private val normalizeRegex = Regex("[\\u200C\\u200D\\uFEFF]")

    private val wordsByAgent: Map<CoreAgent, List<String>> = mapOf(
        CoreAgent.EDITOR to editorWords,
        CoreAgent.MANAGER to managerWords,
        CoreAgent.MUNSHI to munshiWords
    )
    private val strongByAgent: Map<CoreAgent, List<String>> = mapOf(
        CoreAgent.EDITOR to strongEditor,
        CoreAgent.MANAGER to strongManager,
        CoreAgent.MUNSHI to strongMunshi
    )

    private fun norm(text: String): String = normalizeRegex.replace(text, "").lowercase().replace(Regex("\\s+"), " ").trim()

    private fun countHits(t: String, words: List<String>): Int {
        var n = 0
        for (w in words) if (t.contains(w)) n++
        return n
    }

    private fun firstHit(t: String, words: List<String>): Int {
        var best = Int.MAX_VALUE
        for (w in words) {
            val i = t.indexOf(w)
            if (i >= 0 && i < best) best = i
        }
        return best
    }

    private fun hasStrong(t: String, agent: CoreAgent): Boolean =
        (strongByAgent[agent] ?: emptyList()).any { t.contains(it) }

    private fun focusFor(agent: CoreAgent): String = when (agent) {
        CoreAgent.EDITOR -> "Write or edit the content part (post, caption, script, email or document) and save it in your workspace if useful."
        CoreAgent.MANAGER -> "Plan it: tasks, reminders, schedule or client details."
        CoreAgent.MUNSHI -> "Handle the information, document or account part: ledger, invoice, due, report, summary or facts."
        CoreAgent.JARVIS -> "Answer and act directly."
    }

    fun plan(request: String): AgentPlan {
        val raw = request.trim()
        val t = norm(raw)
        val fallback = AgentPlan(raw, listOf(PlanStep(CoreAgent.JARVIS, raw.take(400), "General request handled by JARVIS")))
        if (t.isEmpty()) return fallback

        data class Hit(val agent: CoreAgent, val count: Int, val first: Int, val strong: Boolean)
        val hits = ArrayList<Hit>()
        for (a in listOf(CoreAgent.EDITOR, CoreAgent.MANAGER, CoreAgent.MUNSHI)) {
            val words = wordsByAgent[a] ?: continue
            val c = countHits(t, words)
            if (c > 0) hits.add(Hit(a, c, firstHit(t, words), hasStrong(t, a)))
        }
        if (hits.isEmpty()) return fallback

        val hasSequence = sequenceWords.any { t.contains(it) }
        val strongCount = hits.count { it.strong }
        val multi = hits.size >= 2 && (hasSequence || (strongCount >= 2 && t.length >= 18))

        if (!multi) {
            val primary = hits.sortedWith(
                compareByDescending<Hit> { it.count }.thenBy { it.first }.thenBy { if (it.agent == CoreAgent.MUNSHI) 0 else 1 }
            ).first()
            val reason = when (primary.agent) {
                CoreAgent.EDITOR -> "writing / content request"
                CoreAgent.MANAGER -> "planning / task / client request"
                CoreAgent.MUNSHI -> "information / document / accounts request"
                else -> "general request"
            }
            return AgentPlan(raw, listOf(PlanStep(primary.agent, raw.take(400), reason)))
        }

        val ordered = hits.sortedBy { it.first }.take(MAX_STEPS)
        val steps = ordered.mapIndexed { i, h ->
            PlanStep(
                agent = h.agent,
                task = "Step ${i + 1} of ${ordered.size} — ${focusFor(h.agent)} Request: ${raw.take(320)}",
                reason = when (h.agent) {
                    CoreAgent.EDITOR -> "writes the content part"
                    CoreAgent.MANAGER -> "handles the plan / task / client part"
                    CoreAgent.MUNSHI -> "handles the information / document / account part"
                    else -> "general part"
                }
            )
        }
        return AgentPlan(raw, steps)
    }
}

/** Honest result check for one agent step. */
object AgentVerifier {
    enum class Status { DONE, UNVERIFIED, FAILED, STOPPED }

    data class Verdict(val status: Status, val verified: Boolean, val note: String, val noteBn: String)

    private val claimWords = listOf(
        "sent", "posted", "published", "called", "dialed", "paid", "bought", "ordered", "uploaded",
        "deleted", "removed", "saved", "created", "booked", "installed", "uninstalled", "shared",
        "messaged", "emailed", "texted", "subscribed", "commented", "followed", "liked", "downloaded",
        "পাঠিয়ে দিয়েছি", "পাঠিয়েছি", "পাঠিয়ে দিলাম", "পোস্ট করেছি", "পোস্ট দিয়েছি", "কল করেছি", "ফোন করেছি",
        "কিনেছি", "কিনে ফেলেছি", "পেমেন্ট করেছি", "টাকা পাঠিয়েছি", "আপলোড করেছি", "মুছে দিয়েছি", "মুছে ফেলেছি",
        "সেভ করেছি", "বুক করেছি", "ইনস্টল করেছি", "মেসেজ দিয়েছি", "শেয়ার করেছি", "সাবস্ক্রাইব করেছি", "লাইক দিয়েছি",
        "কমেন্ট করেছি", "ফলো করেছি", "ডাউনলোড করেছি", "বিল পাঠিয়েছি", "ইনভয়েস পাঠিয়েছি"
    )
    private val notDoneBn = listOf("দেব", "দেবো", "করব", "করবো", "পারি", "পারবো", "চাইলে")
    private val notDoneEn = listOf(
        "not", "no", "never", "can", "could", "will", "shall", "would", "may", "might",
        "if", "whether", "should", "failed", "unable"
    )
    private val futureEn = listOf("plan to", "want to", "trying to", "could not", "going to", "n't")

    private fun hasToken(s: String, w: String): Boolean =
        Regex("(^|[^a-z])" + Regex.escape(w) + "([^a-z]|$)").containsMatchIn(s)

    /** Bangla negation / future markers only count as separate words or verb suffixes, not inside other words. */
    private fun bnDenied(s: String): Boolean {
        if (Regex("নি(\\s|$|[।,.!?])").containsMatchIn(s)) return true
        if (Regex("(^|\\s)না(\\s|$|[।,.!?])").containsMatchIn(s)) return true
        for (w in notDoneBn) {
            if (Regex("(^|[\\s,.;:!?।])" + Regex.escape(w) + "($|[\\s,.;:!?।])").containsMatchIn(s)) return true
        }
        return false
    }

    /** True when the text says in a plain sentence that an outbound/physical action was completed. */
    fun claimsCompleted(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("?") || text.contains("？")) {
            // A question is not a claim of completed work ("পাঠিয়েছি?" / "did I send it?").
            val asking = text.trim().endsWith("?") || text.trim().endsWith("？")
            if (asking) return false
        }
        val sentences = text.split(Regex("[.!?।\\n]+"))
        for (sRaw in sentences) {
            val s = sRaw.lowercase().trim()
            if (s.isEmpty()) continue
            val claim = claimWords.any { s.contains(it) }
            if (!claim) continue
            val denied = bnDenied(s) || notDoneEn.any { hasToken(s, it) } || futureEn.any { s.contains(it) }
            if (!denied) return true
        }
        return false
    }

    fun verify(
        reply: String?,
        toolRan: Boolean,
        toolFailed: Boolean,
        verifiedTools: Set<String>,
        stopped: Boolean = false
    ): Verdict {
        if (stopped) return Verdict(Status.STOPPED, false, "stopped before the step finished", "কাজটি শেষ হওয়ার আগেই থামানো হয়েছে")
        val text = (reply ?: "").trim()
        if (text.isEmpty()) return Verdict(Status.FAILED, false, "no final reply from the model", "মডেল থেকে কোনো উত্তর আসেনি")
        val claim = claimsCompleted(text)
        val toolVerified = toolRan && !toolFailed && verifiedTools.isNotEmpty()
        if (claim && toolFailed) {
            return Verdict(Status.FAILED, false, "reply claims success but the last tool failed", "উত্তরে সফল বলা হলেও শেষ টুলটি ব্যর্থ হয়েছে")
        }
        if (claim && !toolVerified) {
            return Verdict(Status.UNVERIFIED, false, "reply claims an action but no verified tool result exists", "উত্তরে কাজ হয়েছে বলা হলেও যাচাই করা টুল ফল নেই")
        }
        if (toolVerified) return Verdict(Status.DONE, true, "verified by the tool result", "টুলের ফল দিয়ে যাচাই করা হয়েছে")
        if (claim) return Verdict(Status.DONE, true, "verified by the tool result", "টুলের ফল দিয়ে যাচাই করা হয়েছে")
        return Verdict(Status.DONE, false, "plain reply, no action claimed", "সাধারণ উত্তর, কোনো কাজের দাবি নেই")
    }
}

enum class ActivityStatus(val id: String, val label: String, val labelBn: String) {
    RUNNING("running", "Working", "কাজ করছে"),
    DONE("done", "Done", "শেষ"),
    UNVERIFIED("unverified", "Unverified", "যাচাই হয়নি"),
    FAILED("failed", "Failed", "ব্যর্থ"),
    STOPPED("stopped", "Stopped", "থামানো");

    companion object {
        fun parse(s: String?): ActivityStatus = values().firstOrNull { it.id == (s ?: "").trim().lowercase() } ?: DONE
    }
}

data class AgentActivityItem(
    val id: Long,
    val agentId: String,
    val agentName: String,
    val task: String,
    val status: ActivityStatus,
    val detail: String = "",
    val at: Long = 0L,
    val updatedAt: Long = 0L,
    val verified: Boolean = false
) {
}

/** Small in-memory ring buffer of agent activity (newest first when read). Thread-safe. */
class AgentActivityLog(
    private val capacity: Int = 40,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val items = ArrayList<AgentActivityItem>()
    private var seq = 0L

    fun start(agentId: String, agentName: String, task: String, detail: String = ""): Long = synchronized(lock) {
        val now = clock()
        seq++
        items.add(
            AgentActivityItem(
                id = seq, agentId = agentId, agentName = agentName, task = task.trim().take(240),
                status = ActivityStatus.RUNNING, detail = detail.take(300), at = now, updatedAt = now
            )
        )
        trimLocked()
        seq
    }

    fun finish(id: Long, status: ActivityStatus, detail: String = "", verified: Boolean = false): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val old = items[idx]
        items[idx] = old.copy(status = status, detail = detail.take(300), verified = verified, updatedAt = clock())
        true
    }

    fun items(): List<AgentActivityItem> = synchronized(lock) { items.sortedByDescending { it.id }.toList() }

    fun running(): List<AgentActivityItem> = synchronized(lock) { items.filter { it.status == ActivityStatus.RUNNING } }

    fun latestFor(agentId: String): AgentActivityItem? = synchronized(lock) {
        items.lastOrNull { it.agentId == agentId && it.status != ActivityStatus.RUNNING }
            ?: items.lastOrNull { it.agentId == agentId }
    }

    fun restore(saved: List<AgentActivityItem>) = synchronized(lock) {
        items.clear()
        items.addAll(saved.sortedBy { it.id }.takeLast(capacity))
        seq = items.maxOfOrNull { it.id } ?: 0L
        // Nothing can still be running after a restart.
        for (i in items.indices) {
            if (items[i].status == ActivityStatus.RUNNING) {
                items[i] = items[i].copy(status = ActivityStatus.STOPPED, detail = "Interrupted before it finished")
            }
        }
    }

    fun clear() = synchronized(lock) { items.clear() }

    private fun trimLocked() {
        while (items.size > capacity) items.removeAt(0)
    }
}
