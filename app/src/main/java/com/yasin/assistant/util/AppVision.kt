package com.yasin.assistant.util

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 1.23.0: pure "eyes" logic for recognizing which apps are shown on the screen (no Android classes,
 * so the unit test runs on a computer). Three ways, like a person looking at a phone:
 *
 * 1. NAME — accessibility node text / contentDescription first; if a node has no name, an on-device
 *    OCR line (from the screenshot) is paired with the nearest icon below it (or beside it).
 * 2. ICON — a small dHash (64-bit gradient fingerprint) plus a 3x4 colour grid of every launcher icon
 *    (indexed from PackageManager, cached) is compared with the icon crop from the screenshot.
 *    Works when there is no name, when the name is in another language, or for system apps like
 *    i Manager / IME that have no useful label.
 * 3. REAL APP vs WALLPAPER — only clickable/launchable icon-sized cells are kept (launcher grid cells
 *    or an app's own clickable icons). Wallpaper text, watermarks, ads and widget pictures are
 *    rejected by size/aspect/clickability/alignment and by watermark/ad label filters.
 *
 * Honest output: an icon that matches nothing is listed under "Could not recognize"; no guessed names.
 */
object AppVision {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val area: Long get() = width.toLong().coerceAtLeast(0) * height.toLong().coerceAtLeast(0)

        fun iou(o: Box): Double {
            val l = maxOf(left, o.left); val t = maxOf(top, o.top)
            val r = minOf(right, o.right); val b = minOf(bottom, o.bottom)
            val iw = (r - l).coerceAtLeast(0).toLong(); val ih = (b - t).coerceAtLeast(0).toLong()
            val inter = iw * ih
            val uni = area + o.area - inter
            return if (uni <= 0) 0.0 else inter.toDouble() / uni.toDouble()
        }
    }

    /** One accessibility node snapshot. [clickable] is true when the node or its nearest clickable parent is clickable. */
    data class NodeItem(
        val text: String,
        val desc: String,
        val box: Box,
        val clickable: Boolean,
        val pkg: String = "",
        val cls: String = ""
    )

    data class LabelItem(val text: String, val box: Box)

    data class InstalledApp(val pkg: String, val label: String)

    /** 64-bit dHash + 3x4 colour grid (12 packed 0xRRGGBB cells). */
    data class IconSig(val dhash: Long, val colors: IntArray) {
        override fun equals(other: Any?): Boolean =
            other is IconSig && other.dhash == dhash && other.colors.contentEquals(colors)
        override fun hashCode(): Int = dhash.hashCode() * 31 + colors.contentHashCode()
    }

    data class Match(
        val name: String,
        val pkg: String,
        val box: Box,
        val certain: Boolean,
        val methods: List<String>,
        val score: Int,
        val label: String = ""
    ) {
        val certainty: String get() = if (certain) "certain" else "probable"
    }

    data class Unknown(val label: String, val box: Box)

    data class Result(
        val matches: List<Match>,
        val unknown: List<Unknown>,
        val foreground: Match? = null,
        val notes: List<String> = emptyList()
    )

    data class Input(
        val nodes: List<NodeItem>,
        val ocr: List<LabelItem> = emptyList(),
        val installed: List<InstalledApp>,
        val iconRefs: Map<String, IconSig> = emptyMap(),
        val seen: Map<Box, IconSig> = emptyMap(),
        val foregroundPkg: String = "",
        val launcherContext: Boolean = false,
        val launcherPackages: Set<String> = emptySet(),
        val systemPackages: Set<String> = setOf("com.android.systemui"),
        val screenW: Int,
        val screenH: Int
    )

    // ---------- thresholds ----------
    const val NAME_CERTAIN = 96
    const val NAME_PROBABLE = 80
    const val ICON_CERTAIN = 80
    const val ICON_PROBABLE = 66

    private const val HASH_SIM_WEIGHT = 70.0
    private const val COLOR_SIM_WEIGHT = 30.0

    // ---------- text helpers ----------

    fun norm(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s.trim().lowercase()) {
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF') continue
            sb.append(if (c.isWhitespace()) ' ' else c)
        }
        return sb.toString().trim().replace(Regex(" +"), " ")
    }

    private fun alnum(s: String): String = norm(s).filter { it.isLetterOrDigit() }

    private fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Name score 0..100 between a read label and an installed app label (exact > same letters > prefix > close). */
    fun labelScore(read: String, appLabel: String): Int {
        val a = norm(read)
        val b = norm(appLabel)
        if (a.isEmpty() || b.isEmpty()) return 0
        if (isJunkLabel(a)) return 0
        if (a == b) return 100
        val la = alnum(a)
        val lb = alnum(b)
        if (la.isEmpty() || lb.isEmpty()) return 0
        if (la == lb) return 96
        val minLen = minOf(la.length, lb.length)
        val maxLen = maxOf(la.length, lb.length)
        if (minLen >= 3 && (la.startsWith(lb) || lb.startsWith(la)) && minLen.toDouble() / maxLen >= 0.6) return 88
        val sim = 1.0 - distance(la, lb).toDouble() / maxLen.toDouble()
        return if (sim >= 0.80) (sim * 94.0).roundToInt().coerceAtMost(94) else 0
    }

    private val WATERMARK_WORDS = listOf(
        "watermark", "shot on", "powered by", "all rights reserved", "©", "(c) ", "sample", "preview only",
        "advertisement", "sponsored", "promoted", "download now", "install now", "watch now", "click here",
        "বিজ্ঞাপন", "স্পনসর", "ডাউনলোড করুন"
    )
    private val CLOCK_RX = Regex("^\\d{1,2}[:.]\\d{2}(\\s*(am|pm|এএম|পিএম))?$")
    private val DATE_RX = Regex("^\\d{1,2}[/\\-.]\\d{1,2}([/\\-.]\\d{2,4})?$")
    private val URL_RX = Regex("(https?://|www\\.|\\.com\\b|\\.net\\b)")

    /** Text that is never an app name: timestamps, watermarks, ad slogans, URLs, long sentences. */
    fun isJunkLabel(raw: String): Boolean {
        val n = norm(raw)
        if (n.isEmpty()) return true
        if (n.length > 42) return true
        if (CLOCK_RX.matches(n) || DATE_RX.matches(n)) return true
        if (n.all { it.isDigit() || it in " :.-/%" }) return true
        if (URL_RX.containsMatchIn(n)) return true
        for (w in WATERMARK_WORDS) if (n.contains(w)) return true
        // Ad badge labels.
        if (n == "ad" || n == "ads" || n == "sponsored" || n == "promo" || n == "বিজ্ঞাপন") return true
        return false
    }

    // ---------- icon fingerprint (dHash + colour grid) ----------

    /**
     * 64-bit dHash from a 9x8 grey grid (row-major, 72 values): one bit per horizontal neighbour pair.
     * Two pictures of the same icon get close hashes (small Hamming distance); different icons do not.
     */
    fun dhashFromGray(gray: IntArray): Long {
        require(gray.size >= 72) { "gray grid must be 9x8" }
        var bits = 0L
        var bit = 0
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val left = gray[r * 9 + c]
                val right = gray[r * 9 + c + 1]
                if (left > right) bits = bits or (1L shl bit)
                bit++
            }
        }
        return bits
    }

    /** Average luminance (0..255) of each cell of a 9x8 grid from an ARGB pixel array of w x h. */
    fun grayGrid9x8(w: Int, h: Int, argb: IntArray): IntArray {
        val out = IntArray(72)
        if (w <= 0 || h <= 0 || argb.size < w * h) return out
        for (r in 0 until 8) {
            val y0 = r * h / 8
            val y1 = maxOf(y0 + 1, (r + 1) * h / 8)
            for (c in 0 until 9) {
                val x0 = c * w / 9
                val x1 = maxOf(x0 + 1, (c + 1) * w / 9)
                var sum = 0.0
                var n = 0
                for (y in y0 until minOf(y1, h)) {
                    for (x in x0 until minOf(x1, w)) {
                        val p = argb[y * w + x]
                        val rr = (p shr 16) and 0xff
                        val gg = (p shr 8) and 0xff
                        val bb = p and 0xff
                        sum += 0.299 * rr + 0.587 * gg + 0.114 * bb
                        n++
                    }
                }
                out[r * 9 + c] = if (n > 0) (sum / n).roundToInt().coerceIn(0, 255) else 0
            }
        }
        return out
    }

    /** 3x4 colour grid (12 packed RGB cells) from an ARGB pixel array of w x h. */
    fun colorGrid3x4(w: Int, h: Int, argb: IntArray): IntArray {
        val out = IntArray(12)
        if (w <= 0 || h <= 0 || argb.size < w * h) return out
        for (r in 0 until 4) {
            val y0 = r * h / 4
            val y1 = maxOf(y0 + 1, (r + 1) * h / 4)
            for (c in 0 until 3) {
                val x0 = c * w / 3
                val x1 = maxOf(x0 + 1, (c + 1) * w / 3)
                var sr = 0L; var sg = 0L; var sb = 0L; var n = 0
                for (y in y0 until minOf(y1, h)) {
                    for (x in x0 until minOf(x1, w)) {
                        val p = argb[y * w + x]
                        sr += (p shr 16) and 0xff
                        sg += (p shr 8) and 0xff
                        sb += p and 0xff
                        n++
                    }
                }
                if (n > 0) {
                    val rr = (sr / n).toInt().coerceIn(0, 255)
                    val gg = (sg / n).toInt().coerceIn(0, 255)
                    val bb = (sb / n).toInt().coerceIn(0, 255)
                    out[r * 3 + c] = (rr shl 16) or (gg shl 8) or bb
                }
            }
        }
        return out
    }

    fun iconSig(w: Int, h: Int, argb: IntArray): IconSig =
        IconSig(dhashFromGray(grayGrid9x8(w, h, argb)), colorGrid3x4(w, h, argb))

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Average per-channel difference between two 12-cell colour grids (0..255). */
    fun colorDistance(a: IntArray, b: IntArray): Double {
        val n = minOf(a.size, b.size, 12)
        if (n == 0) return 255.0
        var sum = 0.0
        for (i in 0 until n) {
            val pa = a[i]; val pb = b[i]
            val dr = abs(((pa shr 16) and 0xff) - ((pb shr 16) and 0xff))
            val dg = abs(((pa shr 8) and 0xff) - ((pb shr 8) and 0xff))
            val db = abs((pa and 0xff) - (pb and 0xff))
            sum += (dr + dg + db) / 3.0
        }
        return sum / n
    }

    /** Icon similarity 0..100: 70% dHash closeness + 30% colour closeness. Same icon => 100. */
    fun iconScore(seen: IconSig, ref: IconSig): Int {
        val h = hamming(seen.dhash, ref.dhash)
        val hashSim = (64 - h).coerceAtLeast(0).toDouble() / 64.0 // 0..1
        val cd = colorDistance(seen.colors, ref.colors)
        val colorSim = (1.0 - cd / 128.0).coerceIn(0.0, 1.0)
        return (hashSim * HASH_SIM_WEIGHT + colorSim * COLOR_SIM_WEIGHT).roundToInt().coerceIn(0, 100)
    }

    // ---------- icon cell filters ----------

    /**
     * True when a box can be an app icon cell: not full screen (wallpaper/picture), not a wide banner,
     * not a multi-line widget, near-square, and inside the icon-size range for this screen.
     */
    fun isAppIconBox(box: Box, screenW: Int, screenH: Int): Boolean {
        if (screenW <= 0 || screenH <= 0) return false
        if (box.width <= 0 || box.height <= 0) return false
        val wf = box.width.toDouble() / screenW
        val hf = box.height.toDouble() / screenH
        if (wf < 0.055 || wf > 0.26) return false
        if (hf < 0.030 || hf > 0.24) return false
        val aspect = box.width.toDouble() / box.height.toDouble()
        if (aspect < 0.60 || aspect > 1.55) return false
        // Status bar strip at the very top is never an app icon cell.
        if (box.bottom < screenH * 0.035) return false
        return true
    }

    /** Square part of a cell (top part when the cell also contains the label below the icon). */
    fun iconSquare(box: Box): Box {
        return if (box.height > box.width * 1.12) Box(box.left, box.top, box.right, box.top + box.width) else box
    }

    // ---------- label <-> icon pairing ----------

    /**
     * Pair each read label (accessibility text box or OCR line) with the nearest icon cell.
     * A launcher label sits below its icon (or beside it in landscape). Watermark/junk labels are
     * never paired. Greedy by cost: the closest pairs are assigned first; one label -> one icon.
     * Returns icon index -> label text.
     */
    fun pairLabels(icons: List<Box>, labels: List<LabelItem>): Map<Int, String> {
        data class Pair(val icon: Int, val label: Int, val cost: Double)
        val pairs = ArrayList<Pair>()
        for ((li, lab) in labels.withIndex()) {
            if (isJunkLabel(lab.text)) continue
            for ((ii, ic) in icons.withIndex()) {
                val iw = ic.width.toDouble().coerceAtLeast(1.0)
                val ih = ic.height.toDouble().coerceAtLeast(1.0)
                val dx = abs(lab.box.centerX - ic.centerX).toDouble()
                val dyBelow = (lab.box.top - ic.bottom).toDouble()
                if (dyBelow >= -ih * 0.25 && dyBelow <= ih * 1.25 && dx <= iw * 0.85) {
                    pairs.add(Pair(ii, li, dyBelow.coerceAtLeast(0.0) + dx * 2.0))
                    continue
                }
                // Beside the icon (right side), vertically centred.
                val dy = abs(lab.box.centerY - ic.centerY).toDouble()
                val dxRight = (lab.box.left - ic.right).toDouble()
                if (dxRight >= -iw * 0.10 && dxRight <= iw * 1.30 && dy <= ih * 0.45) {
                    pairs.add(Pair(ii, li, 50.0 + dxRight.coerceAtLeast(0.0) + dy * 2.0))
                }
            }
        }
        pairs.sortBy { it.cost }
        val out = HashMap<Int, String>()
        val usedLabels = HashSet<Int>()
        for (p in pairs) {
            if (out.containsKey(p.icon) || usedLabels.contains(p.label)) continue
            out[p.icon] = labels[p.label].text.trim()
            usedLabels.add(p.label)
        }
        return out
    }

    /** True when a box lines up with at least one other box in a row or column (launcher grid cell). */
    fun gridAligned(boxes: List<Box>): Set<Box> {
        val out = HashSet<Box>()
        for (a in boxes) {
            for (b in boxes) {
                if (a === b) continue
                val row = abs(a.centerY - b.centerY) <= maxOf(a.height, b.height) * 0.35
                val col = abs(a.centerX - b.centerX) <= maxOf(a.width, b.width) * 0.35
                if (row || col) { out.add(a); break }
            }
        }
        return out
    }

    // ---------- recognition ----------

    private fun dedup(cands: List<Pair<Box, NodeItem>>): List<Pair<Box, NodeItem>> {
        val out = ArrayList<Pair<Box, NodeItem>>()
        for (c in cands.sortedByDescending { it.first.area }) {
            if (out.any { it.first.iou(c.first) > 0.6 }) continue
            out.add(c)
        }
        return out.sortedWith(compareBy({ it.first.top / 20 }, { it.first.left }))
    }

    private fun bestName(label: String, installed: List<InstalledApp>): Pair<InstalledApp, Int>? {
        var best: InstalledApp? = null
        var bestScore = 0
        var second = 0
        for (app in installed) {
            val s = labelScore(label, app.label)
            if (s > bestScore) {
                second = bestScore
                bestScore = s
                best = app
            } else if (s > second) {
                second = s
            }
        }
        if (best == null || bestScore < NAME_PROBABLE) return null
        // Two apps with almost the same score is not a sure name match.
        val ambiguous = bestScore < NAME_CERTAIN && second >= NAME_PROBABLE
        if (ambiguous) return best to minOf(bestScore, NAME_PROBABLE - 1 + 10).coerceAtMost(bestScore)
        return best to bestScore
    }

    private fun bestIcon(seen: IconSig, refs: Map<String, IconSig>, installedByPkg: Map<String, InstalledApp>): Pair<InstalledApp, Int>? {
        var bestPkg: String? = null
        var bestScore = 0
        for ((pkg, sig) in refs) {
            if (!installedByPkg.containsKey(pkg)) continue
            val s = iconScore(seen, sig)
            if (s > bestScore) { bestScore = s; bestPkg = pkg }
        }
        val app = bestPkg?.let { installedByPkg[it] } ?: return null
        if (bestScore < ICON_PROBABLE) return null
        return app to bestScore
    }

    /** Recognize the apps on a screen snapshot. Pure: all device reads are passed in [input]. */
    fun recognize(input: Input): Result {
        val installedByPkg = input.installed.associateBy { it.pkg }
        val notes = ArrayList<String>()

        // Foreground app (the app whose window is in front), identified by package.
        val fgPkg = input.foregroundPkg.trim()
        val foreground: Match? = if (
            fgPkg.isNotEmpty() && !input.launcherPackages.contains(fgPkg) && !input.systemPackages.contains(fgPkg) &&
            fgPkg.lowercase().let { !it.contains("launcher") && !it.contains("systemui") }
        ) {
            installedByPkg[fgPkg]?.let { app ->
                Match(app.label, app.pkg, Box(0, 0, input.screenW, input.screenH), true, listOf("package"), 100)
            }
        } else null
        if (fgPkg.isNotEmpty() && foreground == null && !input.launcherContext) notes.add("foreground_pkg=$fgPkg (not in installed list)")

        // Clickable icon-sized cells only.
        val rawCands = ArrayList<Pair<Box, NodeItem>>()
        for (n in input.nodes) {
            if (!n.clickable) continue
            if (input.systemPackages.contains(n.pkg)) continue
            val b = n.box
            if (!isAppIconBox(b, input.screenW, input.screenH)) continue
            if (isJunkLabel(n.text) && isJunkLabel(n.desc)) {
                // no readable name: keep, but it must be proven below (grid alignment or icon match)
            }
            rawCands.add(b to n)
        }
        val cands = dedup(rawCands)
        val boxes = cands.map { it.first }

        // Labels from accessibility text nodes (single line) + OCR lines.
        val labels = ArrayList<LabelItem>()
        for (n in input.nodes) {
            if (n.box.height > input.screenH * 0.085) continue // multi-line block, not an icon label
            val t = n.text.trim().ifEmpty { n.desc.trim() }
            if (t.isEmpty()) continue
            val first = t.lineSequence().firstOrNull()?.trim().orEmpty()
            if (isJunkLabel(first)) continue
            labels.add(LabelItem(first, n.box))
        }
        for (o in input.ocr) {
            val t = o.text.lineSequence().firstOrNull()?.trim().orEmpty()
            if (isJunkLabel(t)) continue
            labels.add(LabelItem(t, o.box))
        }
        val paired = pairLabels(boxes, labels)
        val aligned = if (input.launcherContext) gridAligned(boxes) else emptySet()

        val matches = ArrayList<Match>()
        val unknown = ArrayList<Unknown>()
        for ((idx, cand) in cands.withIndex()) {
            val (box, node) = cand
            if (foreground != null && !input.launcherContext && node.pkg == foreground.pkg) {
                // Icons that belong to the foreground app itself (avatars, buttons) are not other apps.
                continue
            }
            val direct = listOf(node.text, node.desc).map { it.lineSequence().firstOrNull()?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() && !isJunkLabel(it) }.orEmpty()
            val label = direct.ifEmpty { paired[idx].orEmpty() }
            val nameHit = if (label.isNotEmpty()) bestName(label, input.installed) else null
            val seen = input.seen[box] ?: input.seen[iconSquare(box)]
            val iconHit = if (seen != null) bestIcon(seen, input.iconRefs, installedByPkg) else null

            val nameOk = nameHit != null && nameHit.second >= NAME_PROBABLE
            val iconOk = iconHit != null && iconHit.second >= ICON_PROBABLE

            if (!nameOk && !iconOk) {
                val hasProof = label.isNotEmpty() || (input.launcherContext && aligned.contains(box))
                if (hasProof) {
                    unknown.add(Unknown(label, box))
                } else {
                    // No name, no icon match, not aligned in a grid: wallpaper picture / widget / ad.
                    notes.add("ignored_non_icon_or_unproven box=${box.left},${box.top},${box.right},${box.bottom}")
                }
                continue
            }

            val methods = ArrayList<String>()
            var certain: Boolean
            var chosen: InstalledApp
            var score: Int
            if (nameOk && iconOk) {
                methods.add("name"); methods.add("icon")
                val nApp = nameHit!!.first; val nScore = nameHit.second
                val iApp = iconHit!!.first; val iScore = iconHit.second
                val nCertain = nScore >= NAME_CERTAIN
                val iCertain = iScore >= ICON_CERTAIN
                if (nApp.pkg == iApp.pkg) {
                    chosen = nApp
                    certain = nCertain || iCertain
                    score = maxOf(nScore, iScore)
                } else if (nCertain && !iCertain) {
                    chosen = nApp; certain = true; score = nScore
                } else if (iCertain && !nCertain) {
                    chosen = iApp; certain = true; score = iScore
                } else {
                    // Conflict between name and icon, or both weak: honest "probable".
                    chosen = if (nScore >= iScore) nApp else iApp
                    certain = false
                    score = maxOf(nScore, iScore)
                }
            } else if (nameOk) {
                methods.add("name")
                chosen = nameHit!!.first
                certain = nameHit.second >= NAME_CERTAIN
                score = nameHit.second
            } else {
                methods.add("icon")
                chosen = iconHit!!.first
                certain = iconHit.second >= ICON_CERTAIN
                score = iconHit.second
            }
            matches.add(Match(chosen.label, chosen.pkg, box, certain, methods, score, label))
        }
        return Result(matches, unknown, foreground, notes)
    }

    /** Honest plain-text report for the tool result: name, package, bounds, certain/probable, how it was found. */
    fun format(result: Result, launcherContext: Boolean, ocrUsed: Boolean, iconIndexSize: Int): String {
        val sb = StringBuilder()
        val fg = result.foreground
        val where = if (launcherContext) "home / app drawer / launcher" else "app screen"
        if (fg != null) {
            sb.append("App in front: ").append(fg.name).append(" (").append(fg.pkg).append(") — certain — by package\n")
        }
        sb.append("Apps recognized on screen (").append(where).append("): ").append(result.matches.size).append("\n")
        result.matches.forEachIndexed { i, m ->
            sb.append(i + 1).append(". ").append(m.name)
                .append(" — package ").append(m.pkg)
                .append(" — bounds (").append(m.box.left).append(",").append(m.box.top).append(")-(").append(m.box.right).append(",").append(m.box.bottom).append(")")
                .append(" — ").append(m.certainty)
                .append(" — by ").append(m.methods.joinToString("+"))
                .append(" (score ").append(m.score).append(")")
            if (m.label.isNotEmpty() && norm(m.label) != norm(m.name)) sb.append(", read label: \"").append(m.label).append("\"")
            sb.append("\n")
        }
        if (result.unknown.isNotEmpty()) {
            sb.append("Could not recognize (").append(result.unknown.size).append("):\n")
            for (u in result.unknown) {
                sb.append("- icon at bounds (").append(u.box.left).append(",").append(u.box.top).append(")-(")
                    .append(u.box.right).append(",").append(u.box.bottom).append(")")
                    .append(if (u.label.isNotEmpty()) " label \"" + u.label + "\"" else " no readable label")
                    .append(" — not matched to any installed app\n")
            }
        }
        if (result.matches.isEmpty() && result.unknown.isEmpty() && fg == null) {
            sb.append("Could not recognize any app on this screen. Nothing is guessed.\n")
        }
        sb.append("Methods: name = accessibility text or OCR label matched an installed app; icon = launcher icon fingerprint (dHash + colour); package = app window in front. Icon index: ").append(iconIndexSize).append(" apps. OCR: ").append(if (ocrUsed) "on-device ML Kit (Latin script; no Bangla model in ML Kit)" else "not used").append(".")
        return sb.toString()
    }
}
