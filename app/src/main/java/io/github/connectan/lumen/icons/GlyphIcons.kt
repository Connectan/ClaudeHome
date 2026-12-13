package io.github.connectan.lumen.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Glyph Forge style icons: the app's artwork sampled onto a dot matrix and drawn as
 * white LED dots on a black plate (unlit dots stay faintly visible, as on the Glyph Matrix).
 * Rendered once into the icon cache like every other style.
 */
object GlyphIcons {
    /** Dots across. Odd, so the matrix has a centre dot like the 25×25 / 13×13 hardware. */
    const val GRID = 21

    private const val OFF_ALPHA = 0x2A
    private const val LEVELS = 6

    fun render(d: Drawable, s: Int, clip: Path): Bitmap {
        val v = levels(d, s)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.save()
        c.clipPath(clip)
        c.drawColor(Color.BLACK)
        val cell = s / GRID.toFloat()
        val r = cell * 0.38f
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        // The matrix takes the icon's own shape: a square icon is filled to its corners, not with a
        // round matrix on a square plate. Dots that the outline would cut are left out.
        val inside = Region().apply { setPath(clip, Region(0, 0, s, s)) }
        val reach = r * 0.7f
        for (y in 0 until GRID) for (x in 0 until GRID) {
            val cx = (x + 0.5f) * cell; val cy = (y + 0.5f) * cell
            if (!inside.contains((cx - reach).toInt(), cy.toInt()) || !inside.contains((cx + reach).toInt(), cy.toInt()) ||
                !inside.contains(cx.toInt(), (cy - reach).toInt()) || !inside.contains(cx.toInt(), (cy + reach).toInt())
            ) continue
            val q = (v[y * GRID + x] * LEVELS).roundToInt() / LEVELS.toFloat()
            val a = if (q <= 0f) OFF_ALPHA else (OFF_ALPHA + (255 - OFF_ALPHA) * q).roundToInt()
            dot.color = (a shl 24) or 0xFFFFFF
            c.drawCircle(cx, cy, r, dot)
        }
        c.restore()
        return out
    }

    /** Brightness 0…1 per dot: how much each cell of the artwork stands out from its background. */
    private fun levels(d: Drawable, s: Int): FloatArray {
        val n = GRID * GRID
        val sum = FloatArray(n)
        val cnt = IntArray(n)
        val px = IntArray(s * s)
        val tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(tmp)
        // Layers are 108 units with a 72-unit visible area: draw them at 150 %, centred.
        val b = Rect(-s / 4, -s / 4, s + s / 4, s + s / 4)

        val mono = if (d is AdaptiveIconDrawable && Build.VERSION.SDK_INT >= 33) d.monochrome?.mutate() else null
        val value: (Int) -> Float
        if (mono != null) {
            // The app's own silhouette: alpha is exactly "lit".
            mono.bounds = b
            mono.draw(c)
            value = { p -> Color.alpha(p) / 255f }
        } else {
            val bg: Int
            if (d is AdaptiveIconDrawable) {
                d.background?.let { it.bounds = b; it.draw(c) } ?: c.drawColor(Color.WHITE)
                bg = average(tmp, px)
                d.foreground?.let { it.bounds = b; it.draw(c) }
            } else {
                d.setBounds(0, 0, s, s)
                d.draw(c)
                bg = IconRenderer.edgeColor(tmp)
                // Paint the plate colour under the legacy artwork so its transparent margin counts as background.
                val under = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                Canvas(under).apply { drawColor(bg); drawBitmap(tmp, 0f, 0f, null) }
                tmp.recycle()
                return accumulate(under, s, px, sum, cnt) { p -> distance(p, bg) }
            }
            value = { p -> distance(p, bg) }
        }
        return accumulate(tmp, s, px, sum, cnt, value)
    }

    private inline fun accumulate(bmp: Bitmap, s: Int, px: IntArray, sum: FloatArray, cnt: IntArray, value: (Int) -> Float): FloatArray {
        bmp.getPixels(px, 0, s, 0, 0, s, s)
        bmp.recycle()
        for (y in 0 until s) {
            val gy = (y * GRID / s).coerceAtMost(GRID - 1)
            for (x in 0 until s) {
                val i = gy * GRID + (x * GRID / s).coerceAtMost(GRID - 1)
                sum[i] += value(px[y * s + x]); cnt[i]++
            }
        }
        var max = 0f
        for (i in sum.indices) { sum[i] = if (cnt[i] > 0) sum[i] / cnt[i] else 0f; if (sum[i] > max) max = sum[i] }
        // Normalise so the strongest part of every icon is fully lit; drop faint noise.
        if (max < 0.02f) return sum
        for (i in sum.indices) {
            val t = sum[i] / max
            sum[i] = if (t < 0.18f) 0f else t.pow(0.8f)
        }
        return sum
    }

    private fun distance(p: Int, bg: Int): Float {
        val a = Color.alpha(p) / 255f
        val dr = (Color.red(p) - Color.red(bg)).toFloat()
        val dg = (Color.green(p) - Color.green(bg)).toFloat()
        val db = (Color.blue(p) - Color.blue(bg)).toFloat()
        return a * sqrt(dr * dr + dg * dg + db * db) / 441.7f
    }

    private fun average(b: Bitmap, px: IntArray): Int {
        val w = b.width; val h = b.height
        b.getPixels(px, 0, w, 0, 0, w, h)
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        for (i in 0 until w * h step 7) { val p = px[i]; r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++ }
        return if (n == 0) Color.WHITE else Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }
}
