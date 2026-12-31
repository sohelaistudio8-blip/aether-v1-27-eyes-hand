package com.yasin.assistant.brain

import com.yasin.assistant.data.Prefs

/**
 * Shared in-process runtime for the Multi-Brain engine: one health monitor and one key rotator
 * pool per provider, shared by Brain chat, legacy AiRouter calls and voice synthesis so a key
 * that just ran out of quota is skipped everywhere. Key health is saved in encrypted prefs.
 */
object BrainRuntime {
    val health = ProviderHealth()

    @Volatile
    private var prefsRef: Prefs? = null

    private val lock = Any()
    private val rotators = HashMap<String, KeyRotator>()

    fun bind(prefs: Prefs) {
        prefsRef = prefs
    }

    fun rotator(providerId: String, keys: List<String>): KeyRotator = synchronized(lock) {
        val clean = keys.filter { it.isNotBlank() }.distinct()
        val existing = rotators[providerId]
        if (existing != null && existing.all().map { it.value } == clean) return existing
        val r = KeyRotator(providerId, clean)
        try {
            prefsRef?.keyStatesFor(providerId)?.let { r.restoreStates(it) }
        } catch (e: Exception) {
            // start fresh if stored state is damaged
        }
        rotators[providerId] = r
        r
    }

    fun save(providerId: String, rot: KeyRotator) {
        try {
            prefsRef?.saveKeyStatesFor(providerId, rot.statesJson())
        } catch (e: Exception) {
        }
    }

    val orchestrator: BrainOrchestrator by lazy {
        BrainOrchestrator(
            executor = NetBrainExecutor(),
            health = health,
            rotatorFactory = { pid, keys -> rotator(pid, keys) },
            persistKeys = { pid, rot -> save(pid, rot) }
        )
    }

    /** Keys in healthy round-robin order (cooling keys last, never first). */
    fun orderedKeys(providerId: String, keys: List<String>): List<String> {
        val r = rotator(providerId, keys)
        val healthy = r.healthy().map { it.value }
        val rest = r.all().map { it.value }.filter { it !in healthy }
        return healthy + rest
    }

    fun recordKey(providerId: String, keys: List<String>, key: String, ok: Boolean, kind: FailKind? = null, tokensIn: Int = 0, tokensOut: Int = 0) {
        val r = rotator(providerId, keys)
        if (ok) r.markSuccess(key, tokensIn, tokensOut) else if (kind != null) r.markFailure(key, kind)
        save(providerId, r)
    }

    fun cooldownLeftMs(providerId: String, keys: List<String>): Long = rotator(providerId, keys).cooldownLeftMs()

    fun resetAll() {
        synchronized(lock) { rotators.clear() }
        health.reset()
    }
}
