package com.yasin.assistant.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.speech.SpeechRecognizer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AppCapability(val label: String, val pkg: String, val installed: Boolean)

data class DeviceProfile(
    val savedAt: Long = 0L,
    val fingerprint: String = "",
    val manufacturer: String = "",
    val brand: String = "",
    val model: String = "",
    val androidRelease: String = "",
    val apiLevel: Int = 0,
    val ramMb: Long = 0,
    val freeStorageMb: Long = 0,
    val totalStorageMb: Long = 0,
    val screenW: Int = 0,
    val screenH: Int = 0,
    val densityDpi: Int = 0,
    val speechAvailable: Boolean = false,
    val ttsLanguages: List<String> = emptyList(),
    val overlayEnabled: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val browser: String = "",
    val oemSkin: String = "",
    val apps: List<AppCapability> = emptyList(),
    val lowEnd: Boolean = false,
    val installedLabels: List<String> = emptyList()
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("savedAt", savedAt)
        o.put("fingerprint", fingerprint)
        o.put("manufacturer", manufacturer)
        o.put("brand", brand)
        o.put("model", model)
        o.put("androidRelease", androidRelease)
        o.put("apiLevel", apiLevel)
        o.put("ramMb", ramMb)
        o.put("freeStorageMb", freeStorageMb)
        o.put("totalStorageMb", totalStorageMb)
        o.put("screenW", screenW)
        o.put("screenH", screenH)
        o.put("densityDpi", densityDpi)
        o.put("speechAvailable", speechAvailable)
        o.put("overlayEnabled", overlayEnabled)
        o.put("accessibilityEnabled", accessibilityEnabled)
        o.put("browser", browser)
        o.put("oemSkin", oemSkin)
        o.put("lowEnd", lowEnd)
        val tts = JSONArray()
        for (l in ttsLanguages) tts.put(l)
        o.put("ttsLanguages", tts)
        val arr = JSONArray()
        for (a in apps) arr.put(JSONObject().put("label", a.label).put("pkg", a.pkg).put("installed", a.installed))
        o.put("apps", arr)
        val labels = JSONArray()
        for (l in installedLabels) labels.put(l)
        o.put("installedLabels", labels)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DeviceProfile {
            val tts = ArrayList<String>()
            o.optJSONArray("ttsLanguages")?.let { a -> for (i in 0 until a.length()) tts.add(a.optString(i)) }
            val apps = ArrayList<AppCapability>()
            o.optJSONArray("apps")?.let { a ->
                for (i in 0 until a.length()) {
                    val x = a.optJSONObject(i) ?: continue
                    apps.add(AppCapability(x.optString("label"), x.optString("pkg"), x.optBoolean("installed")))
                }
            }
            return DeviceProfile(
                savedAt = o.optLong("savedAt"),
                fingerprint = o.optString("fingerprint"),
                manufacturer = o.optString("manufacturer"),
                brand = o.optString("brand"),
                model = o.optString("model"),
                androidRelease = o.optString("androidRelease"),
                apiLevel = o.optInt("apiLevel"),
                ramMb = o.optLong("ramMb"),
                freeStorageMb = o.optLong("freeStorageMb"),
                totalStorageMb = o.optLong("totalStorageMb"),
                screenW = o.optInt("screenW"),
                screenH = o.optInt("screenH"),
                densityDpi = o.optInt("densityDpi"),
                speechAvailable = o.optBoolean("speechAvailable"),
                ttsLanguages = tts,
                overlayEnabled = o.optBoolean("overlayEnabled"),
                accessibilityEnabled = o.optBoolean("accessibilityEnabled"),
                browser = o.optString("browser"),
                oemSkin = o.optString("oemSkin"),
                apps = apps,
                lowEnd = o.optBoolean("lowEnd"),
                installedLabels = o.optJSONArray("installedLabels")?.let { a ->
                    val l = ArrayList<String>()
                    for (i in 0 until a.length()) l.add(a.optString(i))
                    l
                } ?: emptyList()
            )
        }
    }
}

/** Scans the phone once and saves a small profile. All calls are guarded, so missing things never crash. */
object DeviceScanner {

    private const val FILE_NAME = "device_profile.json"

