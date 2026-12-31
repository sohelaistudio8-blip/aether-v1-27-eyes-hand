package com.yasin.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.pm.ServiceInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.yasin.assistant.util.NodeFinder

/**
 * Reads the screen and performs taps, text input and gestures for Yasin.
 *
 * 1.19.7: removed startForeground() from onCreate (a manifest specialUse foreground type on an
 * accessibility service can be refused and was swallowed silently; on the Vivo Y03t the service
 * stayed CONNECTING with instance=null). All lifecycle events and failures are now logged under
 * AETHER_ACC instead of being swallowed.
 */
class AssistantAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AETHER_ACC"

        @Volatile
        var instance: AssistantAccessibilityService? = null
            private set
        /** 1.15: hard caps so a huge screen can never crash or freeze the service. 1.19.3: 3000 nodes for chat lists. */
        private const val MAX_NODES = 3000
        private const val MAX_DEPTH = 80
    }

    /** 1.19.7: single volatile cache holder so nodes and timestamp are never read from different updates. */
    private data class NodeCache(val nodes: List<AccessibilityNodeInfo>, val at: Long)
    @Volatile private var cache: NodeCache = NodeCache(emptyList(), 0L)

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate: accessibility service created")
        // Do NOT publish instance here: onCreate != connected. Publishing early made
        // readiness checks false-positive (enabled=true, connected=false).
    }

    override fun onServiceConnected() {
        Log.i(TAG, "onServiceConnected: attaching accessibility service instance")
        try {
            super.onServiceConnected()
            instance = this
            invalidate()
            Log.i(TAG, "onServiceConnected: ready, instance attached")
        } catch (e: Throwable) {
            Log.w(TAG, "onServiceConnected failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        // 1.19.11: keep the instance flag truthful and ask the system to call onRebind.
        Log.i(TAG, "onUnbind: accessibility service unbound, waiting for rebind")
        if (instance === this) instance = null
        return true
    }

    /** 1.19.6: re-attach the instance when the system rebinds the enabled service. */
    override fun onRebind(intent: android.content.Intent?) {
        Log.i(TAG, "onRebind: re-attaching accessibility service")
        instance = this
        invalidate()
        super.onRebind(intent)
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy: accessibility service destroyed")
        if (instance === this) instance = null
        cache = NodeCache(emptyList(), 0L)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Keep this callback tiny and guarded: it runs on the main thread for every window change.
        try {
            // 1.19.11: an event proves the service is alive. Heal a lost instance flag at once
            // so "connected=false" is never reported while the service really runs.
            if (instance == null) {
                instance = this
                Log.i(TAG, "onAccessibilityEvent: instance was null, re-attached")
            }
            invalidate()
        } catch (e: Throwable) {
        }
    }

    override fun onInterrupt() {}

    private fun invalidate() {
        cache = NodeCache(emptyList(), 0L)
    }

    private fun safeRoot(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (e: Throwable) {
        Log.w(TAG, "rootInActiveWindow failed: ${e.javaClass.simpleName}")
        null
    }

    private fun safeNodes(limit: Int = MAX_NODES): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(128)
        try {
            val root = safeRoot() ?: return out
            walkCapped(root, out, 0, limit) {}
        } catch (e: Throwable) {
            Log.w(TAG, "safeNodes partial: ${e.javaClass.simpleName}")
        }
        return out
    }

    /** 1.19.3: the real application window, never the status bar, notification shade or quick settings. */
    private fun appWindowRoot(): AccessibilityNodeInfo? {
        return try {
            val list = windows
            val infos = ArrayList<com.yasin.assistant.util.ScreenText.Window>()
            val roots = ArrayList<AccessibilityNodeInfo?>()
            for (w in list) {
                var root: AccessibilityNodeInfo? = null
                try { root = w.root } catch (e: Throwable) {}
                val pkg = try { root?.packageName?.toString().orEmpty() } catch (e: Throwable) { "" }
                infos.add(
                    com.yasin.assistant.util.ScreenText.Window(
                        packageName = pkg,
                        type = try { w.type } catch (e: Throwable) { 0 },
                        isActive = try { w.isActive } catch (e: Throwable) { false },
                        isFocused = try { w.isFocused } catch (e: Throwable) { false },
                        layer = try { w.layer } catch (e: Throwable) { 0 }
                    )
                )
                roots.add(root)
            }
            // 1.27.0: ignore our own overlay windows (English status banner) so they never hide the app.
            val idx = com.yasin.assistant.util.ScreenText.pickAppWindow(infos, packageName)
            if (idx >= 0) roots.getOrNull(idx) else null
        } catch (e: Throwable) { null }
    }

    /** 1.19.3: fresh full walk of the app window. Returns the nodes and whether the node cap was hit. */
    private fun walkAppWindow(limit: Int = MAX_NODES): Pair<List<AccessibilityNodeInfo>, Boolean> {
        val out = ArrayList<AccessibilityNodeInfo>(256)
        var capped = false
        try {
            var root = appWindowRoot()
            if (root == null) {
                // Some phones hide the window list: use the active root only when it is an app window.
                val r = safeRoot()
                val pkg = try { r?.packageName?.toString().orEmpty() } catch (e: Throwable) { "" }
                if (r != null && !com.yasin.assistant.util.ScreenText.isSystemWindow(pkg)) root = r
            }
            if (root == null) return out to false
            walkCapped(root, out, 0, limit) { capped = true }
        } catch (e: Throwable) {}
        return out to capped
    }

    private fun walkCapped(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int, limit: Int, onCap: () -> Unit) {
        if (node == null) return
        if (depth > MAX_DEPTH) return
        if (out.size >= limit) { onCap(); return }
        try {
            out.add(node)
            val n = node.childCount
            for (i in 0 until n) {
                if (out.size >= limit) { onCap(); break }
                val child = try { node.getChild(i) } catch (e: Throwable) { null }
                walkCapped(child, out, depth + 1, limit, onCap)
            }
        } catch (e: Throwable) {
            // skip a broken branch
        }
    }

    /** 1.23.0: fresh snapshot of the app window nodes for the "eyes" (app recognition). */
    fun appNodesSnapshot(): List<AccessibilityNodeInfo> {
        return try {
            invalidate()
            walkAppWindow().first
        } catch (e: Throwable) {
            emptyList()
        }
    }

    /**
     * Eyes snapshot: structured elements (text/desc/id/bounds/flags) from the picked
     * app window, with a generation timestamp so stale snapshots can be rejected.
     */
    fun snapshot(): com.yasin.assistant.util.ScreenSnapshot.Snapshot {
        val (nodes, capped) = walkAppWindow()
        val elements = ArrayList<com.yasin.assistant.util.ScreenSnapshot.Element>(nodes.size)
        nodes.forEachIndexed { i, n ->
            try {
                val r = Rect(); n.getBoundsInScreen(r)
                elements.add(com.yasin.assistant.util.ScreenSnapshot.Element(
                    index = i,
                    text = n.text?.toString()?.trim().orEmpty(),
                    desc = n.contentDescription?.toString()?.trim().orEmpty(),
                    hint = if (Build.VERSION.SDK_INT >= 26) n.hintText?.toString()?.trim().orEmpty() else "",
                    viewId = n.viewIdResourceName.orEmpty(),
                    className = n.className?.toString().orEmpty(),
                    left = r.left, top = r.top, right = r.right, bottom = r.bottom,
                    clickable = n.isClickable, editable = n.isEditable,
                    visible = n.isVisibleToUser, enabled = n.isEnabled,
                    focused = n.isFocused, selected = n.isSelected,
                    checked = n.isChecked, scrollable = n.isScrollable,
                    password = n.isPassword
                ))
            } catch (e: Throwable) { /* skip stale node */ }
        }
        return com.yasin.assistant.util.ScreenSnapshot.Snapshot(
            atMs = SystemClock.uptimeMillis(), packageName = currentPackage(),
            capped = capped, elements = elements
        )
    }

    fun currentPackage(): String = try { safeRoot()?.packageName?.toString() ?: "" } catch (e: Throwable) { "" }

    /** 1.18: top of the on-screen keyboard in screen pixels, or 0 when no IME window is visible. */
    fun imeTop(): Int {
        return try {
            for (w in windows) {
                try {
                    if (w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        val r = Rect()
                        w.getBoundsInScreen(r)
                        if (r.top > 0 && r.height() > 0) return r.top
                    }
                } catch (e: Throwable) {}
            }
            0
        } catch (e: Throwable) { 0 }
    }

    /** 1.18: long press for paste menus. */
    fun longClick(node: AccessibilityNodeInfo): Boolean {
        return try { node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) } catch (e: Throwable) { false }
    }

    /** 1.16 self-diagnosis facts: root readable, node count, clickable node count (fresh tree). */
    fun rootStats(): Triple<Boolean, Int, Int> {
        return try {
            val root = safeRoot() ?: return Triple(false, 0, 0)
            val nodes = safeNodes()
            val clickable = nodes.count { n -> try { n.isClickable && n.isVisibleToUser } catch (e: Throwable) { false } }
            Triple(true, nodes.size, clickable)
        } catch (e: Throwable) {
            Triple(false, 0, 0)
        }
    }

    /** Cached tree (max 220 ms old) so repeated lookups are fast instead of re-walking the screen. */
    fun allNodes(): List<AccessibilityNodeInfo> {
        val now = SystemClock.uptimeMillis()
        val c = cache
        if (c.nodes.isNotEmpty() && now - c.at < 220) return c.nodes
        val fresh = safeNodes()
        cache = NodeCache(fresh, now)
        return fresh
    }

    fun refresh() {
        val fresh = safeNodes()
        cache = NodeCache(fresh, SystemClock.uptimeMillis())
    }

    /**
     * 1.19.3: full, fresh screen read of the real app window. Walks the complete tree (including
     * RecyclerView rows and off-screen attached children), retries for up to ~2 s when the tree is
     * empty, prefers the app window over system windows, and never truncates silently.
     */
    fun readScreen(): String {
        if (com.yasin.assistant.util.RunControl.isStopped()) return ""
        return readScreenResult().text
    }

    /** 1.27.0: fresh screen read with an honest result: accessibility nodes first, then on-device OCR. */
    fun readScreenResult(): com.yasin.assistant.util.ScreenText.ReadResult {
        val end = SystemClock.uptimeMillis() + 2000
        var tries = 0
        var nodesSeen = 0
        var linesSeen = 0
        var cappedSeen = false
        while (true) {
            // 1.20.7: Stop cancels reading; a blank page returns after ~2 s, never hangs.
            if (com.yasin.assistant.util.RunControl.isStopped()) {
                return com.yasin.assistant.util.ScreenText.ReadResult("", "stopped", "run stopped by user")
            }
            tries++
            invalidate()
            val (nodes, capped) = walkAppWindow()
            nodesSeen = nodes.size
            cappedSeen = capped
            if (nodes.isNotEmpty()) {
                val lines = ArrayList<String>(nodes.size)
                for (n in nodes) {
                    try {
                        val t = n.text?.toString()?.trim().orEmpty()
                        val d = n.contentDescription?.toString()?.trim().orEmpty()
                        when {
                            t.isNotEmpty() && d.isNotEmpty() && t != d -> lines.add("$t [$d]")
                            t.isNotEmpty() -> lines.add(t)
                            d.isNotEmpty() -> lines.add(d)
                        }
                    } catch (e: Throwable) {
                        // skip a stale node
                    }
                }
                linesSeen = lines.size
                val text = com.yasin.assistant.util.ScreenText.build(lines, 20000, capped)
                if (com.yasin.assistant.util.ScreenText.isUsable(text)) {
                    return com.yasin.assistant.util.ScreenText.ReadResult(
                        text, "accessibility",
                        "accessibility nodes=$nodesSeen textLines=$linesSeen tries=$tries capped=$cappedSeen"
                    )
                }
            }
            // Empty tree: retry (fresh window lookup) up to ~2 s before trying the screenshot route.
            if (SystemClock.uptimeMillis() >= end && tries >= 2) break
            try { Thread.sleep(120) } catch (e: InterruptedException) {
                return com.yasin.assistant.util.ScreenText.ReadResult("", "interrupted", "read was interrupted")
            }
        }
        // Fallback 1: on-device screenshot + ML Kit Latin OCR (English labels, keeps the header).
        val axErr = "accessibility: nodes=$nodesSeen textLines=$linesSeen tries=$tries capped=$cappedSeen"
        val ocrRes = ocrScreenshotText()
        if (ocrRes.second.isNotEmpty()) { // ocrRes.first is the ERROR string ("" on success)
            val merged = com.yasin.assistant.util.ScreenText.merge(emptyList(), ocrRes.second)
            val text = com.yasin.assistant.util.ScreenText.build(merged, 20000, false)
            if (com.yasin.assistant.util.ScreenText.isUsable(text)) {
                return com.yasin.assistant.util.ScreenText.ReadResult(
                    text, "ocr_screenshot", "$axErr; screenshot OCR lines=${ocrRes.second.size}"
                )
            }
        }
        return com.yasin.assistant.util.ScreenText.ReadResult(
            "", "none", "$axErr; screenshot OCR: ${ocrRes.first}"
        )
    }

    @Volatile private var lastShotError: String = ""

    /** 1.27.0: one screenshot + ML Kit Latin OCR, blocking with a short bound. Returns (error, lines). */
    private fun ocrScreenshotText(): Pair<String, List<String>> {
        if (Build.VERSION.SDK_INT < 30) return "screenshot not available on Android < 11" to emptyList()
        if (com.yasin.assistant.util.RunControl.isStopped()) return "run stopped by user" to emptyList()
        val shot = java.util.concurrent.CountDownLatch(1)
        val bmp = java.util.concurrent.atomic.AtomicReference<android.graphics.Bitmap?>(null)
        lastShotError = ""
        try {
            screenshot { b -> bmp.set(b); shot.countDown() }
        } catch (e: Throwable) {
            return "screenshot call failed: ${e.javaClass.simpleName}: ${e.message}" to emptyList()
        }
        try {
            if (!shot.await(4000, java.util.concurrent.TimeUnit.MILLISECONDS)) return "screenshot timed out after 4000 ms" to emptyList()
        } catch (e: InterruptedException) {
            return "screenshot wait interrupted" to emptyList()
        }
        val bitmap = bmp.get() ?: return (lastShotError.ifBlank { "screenshot returned null" }) to emptyList()
        try {
            val rec = com.google.mlkit.vision.text.TextRecognition.getClient(
                com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
            )
            val latch = java.util.concurrent.CountDownLatch(1)
            val out = ArrayList<String>()
            var ocrErr = ""
            try {
                val img = com.google.mlkit.vision.common.InputImage.fromBitmap(bitmap, 0)
                rec.process(img)
                    .addOnSuccessListener { text ->
                        try {
                            for (block in text.textBlocks) for (line in block.lines) {
                                val t = line.text.trim()
                                if (t.isNotEmpty()) out.add(t)
                            }
                        } catch (e: Throwable) {
                            ocrErr = "OCR parse failed: ${e.javaClass.simpleName}"
                        }
                        latch.countDown()
                    }
                    .addOnFailureListener { e ->
                        ocrErr = "OCR failed: ${e.javaClass.simpleName}: ${e.message}"
                        latch.countDown()
                    }
            } catch (e: Throwable) {
                ocrErr = "OCR start failed: ${e.javaClass.simpleName}: ${e.message}"
                latch.countDown()
            }
            try {
                if (!latch.await(4500, java.util.concurrent.TimeUnit.MILLISECONDS)) ocrErr = "OCR timed out after 4500 ms"
            } catch (e: InterruptedException) {
                ocrErr = "OCR wait interrupted"
            }
            try { rec.close() } catch (e: Throwable) {}
            return (if (out.isEmpty()) ocrErr.ifBlank { "OCR found no text in the screenshot" } else "") to out
        } catch (e: Throwable) {
            return "OCR error: ${e.javaClass.simpleName}: ${e.message}" to emptyList()
        } finally {
            try { bitmap.recycle() } catch (e: Throwable) {}
        }
    }

    fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (n in allNodes()) {
            try {
                if (predicate(n)) return n
            } catch (e: Throwable) {
            }
        }
        return null
    }

    fun findByText(text: String, exact: Boolean = false): AccessibilityNodeInfo? {
        val q = text.trim().lowercase()
        if (q.isEmpty()) return null
        return find { n ->
            val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
            val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (exact) t == q || d == q else t.contains(q) || d.contains(q)
        }
    }

    fun findById(id: String): AccessibilityNodeInfo? =
        find { n -> n.viewIdResourceName?.endsWith(":id/$id") == true }

    /**
     * 1.19.7: only the field that really has focus. It never falls back to the first editable field
     * (typing into a guessed field can send a message to the wrong person or search box).
     */
    fun findEditable(): AccessibilityNodeInfo? {
        val list = editables()
        return list.firstOrNull { it.isFocused }
    }

    /** All visible text fields on the screen, top to bottom. */
    fun editables(): List<AccessibilityNodeInfo> =
        allNodes().filter {
            try {
                (it.isEditable || (it.className?.toString()?.contains("EditText") == true)) && it.isVisibleToUser
            } catch (e: Throwable) { false }
        }

    /** Wait until predicate finds a node, polling quickly. Returns null on timeout. */
    fun waitFor(timeoutMs: Long, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (com.yasin.assistant.util.RunControl.isStopped()) return null
            refresh()
            val hit = find(predicate)
            if (hit != null) return hit
            try { Thread.sleep(90) } catch (e: InterruptedException) { return null }
        }
        refresh()
        return find(predicate)
    }

    fun waitForText(text: String, timeoutMs: Long): AccessibilityNodeInfo? {
        val q = text.trim().lowercase()
        if (q.isEmpty()) return null
        return waitFor(timeoutMs) { n ->
            val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
            val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            t.contains(q) || d.contains(q)
        }
    }

    /**
     * 1.15 tap fallbacks: match the nearest clickable ancestor (a text node's button parent),
     * retry the click twice with a 300 ms wait, then tap the node's bounds centre, then an
     * optional screen-ratio guess after a fresh root. Every step is null-safe and caught.
     */
    fun click(node: AccessibilityNodeInfo, ratioX: Float = -1f, ratioY: Float = -1f): Boolean {
        var target: AccessibilityNodeInfo? = null
        try {
            val chain = ArrayList<AccessibilityNodeInfo>()
            val flags = ArrayList<Boolean>()
            var cur: AccessibilityNodeInfo? = node
            var levels = 0
            while (cur != null && levels < 12) {
                chain.add(cur)
                flags.add(try { cur.isClickable } catch (e: Throwable) { false })
                cur = try { cur.parent } catch (e: Throwable) { null }
                levels++
            }
            val idx = NodeFinder.nearestClickable(flags)
            target = if (idx >= 0 && idx < chain.size) chain[idx] else node
            for (attempt in 0 until 2) {
                if (com.yasin.assistant.util.RunControl.isStopped()) return false
                try {
                    if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                } catch (e: Throwable) {}
                if (attempt == 0) try { Thread.sleep(300) } catch (e: Exception) {}
            }
        } catch (e: Throwable) {
        }
        // 2. Tap the centre of the bounds with a real gesture.
        for (cand in listOfNotNull(target, node)) {
            try {
                val r = Rect()
                cand.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && tap(r.centerX().toFloat(), r.centerY().toFloat())) return true
            } catch (e: Throwable) {}
        }
        // 3. Screen-ratio guess on a fresh root (search bar ~0.08H, first result ~0.30H, play centre...).
        if (ratioX in 0f..1f && ratioY in 0f..1f) {
            try {
                refresh()
                val dm = resources.displayMetrics
                val (x, y) = NodeFinder.ratioPoint(dm.widthPixels, dm.heightPixels, ratioX, ratioY)
                return tap(x, y)
            } catch (e: Throwable) {}
        }
        return false
    }

    /** Tap a visible control by screen ratio (fresh root first). Used as the last fallback. */
    fun tapRatio(ratioX: Float, ratioY: Float): Boolean {
        return try {
            refresh()
            val dm = resources.displayMetrics
            val (x, y) = NodeFinder.ratioPoint(dm.widthPixels, dm.heightPixels, ratioX, ratioY)
            tap(x, y)
        } catch (e: Throwable) { false }
    }

    /** Tap the middle of a node with a real gesture. A real tap focuses a field and opens the keyboard. */
    fun tapNode(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        return try {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) tap(r.centerX().toFloat(), r.centerY().toFloat()) else false
        } catch (e: Throwable) { false }
    }

    /**
     * Dispatch a gesture and wait for its real completion callback (bounded).
     * dispatchGesture() returning true only means "accepted"; reporting that as
     * "tapped/scrolled" was false success. Returns true only on onCompleted.
     * Must not be called on the main thread (callers are background/coroutine).
     */
    private fun dispatchAndWait(gesture: GestureDescription, timeoutMs: Long): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val accepted = try {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { done.set(true); latch.countDown() }
                override fun onCancelled(g: GestureDescription?) { latch.countDown() }
            }, null)
        } catch (e: Throwable) { false }
        if (!accepted) return false
        // On the main thread the callback could never run while we block: keep
        // the old accepted-only behaviour there instead of deadlocking to timeout.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return true
        return try {
            latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) && done.get()
        } catch (e: InterruptedException) { false }
    }

    fun tap(x: Float, y: Float): Boolean {
        return try {
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 55))
                .build()
            dispatchAndWait(gesture, 1500)
        } catch (e: Throwable) {
            false
        }
    }

    fun swipe(up: Boolean): Boolean {
        return try {
            val dm = resources.displayMetrics
            val cx = dm.widthPixels / 2f
            val fromY = dm.heightPixels * (if (up) 0.72f else 0.28f)
            val toY = dm.heightPixels * (if (up) 0.28f else 0.72f)
            val path = Path().apply {
                moveTo(cx, fromY)
                lineTo(cx, toY)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 220))
                .build()
            dispatchAndWait(gesture, 2000)
        } catch (e: Throwable) {
            false
        }
    }

    fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        return try {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            // Clear first so old text never stays mixed with the new message, then set in one go.
            if (node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                // focused
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (e: Throwable) {
            false
        }
    }

    /** 1.20.5: long press at a screen point (phone_task long_press:x,y). */
    fun longPressAt(x: Float, y: Float): Boolean {
        return try {
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 650))
                .build()
            dispatchAndWait(gesture, 2500)
        } catch (e: Throwable) { false }
    }

    /** 1.20.5: horizontal swipe (left = next page, right = previous page). */
    fun swipeHorizontal(left: Boolean): Boolean {
        return try {
            val dm = resources.displayMetrics
            val cy = dm.heightPixels / 2f
            val fromX = dm.widthPixels * (if (left) 0.78f else 0.22f)
            val toX = dm.widthPixels * (if (left) 0.22f else 0.78f)
            val path = Path().apply { moveTo(fromX, cy); lineTo(toX, cy) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 200))
                .build()
            dispatchAndWait(gesture, 2000)
        } catch (e: Throwable) { false }
    }

    fun globalAction(action: Int): Boolean = try { performGlobalAction(action) } catch (e: Throwable) { false }

    /** One screenshot of the current screen (Android 11+; needs android:canTakeScreenshot="true"). */
    fun screenshot(callback: (android.graphics.Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) {
            lastShotError = "screenshot not available on Android < 11"
            callback(null)
            return
        }
        try {
            takeScreenshot(
                android.view.Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        var copy: android.graphics.Bitmap? = null
                        try {
                            val hw = android.graphics.Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                            copy = hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                            try { hw?.recycle() } catch (e: Throwable) {}
                        } catch (e: Throwable) {
                            copy = null
                        } finally {
                            try { result.hardwareBuffer.close() } catch (e: Throwable) {}
                        }
                        // 1.18: cap the capture (max 1080 px side) and use RGB_565 to save RAM on 4 GB phones.
                        var out: android.graphics.Bitmap? = null
                        try {
                            if (copy != null) {
                                val (tw, th) = com.yasin.assistant.util.BitmapBudget.targetSize(copy.width, copy.height)
                                val scaled = if (tw != copy.width || th != copy.height) {
                                    val s = android.graphics.Bitmap.createScaledBitmap(copy, tw, th, true)
                                    if (s !== copy) { try { copy.recycle() } catch (e: Throwable) {} }
                                    s
                                } else copy
                                out = try {
                                    val small = scaled.copy(android.graphics.Bitmap.Config.RGB_565, false)
                                    if (small !== scaled) { try { scaled.recycle() } catch (e: Throwable) {} }
                                    small
                                } catch (e: Throwable) { scaled }
                            }
                        } catch (e: Throwable) { out = null }
                        try { callback(out) } catch (e: Throwable) {}
                    }

                    override fun onFailure(errorCode: Int) {
                        lastShotError = "takeScreenshot onFailure errorCode=$errorCode"
                        try { callback(null) } catch (e: Throwable) {}
                    }
                }
            )
        } catch (e: Throwable) {
            lastShotError = "takeScreenshot threw ${e.javaClass.simpleName}: ${e.message}"
            try { callback(null) } catch (ex: Throwable) {}
        }
    }

    /** Submit the text in the focused field (keyboard enter/search action), with a search-button fallback. */
    fun submitTyped(): Boolean {
        try {
            val n = findEditable() ?: return false
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    if (n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
                } catch (e: Throwable) {
                    // fall through to the button fallback
                }
            }
            // 1.19.7: common search/send labels in Bangla and English, not only "Search"/"খুঁজুন".
            val labels = listOf(
                "search", "খুঁজুন", "খোঁজ", "search now", "go", "send", "পাঠান", "পাঠাও",
                "submit", "enter", "done", "ok", "find", "খুঁজে নিন"
            )
            val btn = find { x ->
                val cls = x.className?.toString().orEmpty()
                val d = x.contentDescription?.toString()?.trim().orEmpty()
                val t = x.text?.toString()?.trim().orEmpty()
                x.isClickable && x.isVisibleToUser &&
                    (cls.contains("Button") || cls.contains("ImageView")) &&
                    (labels.any { d.equals(it, true) || t.equals(it, true) } ||
                        labels.any { d.contains(it, true) || t.contains(it, true) })
            }
            return if (btn != null) click(btn) else false
        } catch (e: Throwable) {
            return false
        }
    }
}
