package com.yasin.assistant.brain

import org.json.JSONObject

/** 1.22.0: the three operating modes of the Multi-Brain engine. */
enum class BrainMode {
    SINGLE, TEAM, AUTO;

    val id: String get() = name.lowercase()

    companion object {
        fun parse(s: String?): BrainMode = when ((s ?: "").trim().lowercase()) {
            "team" -> TEAM
            "auto" -> AUTO
            else -> SINGLE
        }
    }
}

/** One AI brain provider (Gemini, Groq, Z.ai, OpenRouter). Model ids stay editable. */
data class BrainSpec(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val free: Boolean
)

object BrainFacts {
    /** Fixed priority order for fallback and for showing participants. */
    val PRIORITY: List<String> = listOf("gemini", "groq", "zai", "openrouter")

    fun rank(id: String): Int = PRIORITY.indexOf(id).let { if (it < 0) 99 else it }

    fun name(id: String): String = when (id) {
        "gemini" -> "Gemini"
        "groq" -> "Groq"
        "zai" -> "Z.ai"
        "openrouter" -> "OpenRouter"
        "elevenlabs" -> "ElevenLabs"
        "openai" -> "OpenAI"
        "anthropic" -> "Claude"
        "together" -> "Together"
        "deepseek" -> "DeepSeek"
        "mistral" -> "Mistral"
        else -> id
    }
}

object Brains {
    val all: List<BrainSpec> = listOf(
        BrainSpec(
            id = "gemini",
            name = "Google Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-3.5-flash-lite",
            free = true
        ),
        BrainSpec(
            id = "groq",
            name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "openai/gpt-oss-120b",
            free = true
        ),
        BrainSpec(
            id = "zai",
            name = "Z.ai (GLM)",
            baseUrl = "https://api.z.ai/api/paas/v4",
            defaultModel = "glm-4.7-flash",
            free = true
        ),
        BrainSpec(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "meta-llama/llama-3.3-70b-instruct:free",
            free = true
        )
    )

    val ids: List<String> = all.map { it.id }

    fun byId(id: String): BrainSpec = all.firstOrNull { it.id == id } ?: all.first()

    fun exists(id: String): Boolean = all.any { it.id == id }

    /**
     * Known fallback model ids when a model name is missing (404). OpenRouter models come from its
     * live free-model list, so only its default is listed here. Every id stays user editable.
     */
    fun fallbackModels(id: String): List<String> = when (id) {
        "gemini" -> listOf("gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3-flash")
        "groq" -> listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.1-8b-instant")
        "zai" -> listOf("glm-4.7-flash", "glm-4.5-flash")
        "openrouter" -> listOf("meta-llama/llama-3.3-70b-instruct:free")
        else -> listOf("")
    }
}

/** Task type used by Auto Intelligence to pick the best available brain. */
enum class TaskType { SIMPLE, REASONING, CODING, MULTISTEP }

object TaskClassifier {
    private val coding = listOf(
        "code", "coding", "kotlin", "java", "python", "javascript", "typescript", "function", "bug",
        "debug", "compile", "exception", "script", "html", "css", "sql", "regex", "refactor", "algorithm",
        "api ", "program", "stack trace", "error ", "কোড", "প্রোগ্রাম", "ফাংশন", "বাগ", "স্ক্রিপ্ট"
    )
    private val reasoning = listOf(
        "why ", "explain why", "prove", "math", "calculate", "logic", "analy", "compare", "strategy",
        "reason", "trade-off", "tradeoff", "step by step", "solve", "কেন", "যুক্তি", "গণনা", "বিশ্লেষণ",
        "তুলনা", "ধাপে ধাপে", "সমাধান"
    )
    private val multi = listOf(
        "plan", "research", "report", "compare all", "multiple", "workflow", "project", "roadmap",
        "several", "টিম", "পরিকল্পনা", "রিসার্চ", "রিপোর্ট", "একাধিক", "পুরো"
    )

