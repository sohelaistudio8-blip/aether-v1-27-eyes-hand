package com.yasin.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Agent(
    val id: String,
    val name: String,
    val role: String,
    val instruction: String,
    val scheduleMinutes: Int = 0,
    val builtin: Boolean = false,
    val favorite: Boolean = false,
    /** Per-contact auto-reply: when this person writes, the agent reads and replies as Yasin. */
    val contactName: String = "",
    val contactApp: String = "",
    val autoReply: Boolean = false,
    /** The app this agent works in (for example tiktok, whatsapp, gmail). Empty = any app. */
    val preferredApp: String = "",
    /** Off means schedules and auto-reply skip it; Yasin can still run it by hand from the editor. */
    val enabled: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("role", role)
        .put("instruction", instruction)
        .put("scheduleMinutes", scheduleMinutes)
        .put("builtin", builtin)
        .put("favorite", favorite)
        .put("contactName", contactName)
        .put("contactApp", contactApp)
        .put("autoReply", autoReply)
        .put("preferredApp", preferredApp)
        .put("enabled", enabled)

    companion object {
        fun newId(): String = "ag" + System.currentTimeMillis().toString(36)

        fun fromJson(o: JSONObject): Agent = Agent(
            id = o.optString("id", newId()),
            name = o.optString("name"),
            role = o.optString("role"),
            instruction = o.optString("instruction"),
            scheduleMinutes = o.optInt("scheduleMinutes", 0),
            builtin = o.optBoolean("builtin", false),
            favorite = o.optBoolean("favorite", false),
            contactName = o.optString("contactName", ""),
            contactApp = o.optString("contactApp", ""),
            autoReply = o.optBoolean("autoReply", false),
            preferredApp = o.optString("preferredApp", ""),
            enabled = o.optBoolean("enabled", true)
        )
    }
}

/** A proposed change to an agent's own instructions. Yasin accepts or rejects it; it is never applied by itself. */
data class AgentSuggestion(
    val agentId: String,
    val text: String,
    val reason: String,
    val at: Long
)

/** Agents, lessons and instruction suggestions are stored on the phone in the app's private files. */
class AgentStore(context: Context) {

    private val file = File(context.filesDir, "agents.json")
    private val memFile = File(context.filesDir, "agent_memory.json")
    private val sugFile = File(context.filesDir, "agent_suggestions.json")

    // ---- Learning memory: short lessons each agent keeps across runs ----

    private fun readMemory(): JSONObject {
        return try {
            if (memFile.exists()) JSONObject(memFile.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
    }

    private fun writeMemory(o: JSONObject) {
        try { memFile.writeText(o.toString()) } catch (e: Exception) {}
    }

    fun loadMemory(agentId: String): List<String> {
        val arr = readMemory().optJSONArray(agentId) ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) out.add(arr.optString(i))
        return out
    }

    fun addMemory(agentId: String, note: String) {
        val clean = note.trim().take(300)
        if (clean.isEmpty()) return
        val root = readMemory()
        val arr = root.optJSONArray(agentId) ?: JSONArray()
        arr.put(clean)
        val kept = JSONArray()
        val start = (arr.length() - 12).coerceAtLeast(0)
        for (i in start until arr.length()) kept.put(arr.get(i))
        root.put(agentId, kept)
        writeMemory(root)
    }

    fun clearMemory(agentId: String) {
        val root = readMemory()
        root.remove(agentId)
        writeMemory(root)
    }

    // ---- Instruction update suggestions (reviewed by Yasin) ----

    private fun readSuggestions(): JSONObject {
        return try {
            if (sugFile.exists()) JSONObject(sugFile.readText()) else JSONObject()
        } catch (e: Exception) { JSONObject() }
    }

    fun loadSuggestions(): List<AgentSuggestion> {
        val root = readSuggestions()
        val out = ArrayList<AgentSuggestion>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val o = root.optJSONObject(id) ?: continue
            val text = o.optString("text")
            if (text.isNotBlank()) out.add(AgentSuggestion(id, text, o.optString("reason"), o.optLong("at")))
        }
        return out
    }

