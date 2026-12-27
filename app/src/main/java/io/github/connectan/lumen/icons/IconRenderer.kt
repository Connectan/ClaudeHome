package io.github.connectan.lumen.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.GlassStyle
import io.github.connectan.lumen.data.IconShape
import kotlin.math.roundToInt

/** Everything that changes how an icon looks. [key] goes into the cache file name. */
data class IconSpec(
    val shape: IconShape,
    val corner: Float,
    val sizePx: Int,
    val mono: Boolean,
    val monoBg: Int,
    val monoFg: Int,
    val glass: GlassStyle = GlassStyle.NONE,
    /** Glass strength in tenths (0…10), so the slider doesn't re-render icons for every tiny step. */
    val glassStep: Int = 6,
    val glassDark: Boolean = false,
    /** Glyph Forge style: the icon redrawn as a round dot matrix (white LEDs on black). */
    val glyph: Boolean = false,
) {
    val key: String = buildString {
        append("r3-") // drawing rules changed: redraw cached icons
        append(shape.ordinal).append('-').append((corner * 100).roundToInt()).append('-').append(sizePx)
        if (mono) append("-m").append(Integer.toHexString(monoBg)).append(Integer.toHexString(monoFg))
        if (glyph) append("-y").append(GlyphIcons.GRID).append('s')
        else if (glass != GlassStyle.NONE) append("-g").append(glass.ordinal).append(glassStep).append(if (glassDark) 'd' else 'l')
    }
}

object IconRenderer {
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun render(ctx: Context, app: AppInfo, spec: IconSpec): Bitmap {
        val s = spec.sizePx
        val density = ctx.resources.displayMetrics.densityDpi
        val d: Drawable = runCatching { app.info.getIcon(density) }.getOrNull() ?: ctx.packageManager.defaultActivityIcon
        val clip = IconShapes.path(spec.shape, spec.corner, s.toFloat())
        val out = if (spec.glyph) GlyphIcons.render(d, s, clip) else styled(d, s, clip, spec, app.pkg in ROUND_LOGOS)
        return badge(ctx, app, out)
    }

    /** Apps whose logo is a circle but whose layers paint the whole square. */
    private val ROUND_LOGOS = setOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary")

    /** How wide such a logo is drawn on its plate. */
    private const val ROUND_LOGO_SIZE = 0.72f

    private fun styled(d: Drawable, s: Int, clip: android.graphics.Path, spec: IconSpec, roundLogo: Boolean): Bitmap {
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)

