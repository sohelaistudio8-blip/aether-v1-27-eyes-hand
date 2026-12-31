package com.yasin.assistant.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.3: TikTok foreground-package check. System windows and other apps are never read as TikTok. */
class TikTokWindowTest1193 {

    @Test
    fun tiktokPackagesAreAccepted() {
        assertTrue(TikTokWindow.canReadTikTok("com.zzkko"))
        assertTrue(TikTokWindow.canReadTikTok("com.ss.android.ugc.trill"))
        assertTrue(TikTokWindow.canReadTikTok("com.zhiliaoapp.musically"))
        assertTrue(TikTokWindow.canReadTikTok(" com.ZHILIAOAPP.musically "))
        assertTrue(TikTokWindow.isTikTokPackage("com.zhiliaoapp.musically.go"))
    }

    @Test
    fun quickSettingsAndNotificationShadeAreRejected() {
        assertFalse(TikTokWindow.canReadTikTok("com.android.systemui"))
        assertFalse(TikTokWindow.canReadTikTok("com.android.systemui.qs"))
        assertFalse(TikTokWindow.canReadTikTok("com.android.systemui.shade"))
        assertTrue(TikTokWindow.isSystemWindow("com.android.systemui"))
        assertFalse(TikTokWindow.isSystemWindow("com.zzkko"))
    }

    @Test
    fun otherAppsAndEmptyAreRejectedWithBanglaReason() {
        assertFalse(TikTokWindow.canReadTikTok("com.whatsapp"))
        assertFalse(TikTokWindow.canReadTikTok(""))
        assertTrue(TikTokWindow.notTikTokMessage("com.android.systemui").contains("TikTok"))
        assertTrue(TikTokWindow.notTikTokMessage("com.android.systemui").contains("কিছু পড়া হয়নি"))
        assertTrue(TikTokWindow.notTikTokMessage("").contains("TikTok"))
        assertTrue(TikTokWindow.notTikTokMessage("com.whatsapp").contains("com.whatsapp"))
    }
}
