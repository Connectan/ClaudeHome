package io.github.connectan.lumen.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MonoArtTest {
    private val s = 40
    private fun art(f: (Int, Int) -> Int) = IntArray(s * s) { f(it % s, it / s) }
    private val white = 0xFFFFFFFF.toInt()
    private val pink = 0xFFFB7299.toInt()

    @Test fun logoOnFlatColourKeepsOnlyTheLogo() {
        val shape = MonoArt.logo(art { x, y -> if (x in 12..27 && y in 12..27) white else pink }, s)
        assertNotNull(shape)
        assertEquals(255, shape!![20 * s + 20])
        assertEquals(0, shape[2 * s + 2])
    }

    @Test fun pictureIsNotTakenForALogo() {
        assertNull(MonoArt.logo(art { x, y -> (0xFF shl 24) or ((x * 6) shl 16) or ((y * 6) shl 8) or ((x + y) * 3) }, s))
    }

    @Test fun shadesRunBetweenTheThemeColours() {
        val out = MonoArt.shades(art { x, _ -> if (x < 20) 0xFF000000.toInt() else white }, white, pink)
        assertEquals(pink, out[0])
        assertEquals(white, out[s - 1])
    }
}
