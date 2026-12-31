package com.yasin.assistant.util

/**
 * 1.19.6: pure accessibility readiness decision (no Android classes, unit-testable).
 *
 * Root cause of the false "still starting" message: readiness was decided only by the static
 * service instance with a fixed 1500 ms wait, and the message "still starting" was returned for
 * a service the phone's Settings shows as ON. Now the state is decided from three real facts:
 * the connected service instance, the AccessibilityManager enabled-service list, and
 * Settings.Secure ENABLED_ACCESSIBILITY_SERVICES.
 * - connected -> CONNECTED (the action must run)
 * - enabled (by manager list or secure setting) but not connected -> CONNECTING (bounded retries)
 * - not enabled and not connected -> OFF
 */
object AccessibilityReadiness {
    const val CONNECTED = "CONNECTED"
    const val CONNECTING = "CONNECTING"
    const val OFF = "OFF"

    data class Probe(
        val serviceConnected: Boolean,
        val enabledByManager: Boolean,
        val enabledBySecureSetting: Boolean
    ) {
        // 1.20.9: the system enabled list is the real state. A stale secure setting with the list
        // false is OFF (it must not turn into a long CONNECTING wait).
        val enabled: Boolean get() = serviceConnected || enabledByManager
        val state: String get() = when {
            serviceConnected -> CONNECTED
            enabled -> CONNECTING
            else -> OFF
        }
    }

    data class Decision(
        val state: String,
        val connected: Boolean,
        val enabled: Boolean,
        val tries: Int,
        val waitedMs: Long,
        val probe: Probe
    )

    /** Bounded retry schedule for a connecting service: 5 probes over 2.5 s. Never endless. */
    val RETRY_DELAYS_MS: List<Long> = listOf(0L, 250L, 500L, 750L, 1000L)

    /** 1.19.11: extra retries on a worker thread only. The main thread is never blocked for long. */
    val EXTRA_RETRY_DELAYS_MS: List<Long> = listOf(1500L, 2000L, 3000L, 3000L, 3000L)

    fun retryDelays(onMainThread: Boolean): List<Long> =
        RETRY_DELAYS_MS + if (onMainThread) emptyList() else EXTRA_RETRY_DELAYS_MS

    fun decide(p: Probe): String = p.state

    fun decision(p: Probe, tries: Int, waitedMs: Long): Decision =
        Decision(p.state, p.serviceConnected, p.enabled, tries, waitedMs, p)

    /** Real English reason. Empty only when connected. Never says "still starting" for an enabled service. */
    fun reasonEn(p: Probe, tries: Int, waitedMs: Long): String = when (p.state) {
        CONNECTED -> ""
        CONNECTING ->
            "the accessibility service is enabled on this phone but is not connected to AETHER yet " +
                "(tried $tries times over $waitedMs ms; enabled setting=${p.enabledBySecureSetting}, " +
                "enabled list=${p.enabledByManager}, connected=false)"
        else ->
            "the accessibility service is off on this phone (enabled setting=false, connected=false). " +
                "Turn on Settings > Accessibility > AETHER."
    }

    /** Real Bangla reason that matches the English one. Empty only when connected. */
    fun reasonBn(p: Probe, tries: Int, waitedMs: Long): String = when (p.state) {
        CONNECTED -> ""
        CONNECTING ->
            "অ্যাক্সেসিবিলিটি সেবা ফোনে চালু আছে, কিন্তু এখনো AETHER-এর সাথে যুক্ত হয়নি " +
                "($tries বার চেষ্টা, $waitedMs ms)। আসল অবস্থা: চালু সেটিং=${p.enabledBySecureSetting}, " +
                "চালু তালিকা=${p.enabledByManager}, যুক্ত=false। " +
                "করণীয়: সেটিংসে AETHER-এর অ্যাক্সেসিবিলিটি একবার বন্ধ করে আবার চালু করুন, আর Autostart চালু রাখুন।"
        else ->
            "অ্যাক্সেসিবিলিটি বন্ধ আছে। সেটিংস > অ্যাক্সেসিবিলিটি > AETHER চালু করো, তারপর আবার বলো।"
    }
}
