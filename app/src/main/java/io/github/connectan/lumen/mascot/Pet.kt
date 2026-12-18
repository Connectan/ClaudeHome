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

/** A small pixel sign floating over its head. */
enum class Mark(val rows: List<String>) {
    NONE(emptyList()),
    HEART(listOf("01010", "11111", "01110", "00100")),
    SLEEP(listOf("1111", "0010", "0100", "1111")),
    NOTE(listOf("0111", "0101", "0100", "1100", "1100")),
    BANG(listOf("11", "11", "11", "00", "11")),
}

/**
 * Another way to draw the companion, found at run time by [Pet] when a build carries one (see LumenApp).
 * Taller or wider than the pixel one: [aspect] is its height over its width.
 */
interface PetSkin {
    val aspect: Float
    fun draw(
        context: Context, c: Canvas, cx: Float, ground: Float, size: Float, stride: Float, squash: Float, face: Float,
        shut: Boolean, alpha: Float, wave: Float, spin: Float, startled: Boolean, happy: Boolean, sit: Float, raise: Float, mark: Mark,
    )
}

/**
 * The island's companion: the user's own picture, read back onto its 12 x 8 pixel grid
 * (assets/pet.png) so both sides match, and drawn in parts: body, arms, four legs and eyes.
 */
object Pet {
    private const val PIXEL_ASPECT = 8f / 12f

    /** Set once at start-up when this build has another look for it. */
    var skin: PetSkin? = null

    /** Height over width of whatever is drawn. */
    val aspect: Float get() = skin?.aspect ?: PIXEL_ASPECT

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
     * -1 left … 1 right, [wave] is -1 … 1 of the arms, [spin] turns it about its middle, [turn] is its
     * [sit] 0 … 1 lets the body down onto the legs, [raise] lifts one
     * arm, and [mark] floats over its head, [markAge] 0 … 1 rising and fading.
     */
    fun draw(
        context: Context, c: Canvas, cx: Float, ground: Float, size: Float, stride: Float = 0f, squash: Float = 0f,
        face: Float = 0f, shut: Boolean = false, alpha: Float = 1f, wave: Float = 0f, spin: Float = 0f, startled: Boolean = false,
        happy: Boolean = false, sit: Float = 0f, raise: Float = 0f, mark: Mark = Mark.NONE, markAge: Float = 0f,
        skinned: Boolean = true,
    ) {
        val other = if (skinned) skin else null
        if (other != null) {
            other.draw(context, c, cx, ground, size, stride, squash, face, shut, alpha, wave, spin, startled, happy, sit, raise, mark)
            val u = size / 12f
            if (mark != Mark.NONE) drawMark(c, mark, cx + 3 * u, ground - size * other.aspect - markAge * 3 * u, u * 0.8f, alpha * (1f - markAge * markAge))
            return
        }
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

        val down = sit.coerceIn(0f, 1f) * 1.6f * u

        // Legs: neighbours lift in turn while it walks; a lifted leg is shorter, still joined to the body.
        for (i in LEGS.indices) {
            val lift = if (stride == 0f) 0f else maxOf(0f, sin(stride * PI.toFloat() + if (i % 2 == 0) 0f else PI.toFloat()))
            src.set(LEGS[i], 6, LEGS[i] + 1, 8)
            dst.set(LEGS[i] * u, 6 * u + down, (LEGS[i] + 1) * u, maxOf(6 * u + down, (8 - lift) * u))
            c.drawBitmap(b, src, dst, pixels)
        }
        // Arms swing opposite to each other when walking, together when waving.
        val swing = if (stride == 0f) 0f else sin(stride * PI.toFloat())
        part(0, 2, 2, 4, dy = (swing - wave) * 0.7f * u + down)
        part(10, 2, 12, 4, dy = (-swing - wave - raise * 1.8f) * 0.7f * u + down)
        part(2, 0, 10, 6, dy = down)

        // Eyes, where it is looking.
        fill.color = eyeColor
        fill.alpha = a
        val look = face * 0.4f * u
        val top = if (shut) 1.4f else if (startled) 0.6f else 1f
        val bottom = if (shut) 1.7f else if (startled) 2.2f else 2f
        fun eye(left: Float, from: Float, right: Float, to: Float) = c.drawRect(left * u + look, from * u + down, right * u + look, to * u + down, fill)
        for (x in EYES) {
            if (happy && !shut && !startled) {
                // Smiling eyes: an arch, its top over the eye and a foot half a cell out on each side.
                eye(x.toFloat(), 0.9f, x + 1f, 1.4f)
                eye(x - 0.5f, 1.4f, x.toFloat(), 1.9f)
                eye(x + 1f, 1.4f, x + 1.5f, 1.9f)
            } else eye(x.toFloat(), top, x + 1f, bottom)
        }
        c.restore()
        if (mark != Mark.NONE) drawMark(c, mark, cx + 3 * u, ground - 9.5f * u - markAge * 3 * u, u * 0.8f, alpha * (1f - markAge * markAge))
    }

    /** Upright whatever the body is doing; its bottom left corner is at ([x], [y]). */
    private fun drawMark(c: Canvas, mark: Mark, x: Float, y: Float, cell: Float, alpha: Float) {
        fill.color = 0xFFD97757.toInt()
        fill.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        mark.rows.forEachIndexed { j, row ->
            row.forEachIndexed { i, on ->
                val top = y - (mark.rows.size - j) * cell
                if (on == '1') c.drawRect(x + i * cell, top, x + (i + 1) * cell, top + cell, fill)
            }
        }
    }
}