        val glass = spec.glass != GlassStyle.NONE
        val level = spec.glassStep / 10f
        if (d is AdaptiveIconDrawable) {
            // Layers are 108 units with a 72-unit visible area: draw them at 150 %, centred, then mask.
            val b = Rect(-s / 4, -s / 4, s + s / 4, s + s / 4)
            c.save()
            c.clipPath(clip)
            val mono = if (spec.mono && Build.VERSION.SDK_INT >= 33) d.monochrome?.mutate() else null
            if (glass) glassBase(c, s, spec, level)
            if (mono != null) {
                plate(c, s, glass, spec, level) { c.drawColor(spec.monoBg) }
                mono.bounds = b
                mono.colorFilter = PorterDuffColorFilter(spec.monoFg, PorterDuff.Mode.SRC_IN)
                mono.draw(c)
            } else if (spec.mono) {
                // No themed layer of its own: one is worked out from the artwork.
                val art = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                layers(Canvas(art), d, b)
                autoMono(c, art, s, glass, spec, level)
            } else if (roundLogo && fillsCorners(d, s, b)) {
                // The circle out of the artwork, with a margin, on a white plate of the icon's shape.
                plate(c, s, glass, spec, level) { c.drawColor(Color.WHITE) }
                c.scale(ROUND_LOGO_SIZE, ROUND_LOGO_SIZE, s / 2f, s / 2f)
                c.clipPath(IconShapes.path(IconShape.CIRCLE, 1f, s.toFloat()))
                layers(c, d, b)
            } else {
                val bg = d.background
                plate(c, s, glass, spec, level) { if (bg != null) { bg.bounds = b; bg.draw(c) } else c.drawColor(Color.WHITE) }
                d.foreground?.let { it.bounds = b; it.draw(c) }
            }
            c.restore()
        } else {
            legacy(c, d, s, clip, spec, level)
        }
        if (glass) glassLight(c, s, clip, spec, level)
        return out
    }

    private fun layers(c: Canvas, d: AdaptiveIconDrawable, b: Rect) {
        d.background?.let { it.bounds = b; it.draw(c) }
        d.foreground?.let { it.bounds = b; it.draw(c) }
    }

    /** Whether the artwork itself has colour out in the corner (and so no margin of its own). */
    private fun fillsCorners(d: AdaptiveIconDrawable, s: Int, b: Rect): Boolean {
        val tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        layers(Canvas(tmp), d, b)
        val p = tmp.getPixel(s / 10, s / 10)
        tmp.recycle()
        return Color.alpha(p) > 200 && (Color.red(p) < 235 || Color.green(p) < 235 || Color.blue(p) < 235)
    }

    private fun badge(ctx: Context, app: AppInfo, out: Bitmap): Bitmap {
        if (app.isWork) {
            val s = out.width
            // The system's own work badge, drawn on top of our shaped icon.
            val badged = ctx.packageManager.getUserBadgedIcon(BitmapDrawable(ctx.resources, out), app.user)
            if (badged !is BitmapDrawable || badged.bitmap !== out) {
                val o2 = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                badged.setBounds(0, 0, s, s)
                badged.draw(Canvas(o2))
                return o2
            }
        }
        return out
    }

    // ── glass icons ─────────────────────────────────────────────────────────
    // The icon's own background layer turns see-through (more so for liquid glass), over a light
    // or dark glass tint; the artwork stays fully opaque; a sheen and an edge light go on top.
    // Rendered once into the icon cache like any other style — nothing is drawn live.

    /** Glass tint under the (now see-through) background layer. */
    private fun glassBase(c: Canvas, s: Int, spec: IconSpec, l: Float) {
        val liquid = spec.glass == GlassStyle.LIQUID
        val a = if (liquid) 0.10f + 0.10f * l else 0.40f + 0.30f * l
        val tint = if (spec.glassDark) Color.rgb(28, 28, 32) else Color.WHITE
        c.drawColor(withAlpha(tint, if (spec.glassDark) a + 0.12f else a))
    }

    /** Draws the icon's background layer, faded by the glass strength. */
    private inline fun plate(c: Canvas, s: Int, glass: Boolean, spec: IconSpec, l: Float, draw: () -> Unit) {
        if (!glass) { draw(); return }
        val keep = if (spec.glass == GlassStyle.LIQUID) 1f - (0.55f + 0.35f * l) else 1f - (0.35f + 0.35f * l)
        val n = c.saveLayerAlpha(0f, 0f, s.toFloat(), s.toFloat(), (keep.coerceIn(0f, 1f) * 255).roundToInt())
        draw()
        c.restoreToCount(n)
    }

    /** Sheen from the top, a faint glow at the bottom, and the rim light along the outline. */
    private fun glassLight(c: Canvas, s: Int, clip: android.graphics.Path, spec: IconSpec, l: Float) {
        val f = s.toFloat()
        val liquid = spec.glass == GlassStyle.LIQUID
        c.save()
        c.clipPath(clip)
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, f * 0.55f,
                withAlpha(Color.WHITE, (if (liquid) 0.22f else 0.14f) + 0.26f * l), Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, f, f * 0.55f, sheen)
        if (liquid) {
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, f * 0.70f, 0f, f,
                    Color.TRANSPARENT, withAlpha(Color.WHITE, 0.08f + 0.16f * l), Shader.TileMode.CLAMP,
                )
            }
            c.drawRect(0f, f * 0.70f, f, f, glow)
        }
        // Stroke centred on the outline; the clip keeps the inner half → a crisp inside edge.
        val rimW = f * (if (liquid) 0.05f + 0.03f * l else 0.035f)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimW
            shader = if (liquid) {
                LinearGradient(
                    0f, 0f, f, f,
                    intArrayOf(
                        withAlpha(Color.WHITE, 0.45f + 0.45f * l),
                        withAlpha(Color.WHITE, 0.06f),
                        withAlpha(Color.WHITE, 0.25f + 0.30f * l),
                    ),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f, 0f, 0f, f,
                    withAlpha(Color.WHITE, 0.45f + 0.25f * l), withAlpha(Color.WHITE, 0.12f), Shader.TileMode.CLAMP,
                )
            }
        }
        c.drawPath(clip, rim)
        c.restore()
    }

    private fun withAlpha(color: Int, a: Float): Int = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

    /** Old-style icon: shrink it onto a plate whose color comes from the icon's own edge. */
    private fun legacy(c: Canvas, d: Drawable, s: Int, clip: android.graphics.Path, spec: IconSpec, l: Float) {
        val tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s)
        d.draw(Canvas(tmp))
        val plateColor = edgeColor(tmp)
        val glass = spec.glass != GlassStyle.NONE
        if (spec.mono) {
            c.save()
            c.clipPath(clip)
            if (glass) glassBase(c, s, spec, l)
            autoMono(c, tmp, s, glass, spec, l)
            c.restore()
            return
        }
        c.save()
        c.clipPath(clip)
        if (glass) glassBase(c, s, spec, l)
        plate(c, s, glass, spec, l) { c.drawColor(plateColor) }
        val inner = s * 0.72f
        val off = (s - inner) / 2f
        c.drawBitmap(tmp, null, RectF(off, off, off + inner, off + inner), filter)
        c.restore()
        tmp.recycle()
    }

    /**
     * A themed icon for an app that ships none. A logo on a flat colour becomes its own shape in the
     * theme's colour; a picture (a game's character) is redrawn in shades between the two theme colours.
     * [art] is recycled.
     */
    private fun autoMono(c: Canvas, art: Bitmap, s: Int, glass: Boolean, spec: IconSpec, l: Float) {
        val px = IntArray(s * s)
        art.getPixels(px, 0, s, 0, 0, s, s)
        art.recycle()
        val shape = MonoArt.logo(px, s)
        plate(c, s, glass, spec, l) { c.drawColor(spec.monoBg) }
        val out = if (shape != null) {
            IntArray(px.size) { (spec.monoFg and 0x00FFFFFF) or (shape[it] shl 24) }
        } else {
            MonoArt.shades(px, spec.monoBg, spec.monoFg)
        }
        val b = Bitmap.createBitmap(out, s, s, Bitmap.Config.ARGB_8888)
        // A free-standing logo has no margin of its own.
        val scale = if (shape != null && MonoArt.touchesEdge(shape, s)) 0.82f else 1f
        val inner = s * scale
        val off = (s - inner) / 2f
        c.drawBitmap(b, null, RectF(off, off, off + inner, off + inner), filter)
        b.recycle()
    }

    /** Average color just inside the outline of the icon's opaque area. */
    internal fun edgeColor(b: Bitmap): Int {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        fun take(x: Int, y: Int) {
            val p = px[y * w + x]
            r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++
        }
        fun opaque(x: Int, y: Int) = Color.alpha(px[y * w + x]) > 200
        val inset = maxOf(1, w / 48)
        for (y in 0 until h step 2) {
            var x = 0
            while (x < w && !opaque(x, y)) x++
            if (x < w) take(minOf(w - 1, x + inset), y)
            x = w - 1
            while (x >= 0 && !opaque(x, y)) x--
            if (x >= 0) take(maxOf(0, x - inset), y)
        }
        for (x in 0 until w step 2) {
            var y = 0
            while (y < h && !opaque(x, y)) y++
            if (y < h) take(x, minOf(h - 1, y + inset))
            y = h - 1
            while (y >= 0 && !opaque(x, y)) y--
            if (y >= 0) take(x, maxOf(0, y - inset))
        }
        if (n < 8) return Color.WHITE
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }
}