    private val watched: List<Pair<String, List<String>>> = listOf(
        "WhatsApp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "Gmail" to listOf("com.google.android.gm"),
        "YouTube" to listOf("com.google.android.youtube"),
        "Facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "TikTok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
        "Instagram" to listOf("com.instagram.android", "com.instagram.lite"),
        "Messenger" to listOf("com.facebook.orca"),
        "Telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus"),
        "X" to listOf("com.twitter.android", "com.x.android"),
        "LinkedIn" to listOf("com.linkedin.android"),
        "imo" to listOf("com.imo.android.imoim", "com.imo.android.imoimlite"),
        "iManager" to listOf("com.vivo.abe", "com.vivo.imanager", "com.iqoo.secure"),
        "Phone Manager" to listOf("com.iqoo.secure", "com.coloros.safecenter", "com.miui.securitycenter", "com.vivo.abe"),
        "CapCut" to listOf("com.lemon.lvoverseas", "com.lemon.lv"),
        "Excel" to listOf("com.microsoft.office.excel"),
        "Google Sheets" to listOf("com.google.android.apps.sheets"),
        "Word" to listOf("com.microsoft.office.word"),
        "Google Docs" to listOf("com.google.android.apps.docs.editors.docs"),
        "Google Drive" to listOf("com.google.android.apps.docs"),
        "Chrome" to listOf("com.android.chrome"),
        "Google app" to listOf("com.google.android.googlequicksearchbox"),
        "ChatGPT" to listOf("com.openai.chatgpt"),
        "Play Store" to listOf("com.android.vending")
    )

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun load(context: Context): DeviceProfile? {
        return try {
            val f = file(context)
            if (!f.exists()) null else DeviceProfile.fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            null
        }
    }

    fun save(context: Context, p: DeviceProfile) {
        try {
            file(context).writeText(p.toJson().toString())
        } catch (e: Exception) {
            // ignore storage errors
        }
    }

    fun fingerprint(): String = (Build.FINGERPRINT ?: "") + "|" + Build.VERSION.SDK_INT

    fun oemSkin(): String {
        val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return when {
            m.contains("vivo") || m.contains("iqoo") -> "Funtouch OS / OriginOS (vivo)"
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> "MIUI / HyperOS (Xiaomi)"
            m.contains("samsung") -> "One UI (Samsung)"
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> "ColorOS / OxygenOS"
            m.contains("huawei") || m.contains("honor") -> "EMUI / MagicOS"
            m.contains("tecno") || m.contains("infinix") || m.contains("itel") -> "HiOS / XOS"
            else -> "Stock Android or other"
        }
    }

    fun oemNotes(skin: String): String = when {
        skin.contains("Funtouch") -> "Funtouch OS kills background apps. Autostart path: i Manager > App manager > Autostart. Battery path: Settings > Battery > Background power consumption management. After opening an app, wait about 1 second before reading the screen."
        skin.contains("MIUI") -> "MIUI blocks background apps. Autostart path: Settings > Apps > Manage apps > AETHER > Autostart. Battery: Settings > Battery > No restrictions. Wait after opening apps."
        skin.contains("One UI") -> "Samsung One UI: battery path Settings > Battery > Background usage limits. UI labels differ a little, so match by visible text."
        skin.contains("ColorOS") -> "ColorOS/OxygenOS: autostart path Settings > Battery > App battery management / App launch. Wait after opening apps."
        skin.contains("EMUI") -> "Huawei: Settings > Battery > App launch (manage manually). Wait after opening apps."
        else -> "Stock Android: standard intents and accessibility paths work. Match buttons by visible text."
    }

    private fun label(pm: PackageManager, pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun isInstalled(pm: PackageManager, pkg: String): Boolean = try {
        pm.getApplicationInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun scan(
        context: Context,
        ttsLocales: List<String>,
        accessibilityOn: Boolean
    ): DeviceProfile {
        val pm = context.packageManager
        val res = context.resources
        val dm = res.displayMetrics

        var ramMb = 0L
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            ramMb = mi.totalMem / (1024 * 1024)
        } catch (e: Exception) {
            // ignore
        }

        var freeMb = 0L
        var totalMb = 0L
        try {
            val sf = StatFs(context.filesDir.path)
            freeMb = sf.availableBytes / (1024 * 1024)
            totalMb = sf.totalBytes / (1024 * 1024)
        } catch (e: Exception) {
            // ignore
        }

        val speech = try {
            SpeechRecognizer.isRecognitionAvailable(context)
        } catch (e: Exception) {
            false
        }

        val browser = try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
            val r = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
            r?.activityInfo?.let { label(pm, it.packageName) } ?: ""
        } catch (e: Exception) {
            ""
        }

        // All installed apps (including system apps), read through PackageManager.
        val installedLabels = ArrayList<String>()
        val installedPkgs = HashMap<String, String>()
        try {
            @Suppress("DEPRECATION")
            val all = pm.getInstalledApplications(0)
            for (ai in all) {
                try {
                    val l = pm.getApplicationLabel(ai).toString()
                    if (l.isNotBlank()) {
                        installedLabels.add(l)
                        installedPkgs[l.lowercase()] = ai.packageName
                    }
                } catch (e: Exception) {}
            }
            installedLabels.sortBy { it.lowercase() }
        } catch (e: Exception) {}

        fun findInstalled(name: String, pkgs: List<String>): String? {
            val byPkg = pkgs.firstOrNull { isInstalled(pm, it) }
            if (byPkg != null) return byPkg
            // Fall back to the real label list, so an app is never wrongly reported as Not installed.
            val low = name.lowercase()
            installedLabels.firstOrNull { it.lowercase() == low }?.let { return installedPkgs[it.lowercase()] ?: pkgs.first() }
            installedPkgs.entries.firstOrNull { it.key.contains(low) && low.length > 2 }?.let { return it.value }
            return null
        }

        val apps = watched.map { (name, pkgs) ->
            val found = findInstalled(name, pkgs)
            if (found != null) AppCapability(if (found.contains(".")) label(pm, found) else name, found, true)
            else AppCapability(name, pkgs.first(), false)
        }

        // Real RAM: Android reports a little less than the box says (about 3.7 GB on a 4 GB phone).
        // Snap to the nearest standard size so a 4 GB phone is shown as 4.0 GB, not 3.5 or 3 GB.
        if (ramMb > 0) {
            val sizes = longArrayOf(1024, 2048, 3072, 4096, 6144, 8192, 12288, 16384)
            val nearest = sizes.minByOrNull { kotlin.math.abs(it - ramMb) }
            if (nearest != null && kotlin.math.abs(nearest - ramMb) * 100 / ramMb <= 14) ramMb = nearest
        }

        return DeviceProfile(
            savedAt = System.currentTimeMillis(),
            fingerprint = fingerprint(),
            manufacturer = Build.MANUFACTURER ?: "",
            brand = Build.BRAND ?: "",
            model = Build.MODEL ?: "",
            androidRelease = Build.VERSION.RELEASE ?: "",
            apiLevel = Build.VERSION.SDK_INT,
            ramMb = ramMb,
            freeStorageMb = freeMb,
            totalStorageMb = totalMb,
            screenW = dm.widthPixels,
            screenH = dm.heightPixels,
            densityDpi = dm.densityDpi,
            speechAvailable = speech,
            ttsLanguages = ttsLocales,
            overlayEnabled = try { android.provider.Settings.canDrawOverlays(context) } catch (e: Exception) { false },
            accessibilityEnabled = accessibilityOn,
            browser = browser,
            oemSkin = oemSkin(),
            apps = apps,
            lowEnd = ramMb in 1..4096,
            installedLabels = installedLabels
        )
    }

    /** Short summary for the AI system prompt. */
    fun promptSummary(p: DeviceProfile): String {
        val installed = p.apps.filter { it.installed }.joinToString(", ") { it.label }.ifEmpty { "none of the tracked apps" }
        val missing = p.apps.filter { !it.installed }.joinToString(", ") { it.label }.ifEmpty { "none" }
        val ramGb = if (p.ramMb > 0) String.format("%.1f GB", p.ramMb / 1024.0) else "unknown"
        val tts = p.ttsLanguages.take(8).joinToString(", ").ifEmpty { "unknown" }
        return buildString {
            append("PHONE PROFILE (scanned from the phone):\n")
            append("- Device: ${p.manufacturer} ${p.model}, Android ${p.androidRelease} (API ${p.apiLevel}), skin: ${p.oemSkin}\n")
            append("- RAM: $ramGb${if (p.lowEnd) " (low-end phone: keep replies short and avoid long lists)" else ""}, free storage: ${p.freeStorageMb} MB, screen: ${p.screenW}x${p.screenH}\n")
            append("- Speech recognition available: ${if (p.speechAvailable) "yes" else "no"}; TTS languages: $tts\n")
            append("- Accessibility service: ${if (p.accessibilityEnabled) "on" else "off"}; overlay permission: ${if (p.overlayEnabled) "on" else "off"}\n")
            append("- Default browser: ${p.browser.ifBlank { "unknown" }}\n")
            append("- Key apps installed: $installed\n")
            append("- Key apps not installed: $missing\n")
            if (p.installedLabels.isNotEmpty()) {
                val allText = p.installedLabels.joinToString(", ")
                append("- ALL installed apps (${p.installedLabels.size}, includes system apps): ")
                    .append(if (allText.length > 2800) allText.take(2800) + "... (use app_list for the full list)" else allText).append("\n")
            }
            append("- UI automation notes: ${oemNotes(p.oemSkin)}\n")
            append("- If an action needs a missing app or an off permission, tell Yasin in simple words what to install or turn on.\n")
        }
    }

    /** Simple words for what to install or enable. Returns empty list when all is fine. */
    fun tips(p: DeviceProfile, lang: String): List<String> {
        val out = ArrayList<String>()
        fun add(en: String, bn: String) { out.add(if (lang == "bn") bn else en) }
        if (!p.accessibilityEnabled) add(
            "Turn on Accessibility for AETHER in Settings so it can read the screen and tap.",
            "স্ক্রিন পড়া আর ট্যাপ করার জন্য সেটিংসে AETHER-এর অ্যাক্সেসিবিলিটি চালু করুন।"
        )
        if (!p.overlayEnabled) add(
            "Allow 'Display over other apps' for AETHER. The floating button and edge glow need it.",
            "AETHER-এর জন্য 'অন্য অ্যাপের ওপরে দেখানোর' অনুমতি দিন। ফ্লোটিং বাটন আর এজ গ্লোর এটা ছাড়া চলে না।"
        )
        return out
    }
}
