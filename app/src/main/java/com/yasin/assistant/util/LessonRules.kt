package com.yasin.assistant.util

/** 1.19: pure rules for the learn-while-chatting lessons store (no hidden self-edit). */
object LessonRules {
    const val MAX_TEXT = 500
    val SOURCES = listOf("user", "correction", "tip", "agent")

    data class Lesson(val id: Long, val agentId: String, val text: String, val source: String, val at: Long)

    /** Cleans a lesson or correction. Returns "" when it is empty or too short to be useful. */
    fun clean(text: String): String {
        val t = text.replace(Regex("\\s+"), " ").trim().take(MAX_TEXT)
        return if (t.length < 4) "" else t
    }

    fun sourceOf(raw: String): String {
        val s = raw.trim().lowercase()
        return if (s in SOURCES) s else "user"
    }

    /** True when a very similar lesson already exists (skip exact repeats). */
    fun duplicate(existing: List<String>, candidate: String): Boolean {
        val c = clean(candidate).lowercase()
        if (c.isEmpty()) return false
        return existing.any { it.trim().lowercase() == c }
    }

    /** Prompt block: lessons first (agent's own, then shared) and tips already taught so they are never repeated. */
    fun promptBlock(agentId: String?, lessons: List<Lesson>, maxItems: Int = 14): String {
        if (lessons.isEmpty()) return ""
        val own = if (agentId != null) lessons.filter { it.agentId == agentId } else emptyList()
        val shared = lessons.filter { it.agentId.isBlank() || it.agentId == "shared" }
        val tips = lessons.filter { it.source == "tip" }
        val sb = StringBuilder()
        sb.append("LESSONS SAVED ON THIS PHONE (Yasin asked AETHER to remember these; follow them):\n")
        val ordered = (own + shared + lessons).distinctBy { it.id }.take(maxItems)
        for (l in ordered) sb.append("- ").append(l.text).append('\n')
        if (tips.isNotEmpty()) {
            sb.append("TIPS ALREADY TAUGHT (never repeat these in chat):\n")
            for (l in tips.takeLast(20)) sb.append("- ").append(l.text.take(120)).append('\n')
        }
        return sb.toString()
    }

    /** One short teaching instruction for the model during normal chat. Pure text, unit tested. */
    fun teachingInstruction(enabled: Boolean): String {
        if (!enabled) return "Learn-while-chatting is OFF. Do not add extra teaching tips."
        return "Learn-while-chatting is ON. In normal friendly chat, now and then (not every reply, never during a phone task) " +
            "teach ONE small useful thing for Yasin's work (system, engineering, business, client handling, tech, English/Bangla). " +
            "Keep it to one short easy Bangla sentence or two, never a lecture. Do not repeat any tip listed under TIPS ALREADY TAUGHT. " +
            "When you teach a tip, also call remember_lesson with source 'tip' and the exact short tip text. Never change your own instructions or settings."
    }

    /** History line for one lesson. */
    fun describe(l: Lesson): String {
        val src = when (l.source) {
            "correction" -> "সংশোধন"
            "tip" -> "শেখানো"
            "agent" -> "এজেন্ট"
            else -> "আপনি"
        }
        return "• ${l.text} ($src)"
    }
}
