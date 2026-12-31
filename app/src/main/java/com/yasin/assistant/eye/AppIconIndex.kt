package com.yasin.assistant.eye

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.yasin.assistant.util.AppVision
import org.json.JSONObject
import java.io.File

/**
 * 1.23.0: index of installed app icons for the "eyes".
 * Every launcher icon is loaded from PackageManager once, scaled to a tiny 64x64 bitmap and reduced
 * to a 64-bit dHash + 3x4 colour grid (about 100 bytes per app). The result is cached in the app's
 * own files, keyed by package and last-update stamp, so later looks are instant and use little RAM.
 * Nothing leaves the phone and no network is used.
 */
class AppIconIndex(private val context: Context) {

    data class Entry(val pkg: String, val label: String, val sig: AppVision.IconSig, val stamp: Long)

    companion object {
        private const val CACHE_FILE = "app_icon_index_v1.json"
        private const val ICON_PX = 64
        private const val MEM_TTL_MS = 5 * 60 * 1000L
        private val lock = Any()
        @Volatile private var memEntries: List<Entry>? = null
        @Volatile private var memApps: List<AppVision.InstalledApp>? = null
        @Volatile private var memAt: Long = 0L

        /** Signature of a bitmap: 64x64 ARGB pixels -> dHash + colour grid. */
        fun signatureOf(bmp: Bitmap): AppVision.IconSig {
            val small = if (bmp.width == ICON_PX && bmp.height == ICON_PX) bmp
            else Bitmap.createScaledBitmap(bmp, ICON_PX, ICON_PX, true)
            val px = IntArray(ICON_PX * ICON_PX)
            small.getPixels(px, 0, ICON_PX, 0, 0, ICON_PX, ICON_PX)
            if (small !== bmp) small.recycle()
            return AppVision.iconSig(ICON_PX, ICON_PX, px)
        }

        fun signatureFromBitmap(bmp: Bitmap, box: AppVision.Box): AppVision.IconSig? {
            return try {
                val l = box.left.coerceIn(0, bmp.width - 1)
                val t = box.top.coerceIn(0, bmp.height - 1)
                val r = box.right.coerceIn(l + 1, bmp.width)
                val b = box.bottom.coerceIn(t + 1, bmp.height)
                val crop = Bitmap.createBitmap(bmp, l, t, r - l, b - t)
                val sig = signatureOf(crop)
                crop.recycle()
                sig
            } catch (e: Throwable) {
                null
            }
        }

        private fun drawableToBitmap(context: Context, drawable: android.graphics.drawable.Drawable?): Bitmap? {
            if (drawable == null) return null
            return try {
                val bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.drawColor(Color.TRANSPARENT)
                drawable.setBounds(0, 0, ICON_PX, ICON_PX)
                drawable.draw(canvas)
                bmp
            } catch (e: Throwable) {
                null
            }
        }
    }

    /** All installed apps (label + package) for name matching, including system apps without a launcher icon. */
    fun installedApps(): List<AppVision.InstalledApp> {
        val cached = memApps
        if (cached != null && System.currentTimeMillis() - memAt < MEM_TTL_MS) return cached
        val pm = context.packageManager
        val out = ArrayList<AppVision.InstalledApp>()
        try {
            @Suppress("DEPRECATION")
            for (ai in pm.getInstalledApplications(0)) {
                val label = try { pm.getApplicationLabel(ai).toString() } catch (e: Exception) { ai.packageName }
                out.add(AppVision.InstalledApp(ai.packageName, label))
            }
        } catch (e: Throwable) {}
        memApps = out
        return out
    }

    /** Launcher apps with cached icon signatures (recomputed only for new or updated apps). */
    fun load(): List<Entry> {
        synchronized(lock) {
            val cached = memEntries
            if (cached != null && System.currentTimeMillis() - memAt < MEM_TTL_MS) return cached
            val pm = context.packageManager
            val saved = readCache()
            val out = ArrayList<Entry>()
            val fresh = LinkedHashMap<String, Entry>()
            try {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val ris = pm.queryIntentActivities(intent, 0)
                for (ri in ris) {
                    val ai = ri.activityInfo ?: continue
                    val pkg = ai.packageName ?: continue
                    if (fresh.containsKey(pkg)) continue
                    val label = try { ri.loadLabel(pm).toString() } catch (e: Exception) { pkg }
                    val stamp = try { @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0).lastUpdateTime } catch (e: Exception) { 0L }
                    val old = saved[pkg]
                    if (old != null && old.stamp == stamp && old.label == label) {
                        fresh[pkg] = old
                        continue
                    }
                    val sig = try {
                        val d = ri.loadIcon(pm)
                        val bmp = drawableToBitmap(context, d)
                        val s = if (bmp != null) { val x = signatureOf(bmp); bmp.recycle(); x } else null
                        s
                    } catch (e: Throwable) { null }
                    if (sig != null) fresh[pkg] = Entry(pkg, label, sig, stamp)
                }
            } catch (e: Throwable) {}
            out.addAll(fresh.values)
            if (out.isNotEmpty()) {
                memEntries = out
                memAt = System.currentTimeMillis()
                writeCache(fresh)
            }
            return out
        }
    }

    private fun readCache(): Map<String, Entry> {
        return try {
            val f = File(context.filesDir, CACHE_FILE)
            if (!f.exists()) return emptyMap()
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val out = HashMap<String, Entry>()
            for (k in root.keys()) {
                val o = root.optJSONObject(k) ?: continue
                val label = o.optString("label")
                val stamp = o.optLong("stamp", 0L)
                val dh = o.optString("dhash").toLongOrNull() ?: continue
                val cs = o.optString("colors").split(',').mapNotNull { it.trim().toIntOrNull() }.toIntArray()
                if (cs.size != 12) continue
                out[k] = Entry(k, label, AppVision.IconSig(dh, cs), stamp)
            }
            out
        } catch (e: Throwable) {
            emptyMap()
        }
    }

    private fun writeCache(entries: Map<String, Entry>) {
        try {
            val root = JSONObject()
            for ((pkg, e) in entries) {
                root.put(
                    pkg,
                    JSONObject()
                        .put("label", e.label)
                        .put("stamp", e.stamp)
                        .put("dhash", e.sig.dhash.toString())
                        .put("colors", e.sig.colors.joinToString(","))
                )
            }
            File(context.filesDir, CACHE_FILE).writeText(root.toString(), Charsets.UTF_8)
        } catch (e: Throwable) {}
    }
}
