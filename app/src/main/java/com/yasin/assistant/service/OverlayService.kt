package com.yasin.assistant.service

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R
import kotlin.math.abs

/**
 * Floating button that stays over other apps.
 * Tap: it expands into a pill, tap again to open AETHER and talk. It collapses by itself.
 * Drag: move it. The bubble animates its size, glow and press state.
 */
class OverlayService : Service() {

    companion object {
        @Volatile
        var running = false
        const val CHANNEL_ID = "overlay"
    }

    private var view: View? = null
    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var expanded = false
    private var widthAnimator: ValueAnimator? = null
    private var glowAnimator: ValueAnimator? = null
    private var autoCollapse: Runnable? = null
    private var bubbleBg: GradientDrawable? = null
    private var label: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_overlay))
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(2, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(2, notif)
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val density = resources.displayMetrics.density
        val size = (56 * density).toInt()
        val wide = (216 * density).toInt()

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = size / 2f
            colors = intArrayOf(Color.parseColor("#7CC4FF"), Color.parseColor("#3E8BFF"), Color.parseColor("#B9DCFF"))
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            setStroke((2 * density).toInt(), Color.parseColor("#CCFFFFFF"))
        }
        bubbleBg = bg

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(Color.parseColor("#04121C"))
            val pad = (16 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val text = TextView(this).apply {
            this.text = "AETHER"
            setTextColor(Color.parseColor("#04121C"))
            textSize = 14f
            alpha = 0f
            letterSpacing = 0.12f
        }
        label = text

        val root = FrameLayout(this).apply {
            background = bg
            elevation = 10 * density
            clipToOutline = true
            addView(icon, FrameLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt(), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                marginStart = (16 * density).toInt()
            })
            addView(text, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START).apply {
                marginStart = (50 * density).toInt()
            })
        }

        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * density).toInt()
            y = resources.displayMetrics.heightPixels / 3
        }
        params = lp

        // Soft pulsing glow on the border while the bubble rests.
        glowAnimator = ValueAnimator.ofFloat(0.35f, 1f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                bg.setStroke((2 * density).toInt(), Color.argb((90 + 140 * f).toInt(), 255, 255, 255))
            }
            start()
        }

        fun animateWidth(target: Int, labelTarget: Float) {
            widthAnimator?.cancel()
            val start = lp.width
            widthAnimator = ValueAnimator.ofInt(start, target).apply {
                duration = 220
                interpolator = DecelerateInterpolator()
                addUpdateListener { a ->
                    lp.width = a.animatedValue as Int
                    text.alpha = labelTarget * ((lp.width - size).toFloat() / (wide - size)).coerceIn(0f, 1f)
                    try { wm.updateViewLayout(root, lp) } catch (e: Exception) {}
                }
                start()
            }
        }

        fun collapse() {
            autoCollapse?.let { handler.removeCallbacks(it) }
            if (!expanded) return
            expanded = false
            animateWidth(size, 0f)
        }

        fun expand() {
            if (expanded) return
            expanded = true
            animateWidth(wide, 1f)
            val r = Runnable { collapse() }
            autoCollapse = r
            handler.postDelayed(r, 3000)
        }

        root.setOnTouchListener(object : View.OnTouchListener {
            var initialX = 0
            var initialY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = lp.x
                        initialY = lp.y
                        touchX = e.rawX
                        touchY = e.rawY
                        moved = false
                        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - touchX
                        val dy = e.rawY - touchY
                        if (abs(dx) > 14 || abs(dy) > 14) moved = true
                        if (moved) {
                            lp.x = (initialX + dx).toInt()
                            lp.y = (initialY + dy).toInt()
                            try { wm.updateViewLayout(v, lp) } catch (ex: Exception) {}
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        if (!moved) {
                            if (expanded) {
                                collapse()
                                openAssistant()
                            } else {
                                expand()
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        return true
                    }
                    else -> return false
                }
            }
        })

        try {
            wm.addView(root, lp)
            view = root
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun openAssistant() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("quick_voice", true)
        startActivity(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        autoCollapse?.let { handler.removeCallbacks(it) }
        widthAnimator?.cancel()
        glowAnimator?.cancel()
        view?.let {
            try { wm.removeView(it) } catch (e: Exception) {}
        }
        view = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
