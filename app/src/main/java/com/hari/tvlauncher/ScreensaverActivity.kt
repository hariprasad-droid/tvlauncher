package com.hari.tvlauncher

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import java.util.Random
import java.util.concurrent.Executors

/**
 * Screensaver page: full-screen wallpaper with a slow zoom, big flip clock and date.
 * Shows one chosen wallpaper or a slideshow of all of them. Any remote key closes it.
 */
class ScreensaverActivity : Activity() {

    private var unit = 1f
    private fun u(v: Int) = (v * unit).toInt()
    private fun uf(v: Float) = v * unit

    private lateinit var imgA: ImageView
    private lateinit var imgB: ImageView
    private var showingA = true
    private lateinit var clockBox: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()
    private val rnd = Random()

    private var items: List<WallpaperStore.Item> = emptyList()
    private var slideshow = true
    private var index = 0
    private var screenW = 1280

    private val nextSlide = object : Runnable {
        override fun run() {
            if (items.size > 1) {
                index = (index + 1) % items.size
                load(index)
            }
            handler.postDelayed(this, SLIDE_MS)
        }
    }

    private val moveClock = object : Runnable {
        override fun run() {
            // Shift the clock a little every minute so nothing stays burned into the screen
            val dx = (rnd.nextInt(121) - 60) * unit
            val dy = (rnd.nextInt(61) - 30) * unit
            clockBox.animate().translationX(dx).translationY(dy).setDuration(1500).start()
            handler.postDelayed(this, 60_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        screenW = Math.max(dm.widthPixels, dm.heightPixels)
        unit = screenW / 1280f

        val prefs = getSharedPreferences("launcher", Context.MODE_PRIVATE)
        items = WallpaperStore.list(this)
        slideshow = prefs.getBoolean("ssSlide", true)
        val chosen = prefs.getString("ssWpName", null)
        index = items.indexOfFirst { it.name == chosen }.let { if (it < 0) 0 else it }
        if (slideshow && items.isNotEmpty()) index = rnd.nextInt(items.size)

        val root = FrameLayout(this)
        imgA = ImageView(this).also { it.scaleType = ImageView.ScaleType.CENTER_CROP }
        imgB = ImageView(this).also { it.scaleType = ImageView.ScaleType.CENTER_CROP; it.alpha = 0f }
        root.addView(imgA, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(imgB, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val scrim = View(this)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0x00000000, 0x99000000.toInt())
        )
        root.addView(scrim, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        clockBox = LinearLayout(this)
        clockBox.orientation = LinearLayout.VERTICAL
        clockBox.gravity = Gravity.CENTER_HORIZONTAL
        val clock = FlipClockView(this, uf(130f))
        clockBox.addView(clock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val date = TextClock(this)
        date.format12Hour = "EEEE, d MMMM"
        date.format24Hour = "EEEE, d MMMM"
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(24f))
        date.typeface = Typeface.DEFAULT_BOLD
        date.letterSpacing = 0.06f
        date.setTextColor(Color.WHITE)
        date.setShadowLayer(uf(8f), 0f, uf(2f), 0xCC000000.toInt())
        date.setPadding(0, u(18), 0, 0)
        clockBox.addView(date, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val clp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
        clp.bottomMargin = u(90)
        root.addView(clockBox, clp)

        setContentView(root)
        if (items.isNotEmpty()) load(index)
    }

    override fun onResume() {
        super.onResume()
        if (slideshow) handler.postDelayed(nextSlide, SLIDE_MS)
        handler.postDelayed(moveClock, 60_000)
    }

    override fun onPause() {
        handler.removeCallbacks(nextSlide)
        handler.removeCallbacks(moveClock)
        super.onPause()
    }

    override fun onDestroy() {
        exec.shutdownNow()
        super.onDestroy()
    }

    private fun load(i: Int) {
        val item = items[i]
        exec.execute {
            val bmp = WallpaperStore.decode(this, item, screenW)
            handler.post { if (!isDestroyed) show(bmp) }
        }
    }

    private fun show(bmp: Bitmap) {
        val incoming = if (showingA) imgB else imgA
        val outgoing = if (showingA) imgA else imgB
        if (outgoing.drawable == null) {
            // first image: no crossfade
            outgoing.setImageBitmap(bmp)
            zoom(outgoing)
            return
        }
        incoming.setImageBitmap(bmp)
        incoming.scaleX = 1f
        incoming.scaleY = 1f
        incoming.animate().alpha(1f).setDuration(1500).start()
        outgoing.animate().alpha(0f).setDuration(1500).start()
        zoom(incoming)
        showingA = !showingA
    }

    /** Slow "Ken Burns" zoom. */
    private fun zoom(v: View) {
        v.animate().cancel()
        v.alpha = 1f
        v.scaleX = 1f
        v.scaleY = 1f
        v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(SLIDE_MS + 2000).start()
    }

    // Any key or touch closes the screensaver (and the key is not passed on)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) finish()
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_UP) finish()
        return true
    }

    companion object {
        private const val SLIDE_MS = 30_000L
    }
}
