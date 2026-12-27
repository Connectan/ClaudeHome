package io.github.connectan.lumen.icons

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Works out one-colour artwork from a square ARGB icon. Plain pixel arithmetic, so it can be tested. */
internal object MonoArt {
    private fun a(p: Int) = p ushr 24
    private fun r(p: Int) = p shr 16 and 0xFF
    private fun g(p: Int) = p shr 8 and 0xFF
    private fun b(p: Int) = p and 0xFF
    private fun far(p: Int, q: Int) = max(abs(r(p) - r(q)), max(abs(g(p) - g(q)), abs(b(p) - b(q))))

    /** The commonest solid colour among [at], with the share of them close to it. */
    private fun common(px: IntArray, at: List<Int>): Pair<Int, Float>? {
        val solid = at.map { px[it] }.filter { a(it) > 200 }
        if (solid.isEmpty()) return null
        val top = solid.groupBy { (r(it) shr 4 shl 8) or (g(it) shr 4 shl 4) or (b(it) shr 4) }.maxBy { it.value.size }.value.first()
        return top to solid.count { far(it, top) < 40 }.toFloat() / solid.size
    }

    /**
     * For a logo on a flat colour: how solid each pixel is (0…255), the flat colour being empty.
     * Null when the artwork is not of that kind (a picture, a gradient all over).
     */
    fun logo(px: IntArray, s: Int): IntArray? {
        // A ring well inside the outline, where the plate of an icon shows.
        val lo = s / 10
        val hi = s - 1 - s / 10
        val ring = (lo..hi step 2).flatMap { listOf(lo * s + it, hi * s + it, it * s + lo, it * s + hi) }
        val solidRing = ring.count { a(px[it]) > 200 }.toFloat() / ring.size
        val plate = if (solidRing > 0.6f) common(px, ring)?.takeIf { it.second > 0.55f }
        // A free-standing shape: its own main colour is the plate, what differs from it is the logo.
        else common(px, px.indices.step(3).toList())?.takeIf { it.second > 0.45f }
        val flat = plate?.first ?: return null
        val out = IntArray(px.size) { i ->
            val p = px[i]
            // Soft edge between 36 and 84 away from the plate.
            val k = ((far(p, flat) - 36) / 48f).coerceIn(0f, 1f)
            (k * a(p)).roundToInt()
        }
        val cover = out.count { it > 127 }.toFloat() / out.size
        if (cover in 0.03f..0.7f) return out
        // Nothing but one flat shape: its outline is the logo.
        if (solidRing <= 0.6f && cover < 0.03f) return IntArray(px.size) { a(px[it]) }
        return null
    }

    fun touchesEdge(shape: IntArray, s: Int): Boolean =
        (0 until s).any { shape[it] > 127 || shape[(s - 1) * s + it] > 127 || shape[it * s] > 127 || shape[it * s + s - 1] > 127 }

    /** The picture in shades from the darker theme colour (its shadows) to the lighter one. */
    fun shades(px: IntArray, one: Int, two: Int): IntArray {
        fun lum(p: Int) = (r(p) * 299 + g(p) * 587 + b(p) * 114) / 1000
        val dark = if (lum(one) <= lum(two)) one else two
        val light = if (dark == one) two else one
        // Stretched over what the picture actually uses, ignoring the last few per cent at each end.
        val seen = px.filter { a(it) > 200 }.map { lum(it) }.sorted()
        val from = seen.getOrElse(seen.size / 20) { 0 }
        val to = max(from + 32, seen.getOrElse(seen.size - 1 - seen.size / 20) { 255 })
        return IntArray(px.size) { i ->
            val p = px[i]
            val k = ((lum(p) - from).toFloat() / (to - from)).coerceIn(0f, 1f)
            fun mix(x: Int, y: Int) = (x + (y - x) * k).roundToInt()
            (a(p) shl 24) or (mix(r(dark), r(light)) shl 16) or (mix(g(dark), g(light)) shl 8) or mix(b(dark), b(light))
        }
    }
}
