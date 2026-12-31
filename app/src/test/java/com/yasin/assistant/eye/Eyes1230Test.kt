package com.yasin.assistant.eye

import com.yasin.assistant.util.AppVision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.23.0: ScreenEye app recognition — label/icon pairing, dHash + colour matching, wallpaper/watermark filter, honest output. */
class Eyes1230Test {

    // ---------- helpers ----------

    private fun makeIcon(kind: Int): AppVision.IconSig {
        val w = 64; val h = 64
        val px = IntArray(w * h)
        val rnd = java.util.Random(kind * 7919L + 13L)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            px[i] = when (kind) {
                0 -> { // green with a bright centre circle
                    val dx = x - 32; val dy = y - 32
                    if (dx * dx + dy * dy < 20 * 20) 0xFFFFE060.toInt() else 0xFF145A2A.toInt()
                }
                1 -> { // dark blue with a red top-left square and white bottom-right bar
                    if (x < 30 && y < 30) 0xFFD02020.toInt() else if (y > 44 && x > 12) 0xFFFFFFFF.toInt() else 0xFF102A70.toInt()
                }
                2 -> { // white with a red ring
                    val dx = x - 32; val dy = y - 32
                    val d2 = dx * dx + dy * dy
                    if (d2 < 24 * 24 && d2 > 12 * 12) 0xFFE01818.toInt() else 0xFFF8F8F8.toInt()
                }
                else -> 0xFF000000.toInt() or (rnd.nextInt(0xFFFFFF) and 0xFFFFFF)
            }
        }
        return AppVision.iconSig(w, h, px)
    }

    private fun shifted(sig: AppVision.IconSig, delta: Int): AppVision.IconSig {
        val c = IntArray(12) { i ->
            val p = sig.colors[i]
            val r = (((p shr 16) and 0xff) + delta).coerceIn(0, 255)
            val g = (((p shr 8) and 0xff) + delta).coerceIn(0, 255)
            val b = ((p and 0xff) + delta).coerceIn(0, 255)
            (r shl 16) or (g shl 8) or b
        }
        return AppVision.IconSig(sig.dhash, c)
    }

    private val W = 720
    private val H = 1497
    private fun cell(l: Int, t: Int) = AppVision.Box(l, t, l + 96, t + 96)

    // ---------- 1. dHash and colour matching ----------

    @Test
    fun dhashAndColourMatchingWithThresholds() {
        val a = makeIcon(0)
        val b = makeIcon(1)
        val c = makeIcon(2)
        val noise = makeIcon(3)
        // Same picture -> 100, certain.
        assertEquals(100, AppVision.iconScore(a, a))
        assertTrue(AppVision.iconScore(a, a) >= AppVision.ICON_CERTAIN)
        // Small brightness change keeps the hash and is still certain.
        val bright = shifted(a, 6)
        val sb = AppVision.iconScore(bright, a)
        assertTrue("brightness-shifted icon should stay a strong match, got $sb", sb >= AppVision.ICON_CERTAIN)
        // Different icons score low.
        val ab = AppVision.iconScore(a, b)
        assertTrue("different icons must not be certain, got $ab", ab < AppVision.ICON_CERTAIN)
        // Random noise matches nothing.
        assertTrue(AppVision.iconScore(noise, a) < AppVision.ICON_PROBABLE)
        assertTrue(AppVision.iconScore(noise, b) < AppVision.ICON_PROBABLE)
        assertTrue(AppVision.iconScore(noise, c) < AppVision.ICON_PROBABLE)
        // Hamming distance of a hash with itself is 0; a 4-bit flip is small, a 32-bit flip is far.
        assertEquals(0, AppVision.hamming(a.dhash, a.dhash))
        assertEquals(4, AppVision.hamming(a.dhash, a.dhash xor 0xFL))
        assertEquals(32, AppVision.hamming(a.dhash, a.dhash xor 0xFFFFFFFFL))
        // A 9x8 ramp: every row rises left to right -> all bits 0.
        val ramp = IntArray(72) { it % 9 }
        assertEquals(0L, AppVision.dhashFromGray(ramp))
        val falling = IntArray(72) { 8 - (it % 9) }
        assertEquals(-1L, AppVision.dhashFromGray(falling))
    }

    // ---------- 2. label <-> icon pairing ----------

    @Test
    fun labelsPairWithNearestIconBelowOrBeside() {
        val c1 = cell(40, 300)
        val c2 = cell(200, 300)
        val c3 = cell(40, 520)
        val icons = listOf(c1, c2, c3)
        val labels = listOf(
            AppVision.LabelItem("WhatsApp", AppVision.Box(40, 400, 136, 430)),
            AppVision.LabelItem("i Manager", AppVision.Box(200, 400, 296, 430)),
            AppVision.LabelItem("YouTube", AppVision.Box(600, 560, 700, 590)),
            AppVision.LabelItem("Shot on Vivo Y03t", AppVision.Box(20, 1000, 300, 1030)),
            AppVision.LabelItem("12:30", AppVision.Box(40, 20, 120, 50))
        )
        val paired = AppVision.pairLabels(icons, labels)
        assertEquals("WhatsApp", paired[0])
        assertEquals("i Manager", paired[1])
        // Far-away watermark is never paired.
        assertFalse(paired.values.any { it.contains("Shot on", true) })
        assertFalse(paired.values.any { it == "12:30" })

        // A label to the right of an icon (landscape / list row).
        val right = AppVision.pairLabels(listOf(cell(40, 300)), listOf(AppVision.LabelItem("Gmail", AppVision.Box(150, 330, 260, 360))))
        assertEquals("Gmail", right[0])
        // A label too far away from any icon is not paired.
        val far = AppVision.pairLabels(listOf(cell(40, 300)), listOf(AppVision.LabelItem("Gmail", AppVision.Box(40, 900, 140, 930))))
        assertTrue(far.isEmpty())
        // Two labels compete for one icon: the nearer one wins, the other is unused.
        val near = AppVision.pairLabels(
            listOf(c1),
            listOf(AppVision.LabelItem("Far", AppVision.Box(40, 460, 120, 480)), AppVision.LabelItem("Near", AppVision.Box(40, 399, 120, 425)))
        )
        assertEquals("Near", near[0])
    }

    // ---------- 3. wallpaper / watermark / ad filters ----------

    @Test
    fun wallpaperWatermarksAdsAndWidgetsAreFiltered() {
        // Icon cell passes; wallpaper full screen, wide banners and tiny icons do not.
        assertTrue(AppVision.isAppIconBox(cell(40, 300), W, H))
        assertFalse("full-screen wallpaper", AppVision.isAppIconBox(AppVision.Box(0, 0, W, H), W, H))
        assertFalse("wide ad banner", AppVision.isAppIconBox(AppVision.Box(0, 1100, W, 1260), W, H))
        assertFalse("single-line text", AppVision.isAppIconBox(AppVision.Box(100, 500, 400, 540), W, H))
        assertFalse("tiny dot", AppVision.isAppIconBox(AppVision.Box(100, 500, 120, 520), W, H))
        assertFalse("status bar strip", AppVision.isAppIconBox(AppVision.Box(10, 2, 70, 40), W, H))
        // Icon square keeps the top part of an icon+label cell.
        assertEquals(AppVision.Box(40, 300, 136, 396), AppVision.iconSquare(AppVision.Box(40, 300, 136, 436)))

        // Watermark, clock, date, ad slogan and URL labels are never app names.
        for (j in listOf("12:30", "9:05 pm", "24/12/2026", "Shot on Vivo Y03t", "Powered by Android", "Sponsored", "Ad", "Download now", "https://example.com", "www.site.net", "© 2026")) {
            assertTrue("expected junk: $j", AppVision.isJunkLabel(j))
        }
        for (ok in listOf("WhatsApp", "i Manager", "YouTube", "imo", "Phone Manager", "বাংলা")) {
            assertFalse("expected a real name: $ok", AppVision.isJunkLabel(ok))
        }

        // Launcher grid alignment: a 2x2 grid is aligned; a lone widget picture is not.
        val grid = listOf(cell(40, 300), cell(200, 300), cell(40, 520), cell(200, 520))
        assertEquals(grid.toSet(), AppVision.gridAligned(grid))
        val lone = listOf(cell(40, 300), cell(400, 900))
        assertTrue(AppVision.gridAligned(lone).isEmpty())
    }

    // ---------- 4. recognition: name, icon, package, honest unknown ----------

    private fun sample(launcher: Boolean = true, extraNodes: List<AppVision.NodeItem> = emptyList(), ocr: List<AppVision.LabelItem> = emptyList(), seenExtra: Map<AppVision.Box, AppVision.IconSig> = emptyMap(), fg: String = "com.vivo.launcher"): AppVision.Input {
        val a = makeIcon(0); val b = makeIcon(1); val c = makeIcon(2); val noise = makeIcon(3)
        val cells = listOf(cell(40, 300), cell(200, 300), cell(360, 300), cell(40, 520))
        val nodes = cells.map { AppVision.NodeItem("", "", it, true, "com.vivo.launcher") } +
            AppVision.NodeItem("Wallpaper words", "", AppVision.Box(60, 900, 500, 960), false, "com.vivo.launcher") +
            AppVision.NodeItem("", "", AppVision.Box(0, 0, W, H), true, "com.vivo.launcher") +
            extraNodes
        val labels = listOf(
            AppVision.LabelItem("WhatsApp", AppVision.Box(40, 400, 136, 430)),
            AppVision.LabelItem("YouTube", AppVision.Box(360, 400, 456, 430))
        ) + ocr
        val installed = listOf(
            AppVision.InstalledApp("com.whatsapp", "WhatsApp"),
            AppVision.InstalledApp("com.vivo.imanager", "i Manager"),
            AppVision.InstalledApp("com.google.android.youtube", "YouTube"),
            AppVision.InstalledApp("com.google.android.inputmethod.latin", "Gboard")
        )
        val refs = mapOf(
            "com.whatsapp" to a,
            "com.vivo.imanager" to b,
            "com.google.android.youtube" to c,
            "com.google.android.inputmethod.latin" to makeIcon(4)
        )
        val seen = mapOf(
            cells[0] to a,     // WhatsApp: name + icon agree
            cells[1] to b,     // i Manager: icon only (no label anywhere)
            cells[3] to noise  // unproven icon: must be listed as "could not recognize"
        ) + seenExtra
        return AppVision.Input(
            nodes, labels, installed, refs, seen, fg, launcher, setOf("com.vivo.launcher"), setOf("com.android.systemui"), W, H
        )
    }

    @Test
    fun recognizesByNameAndIconAndIsHonestAboutUnknowns() {
        val r = AppVision.recognize(sample())
        val byPkg = r.matches.associateBy { it.pkg }
        // WhatsApp: accessibility/OCR label + matching icon -> certain, by name+icon.
        val wa = byPkg["com.whatsapp"]
        assertNotNull(wa)
        assertTrue(wa!!.certain)
        assertTrue(wa.methods.contains("name") && wa.methods.contains("icon"))
        assertEquals(cell(40, 300), wa.box)
        // i Manager: no label at all; the icon fingerprint identifies it (system app, no OCR needed).
        val im = byPkg["com.vivo.imanager"]
        assertNotNull(im)
        assertTrue(im!!.certain)
        assertEquals(listOf("icon"), im.methods)
        assertEquals("i Manager", im.name)
        // YouTube: label only, no screenshot icon signature -> certain by name.
        val yt = byPkg["com.google.android.youtube"]
        assertNotNull(yt)
        assertTrue(yt!!.certain)
        assertEquals(listOf("name"), yt.methods)
        // The noise icon is honestly unknown, not guessed.
        assertEquals(1, r.unknown.size)
        assertEquals(cell(40, 520), r.unknown[0].box)
        assertFalse(r.matches.any { it.box == cell(40, 520) })
        // Non-clickable wallpaper text and the full-screen clickable root are not apps.
        assertFalse(r.matches.any { it.name.contains("Wallpaper", true) })
        assertEquals(3, r.matches.size)
        // Report carries name, package, bounds, certainty and method.
        val text = AppVision.format(r, launcherContext = true, ocrUsed = true, iconIndexSize = 4)
        assertTrue(text.contains("WhatsApp — package com.whatsapp"))
        assertTrue(text.contains("bounds (40,300)-(136,396)"))
        assertTrue(text.contains("certain"))
        assertTrue(text.contains("by name+icon"))
        assertTrue(text.contains("by icon"))
        assertTrue(text.contains("Could not recognize (1)"))
        assertTrue(text.contains("not matched to any installed app"))
        assertTrue(text.contains("no Bangla model in ML Kit"))
    }

    @Test
    fun ocrLabelIsUsedWhenANodeHasNoName() {
        val r = AppVision.recognize(sample(ocr = listOf(AppVision.LabelItem("YouTube", AppVision.Box(360, 398, 456, 426))), seenExtra = mapOf(cell(360, 300) to makeIcon(2))))
        val yt = r.matches.firstOrNull { it.pkg == "com.google.android.youtube" }
        assertNotNull(yt)
        assertTrue(yt!!.certain)
        assertEquals(listOf("name", "icon"), yt.methods)
        assertEquals("YouTube", yt.label)
    }

    @Test
    fun weakIconIsOnlyProbableAndConflictsAreNotCertain() {
        // Label says WhatsApp but the icon is i Manager (both exact): honest "probable", both methods shown.
        val conflict = AppVision.recognize(sample(seenExtra = mapOf(cell(40, 300) to makeIcon(1))))
        val wa = conflict.matches.first { it.box == cell(40, 300) }
        assertFalse("conflicting name and icon must not be certain", wa.certain)
        assertTrue(wa.methods.contains("name") && wa.methods.contains("icon"))

        // A slightly changed icon ("possible, not sure") gives probable, not certain.
        val imBase = makeIcon(1)
        val flip = AppVision.IconSig(imBase.dhash xor 0b1111111111111111L, shifted(imBase, 24).colors) // 16 bits differ
        val score = AppVision.iconScore(flip, imBase)
        assertTrue("expected a mid score, got $score", score in AppVision.ICON_PROBABLE until AppVision.ICON_CERTAIN)
        val r = AppVision.recognize(sample(seenExtra = mapOf(cell(200, 300) to flip)))
        val im = r.matches.first { it.box == cell(200, 300) }
        assertEquals("com.vivo.imanager", im.pkg)
        assertFalse(im.certain)
        assertTrue(im.certainty == "probable")
    }

    @Test
    fun foregroundAppIsIdentifiedByPackage() {
        val r = AppVision.recognize(
            AppVision.Input(
                nodes = emptyList(), ocr = emptyList(),
                installed = listOf(AppVision.InstalledApp("com.whatsapp", "WhatsApp")),
                foregroundPkg = "com.whatsapp", launcherContext = false, screenW = W, screenH = H
            )
        )
        assertNotNull(r.foreground)
        assertEquals("WhatsApp", r.foreground!!.name)
        assertEquals("com.whatsapp", r.foreground!!.pkg)
        assertTrue(r.foreground!!.certain)
        assertEquals(listOf("package"), r.foreground!!.methods)
        val text = AppVision.format(r, launcherContext = false, ocrUsed = false, iconIndexSize = 0)
        assertTrue(text.contains("App in front: WhatsApp (com.whatsapp) — certain — by package"))
    }

    @Test
    fun emptyScreenSaysItCouldNotRecognizeInsteadOfGuessing() {
        val r = AppVision.recognize(
            AppVision.Input(nodes = emptyList(), installed = listOf(AppVision.InstalledApp("com.a", "A")), foregroundPkg = "com.android.launcher3", launcherContext = true, screenW = W, screenH = H)
        )
        assertTrue(r.matches.isEmpty())
        val text = AppVision.format(r, launcherContext = true, ocrUsed = false, iconIndexSize = 0)
        assertTrue(text.contains("Could not recognize any app on this screen"))
        assertTrue(text.contains("Nothing is guessed"))
    }

    @Test
    fun labelScoreHandlesBanglaAndEnglishNames() {
        assertEquals(100, AppVision.labelScore("WhatsApp", "WhatsApp"))
        assertEquals(100, AppVision.labelScore("  whatsapp ", "WhatsApp"))
        assertEquals(96, AppVision.labelScore("Whats App", "WhatsApp"))
        assertTrue(AppVision.labelScore("iManagr", "i Manager") in AppVision.NAME_PROBABLE until AppVision.NAME_CERTAIN)
        assertTrue(AppVision.labelScore("YouTube", "i Manager") < AppVision.NAME_PROBABLE)
        // Bangla label against a Bangla app label.
        assertEquals(100, AppVision.labelScore("হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ"))
        // Junk text never becomes a name match.
        assertEquals(0, AppVision.labelScore("12:30", "Clock"))
        assertEquals(0, AppVision.labelScore("Sponsored", "WhatsApp"))
    }
}
