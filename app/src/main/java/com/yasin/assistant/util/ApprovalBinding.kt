package com.yasin.assistant.util

import java.security.MessageDigest
import java.util.UUID

/**
 * 1.19.7: one-time approval binding for outbound/destructive actions.
 * Every approval is tied to the exact tool name, arguments and summary shown to Yasin, expires
 * after [TTL_MS], and can be used once. A changed action or an expired/used approval is refused.
 * No Android classes, so unit tests run on the JVM.
 */
object ApprovalBinding {
    /** Approval stays valid for 2 minutes. After that the card must be asked again. */
    const val TTL_MS = 120_000L

    class Grant(
        val token: String,
        val actionHash: String,
        val expiresAt: Long,
        @Volatile var used: Boolean = false
    )

    /** Stable SHA-256 binding of the tool name, arguments JSON and the shown summary. */
    fun actionHash(name: String, argsJson: String, summary: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest((name + "\u0000" + argsJson + "\u0000" + summary).toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b.toInt() and 0xff))
        return sb.toString()
    }

    fun newGrant(name: String, argsJson: String, summary: String, nowMs: Long = System.currentTimeMillis()): Grant =
        Grant(
            token = UUID.randomUUID().toString(),
            actionHash = actionHash(name, argsJson, summary),
            expiresAt = nowMs + TTL_MS
        )

    fun isExpired(grant: Grant, nowMs: Long): Boolean = nowMs > grant.expiresAt

    /** True only when unused, not expired, and bound to the exact action shown to Yasin. */
    fun isValid(grant: Grant, nowMs: Long, name: String, argsJson: String, summary: String): Boolean =
        !grant.used && !isExpired(grant, nowMs) &&
            grant.actionHash == actionHash(name, argsJson, summary)

    /**
     * Re-check after approval and mark the grant used in one synchronized step.
     * Returns false if the grant expired, was used already, or the action changed.
     */
    @Synchronized
    fun consumeIfValid(grant: Grant, nowMs: Long, name: String, argsJson: String, summary: String): Boolean {
        if (!isValid(grant, nowMs, name, argsJson, summary)) return false
        grant.used = true
        return true
    }
}
