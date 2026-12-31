package com.yasin.assistant.util

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import com.yasin.assistant.service.AssistantAccessibilityService

/**
 * 1.19.6: real accessibility state from three facts: the connected service instance, the
 * AccessibilityManager enabled-service list, and Settings.Secure ENABLED_ACCESSIBILITY_SERVICES.
 */
fun accessibilityProbe(context: Context): AccessibilityReadiness.Probe {
    val connected = try {
        AssistantAccessibilityService.instance != null
    } catch (e: Throwable) { false }
    var byManager = false
    var bySecure = false
    try {
        val expected = ComponentName(context, AssistantAccessibilityService::class.java)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val list = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
        for (info in list) {
            val si = try { info.resolveInfo?.serviceInfo } catch (e: Throwable) { null } ?: continue
            if (si.packageName == expected.packageName && si.name == expected.className) {
                byManager = true
                break
            }
        }
    } catch (e: Throwable) {}
    try {
        val expected = ComponentName(context, AssistantAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        bySecure = enabled.split(':').any {
            it.startsWith(expected.packageName + "/") &&
                (it.endsWith(expected.className) || it.endsWith(AssistantAccessibilityService::class.java.simpleName))
        }
    } catch (e: Throwable) {}
    return AccessibilityReadiness.Probe(connected, byManager, bySecure)
}

/** True when AETHER's accessibility service is on (connected, in the system list, or in secure settings). */
fun isAccessibilityEnabled(context: Context): Boolean = accessibilityProbe(context).enabled

/**
 * 1.19.6: returns the connected service now, or waits through a bounded retry schedule while the
 * service is enabled but still connecting. Every try is logged. Never cancels anything, never asks
 * the owner to toggle a setting, never reports "still starting" for an enabled service.
 */
fun ensureAccessibility(
    context: Context,
    tag: String,
    log: (String) -> Unit = { Log.i("AETHER_ACC", it) }
): Pair<AssistantAccessibilityService?, AccessibilityReadiness.Decision> {
    val started = System.currentTimeMillis()
    // 1.19.11: longer retries on a worker thread; never block the UI thread for long.
    val onMain = try { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() } catch (e: Throwable) { true }
    val delays = AccessibilityReadiness.retryDelays(onMain)
    var tries = 0
    var probe = accessibilityProbe(context)
    if (probe.serviceConnected) {
        return AssistantAccessibilityService.instance to
            AccessibilityReadiness.decision(probe, 1, 0L)
    }
    for ((index, delay) in delays.withIndex()) {
        if (delay > 0) {
            try { Thread.sleep(delay) } catch (e: Exception) { break }
        }
        tries = index + 1
        probe = accessibilityProbe(context)
        val waited = System.currentTimeMillis() - started
        val line = "$tag try=$tries/${delays.size} state=${probe.state} connected=${probe.serviceConnected} " +
            "managerEnabled=${probe.enabledByManager} secureEnabled=${probe.enabledBySecureSetting} waitedMs=$waited " +
            "looper=${if (onMain) "main" else "worker"} delays=${delays.size}"
        try { log(line) } catch (e: Exception) {}
        if (probe.serviceConnected) {
            return AssistantAccessibilityService.instance to
                AccessibilityReadiness.decision(probe, tries, waited)
        }
        // Not enabled at all: no need to keep waiting.
        if (probe.state == AccessibilityReadiness.OFF) break
        // 1.20.9: the system enabled list is the real state. When the list is false the service is
        // off (a stale secure setting must not cause a long wait); answer at once with the Bangla path.
        if (!probe.enabledByManager) break
    }
    val waited = System.currentTimeMillis() - started
    return null to AccessibilityReadiness.decision(probe, tries.coerceAtLeast(1), waited)
}
