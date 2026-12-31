package com.yasin.assistant.util

/**
 * 1.19.3: pure foreground-window check for the TikTok manager.
 * The manager must read only the real TikTok app window, never the notification shade or quick settings.
 */
object TikTokWindow {

    val PACKAGES = setOf(
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zzkko",
        "com.zhiliaoapp.musically.go", "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite"
    )

    private val SYSTEM_UI = setOf(
        "com.android.systemui", "com.android.systemui.recents", "com.android.systemui.shade",
        "com.android.systemui.qs", "com.android.systemui.statusbar"
    )

    fun norm(pkg: String): String = pkg.trim().lowercase()

    fun isTikTokPackage(pkg: String): Boolean = norm(pkg) in PACKAGES

    fun isSystemWindow(pkg: String): Boolean {
        val p = norm(pkg)
        if (p.isEmpty()) return false
        return p in SYSTEM_UI || p.contains("systemui")
    }

    /** True only when TikTok is really in front (not a system window, not another app). */
    fun canReadTikTok(foregroundPackage: String): Boolean {
        val p = norm(foregroundPackage)
        return isTikTokPackage(p) && !isSystemWindow(p)
    }

    /** Clear Bangla line for the history when TikTok is not the foreground app. */
    fun notTikTokMessage(foregroundPackage: String): String {
        val p = norm(foregroundPackage)
        return when {
            p.isEmpty() -> "TikTok খোলা নেই বা স্ক্রিন পড়া যায়নি (ফোরগ্রাউন্ড অ্যাপ শনাক্ত হয়নি)। TikTok খুলে আবার চালান। কিছু পড়া হয়নি।"
            isSystemWindow(p) -> "ফোনের নোটিফিকেশন শেড বা কুইক সেটিংস খোলা ছিল, TikTok নয়। TikTok খুলে আবার চালান। কিছু পড়া হয়নি।"
            else -> "ফোরগ্রাউন্ডে TikTok নেই (এখন '$p' খোলা)। TikTok খুলে আবার চালান। কিছু পড়া হয়নি।"
        }
    }
}
