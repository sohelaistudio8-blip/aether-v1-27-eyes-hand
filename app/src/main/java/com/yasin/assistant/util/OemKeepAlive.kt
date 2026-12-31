package com.yasin.assistant.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 1.18: helper for "ব্যাকগ্রাউন্ডে চলতে দাও". Android and Vivo Funtouch OS do not let an app change
 * autostart or battery whitelist from code. This opens the real system pages when possible and
 * always shows the manual steps in Bangla and English.
 */
object OemKeepAlive {

    data class Page(val appLabel: String, val intent: Intent)

    /** Official Android pages: app details + battery optimization request. */
    fun androidPages(context: Context): List<Page> {
        val out = ArrayList<Page>()
        out.add(
            Page(
                "Battery optimization",
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        )
        out.add(
            Page(
                "App info",
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        )
        return out
    }

    /** Vivo / iQOO (Funtouch OS) autostart pages, tried only on Vivo phones. */
    fun vivoPages(): List<Page> {
        val comps = listOf(
            "Autostart" to ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            "Autostart" to ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            "Autostart" to ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
        )
        return comps.map { (label, cn) ->
            Page(label, Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isVivo(): Boolean {
        val m = Build.MANUFACTURER.lowercase()
        return m.contains("vivo") || m.contains("iqoo")
    }

    /**
     * Opens the first useful page. Returns the label of the page that opened, or "" when none could open.
     * Always opens at least App info when available.
     */
    fun openBest(context: Context): String {
        val pages = ArrayList<Page>()
        if (isVivo()) pages.addAll(vivoPages())
        pages.addAll(androidPages(context))
        for (p in pages) {
            try {
                context.startActivity(p.intent)
                return p.appLabel
            } catch (e: Exception) {
                // try the next real page
            }
        }
        return ""
    }

    /** Manual steps shown under the button. Pure text, unit tested. */
    fun manualSteps(lang: String): String {
        return if (lang == "bn") {
            "অ্যান্ড্রয়েড কোড থেকে অটোস্টার্ট বা ব্যাটারি ছাড় বদলানো যায় না—একবার আপনাকেই ট্যাপ করতে হবে:\n" +
                "১. উপরের বাটনে চাপুন (App info / Autostart খুলবে)।\n" +
                "২. iManager → লিস্ট অফ অটোস্টার্ট অ্যাপ (বা Autostart) → AETHER চালু করুন।\n" +
                "৩. ব্যাটারি → হাই ব্যাকগ্রাউন্ড পাওয়ার কনজাম্পশন / ব্যাকগ্রাউন্ডে চলার অনুমতি → AETHER-কে অনুমতি দিন।\n" +
                "৪. সাম্প্রতিক অ্যাপ থেকে AETHER-এর তালা চিহ্নে ট্যাপ করে লক করুন।"
        } else {
            "Android does not let an app change autostart or battery settings from code. You need to do this once:\n" +
                "1. Tap the button above (opens App info / Autostart).\n" +
                "2. iManager → Auto-start manager (or Autostart) → allow AETHER.\n" +
                "3. Battery → High background power consumption / Background power → allow AETHER.\n" +
                "4. In recent apps, tap the lock icon on AETHER to keep it in memory."
        }
    }
}
