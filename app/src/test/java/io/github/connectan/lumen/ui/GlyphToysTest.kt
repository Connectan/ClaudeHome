package io.github.connectan.lumen.ui

import io.github.connectan.lumen.island.GlyphToys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlyphToysTest {
    @Test
    fun readsTheToyFromABoundServiceLine() {
        val line = "    intent={act=com.nothing.glyph.TOY pkg=com.nothing.hearthstone cmp=com.nothing.hearthstone/.battery.glyph.GlyphMatrixBatteryService}"
        assertEquals("com.nothing.hearthstone" to "com.nothing.hearthstone.battery.glyph.GlyphMatrixBatteryService", GlyphToys.parse(line))
    }

    @Test
    fun otherServicesAreNotToys() {
        assertNull(GlyphToys.parse("    intent={act=android.service.notification.NotificationListenerService cmp=com.nothing.glyphnotification/.GlyphNotificationListenerService}"))
    }
}
