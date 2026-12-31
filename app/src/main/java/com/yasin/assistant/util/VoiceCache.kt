package com.yasin.assistant.util

import java.security.MessageDigest

/**
 * 1.25.0: small bounded audio cache for fixed instruction lines (greetings, notices, call lines).
 * Pure Kotlin LRU, no Android classes. The key includes engine, model, voice, language and the
 * exact text, so a cached clip is never played for another voice or another text.
 */
class VoiceCache(private val maxEntries: Int = 24) {

    data class Entry(val bytes: ByteArray, val engine: String, val model: String, val voice: String)

    private val map = LinkedHashMap<String, Entry>(maxEntries + 1, 0.75f, true)

    val size: Int get() = synchronized(map) { map.size }

    fun key(engine: String, model: String, voice: String, lang: String, text: String): String {
        val raw = listOf(engine, model, voice, lang, text).joinToString("|")
        val md = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return md.joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): Entry? = synchronized(map) { map[key]?.let { it.copy(bytes = it.bytes.copyOf()) } }

    fun put(key: String, entry: Entry) {
        if (entry.bytes.isEmpty()) return
        synchronized(map) {
            map[key] = entry.copy(bytes = entry.bytes.copyOf())
            while (map.size > maxEntries.coerceAtLeast(1)) {
                val first = map.entries.iterator()
                if (first.hasNext()) { first.next(); first.remove() }
            }
        }
    }

    fun clear() = synchronized(map) { map.clear() }
}