    fun classify(textIn: String): TaskType {
        val t = textIn.lowercase().trim()
        if (t.isEmpty()) return TaskType.SIMPLE
        val multiHits = multi.count { t.contains(it) }
        val listLines = Regex("(^|\\n)\\s*(\\d+[.)]|[-*•])\\s+").findAll(t).count()
        val questions = t.count { it == '?' || it == '।' && false }
        if ((multiHits >= 2 && t.length > 60) || (multiHits >= 1 && t.length > 200) ||
            (listLines >= 3 && t.length > 60) || (questions >= 3 && t.length > 120)
        ) return TaskType.MULTISTEP
        if (coding.any { t.contains(it) }) return TaskType.CODING
        if (reasoning.any { t.contains(it) } || t.length > 500) return TaskType.REASONING
        return TaskType.SIMPLE
    }
}

/** Auto Intelligence model plan: task type -> ordered providers. */
object AutoRouter {
    fun providersFor(task: TaskType): List<String> = when (task) {
        TaskType.SIMPLE -> listOf("groq", "gemini", "zai", "openrouter")     // fast model first
        TaskType.REASONING -> listOf("gemini", "groq", "zai", "openrouter")   // reasoning model first
        TaskType.CODING -> listOf("zai", "openrouter", "gemini", "groq")      // coding model first
        TaskType.MULTISTEP -> listOf("gemini", "groq", "zai", "openrouter")   // team when allowed
    }

    /** Multi-step tasks use AI Team collaboration; simple voice talk never does. */
    fun useTeam(task: TaskType, live: Boolean): Boolean = task == TaskType.MULTISTEP && !live
}

/** Reads OpenRouter's model list and keeps only models whose input and output price are zero. */
object OpenRouterModels {
    data class FreeModel(val id: String, val name: String, val contextLength: Int)

    private fun priceOf(pricing: JSONObject?, key: String): Double? {
        if (pricing == null) return null
        val raw = pricing.opt(key) ?: return null
        return when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        }
    }

    fun parseFreeModels(json: String): List<FreeModel> {
        return try {
            val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
            val out = ArrayList<FreeModel>()
            for (i in 0 until data.length()) {
                val o = data.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty()) continue
                val pricing = o.optJSONObject("pricing") ?: continue
                val pin = priceOf(pricing, "prompt") ?: continue
                val pout = priceOf(pricing, "completion") ?: continue
                if (pin == 0.0 && pout == 0.0) {
                    out.add(FreeModel(id, o.optString("name", id).ifBlank { id }, o.optInt("context_length", 0)))
                }
            }
            out.distinctBy { it.id }.sortedBy { it.id }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun parseFreeIds(json: String): List<String> = parseFreeModels(json).map { it.id }
}

/** Filters junk, empty or raw-error answers before they reach the judge or the user. */
object AnswerQuality {
    private val rawError = Regex("(?i)(thought_signature|stack trace|exception:|api key not valid|\"error\"\\s*:|http [45]\\d\\d)")

    fun usable(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2) return false
        if (t.length > 16000) return false
        if (t.startsWith("⚠")) return false
        if (rawError.containsMatchIn(t)) return false
        // A reply with only punctuation or a single repeated character is not an answer.
        val letters = t.count { it.isLetterOrDigit() || it in '\u0980'..'\u09FF' }
        return letters >= 2
    }

    /** Heuristic quality score for the judge-failure fallback: structure and readable length win. */
    fun score(text: String): Int {
        val t = text.trim()
        var s = 0
        if (t.length in 120..1600) s += 30 else if (t.length in 40..3000) s += 15 else s += 5
        if (t.contains("\n")) s += 6
        if (Regex("(^|\\n)\\s*(\\d+[.)]|[-*•])\\s+").containsMatchIn(t)) s += 12
        if (t.contains("```")) s += 6
        if (t.contains(":") || t.contains("—") || t.contains(":")) s += 3
        val sentences = t.count { it == '.' || it == '।' || it == '?' || it == '!' }
        if (sentences in 2..20) s += 8
        if (t.length > 4000) s -= 20
        return s
    }
}
