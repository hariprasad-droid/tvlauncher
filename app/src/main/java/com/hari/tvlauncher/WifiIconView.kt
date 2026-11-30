package com.hari.tvlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.view.View

/**
 * Wi-Fi status icon: 3 arcs + dot, filled by signal strength.
 * Dim with a slash when Wi-Fi is not connected. Read-only: it never changes any setting.
 */
class WifiIconView(context: Context, private val size: Float, private val badge: Boolean = true) : View(context) {

    private var level = -1          // -1 = not connected, 0..3 = signal bars
    private var focusedState = false

    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val dotOff = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8C141B33.toInt() }
    private val bgFocus = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val slash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF5A5A.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 5000)
        }
    }

    init {
        val stroke = size * 0.075f
        on.strokeWidth = stroke
        off.strokeWidth = stroke
        slash.strokeWidth = stroke * 0.9f
        isFocusable = true
        isClickable = true
        setOnFocusChangeListener { _, f ->
            focusedState = f
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(size.toInt(), size.toInt())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(poll)
        super.onDetachedFromWindow()
    }

    @Suppress("DEPRECATION")
    private fun refresh() {
        var newLevel = -1
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val info = cm?.activeNetworkInfo
            val wifiConnected = info != null && info.isConnected && info.type == ConnectivityManager.TYPE_WIFI
            if (wifiConnected) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val rssi = wm?.connectionInfo?.rssi ?: -100
                newLevel = WifiManager.calculateSignalLevel(rssi, 4) // 0..3
                if (newLevel < 1) newLevel = 1 // connected = at least 1 bar
            }
        } catch (e: Exception) {
            newLevel = -1
        }
        if (newLevel != level) {
            level = newLevel
            contentDescription = if (level < 0) "Wi-Fi not connected" else "Wi-Fi signal $level of 3"
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = size / 2f
        val r = size / 2f
        if (badge || focusedState) canvas.drawCircle(cx, r, r, if (focusedState) bgFocus else bg)

        val dark = focusedState
        val onP = if (dark) Paint(on).apply { color = 0xFF10141F.toInt() } else on
        val offP = if (dark) Paint(off).apply { color = 0x5510141F } else off
        val dotOnP = if (dark) Paint(dotOn).apply { color = 0xFF10141F.toInt() } else dotOn
        val dotOffP = if (dark) Paint(dotOff).apply { color = 0x5510141F } else dotOff

        // Fan of arcs, centred on a point near the bottom
        val baseY = size * 0.70f
        val radii = floatArrayOf(size * 0.13f, size * 0.24f, size * 0.35f)
        for (i in 0 until 3) {
            val rr = radii[i]
            val rect = RectF(cx - rr, baseY - rr, cx + rr, baseY + rr)
            val lit = level >= i + 1
            canvas.drawArc(rect, 225f, 90f, false, if (lit) onP else offP)
        }
        canvas.drawCircle(cx, baseY, size * 0.045f, if (level >= 0) dotOnP else dotOffP)

        if (level < 0) {
            canvas.drawLine(size * 0.28f, size * 0.26f, size * 0.72f, size * 0.74f, slash)
        }
    }
}
