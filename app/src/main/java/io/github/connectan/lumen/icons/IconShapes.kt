package io.github.connectan.lumen.icons

import android.graphics.Path
import io.github.connectan.lumen.data.IconShape
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Icon mask paths, drawn by us (not the system mask) so every icon gets the same shape. */
object IconShapes {
    /**
     * @param corner 0 = square corners … 1 = fully round.
     * ROUNDED_SOFT is a superellipse (continuous curvature, no visible "joint" where the corner
     * starts); ROUNDED_SHARP is a classic rounded rectangle with circular arcs.
     */
    fun path(shape: IconShape, corner: Float, size: Float, out: Path = Path()): Path {
        out.reset()
        when (shape) {
            IconShape.CIRCLE -> out.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW)
            IconShape.SQUARE -> out.addRect(0f, 0f, size, size, Path.Direction.CW)
            IconShape.ROUNDED_SHARP -> {
                val r = corner.coerceIn(0f, 1f) * size / 2f
                out.addRoundRect(0f, 0f, size, size, r, r, Path.Direction.CW)
            }
            IconShape.ROUNDED_SOFT -> superellipse(out, size, corner)
        }
        return out
    }

    private fun superellipse(p: Path, s: Float, corner: Float) {
        // corner 1 → n = 2 (circle); 0.5 → n = 4 (squircle); → 0 tends to a square.
        val n = 2.0 / corner.coerceIn(0.06f, 1f)
        val e = 2.0 / n
        val r = s / 2.0
        val steps = 160
        for (i in 0 until steps) {
            val t = 2.0 * Math.PI * i / steps
            val c = cos(t); val sn = sin(t)
            val x = (r + r * sign(c) * abs(c).pow(e)).toFloat()
            val y = (r + r * sign(sn) * abs(sn).pow(e)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }
}
