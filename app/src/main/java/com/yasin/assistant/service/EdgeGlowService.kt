package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.yasin.assistant.R

/**
 * Draws a glowing animated border around all screen edges while AETHER runs a phone action.
 * The overlay window is not touchable, so it never blocks taps.
 */
class EdgeGlowService : Service() {

    companion object {
        const val ACTION_SHOW = "com.yasin.assistant.EDGE_SHOW"
        const val ACTION_HIDE = "com.yasin.assistant.EDGE_HIDE"
        private const val CHANNEL_ID = "edge_glow"

        @Volatile
        var showing = false
            private set

        fun show(context: Context) {
            if (showing) return
            if (!Settings.canDrawOverlays(context)) return
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, EdgeGlowService::class.java).setAction(ACTION_SHOW)
                )
            } catch (e: Exception) {
                // ignore: the phone did not allow the service start
            }
        }

        fun hide(context: Context) {
            if (!showing) return
            try {
                context.startService(
                    Intent(context, EdgeGlowService::class.java).setAction(ACTION_HIDE)
                )
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private var view: EdgeGlowView? = null
    private lateinit var wm: WindowManager

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )
        val notif: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_edge))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(3, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(3, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeView()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (view == null && Settings.canDrawOverlays(this)) addView()
                if (view == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    private fun addView() {
        val density = resources.displayMetrics.density
        val glow = EdgeGlowView(this, density)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            wm.addView(glow, params)
            view = glow
            showing = true
        } catch (e: Exception) {
            view = null
            showing = false
        }
    }

    private fun removeView() {
        view?.let {
            try { wm.removeView(it) } catch (e: Exception) {}
        }
        view = null
        showing = false
    }

    override fun onDestroy() {
        removeView()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Moving light along the four edges. Draws only a border, so it stays light. */
    private class EdgeGlowView(context: Context, density: Float) : View(context) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f * density
        }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f * density
            maskFilter = BlurMaskFilter(16f * density, BlurMaskFilter.Blur.NORMAL)
        }
        private val matrix = Matrix()
        private val rect = RectF()
        private val colors = intArrayOf(
            Color.parseColor("#7CC4FF"),
            Color.parseColor("#3E8BFF"),
            Color.parseColor("#DDF0FF"),
            Color.parseColor("#7CC4FF")
        )
        private val positions = floatArrayOf(0f, 0.33f, 0.66f, 1f)
        private val pad = 4f * density
        private val radius = 30f * density
        private var angle = 0f
        private var shader: SweepGradient? = null
        private var shaderW = 0f
        private var shaderH = 0f

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            angle = (angle + 1.6f) % 360f
            val cx = w / 2f
            val cy = h / 2f
            // Reuse one shader and repaint at ~30 fps, so low-RAM phones stay light.
            var sh = shader
            if (sh == null || shaderW != w || shaderH != h) {
                sh = SweepGradient(cx, cy, colors, positions)
                shader = sh
                shaderW = w
                shaderH = h
            }
            matrix.setRotate(angle, cx, cy)
            sh.setLocalMatrix(matrix)
            stroke.shader = sh
            glow.shader = sh
            rect.set(pad, pad, w - pad, h - pad)
            glow.alpha = 190
            canvas.drawRoundRect(rect, radius, radius, glow)
            stroke.alpha = 255
            canvas.drawRoundRect(rect, radius, radius, stroke)
            postInvalidateDelayed(33)
        }
    }
}
