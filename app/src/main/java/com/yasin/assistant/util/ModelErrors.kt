package com.yasin.assistant.util

import com.yasin.assistant.brain.BrainUnavailableException
import com.yasin.assistant.brain.Participant
import com.yasin.assistant.net.AiUnavailableException
import com.yasin.assistant.net.LlmException

/**
 * 1.25.0: real model error text in Bangla (bug 4).
 * Never invents a reason: it names the provider(s), the HTTP status and the failure kind that the
 * brain / direct chat path really reported. Pure Kotlin (unit tested without Android).
 */
object ModelErrors {

    fun kindBn(kind: String): String {
        val k = kind.trim().lowercase()
        return when {
            k.isEmpty() -> "কারণ জানা যায়নি"
            k == "quota" || k == "rate_limit" || k.contains("429") -> "কোটা শেষ বা রেট-লিমিট (HTTP 429)"
            k == "auth" || k.contains("401") || k.contains("403") -> "কী ভুল বা অনুমতি নেই"
            k == "model_missing" || k.contains("404") -> "মডেল পাওয়া যায়নি"
            k == "bad_request" || k.contains("400") -> "অনুরোধ সার্ভার গ্রহণ করেনি"
            k == "server" || k.contains("5") && k.length <= 3 -> "সার্ভারে সমস্যা"
            k == "network" -> "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি"
            k == "timeout" -> "সার্ভার সময়মতো উত্তর দেয়নি"
            k == "no_key" -> "কোনো কী দেওয়া নেই"
            k == "no_provider" -> "কোনো মডেল চালু নেই"
            k == "disabled" -> "প্রোভাইডার বন্ধ আছে"
            k == "circuit_open" -> "প্রোভাইডার সাময়িকভাবে বন্ধ (বারবার ব্যর্থ)"
            else -> "কারণ: $k"
        }
    }

    private fun providerName(id: String): String = when (id.lowercase()) {
        "gemini" -> "Gemini"
        "groq" -> "Groq"
        "zai" -> "Z.ai"
        "openrouter" -> "OpenRouter"
        "openai" -> "OpenAI"
        "anthropic" -> "Anthropic"
        "together" -> "Together"
        "deepseek" -> "DeepSeek"
        "mistral" -> "Mistral"
        else -> id.ifBlank { "মডেল" }
    }

    private fun fromParticipants(list: List<Participant>): String {
        val failed = list.filter { !it.ok && it.error.isNotBlank() && it.error != "no_key" && it.error != "disabled" }
        val noKey = list.any { !it.ok && (it.error == "no_key" || it.error == "disabled") }
        if (failed.isEmpty()) {
            return if (noKey) "কোনো প্রোভাইডারে কী দেওয়া নেই বা প্রোভাইডার বন্ধ আছে" else "কোনো প্রোভাইডার উত্তর দেয়নি"
        }
        return failed.distinctBy { it.providerId }.joinToString("; ") { p ->
            providerName(p.providerId) + " — " + kindBn(p.error)
        }
    }

    private fun fromThrowable(e: Throwable?): String {
        if (e == null) return ""
        return when (e) {
            is BrainUnavailableException -> {
                val p = fromParticipants(e.participants)
                if (p.isNotBlank()) p else kindBn(e.reason)
            }
            is AiUnavailableException -> {
                val c = e.cause
                if (c is LlmException) {
                    val code = if (c.code > 0) "HTTP ${c.code} — " else ""
                    val kind = when {
                        c.isRateLimit() -> "কোটা শেষ বা রেট-লিমিট"
                        c.isAuth() -> "কী ভুল বা অনুমতি নেই"
                        c.isModelMissing() -> "মডেল পাওয়া যায়নি"
                        c.code in 500..599 -> "সার্ভারে সমস্যা"
                        c.code == 0 -> "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি"
                        else -> "সার্ভার অনুরোধ নেয়নি"
                    }
                    "সরাসরি চ্যাট পথ ($code$kind)"
                } else if (c != null) {
                    "সরাসরি চ্যাট পথ (${c.javaClass.simpleName})"
                } else "সব প্রোভাইডার ব্যর্থ হয়েছে"
            }
            is LlmException -> "HTTP ${e.code} — " + (if (e.isRateLimit()) "কোটা শেষ বা রেট-লিমিট" else if (e.isAuth()) "কী ভুল" else "সার্ভার অনুরোধ নেনি")
            is java.net.SocketTimeoutException -> "সার্ভার সময়মতো উত্তর দেয়নি"
            is java.io.IOException -> "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি"
            else -> {
                val msg = (e.message ?: "").replace(Regex("\\s+"), " ").trim().take(140)
                e.javaClass.simpleName + if (msg.isNotEmpty()) ": $msg" else ""
            }
        }
    }

    /** One short Bangla line with the real cause from the orchestrator error and the direct fallback error. */
    fun describe(brain: Throwable?, legacy: Throwable? = null): String {
        val a = fromThrowable(brain)
        val b = fromThrowable(legacy)
        val parts = ArrayList<String>()
        if (a.isNotBlank()) parts.add("অর্কেস্ট্রেটর: $a")
        if (b.isNotBlank()) parts.add("সরাসরি চ্যাট: $b")
        val body = parts.joinToString("; ").ifBlank { "কারণ রিপোর্ট হয়নি" }
        return "মডেলের উত্তর পাওয়া যায়নি। আসল কারণ — $body"
    }

    fun emptyReply(): String =
        "মডেল থেকে খালি উত্তর এসেছে (কোনো লেখা বা টুল কল আসেনি)। এই মুহূর্তে উত্তর তৈরি করা যায়নি; আবার চেষ্টা করুন।"

    fun short(e: Throwable): String = fromThrowable(e).take(160)
}
