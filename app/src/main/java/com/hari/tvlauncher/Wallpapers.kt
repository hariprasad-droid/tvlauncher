package com.hari.tvlauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import java.util.Random

/**
 * Original, procedurally drawn wallpapers (no copyrighted game art).
 * Put your own JPG/PNG files in the app's "wallpapers" folder to add more.
 */
object Wallpapers {

    class Scene(
        val name: String,
        val sky: IntArray,
        val sun: Int,
        val far: Int,
        val near: Int,
        val water: Boolean,
        val palms: Boolean,
        val stars: Boolean
    )

    val scenes = listOf(
        Scene(
            "Sunset Palms",
            intArrayOf(0xFF2A1A5E.toInt(), 0xFFE5457E.toInt(), 0xFFFFB05C.toInt()),
            0xFFFFE9A8.toInt(), 0xFF6B2D73.toInt(), 0xFF160B2B.toInt(),
            water = false, palms = true, stars = false
        ),
        Scene(
            "Ocean Keys",
            intArrayOf(0xFF1A7FD6.toInt(), 0xFF5DB8EE.toInt(), 0xFFC8EEF9.toInt()),
            0xFFFFFFFF.toInt(), 0xFF1F9A8F.toInt(), 0xFF0B5C66.toInt(),
            water = true, palms = true, stars = false
        ),
        Scene(
            "Golden Hour",
            intArrayOf(0xFF8A5A2B.toInt(), 0xFFE8B66A.toInt(), 0xFFFBE7B8.toInt()),
            0xFFFFF6D6.toInt(), 0xFF9A6B3A.toInt(), 0xFF3B2614.toInt(),
            water = false, palms = false, stars = false
        ),
        Scene(
            "Bay City",
            intArrayOf(0xFF2F78C8.toInt(), 0xFF8FC3EE.toInt(), 0xFFE7F3FB.toInt()),
            0xFFFFFFFF.toInt(), 0xFF5B7FA6.toInt(), 0xFF1D3552.toInt(),
            water = true, palms = false, stars = false
        ),
        Scene(
            "Night Drive",
            intArrayOf(0xFF05060F.toInt(), 0xFF1B1F4A.toInt(), 0xFF5A2D82.toInt()),
            0xFFF2F2FF.toInt(), 0xFF2A2158.toInt(), 0xFF0A0A1A.toInt(),
            water = false, palms = false, stars = true
        )
    )

    fun render(s: Scene, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Sky
        p.shader = LinearGradient(0f, 0f, 0f, hf * 0.78f, s.sky, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, wf, hf, p)
        p.shader = null

        // Stars
        if (s.stars) {
            val r = Random(7)
            p.color = 0xFFFFFFFF.toInt()
            for (i in 0 until 140) {
                p.alpha = 80 + r.nextInt(170)
                c.drawCircle(r.nextFloat() * wf, r.nextFloat() * hf * 0.55f, 0.6f + r.nextFloat() * 1.8f * (wf / 1280f), p)
            }
            p.alpha = 255
        }

        // Sun / moon with glow
        val sx = wf * 0.68f
        val sy = hf * 0.50f
        val sr = hf * 0.11f
        p.shader = RadialGradient(
            sx, sy, sr * 4.2f,
            intArrayOf((s.sun and 0x00FFFFFF) or 0x99000000.toInt(), (s.sun and 0x00FFFFFF)),
            floatArrayOf(0.15f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(sx, sy, sr * 4.2f, p)
        p.shader = null
        p.color = s.sun
        c.drawCircle(sx, sy, sr, p)

        // Far and near land ridges
        ridge(c, w, h, 0.66f, 0.07f, 9f, 1.3f, s.far)
        if (s.water) {
            // Water band
            p.shader = LinearGradient(
                0f, hf * 0.70f, 0f, hf,
                (s.far and 0x00FFFFFF) or 0xCC000000.toInt(), s.near, Shader.TileMode.CLAMP
            )
            c.drawRect(0f, hf * 0.70f, wf, hf, p)
            p.shader = null
        }
        ridge(c, w, h, 0.80f, 0.06f, 6f, 0.4f, s.near)

        if (s.palms) {
            palm(c, wf * 0.14f, hf * 1.02f, hf * 0.55f, -0.18f, s.near)
            palm(c, wf * 0.22f, hf * 1.02f, hf * 0.40f, 0.12f, s.near)
            palm(c, wf * 0.90f, hf * 1.02f, hf * 0.48f, 0.15f, s.near)
        }
        return bmp
    }

    private fun ridge(c: Canvas, w: Int, h: Int, base: Float, amp: Float, freq: Float, phase: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        val path = Path()
        val wf = w.toFloat()
        val hf = h.toFloat()
        path.moveTo(0f, hf)
        var x = 0f
        while (x <= wf) {
            val t = x / wf
            val y = hf * base + hf * amp *
                (0.6f * Math.sin((t * freq + phase).toDouble()).toFloat() +
                    0.4f * Math.sin((t * freq * 2.3f + phase * 1.7f).toDouble()).toFloat())
            path.lineTo(x, y)
            x += 6f
        }
        path.lineTo(wf, hf)
        path.close()
        c.drawPath(path, p)
    }

    private fun palm(c: Canvas, x: Float, baseY: Float, height: Float, lean: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = height * 0.035f
        val topX = x + lean * height
        val topY = baseY - height
        val trunk = Path()
        trunk.moveTo(x, baseY)
        trunk.quadTo(x + lean * height * 0.2f, baseY - height * 0.5f, topX, topY)
        c.drawPath(trunk, p)

        p.strokeWidth = height * 0.018f
        val len = height * 0.38f
        val angles = floatArrayOf(-160f, -125f, -90f, -55f, -20f, 15f, 195f)
        for (a in angles) {
            val rad = Math.toRadians(a.toDouble())
            val ex = topX + (Math.cos(rad) * len).toFloat()
            val ey = topY + (Math.sin(rad) * len).toFloat() * 0.8f + len * 0.28f
            val leaf = Path()
            leaf.moveTo(topX, topY)
            leaf.quadTo(
                topX + (Math.cos(rad) * len * 0.55f).toFloat(),
                topY + (Math.sin(rad) * len * 0.55f).toFloat() - len * 0.18f,
                ex, ey
            )
            c.drawPath(leaf, p)
        }
    }
}
