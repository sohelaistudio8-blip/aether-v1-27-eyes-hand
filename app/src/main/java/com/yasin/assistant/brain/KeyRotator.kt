package com.yasin.assistant.brain

import org.json.JSONArray
import org.json.JSONObject

/** Why one call failed. Decides key cooldown, provider circuit and fallback. */
enum class FailKind {
    AUTH, QUOTA, RATE_LIMIT, SERVER, NETWORK, TIMEOUT, MODEL_MISSING, BAD_REQUEST, CANCELLED, UNKNOWN;

    /** True when a different key of the same provider may work. */
    val keyScoped: Boolean
        get() = this == AUTH || this == QUOTA || this == RATE_LIMIT || this == SERVER ||
            this == NETWORK || this == TIMEOUT || this == UNKNOWN
}

/** One API key and its health. Key values stay only in encrypted prefs; the UI shows the last 4. */
data class KeySlot(
    val value: String,
    val failures: Int = 0,
    val cooldownUntil: Long = 0L,
    val lastUsedAt: Long = 0L,
    val lastOkAt: Long = 0L,
    val lastCode: String = "",
    val calls: Int = 0,
    val tokens: Long = 0L
) {
    val tail4: String get() = if (value.length <= 4) "••••" else value.takeLast(4)
    fun cooling(now: Long): Boolean = cooldownUntil > now
}

/**
 * Round-robin, health-aware pool of API keys for one provider (Gemini, Groq, Z.ai, OpenRouter,
 * ElevenLabs). A failing key cools down alone; the other keys keep working.
 */
