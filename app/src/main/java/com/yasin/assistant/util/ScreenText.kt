package com.yasin.assistant.util

/**
 * 1.19.3: pure screen-reading rules.
 * Picks the real app window (never the notification shade, quick settings or status bar) and builds a
 * full text dump that never silently drops text: if a cap is hit, the note says so.
 */
object ScreenText {

    /** AccessibilityWindowInfo.TYPE_APPLICATION */
    const val TYPE_APPLICATION = 1

    data class Window(
        val packageName: String,
        val type: Int,
        val isActive: Boolean,
        val isFocused: Boolean,
        val layer: Int
    )

    /** 1.27.0: result of one screen read: text, the route that worked, and the real error text of failed routes. */
    data class ReadResult(val text: String, val method: String, val error: String)

    private val SYSTEM_UI = setOf(
        "com.android.systemui", "com.android.systemui.recents", "com.android.systemui.shade",
        "com.android.systemui.qs", "com.android.systemui.statusbar"
    )

    /** True for the status bar, notification shade, quick settings and other System UI windows. */
    fun isSystemWindow(packageName: String): Boolean {
        val p = packageName.trim().lowercase()
        if (p.isEmpty()) return false
        return p in SYSTEM_UI || p.endsWith(".systemui") || p.contains("systemui")
    }

    /**
     * Index of the best APPLICATION window to read, or -1 when only system windows exist.
     * Active/focused app windows win, then the highest layer.
     */
    fun pickAppWindow(windows: List<Window>, excludePackage: String = ""): Int {
        val all = windows.withIndex().filter { it.value.type == TYPE_APPLICATION && !isSystemWindow(it.value.packageName) }
        if (all.isEmpty()) return -1
        // 1.27.0: an overlay window of our own app (edge glow / bubble) must never hide the real
        // app screen. Prefer another app window; keep our own only when nothing else exists.
        val ex = excludePackage.trim().lowercase()
        val own = all.filter { ex.isNotEmpty() && it.value.packageName.trim().lowercase() == ex }
        val cands = all.filterNot { ex.isNotEmpty() && it.value.packageName.trim().lowercase() == ex }
        val sorted = cands.sortedWith(
            compareByDescending<IndexedValue<Window>> { it.value.isActive && it.value.isFocused }
                .thenByDescending { it.value.isActive || it.value.isFocused }
                .thenByDescending { it.value.layer }
        )
        if (sorted.isNotEmpty()) return sorted.first().index
        return own.firstOrNull()?.index ?: -1
    }

    /** True when a read string has real readable content (at least one letter or digit). */
    fun isUsable(text: String): Boolean = text.any { it.isLetterOrDigit() }

    /**
     * 1.27.0: join accessibility lines and on-device OCR lines without dropping the header/title.
     * Accessibility lines come first (top to bottom, they keep Bangla and English). OCR lines are
     * added only when the same text (ignoring case/spaces) is not already present.
     */
    fun merge(ax: List<String>, ocr: List<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        fun key(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
        for (raw in ax + ocr) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val k = key(line)
            if (k.isNotEmpty() && seen.add(k)) out.add(line)
        }
        return out
    }

    /**
     * Join screen lines top to bottom. Blank lines and consecutive duplicates are skipped.
     * If the character cap or node cap is hit, an explicit note line is added (never silent).
     */
    fun build(lines: List<String>, charCap: Int = 20000, nodeCapHit: Boolean = false): String {
        val sb = StringBuilder()
        var cut = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (sb.isNotEmpty() && sb.endsWith("$line\n")) continue
            if (sb.length + line.length + 1 > charCap) { cut = true; break }
            sb.append(line).append('\n')
        }
        if (nodeCapHit) sb.append("[screen read hit the node limit; some nodes may be missing]\n")
        if (cut) sb.append("[screen read stopped at $charCap characters; more text is on screen]\n")
        return sb.toString().trim()
    }

    /** 1.27.0: honest failure text that names every route tried and its real error. */
    fun failure(result: ReadResult): String {
        val tried = if (result.error.isBlank()) "accessibility nodes, screenshot OCR" else result.error
        return "Error: the screen text could not be read from any route. Real errors: $tried"
    }
}