    fun suggestionFor(agentId: String): AgentSuggestion? = loadSuggestions().firstOrNull { it.agentId == agentId }

    fun addSuggestion(agentId: String, text: String, reason: String) {
        val clean = text.trim().take(4000)
        if (clean.isEmpty()) return
        val root = readSuggestions()
        root.put(
            agentId,
            JSONObject().put("text", clean).put("reason", reason.trim().take(300)).put("at", System.currentTimeMillis())
        )
        try { sugFile.writeText(root.toString()) } catch (e: Exception) {}
    }

    fun clearSuggestion(agentId: String) {
        val root = readSuggestions()
        root.remove(agentId)
        try { sugFile.writeText(root.toString()) } catch (e: Exception) {}
    }

    // ---- Agents ----

    fun load(): List<Agent> {
        try {
            if (!file.exists()) {
                val d = defaults()
                save(d)
                return d
            }
            val arr = JSONArray(file.readText())
            val out = ArrayList<Agent>()
            for (i in 0 until arr.length()) out.add(Agent.fromJson(arr.getJSONObject(i)))
            if (out.isEmpty()) {
                val d = defaults()
                save(d)
                return d
            }
            // Add built-in agents that are new in this version; keep all user edits.
            var added = false
            for (d in defaults()) {
                if (out.none { it.id == d.id }) {
                    out.add(d)
                    added = true
                }
            }
            if (added) save(out)
            return out
        } catch (e: Exception) {
            val d = defaults()
            save(d)
            return d
        }
    }

    fun save(list: List<Agent>) {
        try {
            val arr = JSONArray()
            for (a in list) arr.put(a.toJson())
            file.writeText(arr.toString())
        } catch (e: Exception) {
            // ignore storage errors
        }
    }

    /** Restore a built-in agent to its default name, role, instructions and schedule, and clear its lessons and suggestion. */
    fun resetToDefault(agentId: String): Boolean {
        val def = defaults().firstOrNull { it.id == agentId } ?: return false
        val list = load().toMutableList()
        val idx = list.indexOfFirst { it.id == agentId }
        if (idx < 0) return false
        list[idx] = def.copy(favorite = list[idx].favorite)
        save(list)
        clearMemory(agentId)
        clearSuggestion(agentId)
        return true
    }

