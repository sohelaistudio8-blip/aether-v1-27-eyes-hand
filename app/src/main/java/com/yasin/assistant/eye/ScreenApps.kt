package com.yasin.assistant.eye

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.yasin.assistant.service.AssistantAccessibilityService
import com.yasin.assistant.util.AppVision
import com.yasin.assistant.util.RunControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 1.23.0: the phone's "eyes" for apps. Reads the current screen once and says which apps are on it:
 *
 * 1. Accessibility nodes give text / contentDescription boxes (fast, no permission beyond the
 *    accessibility service that phone control already uses).
 * 2. One on-device screenshot (Android 11+, same takeScreenshot the accessibility service already
 *    declares) is used for two things:
 *    - OCR with ML Kit Text Recognition v2 (Latin/English), on-device, no network;
 *    - icon crops compared with the cached launcher-icon fingerprints (dHash + colour).
 * 3. All decisions are made by the pure [AppVision] rules (unit tested on a computer).
 *
 * Cancellation: Stop (RunControl) is checked before and after every slow step, and the ML Kit task
 * has its own timeout, so a Stop never waits on English text or on OCR.
 * Honest: apps that match nothing are listed as "could not recognize"; nothing is guessed.
 */
object ScreenApps {

    suspend fun recognize(context: Context, svc: AssistantAccessibilityService): String = withContext(Dispatchers.IO) {
        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()
        val dm = context.resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(1)
        val h = dm.heightPixels.coerceAtLeast(1)
        val pm = context.packageManager

        // Launcher (home / app drawer) packages.
        val launcherPkgs = HashSet<String>()
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            home.resolveActivity(pm)?.packageName?.let { launcherPkgs.add(it) }
            for (ri in pm.queryIntentActivities(home, 0)) {
                try { launcherPkgs.add(ri.activityInfo.packageName) } catch (e: Exception) {}
            }
        } catch (e: Throwable) {}
        val fg = try { svc.currentPackage() } catch (e: Throwable) { "" }
        if (fg.isNotEmpty() && fg.lowercase().contains("launcher")) launcherPkgs.add(fg)
        val launcherContext = fg.isNotEmpty() && (launcherPkgs.contains(fg) || fg.lowercase().contains("launcher"))

        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()

        // Accessibility nodes of the app window (fresh walk).
        val nodes = ArrayList<AppVision.NodeItem>()
        try {
            for (n in svc.appNodesSnapshot()) {
                try {
                    if (!n.isVisibleToUser) continue
                    val r = Rect()
                    n.getBoundsInScreen(r)
                    if (r.width() <= 0 || r.height() <= 0) continue
                    val text = n.text?.toString()?.trim().orEmpty()
                    val desc = n.contentDescription?.toString()?.trim().orEmpty()
                    var clickable = n.isClickable
                    var p = n.parent
                    var up = 0
                    while (!clickable && p != null && up < 4) {
                        clickable = try { p.isClickable } catch (e: Throwable) { false }
                        p = try { p.parent } catch (e: Throwable) { null }
                        up++
                    }
                    nodes.add(
                        AppVision.NodeItem(
                            text = text,
                            desc = desc,
                            box = AppVision.Box(r.left, r.top, r.right, r.bottom),
                            clickable = clickable,
                            pkg = n.packageName?.toString().orEmpty(),
                            cls = n.className?.toString().orEmpty()
                        )
                    )
                } catch (e: Throwable) {}
            }
        } catch (e: Throwable) {}

        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()

        val index = AppIconIndex(context)
        val entries = try { index.load() } catch (e: Throwable) { emptyList() }
        val installed = try { index.installedApps() } catch (e: Throwable) { emptyList() }
        val iconRefs = entries.associate { it.pkg to it.sig }

        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()

        // One screenshot for OCR + icon crops. Skipped cleanly when Android < 11 or capture fails.
        val bmp = takeScreenshot(svc)
        val seen = HashMap<AppVision.Box, AppVision.IconSig>()
        var ocr = emptyList<AppVision.LabelItem>()
        var ocrUsed = false
        if (bmp != null) {
            try {
                if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()
                for (n in nodes) {
                    if (!n.clickable) continue
                    if (!AppVision.isAppIconBox(n.box, w, h)) continue
                    val sig = AppIconIndex.signatureFromBitmap(bmp, AppVision.iconSquare(n.box))
                    if (sig != null) seen[n.box] = sig
                }
                if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()
                ocr = recognizeText(bmp)
                ocrUsed = ocr.isNotEmpty()
            } catch (e: Throwable) {
                ocr = emptyList()
            } finally {
                try { bmp.recycle() } catch (e: Throwable) {}
            }
        }
        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()

        val input = AppVision.Input(
            nodes = nodes,
            ocr = ocr,
            installed = installed,
            iconRefs = iconRefs,
            seen = seen,
            foregroundPkg = fg,
            launcherContext = launcherContext,
            launcherPackages = launcherPkgs,
            systemPackages = setOf("com.android.systemui"),
            screenW = w,
            screenH = h
        )
        val result = AppVision.recognize(input)
        val report = AppVision.format(result, launcherContext, ocrUsed, entries.size)
        val notes = ArrayList<String>()
        notes.add("fg=$fg launcher=$launcherContext nodes=${nodes.size} ocrLines=${ocr.size} iconsIndexed=${entries.size} iconCrops=${seen.size}")
        // 1.20.6 cancel rule: Stop is reported as stopped, never as "nothing found".
        if (RunControl.isStopped()) return@withContext RunControl.stoppedResult()
        report + "\nDebug: " + notes.joinToString(" ")
    }

    /** One screenshot through the accessibility service (Android 11+), with a short bound. */
    private suspend fun takeScreenshot(svc: AssistantAccessibilityService): Bitmap? {
        return try {
            withTimeoutOrNull(3500L) {
                suspendCancellableCoroutine<Bitmap?> { cont ->
                    try {
                        svc.screenshot { b -> if (cont.isActive) cont.resume(b) }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } catch (e: Throwable) {
            null
        }
    }

    /** On-device ML Kit text recognition (Latin script, English + Latin labels). Bounded wait. */
    private suspend fun recognizeText(bmp: Bitmap): List<AppVision.LabelItem> {
        val argb = try {
            if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
        } catch (e: Throwable) { null } ?: return emptyList()
        val res = try {
            withTimeoutOrNull(4500L) {
                suspendCancellableCoroutine<List<AppVision.LabelItem>> { cont ->
                    try {
                        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        val img = InputImage.fromBitmap(argb, 0)
                        rec.process(img)
                            .addOnSuccessListener { text ->
                                try { rec.close() } catch (e: Throwable) {}
                                val out = ArrayList<AppVision.LabelItem>()
                                try {
                                    for (block in text.textBlocks) {
                                        for (line in block.lines) {
                                            val t = line.text.trim()
                                            if (t.isEmpty()) continue
                                            val r = line.boundingBox ?: continue
                                            out.add(AppVision.LabelItem(t, AppVision.Box(r.left, r.top, r.right, r.bottom)))
                                        }
                                    }
                                } catch (e: Throwable) {}
                                if (cont.isActive) cont.resume(out)
                            }
                            .addOnFailureListener { try { rec.close() } catch (e: Throwable) {}; if (cont.isActive) cont.resume(emptyList<AppVision.LabelItem>()) }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resume(emptyList<AppVision.LabelItem>())
                    }
                }
            }
        } catch (e: Throwable) { null }
        // Close the detector after the task settled (cancellation/timeout still closes it).
        try {
            if (argb !== bmp) argb.recycle()
        } catch (e: Throwable) {}
        return res ?: emptyList()
    }
}
