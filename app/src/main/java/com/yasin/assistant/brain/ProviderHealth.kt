package com.yasin.assistant.brain

/** Circuit state of one provider. */
enum class CircuitState { CLOSED, OPEN, HALF_OPEN }

data class ProviderStatus(
    val providerId: String,
    val state: CircuitState,
    val failures: Int,
    val opens: Int,
    val openUntil: Long,
    val latencyMs: Long,
    val calls: Int,
    val errors: Int,
    val lastError: String,
    val lastOkAt: Long,
    val tokensIn: Long,
    val tokensOut: Long
)

/**
 * Circuit breaker and health monitor per provider: status, latency (moving average), recent
 * failures, quota cooldown and exponential backoff with jitter. A failing provider is skipped
 * for a while so one dead key or service never slows every request.
 */
class ProviderHealth(
    val now: () -> Long = { System.currentTimeMillis() },
    val failureThreshold: Int = 3,
    val baseCooldownMs: Long = 20_000L,
    val maxCooldownMs: Long = 5 * 60_000L,
    val quotaCooldownMs: Long = 60_000L,
    val authCooldownMs: Long = 5 * 60_000L,
    val random: () -> Double = { Math.random() }
) {
    private class Entry {
        var failures = 0
        var opens = 0
        var openUntil = 0L
        var probing = false
        var probeAt = 0L
        var latencyMs = 0L
        var calls = 0
        var errors = 0
        var lastError = ""
        var lastOkAt = 0L
        var tokensIn = 0L
        var tokensOut = 0L
    }

    private val lock = Any()
    private val entries = HashMap<String, Entry>()

    private fun entry(id: String): Entry = entries.getOrPut(id) { Entry() }

    fun state(id: String): CircuitState = synchronized(lock) {
        val e = entry(id)
        val t = now()
        when {
            e.openUntil <= 0L -> CircuitState.CLOSED
            t < e.openUntil -> CircuitState.OPEN
            else -> CircuitState.HALF_OPEN
        }
    }

    /** True when the provider may be called now. Half-open lets one probe through at a time. */
    fun allow(id: String): Boolean = synchronized(lock) {
        val e = entry(id)
        val t = now()
        if (e.openUntil <= 0L) return true
        if (t < e.openUntil) return false
        if (e.probing && t - e.probeAt < 30_000L) return false
        e.probing = true
        e.probeAt = t
        true
    }

    /** Records a good answer: closes the circuit and updates latency and token counters. */
    fun recordSuccess(id: String, latencyMs: Long, tokensIn: Int = 0, tokensOut: Int = 0) {
        synchronized(lock) {
            val e = entry(id)
            e.failures = 0
            e.openUntil = 0L
            e.probing = false
            e.calls++
            e.lastOkAt = now()
            e.lastError = ""
            e.latencyMs = if (e.latencyMs <= 0L) latencyMs.coerceAtLeast(0L) else (e.latencyMs * 3L + latencyMs.coerceAtLeast(0L)) / 4L
            e.tokensIn += tokensIn.toLong()
            e.tokensOut += tokensOut.toLong()
        }
    }

    /** Exponential backoff with jitter, capped at [maxCooldownMs]. */
    fun backoffMs(failures: Int): Long {
        val exp = (failures.coerceIn(1, 6) - 1)
        val raw = (baseCooldownMs * (1L shl exp)).coerceAtMost(maxCooldownMs)
        val jitter = (raw * 0.25 * random()).toLong().coerceAtLeast(0L)
        return (raw + jitter).coerceAtMost(maxCooldownMs)
    }

    /**
     * Records a failed provider call. Server/network/timeout failures open the circuit after
     * [failureThreshold] in a row; auth and quota failures open it at once with their own cooldown.
     * Returns how long the provider is disabled (0 = still closed).
     */
    fun recordFailure(id: String, kind: FailKind): Long {
        synchronized(lock) {
            val e = entry(id)
            val t = now()
            e.probing = false
            e.errors++
            e.failures++
            e.lastError = kind.name.lowercase()
            val raw = when (kind) {
                FailKind.AUTH -> authCooldownMs
                FailKind.QUOTA -> quotaCooldownMs * (1L shl (e.failures - 1).coerceIn(0, 3))
                else -> {
                    if (e.failures < failureThreshold) return 0L
                    backoffMs(e.failures - failureThreshold + 1)
                }
            }
            val jittered = if (kind == FailKind.AUTH || kind == FailKind.QUOTA) {
                raw + (raw * 0.15 * random()).toLong()
            } else raw
            val wait = jittered.coerceAtMost(maxCooldownMs)
            e.openUntil = t + wait
            e.opens++
            return wait
        }
    }

    /** Forces a circuit open (for example every key of the provider is cooling down). */
    fun openFor(id: String, ms: Long, kind: FailKind = FailKind.QUOTA) {
        synchronized(lock) {
            val e = entry(id)
            e.probing = false
            e.lastError = kind.name.lowercase()
            e.openUntil = now() + ms.coerceIn(0L, maxCooldownMs)
            e.opens++
        }
    }

    fun status(id: String): ProviderStatus = synchronized(lock) {
        val e = entry(id)
        ProviderStatus(
            providerId = id,
            state = state(id),
            failures = e.failures,
            opens = e.opens,
            openUntil = e.openUntil,
            latencyMs = e.latencyMs,
            calls = e.calls,
            errors = e.errors,
            lastError = e.lastError,
            lastOkAt = e.lastOkAt,
            tokensIn = e.tokensIn,
            tokensOut = e.tokensOut
        )
    }

    fun reset(id: String? = null) {
        synchronized(lock) {
            if (id == null) entries.clear() else entries.remove(id)
        }
    }
}