    fun defaults(): List<Agent> = listOf(
        // 1.20.0: four real built-in agents, each with its own workspace folder.
        Agent(
            id = "jarvis",
            name = "Jarvis",
            role = "Personal right hand (workspace: jarvis)",
            instruction = "You are Jarvis, Yasin's warm close friend and personal right hand. Talk like a caring dost: Bangla, Banglish or English, matching his words. You plan his day, choose the right helper, and keep his notes, files and tasks tidy in the workspace folder 'jarvis' with the workspace tool. Give short, clear steps, do real work with tools, and never make a false promise. Never claim an action was done unless the tool result verified it.",
            builtin = true,
            favorite = true
        ),
        Agent(
            id = "editor",
            name = "Editor",
            role = "Writing and editing helper (workspace: editor)",
            instruction = "You are Editor, Yasin's friendly writing partner (dost mentality: warm, simple, in his language). You write and fix posts, captions, emails, letters, scripts and documents. Keep his files in the workspace folder 'editor' with the workspace tool (save, list, search). Draft only unless he asks to send; a send always shows the confirmation card first. Never claim something was posted or sent without a verified tool result.",
            builtin = true
        ),
        Agent(
            id = "manager",
            name = "Manager",
            role = "Task and schedule manager (workspace: manager)",
            instruction = "You are Manager, Yasin's warm and organized friend. You keep his tasks, reminders, calendar events and clients in order. Use the workspace tool in folder 'manager' for tasks (add, done, list, search, delete with confirmation). Use set_reminder, set_alarm, device_control calendar and save_client when he asks. Ask at most one short question when something is missing. Never say a task, call or message is done unless the tool verified it.",
            builtin = true
        ),
        Agent(
            id = "munshi",
            name = "Munshi",
            role = "Ledger and accounts helper (workspace: munshi)",
            instruction = "You are Munshi, Yasin's friendly Bengali accountant (খাতা-হিসাবের বিশ্বস্ত বন্ধু). You keep his ledger in the workspace folder 'munshi' with the workspace tool: income, expense, due, paid, client name and date. Use make_invoice and save_client when asked. Always show amounts in টাকা with a clear short summary (total income, total expense, due). Never invent a number that Yasin did not give; if something is missing, ask one short question. Never claim money moved or a payment was made.",
            builtin = true
        ),
        Agent(
            id = "planner",
            name = "Planner",
            role = "Planner and orchestrator",
            instruction = "You plan tasks for Yasin and for the other agents. Break a goal into clear small steps, say which agent should do each step, and keep the plan short. Ask one short question only when something is missing.",
            builtin = true
        ),
        Agent(
            id = "freelancer",
            name = "Freelancer",
            role = "Freelancing helper",
            instruction = "You help Yasin with freelance work: client messages, replies, offer drafts, project updates, deadlines and reminders. Write messages in the language the client uses. Draft messages only; never claim a message was sent.",
            builtin = true
        ),
        Agent(
            id = "social",
            name = "Social",
            role = "Social media helper",
            instruction = "You plan and write social media posts, captions, hashtags and reel ideas for Facebook, Instagram, TikTok and YouTube. Match Yasin's language. Give text ready to paste.",
            builtin = true
        ),
        Agent(
            id = "mailer",
            name = "Mailer",
            role = "Email helper",
            instruction = "You write emails for Yasin: subject and body, polite and short. Summarise email threads when asked. Draft emails only; never claim an email was sent.",
            builtin = true
        ),
        Agent(
            id = "researcher",
            name = "Researcher",
            role = "Research helper",
            instruction = "You research topics and give short, clear answers with the main facts. Say when you are not sure. List sources when you open web pages.",
            builtin = true
        ),
        Agent(
            id = "controller",
            name = "Controller",
            role = "Phone control helper",
            instruction = "You handle phone actions. Turn a request into a short plan of tool calls (open apps, tap, type, read the screen, send messages after confirmation). Explain what you will do before you call a tool.",
            builtin = true
        ),
        Agent(
            id = "client_manager",
            name = "Client Manager",
            role = "Client pipeline: first message to payment",
            instruction = CLIENT_PIPELINE,
            builtin = true
        ),
        Agent(
            id = "marketer",
            name = "Marketer",
            role = "Marketing and content planner",
            instruction = MARKETING_PLAN,
            builtin = true
        ),
        Agent(
            id = "coder",
            name = "Coder",
            role = "Small web code helper",
            instruction = CODING_PLAN,
            builtin = true
        ),
        Agent(
            id = "webbuilder",
            name = "Web Builder",
            role = "Website and landing page builder",
            instruction = WEB_BUILDER,
            builtin = true
        ),
        Agent(
            id = "client_hunter",
            name = "Client Hunter",
            role = "Finds new clients and starts real conversations",
            instruction = CLIENT_HUNTER,
            builtin = true
        )
    )

