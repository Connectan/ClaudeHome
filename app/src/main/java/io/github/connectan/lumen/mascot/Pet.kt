package io.github.connectan.lumen.mascot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The island's companion: the user's own picture, read back onto its 12 x 8 pixel grid
 * (assets/pet.png) so both sides match, and drawn in parts: body, arms, four legs and eyes.
 */
object Pet {
    const val ASPECT = 8f / 12f

    private var art: Bitmap? = null
    private var eyeColor = 0
    private val pixels = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val fill = Paint()
    private val src = Rect()
    private val dst = RectF()

    private val LEGS = intArrayOf(2, 4, 7, 9)
    private val EYES = intArrayOf(3, 8)

    /** The picture with its eyes filled in, so they can be drawn where it looks without leaving an outline. */
    private fun load(context: Context): Bitmap = art ?: context.assets.open("pet.png").use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false; inMutable = true })!!
    }.also {
        art = it
        eyeColor = it.getPixel(EYES[0], 1)
        val body = it.getPixel(5, 0)
        for (x in EYES) it.setPixel(x, 1, body)
    }

    /**
     * Feet on ([cx], [ground]), about [size] wide (whole pixels per cell, so it stays symmetric).
     * [stride] counts steps (0 = standing), [squash] flattens (+) or stretches (-) it, [face] is
     * -1 left … 1 right, [wave] is -1 … 1 of the arms, [spin] turns it about its middle.
     */
    fun draw(
        context: Context, c: Canvas, cx: Float, ground: Float, size: Float, stride: Float = 0f, squash: Float = 0f,
        face: Float = 0f, shut: Boolean = false, alpha: Float = 1f, wave: Float = 0f, spin: Float = 0f, startled: Boolean = false,
    ) {
        val b = load(context)
        val a = (255 * alpha.coerceIn(0f, 1f)).toInt()
        pixels.alpha = a
        val u = maxOf(1, (size / 12f).roundToInt()).toFloat()
        c.save()
        c.translate(cx.roundToInt().toFloat(), ground.roundToInt().toFloat())
        if (spin != 0f) c.rotate(spin, 0f, -4 * u)
        c.scale(1f + squash * 0.3f, 1f - squash * 0.3f)
        c.translate(-6 * u, -8 * u)

        fun part(left: Int, top: Int, right: Int, bottom: Int, dx: Float = 0f, dy: Float = 0f) {
            src.set(left, top, right, bottom)
            dst.set(left * u + dx, top * u + dy, right * u + dx, bottom * u + dy)
            c.drawBitmap(b, src, dst, pixels)
        }

        // Legs: neighbours lift in turn while it walks; a lifted leg is shorter, still joined to the body.
        for (i in LEGS.indices) {
            val lift = if (stride == 0f) 0f else maxOf(0f, sin(stride * PI.toFloat() + if (i % 2 == 0) 0f else PI.toFloat()))
            src.set(LEGS[i], 6, LEGS[i] + 1, 8)
            dst.set(LEGS[i] * u, 6 * u, (LEGS[i] + 1) * u, (8 - lift) * u)
            c.drawBitmap(b, src, dst, pixels)
        }
        // Arms swing opposite to each other when walking, together when waving.
        val swing = if (stride == 0f) 0f else sin(stride * PI.toFloat())
        part(0, 2, 2, 4, dy = (swing - wave) * 0.7f * u)
        part(10, 2, 12, 4, dy = (-swing - wave) * 0.7f * u)
        part(2, 0, 10, 6)

        // Eyes, where it is looking.
        fill.color = eyeColor
        fill.alpha = a
        val look = face * 0.4f * u
        val top = if (shut) 1.4f else if (startled) 0.6f else 1f
        val bottom = if (shut) 1.7f else if (startled) 2.2f else 2f
        for (x in EYES) c.drawRect(x * u + look, top * u, (x + 1) * u + look, bottom * u, fill)
        c.restore()
    }
}
