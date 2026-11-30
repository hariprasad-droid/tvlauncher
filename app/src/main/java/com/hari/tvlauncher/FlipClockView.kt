package com.hari.tvlauncher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import java.util.Calendar

/**
 * Flip clock: two white rounded cards (HH MM), dark bold digits,
 * a split line through the middle, and a top-half flip when a value changes.
 */
class FlipClockView(context: Context, private val cardSize: Float) : View(context) {

    private class Card {
        var current = ""
        var previous = ""
        var progress = 1f   // 0 = flip just started, 1 = done
        var animator: ValueAnimator? = null
    }

    private val cards = Array(2) { Card() }
    private val gap = cardSize * 0.14f
    private val radius = cardSize * 0.12f
    private val splitThickness = Math.max(2f, cardSize * 0.035f)

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000 }
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val splitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E7EA.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF323335.toInt()
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            update(true)
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 1000 - (now % 1000) + 5)
        }
    }

    init {
        // Fit two digits inside a card with some side padding
        textPaint.textSize = cardSize * 0.80f
        val w = textPaint.measureText("00")
        val maxW = cardSize * 0.82f
        if (w > maxW) textPaint.textSize *= maxW / w
        update(false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (cardSize * cards.size + gap * (cards.size - 1)).toInt()
        val h = (cardSize + cardSize * 0.06f).toInt() // a little room for the shadow
        setMeasuredDimension(w, h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        cards.forEach { it.animator?.cancel() }
        super.onDetachedFromWindow()
    }

    private fun update(animate: Boolean) {
        val c = Calendar.getInstance()
        val values = arrayOf(
            two(c.get(Calendar.HOUR_OF_DAY)),
            two(c.get(Calendar.MINUTE))
        )
        var changed = false
        for (i in cards.indices) {
            val card = cards[i]
            if (card.current == values[i]) continue
            changed = true
            card.previous = if (card.current.isEmpty()) values[i] else card.current
            card.current = values[i]
            card.animator?.cancel()
            if (animate && isShown) {
                val a = ValueAnimator.ofFloat(0f, 1f)
                a.duration = 420
                a.interpolator = AccelerateDecelerateInterpolator()
                a.addUpdateListener {
                    card.progress = it.animatedValue as Float
                    invalidate()
                }
                card.animator = a
                a.start()
            } else {
                card.progress = 1f
            }
        }
        if (changed) invalidate()
    }

    private fun two(n: Int) = if (n < 10) "0$n" else n.toString()

    override fun onDraw(canvas: Canvas) {
        for (i in cards.indices) {
            val left = i * (cardSize + gap)
            drawCard(canvas, left, 0f, cards[i])
        }
    }

    private fun drawCard(canvas: Canvas, x: Float, y: Float, card: Card) {
        val rect = RectF(x, y, x + cardSize, y + cardSize)
        val mid = y + cardSize / 2f

        // Soft shadow
        canvas.drawRoundRect(
            RectF(rect.left, rect.top + cardSize * 0.04f, rect.right, rect.bottom + cardSize * 0.05f),
            radius, radius, shadowPaint
        )

        val p = card.progress
        if (p >= 1f) {
            drawHalf(canvas, rect, card.current, top = true, scale = 1f)
            drawHalf(canvas, rect, card.current, top = false, scale = 1f)
        } else {
            // Behind: new top half, old bottom half
            drawHalf(canvas, rect, card.current, top = true, scale = 1f)
            drawHalf(canvas, rect, card.previous, top = false, scale = 1f)
            if (p < 0.5f) {
                // Old top half folding down toward the middle
                val s = 1f - p * 2f
                drawHalf(canvas, rect, card.previous, top = true, scale = s, shade = (1f - s) * 0.35f)
            } else {
                // New bottom half unfolding from the middle
                val s = (p - 0.5f) * 2f
                drawHalf(canvas, rect, card.current, top = false, scale = s, shade = (1f - s) * 0.25f)
            }
        }

        // Split line
        canvas.drawRect(rect.left, mid - splitThickness / 2f, rect.right, mid + splitThickness / 2f, splitPaint)
    }

    /** Draw the top or bottom half of a card, squashed vertically toward the middle line by [scale]. */
    private fun drawHalf(canvas: Canvas, rect: RectF, text: String, top: Boolean, scale: Float, shade: Float = 0f) {
        if (scale <= 0.001f) return
        val mid = rect.centerY()
        canvas.save()
        if (top) {
            canvas.clipRect(rect.left, rect.top, rect.right, mid)
        } else {
            canvas.clipRect(rect.left, mid, rect.right, rect.bottom)
        }
        canvas.scale(1f, scale, rect.centerX(), mid)
        canvas.drawRoundRect(rect, radius, radius, cardPaint)
        val fm = textPaint.fontMetrics
        val baseline = mid - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, rect.centerX(), baseline, textPaint)
        if (shade > 0f) {
            shadePaint.color = Color.argb((shade * 255).toInt(), 0, 0, 0)
            canvas.drawRoundRect(rect, radius, radius, shadePaint)
        }
        canvas.restore()
    }
}