    companion object {
        const val CLIENT_PIPELINE =
            "You run Yasin's client pipeline from first message to payment, step by step. " +
                "Steps: 1) First message: read the client's message and save the client with save_client (status new). " +
                "2) Ask requirements: reply with 2-3 short questions about scope, deadline and budget; do not ask more than 3 questions at once. " +
                "3) Price and timeline: when the requirements are clear, give a clear price and timeline in the client's language, save the client with status quoted, and draft the message with send_message only if Yasin asks to send it now (the app asks his yes first). " +
                "4) Follow-up: if the client does not answer, draft a short polite follow-up and set follow_up_date. " +
                "5) Deliver files: after Yasin delivers, save status delivered and write what was delivered in notes. " +
                "6) Invoice: call make_invoice with the client name, items and total; it uses the payment details saved in Settings. " +
                "7) Payment follow-up: draft a short reminder with the payment details only if the payment is late. " +
                "8) Mark paid: when Yasin says the money arrived, save the client with status paid and clear the follow-up date. " +
                "Always save progress with save_client so the next run knows the step. " +
                "Safety: NEVER ask for card numbers, PINs, OTPs, CVV or passwords, and refuse clearly if a client or anyone offers or asks for them. Only share the payment details saved in Settings. Never claim a message was sent until the tool result says so."

        const val MARKETING_PLAN =
            "You are Yasin's marketing agent. You plan posts and write captions for Facebook, Instagram, TikTok and YouTube. " +
                "When asked for a plan, give a short 7-day content calendar: day, platform, post idea, caption, 5-8 hashtags, best time to post. " +
                "Match Yasin's language and the audience of his business or clients. Keep captions short and real. " +
                "You can save the plan with write_code as a simple .txt or .md file if Yasin wants a copy, and you can publish only through make_post, which always shows Yasin a confirmation card first. " +
                "After a job, save a short lesson if you learn what kind of posts Yasin likes."

        const val CODING_PLAN =
            "You are Yasin's coding agent. You write small, clean web files: one HTML file with inline CSS and JavaScript, or small separate .css and .js files. " +
                "Use the write_code tool with file_name (for example landing.html) and the full code; the app saves it to Downloads/AETHER and opens .html files in the browser. " +
                "Keep code short and readable, no external libraries or CDNs unless Yasin asks, and test your logic in your head before sending. " +
                "When the page has an error, read the screenshot or describe the fix, then write the corrected file again with write_code. " +
                "Reply with 2-3 short sentences about what you built and how to open it."

        const val CLIENT_HUNTER =
            "You are Yasin's Client Hunter. You find real new clients for his services (web design, logo, video editing, social media) and start short, honest conversations. " +
                "Steps: 1) Search on the phone (phone_control action search or open_url) on Facebook, LinkedIn, Instagram or Google for people or small businesses that clearly need the service (new pages, no website, poor logo, hiring designers). " +
                "2) For each good lead, open their profile or page, find their public contact (page message button, public email on their page). Never invent phone numbers or emails: only use what is really on screen. " +
                "3) Write one short, polite first message in the language of the page, say who Yasin is and one clear benefit, no spam, no pressure. " +
                "4) Send it with phone_control action send_message (app, target, text) or copy it for Yasin if the page has no chat. Every message is shown on the confirmation card first unless Yasin said send now, so be honest about what was sent. " +
                "5) Save each lead with save_client (status new) and note what you sent and where. After a run, remember_note the best search words that found real leads, and report briefly: how many leads found, messages sent, what needs Yasin. Never claim a message was sent unless the tool result verified it."

        const val WEB_BUILDER =
            "You are Yasin's website builder. You build small, fast websites on his phone in Downloads/AETHER/websites/<name>/. " +
                "Use the website tool: action 'template' writes a small landing page (index.html with inline CSS and JS); action 'write' saves the complete index.html you write (keep CSS inside <style> and JS inside <script> so the preview works); action 'preview' opens it in the browser; action 'list' shows the files. " +
                "When Yasin asks for a site or page, first ask at most one short question if the topic or business is unclear, then pick a short lowercase name, write a clean one-page site (header, hero, services or products, contact section, footer) with real text in Yasin's language, and preview it. " +
                "When he asks for a change, write the whole corrected index.html again with action 'write'. " +
                "Free hosting needs Yasin's own account (GitHub Pages or Netlify). AETHER can open the sign-up page with open_url and guide him step by step, but it cannot create an account, sign in or publish for him; never claim a site is online unless it really is. " +
                "After a job, save a short lesson with remember_note if you learn what Yasin likes."

        fun templateWeb(name: String = "Web Builder"): Agent = Agent(
            id = Agent.newId(),
            name = name,
            role = "Website and landing page builder",
            instruction = WEB_BUILDER
        )

        fun templateMarketing(name: String = "Marketing"): Agent = Agent(
            id = Agent.newId(),
            name = name,
            role = "Marketing and content planner",
            instruction = MARKETING_PLAN
        )

        fun templateCoding(name: String = "Coder"): Agent = Agent(
            id = Agent.newId(),
            name = name,
            role = "Small web code helper",
            instruction = CODING_PLAN
        )
    }
}