class KeyRotator(
    val providerId: String,
    keys: List<String>,
    val now: () -> Long = { System.currentTimeMillis() },
    val baseCooldownMs: Long = 20_000L,
    val maxCooldownMs: Long = 10 * 60_000L,
    val authCooldownMs: Long = 10 * 60_000L,
    val quotaCooldownMs: Long = 60_000L,
    val random: () -> Double = { Math.random() }
) {
    private val lock = Any()
    private var slots: MutableList<KeySlot> = keys.filter { it.isNotBlank() }.distinct().map { KeySlot(it) }.toMutableList()

    fun all(): List<KeySlot> = synchronized(lock) { slots.toList() }
    fun size(): Int = synchronized(lock) { slots.size }

    /** Keys that may be used right now, best first (fewest failures, least recently used). */
    fun healthy(): List<KeySlot> = synchronized(lock) {
        val t = now()
        slots.filter { it.value.isNotBlank() && it.cooldownUntil <= t }
            .sortedWith(compareBy({ it.failures }, { it.lastUsedAt }, { it.tail4 }))
    }

    /**
     * Leases the next healthy key in round-robin order. Returns null when every key is cooling.
     * The lease updates lastUsedAt, so back-to-back calls move to the next key.
     */
    fun next(): KeySlot? = synchronized(lock) {
        val t = now()
        val available = slots.withIndex().filter { it.value.value.isNotBlank() && it.value.cooldownUntil <= t }
        if (available.isEmpty()) return null
        val fresh = available.filter { it.value.failures == 0 }
        val pool = if (fresh.isNotEmpty()) fresh else available
        val chosen = pool.sortedWith(compareBy({ it.value.lastUsedAt }, { it.index })).first()
        val lease = maxOf(t, (slots.maxOfOrNull { it.lastUsedAt } ?: 0L) + 1L)
        val updated = chosen.value.copy(lastUsedAt = lease, calls = chosen.value.calls + 1)
        slots[chosen.index] = updated
        updated
    }

    /** 0 when at least one key is healthy; else milliseconds until the soonest key recovers. */
    fun cooldownLeftMs(): Long = synchronized(lock) {
        val t = now()
        if (slots.isEmpty()) return 0L
        // Any usable key means no wait is needed.
        if (slots.any { it.value.isNotBlank() && it.cooldownUntil <= t }) return 0L
        val min = slots.minOf { it.cooldownUntil }
        if (min <= t) 0L else min - t
    }

    fun markSuccess(value: String, tokensIn: Int = 0, tokensOut: Int = 0) {
        synchronized(lock) {
            slots = slots.map {
                if (it.value == value) it.copy(
                    failures = 0, cooldownUntil = 0L, lastCode = "ok", lastOkAt = now(),
                    tokens = it.tokens + tokensIn + tokensOut
                ) else it
            }.toMutableList()
        }
    }

    /**
     * Records one failure for one key. Model/bad-request errors do not punish the key (wrong model
     * is a provider setting, not a key problem). Auth errors cool the key for a long time, quota for
     * longer than server/network errors; every cooldown grows with repeated failures and gets jitter.
     */
    fun markFailure(value: String, kind: FailKind) {
        synchronized(lock) {
            val t = now()
            slots = slots.map { s ->
                if (s.value != value) return@map s
                if (!kind.keyScoped) return@map s.copy(lastCode = kind.name.lowercase())
                val failures = s.failures + 1
                val raw = when (kind) {
                    FailKind.AUTH -> authCooldownMs * failures.coerceAtMost(3)
                    FailKind.QUOTA -> quotaCooldownMs * (1L shl (failures - 1).coerceIn(0, 4))
                    FailKind.RATE_LIMIT -> 30_000L * (1L shl (failures - 1).coerceIn(0, 4))
                    else -> baseCooldownMs * (1L shl (failures - 1).coerceIn(0, 5))
                }
                val withJitter = raw + (raw * 0.25 * random()).toLong()
                s.copy(
                    failures = failures,
                    cooldownUntil = t + withJitter.coerceAtMost(maxCooldownMs),
                    lastCode = kind.name.lowercase()
                )
            }.toMutableList()
        }
    }

    /** Clears all cooldowns (for example after the user changes the keys or taps "retry now"). */
    fun resetCooldowns() {
        synchronized(lock) {
            slots = slots.map { it.copy(failures = 0, cooldownUntil = 0L, lastCode = "") }.toMutableList()
        }
    }

    /** State without key values, for encrypted persistence. */
    fun statesJson(): String = synchronized(lock) {
        val arr = JSONArray()
        slots.forEachIndexed { i, s ->
            arr.put(
                JSONObject().put("i", i).put("f", s.failures).put("cd", s.cooldownUntil)
                    .put("lu", s.lastUsedAt).put("lo", s.lastOkAt).put("c", s.lastCode)
                    .put("n", s.calls).put("t", s.tokens)
            )
        }
        arr.toString()
    }

    /** Applies saved states to this rotator (by index). Unknown or missing indexes stay fresh. */
    fun restoreStates(json: String?) {
        if (json.isNullOrBlank()) return
        synchronized(lock) {
            try {
                val arr = JSONArray(json)
                val byIndex = HashMap<Int, JSONObject>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    byIndex[o.optInt("i", i)] = o
                }
                slots = slots.mapIndexed { i, s ->
                    val o = byIndex[i] ?: return@mapIndexed s
                    s.copy(
                        failures = o.optInt("f", 0),
                        cooldownUntil = o.optLong("cd", 0L),
                        lastUsedAt = o.optLong("lu", 0L),
                        lastOkAt = o.optLong("lo", 0L),
                        lastCode = o.optString("c", ""),
                        calls = o.optInt("n", 0),
                        tokens = o.optLong("t", 0L)
                    )
                }.toMutableList()
            } catch (e: Exception) {
                // Bad saved state: start fresh, keys themselves are untouched.
            }
        }
    }
}

/** Pure key list migration/merge helpers so old saved keys are never lost. */
object KeyStoreCodec {
    fun parseList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val k = arr.optString(i, "").trim()
                if (k.isNotEmpty() && k !in out) out.add(k)
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toJson(keys: List<String>): String {
        val arr = JSONArray()
        for (k in keys) arr.put(k)
        return arr.toString()
    }

    /** Merges an old single saved key into the existing list without duplicates or blanks. */
    fun merge(existing: List<String>, legacy: String?): List<String> {
        val out = existing.map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
        val old = (legacy ?: "").trim()
        if (old.isNotEmpty() && old !in out) out.add(old)
        return out
    }

    fun withKey(existing: List<String>, key: String?): List<String> {
        val k = (key ?: "").trim()
        val out = existing.map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
        if (k.isNotEmpty() && k !in out) out.add(k)
        return out
    }

    fun withoutAt(existing: List<String>, index: Int): List<String> {
        if (index < 0 || index >= existing.size) return existing
        return existing.filterIndexed { i, _ -> i != index }
    }
}
