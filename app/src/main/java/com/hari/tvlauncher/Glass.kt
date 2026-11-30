package com.hari.tvlauncher

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Shared blurred copy of the current wallpaper, used behind every glass panel. */
object GlassBackdrop {
    @Volatile var blurred: Bitmap? = null
    val listeners = ArrayList<View>()

    /** Cheap blur: shrink a lot, then let bilinear filtering smooth it back up when drawn. */
    fun update(src: Bitmap) {
        blurred = try {
            val w1 = Math.max(1, src.width / 8)
            val h1 = Math.max(1, src.height / 8)
            val a = Bitmap.createScaledBitmap(src, w1, h1, true)
            val b = Bitmap.createScaledBitmap(a, Math.max(1, w1 / 2), Math.max(1, h1 / 2), true)
            Bitmap.createScaledBitmap(b, w1, h1, true)
        } catch (e: Exception) {
            null
        }
        listeners.forEach { it.invalidate() }
    }
}

/**
 * Frosted-glass container: draws the blurred wallpaper that sits behind it,
 * a dark tint, a soft top highlight and a thin white edge.
 */
open class GlassPanel(context: Context, private val radius: Float) : LinearLayout(context) {

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73101626 }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x55FFFFFF
    }
    private val path = Path()
    private val rect = RectF()
    private val dst = RectF()
    private val loc = IntArray(2)

    init {
        setWillNotDraw(false)
        edge.strokeWidth = Math.max(1f, radius * 0.06f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        GlassBackdrop.listeners.add(this)
    }

    override fun onDetachedFromWindow() {
        GlassBackdrop.listeners.remove(this)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(path)
        val b = GlassBackdrop.blurred
        if (b != null) {
            // Line the blurred wallpaper up with the real one behind this panel
            getLocationOnScreen(loc)
            val dm = resources.displayMetrics
            dst.set(-loc[0].toFloat(), -loc[1].toFloat(),
                (dm.widthPixels - loc[0]).toFloat(), (dm.heightPixels - loc[1]).toFloat())
            canvas.drawBitmap(b, null, dst, bmpPaint)
        }
        canvas.drawRect(rect, tint)
        shine.shader = LinearGradient(0f, 0f, 0f, height.toFloat(),
            0x2EFFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(rect, shine)
        canvas.restore()

        val inset = edge.strokeWidth / 2f
        rect.inset(inset, inset)
        canvas.drawRoundRect(rect, radius, radius, edge)
        super.onDraw(canvas)
    }
}

/** A frosted-glass pop-up menu used instead of the plain system dialogs. */
class GlassMenu(private val ctx: Context, private val unit: Float) {

    class Item(val label: String, val checked: Boolean = false, val action: () -> Unit)

    private fun u(v: Int) = (v * unit).toInt()
    private fun uf(v: Float) = v * unit

    fun show(title: String, items: List<Item>, message: String? = null, focusIndex: Int = 0) {
        val d = Dialog(ctx, android.R.style.Theme_Translucent_NoTitleBar)
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.30f)
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }

        val root = FrameLayout(ctx)
        root.setOnClickListener { d.dismiss() }

        val panel = GlassPanel(ctx, uf(20f))
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(u(14), u(18), u(14), u(14))
        panel.isClickable = true // don't dismiss when clicking inside

        val t = TextView(ctx)
        t.text = title.uppercase()
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(13f))
        t.typeface = Typeface.DEFAULT_BOLD
        t.letterSpacing = 0.18f
        t.setTextColor(0xCCFFFFFF.toInt())
        t.setPadding(u(12), 0, u(12), u(10))
        panel.addView(t)

        if (message != null) {
            val m = TextView(ctx)
            m.text = message
            m.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(14f))
            m.setTextColor(0xE6FFFFFF.toInt())
            m.setLineSpacing(0f, 1.2f)
            m.setPadding(u(12), 0, u(12), u(12))
            panel.addView(m)
        }

        val list = LinearLayout(ctx)
        list.orientation = LinearLayout.VERTICAL
        val rows = ArrayList<View>()
        for (it in items) {
            val row = row(it.label + if (it.checked) "   ✓" else "")
            row.setOnClickListener { _ ->
                d.dismiss()
                it.action()
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            rows.add(row)
        }

        val maxH = (ctx.resources.displayMetrics.heightPixels * 0.62f).toInt()
        val sv = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
            }
        }
        sv.isVerticalScrollBarEnabled = false
        sv.addView(list)
        panel.addView(sv)

        val plp = FrameLayout.LayoutParams(u(440), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        root.addView(panel, plp)
        d.setContentView(root)
        d.show()

        panel.alpha = 0f
        panel.scaleX = 0.96f
        panel.scaleY = 0.96f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        rows.getOrNull(focusIndex.coerceIn(0, Math.max(0, rows.size - 1)))?.requestFocus()
    }

    private fun row(label: String): TextView {
        val normal = 0xF2FFFFFF.toInt()
        val dark = 0xFF10141F.toInt()
        val r = TextView(ctx)
        r.text = label
        r.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(15f))
        r.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        r.setTextColor(normal)
        r.maxLines = 2
        r.setPadding(u(14), u(11), u(14), u(11))
        r.isFocusable = true
        r.isClickable = true
        val off = GradientDrawable().also { it.setColor(Color.TRANSPARENT); it.cornerRadius = uf(12f) }
        val on = GradientDrawable().also { it.setColor(Color.WHITE); it.cornerRadius = uf(12f) }
        r.background = off
        r.setOnFocusChangeListener { v, f ->
            (v as TextView).setTextColor(if (f) dark else normal)
            v.background = if (f) on else off
        }
        return r
    }
}
