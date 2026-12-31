package com.yasin.assistant.data

data class Provider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val free: Boolean,
    val noteEn: String,
    val noteBn: String
)

object Providers {
    val all: List<Provider> = listOf(
        Provider(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "meta-llama/llama-3.3-70b-instruct:free",
            free = true,
            noteEn = "Free models end with :free. Free models have daily limits. A paid key can use any model.",
            noteBn = "ফ্রি মডেলের নামের শেষে :free থাকে। ফ্রি মডেলের দৈনিক সীমা আছে। পেইড কী দিয়ে যেকোনো মডেল চলে।"
        ),
        Provider(
            id = "groq",
            name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "openai/gpt-oss-120b",
            free = true,
            noteEn = "Has a free tier with a daily limit. Create a key at console.groq.com.",
            noteBn = "ফ্রি টিয়ার আছে, দৈনিক সীমা আছে। console.groq.com থেকে কী নিন।"
        ),
        Provider(
            id = "gemini",
            name = "Google Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-3.5-flash-lite",
            free = true,
            noteEn = "Get a free key at aistudio.google.com. Uses Gemini's OpenAI-compatible endpoint.",
            noteBn = "aistudio.google.com থেকে ফ্রি কী নিন। এটি Gemini-র OpenAI-compatible ঠিকানা ব্যবহার করে।"
        ),
        // 1.22.0: Z.ai / GLM brain (OpenAI-compatible). glm-4.7-flash is the free GLM Flash model.
        Provider(
            id = "zai",
            name = "Z.ai (GLM)",
            baseUrl = "https://api.z.ai/api/paas/v4",
            defaultModel = "glm-4.7-flash",
            free = true,
            noteEn = "Z.ai GLM (coding and reasoning). glm-4.7-flash is free. Create a key at z.ai.",
            noteBn = "Z.ai GLM (কোডিং আর রিজনিং)। glm-4.7-flash ফ্রি। z.ai থেকে কী নিন।"
        ),
        Provider(
            id = "together",
            name = "Together AI",
            baseUrl = "https://api.together.xyz/v1",
            defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free",
            free = true,
            noteEn = "Has some free models. Model names that end with -Free cost nothing.",
            noteBn = "কিছু ফ্রি মডেল আছে। যেসব মডেলের নাম -Free দিয়ে শেষ হয় সেগুলো ফ্রি।"
        ),
        Provider(
            id = "openai",
            name = "OpenAI (ChatGPT)",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            free = false,
            noteEn = "Paid. Create an API key at platform.openai.com. A ChatGPT app or Plus subscription is separate from this API key. If you only have a ChatGPT login and no key, ask AETHER to use the browser helper (chatgpt.com in Chrome) instead.",
            noteBn = "পেইড। platform.openai.com থেকে API কী নিন। ChatGPT অ্যাপ বা Plus সাবস্ক্রিপশন এই API কী থেকে আলাদা। শুধু ChatGPT লগইন থাকলে কী ছাড়া AETHER-কে ব্রাউজার সহায়তা (Chrome-এ chatgpt.com) ব্যবহার করতে বলুন।"
        ),
        Provider(
            id = "anthropic",
            name = "Anthropic (Claude)",
            baseUrl = "https://api.anthropic.com/v1",
            defaultModel = "claude-3-5-haiku-latest",
            free = false,
            noteEn = "Paid. Create an API key at console.anthropic.com. A Claude app or claude.ai login is separate from this API key. If you only have a claude.ai login, ask AETHER to use the browser helper (claude.ai in Chrome) instead.",
            noteBn = "পেইড। console.anthropic.com থেকে API কী নিন। Claude অ্যাপ বা claude.ai লগইন এই API কী থেকে আলাদা। শুধু claude.ai লগইন থাকলে কী ছাড়া AETHER-কে ব্রাউজার সহায়তা (Chrome-এ claude.ai) ব্যবহার করতে বলুন।"
        ),
        Provider(
            id = "deepseek",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat",
            free = false,
            noteEn = "Paid. Create a key at platform.deepseek.com.",
            noteBn = "পেইড। platform.deepseek.com থেকে কী নিন।"
        ),
        Provider(
            id = "mistral",
            name = "Mistral",
            baseUrl = "https://api.mistral.ai/v1",
            defaultModel = "mistral-small-latest",
            free = false,
            noteEn = "Has a free experiment tier. Create a key at console.mistral.ai.",
            noteBn = "ফ্রি টেস্ট টিয়ার আছে। console.mistral.ai থেকে কী নিন।"
        ),
        Provider(
            id = "custom",
            name = "Custom endpoint",
            baseUrl = "",
            defaultModel = "",
            free = false,
            noteEn = "Any OpenAI-compatible address. Type the base URL and the model name yourself.",
            noteBn = "যেকোনো OpenAI-compatible ঠিকানা। base URL আর মডেলের নাম নিজে লিখুন।"
        )
    )

    fun byId(id: String): Provider = all.firstOrNull { it.id == id } ?: all.first()

    /** Older model ids that are no longer valid. Replaced automatically at startup. */
    val staleModels: Map<String, List<String>> = mapOf(
        "gemini" to listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash", "gemini-pro"),
        "groq" to listOf("llama-3.3-70b-versatile", "llama3-70b-8192", "mixtral-8x7b-32768")
    )

    /** Try this model next when the current one is missing (404). */
    fun fallbackModels(id: String): List<String> = when (id) {
        "gemini" -> listOf("gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3-flash")
        "groq" -> listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.1-8b-instant")
        "zai" -> listOf("glm-4.7-flash", "glm-4.5-flash")
        "openrouter" -> listOf("meta-llama/llama-3.3-70b-instruct:free")
        "openai" -> listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini")
        else -> listOf(defaultOf(id))
    }

    fun defaultOf(id: String): String = byId(id).defaultModel

    fun isStale(id: String, model: String): Boolean =
        staleModels[id]?.any { it.equals(model.trim(), true) } == true
}
