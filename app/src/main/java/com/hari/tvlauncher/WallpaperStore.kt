package com.hari.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Shared wallpaper list + decoding (bundled assets, drawn scenes, and files added by the user). */
object WallpaperStore {

    class Item(val name: String, val scene: Wallpapers.Scene?, val file: File?, val asset: String?)

    fun list(ctx: Context): List<Item> {
        val out = ArrayList<Item>()
        try {
            ctx.assets.list("wallpapers")?.sorted()?.forEach { fname ->
                if (isImage(fname)) {
                    val label = fname.substringBeforeLast('.').replace(Regex("^\\d+_"), "")
                    out.add(Item(label, null, null, "wallpapers/$fname"))
                }
            }
        } catch (e: Exception) {
        }
        for (s in Wallpapers.scenes) out.add(Item(s.name, s, null, null))
        try {
            val dir = ctx.getExternalFilesDir("wallpapers")
            dir?.listFiles { f -> isImage(f.name) }?.sortedBy { it.name }?.forEach {
                out.add(Item(it.nameWithoutExtension, null, it, null))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun isImage(n: String): Boolean {
        val l = n.lowercase()
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")
    }

    fun decode(ctx: Context, item: Item, targetW: Int): Bitmap {
        val asset = item.asset
        val file = item.file
        val scene = item.scene
        val bmp: Bitmap? = try {
            when {
                asset != null -> decodeStream(targetW) { ctx.assets.open(asset) }
                file != null -> decodeStream(targetW) { file.inputStream() }
                scene != null -> Wallpapers.render(scene, 1280, 720)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
        return bmp ?: Wallpapers.render(Wallpapers.scenes[0], 1280, 720)
    }

    private fun decodeStream(targetW: Int, open: () -> java.io.InputStream): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        open().use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (o.outWidth / (sample * 2) >= targetW) sample *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = sample
        o2.inPreferredConfig = Bitmap.Config.RGB_565
        return open().use { BitmapFactory.decodeStream(it, null, o2) }
    }
}
