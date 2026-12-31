package com.yasin.assistant.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Small approval bubble that stays ON TOP of the target app, so a running task never pauses
 * and Yasin never has to leave the app. Blue and black only. Falls back to the in-app card
 * when the overlay permission is off.
 */
object ConfirmBubble {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var current: View? = null
    @Volatile private var currentWm: WindowManager? = null

    fun canShow(context: Context): Boolean = try { Settings.canDrawOverlays(context) } catch (e: Exception) { false }

    fun show(context: Context, title: String, summary: String, onResult: (Boolean) -> Unit): Boolean {
        if (!canShow(context)) return false
        main.post {
            try {
                dismissNow()
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val density = context.resources.displayMetrics.density
                fun dp(v: Int) = (v * density).toInt()
                var answered = false
                fun answer(ok: Boolean) {
                    if (answered) return
                    answered = true
                    dismissNow()
                    try { onResult(ok) } catch (e: Exception) {}
                }

                val card = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    colors = intArrayOf(Color.parseColor("#0B1220"), Color.parseColor("#0B1220"))
                    setStroke(dp(2), Color.parseColor("#7CC4FF"))
                }
                val root = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = card
                    setPadding(dp(16), dp(14), dp(16), dp(12))
                    elevation = dp(12).toFloat()
                    if (Build.VERSION.SDK_INT >= 21) clipToOutline = true
                }
                val titleView = TextView(context).apply {
                    text = title.take(80)
                    setTextColor(Color.parseColor("#7CC4FF"))
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                // 1.19.7: never cut the message preview; the card shows recipient, app and full text.
                val body = TextView(context).apply {
                    text = summary
                    setTextColor(Color.parseColor("#EAF2FF"))
                    textSize = 13f
                    maxLines = 40
                    setPadding(0, dp(6), 0, dp(10))
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                val cancel = TextView(context).apply {
                    text = "বাতিল  Cancel"
                    setTextColor(Color.parseColor("#B8C4D9"))
                    textSize = 14f
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    setOnClickListener { answer(false) }
                }
                val ok = TextView(context).apply {
                    text = "পাঠাও  Approve"
                    setTextColor(Color.parseColor("#04121C"))
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(Color.parseColor("#7CC4FF"))
                    }
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    setOnClickListener { answer(true) }
                }
                row.addView(cancel)
                row.addView(ok)
                root.addView(titleView)
                root.addView(body)
                root.addView(row)
                val scroll = ScrollView(context).apply {
                    addView(root, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
                }

                val lp = WindowManager.LayoutParams(
                    (context.resources.displayMetrics.widthPixels * 0.88f).toInt(),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(64)
                }
                wm.addView(scroll, lp)
                current = scroll
                currentWm = wm
            } catch (e: Exception) {
                dismissNow()
                try { onResult(false) } catch (ex: Exception) {}
            }
        }
        return true
    }

    /** Runs on the main thread only. */
    private fun dismissNow() {
        val v = current
        val wm = currentWm
        current = null
        currentWm = null
        if (v != null && wm != null) {
            try { wm.removeView(v) } catch (e: Exception) {}
        }
    }

    fun dismiss() {
        main.post { dismissNow() }
    }
}
