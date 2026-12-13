package io.github.connectan.lumen.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.ThemeMode

/**
 * Depth comes from surface brightness, never from shadows.
 * [panel] is the small translucent plate behind the dock and folder tiles;
 * [drawer] is the drawer's dim (opaque black in the pure-black theme, for OLED).
 */
@Immutable
data class LumenColors(
    val dark: Boolean,
    val black: Boolean,
    val accent: Color,
    val panel: Color,
    val drawer: Color,
    val drawerOverBlur: Color,
    val card: Color,
    val text: Color,
    val subText: Color,
    val divider: Color,
    val field: Color,
    val scrim: Color,
    val monoBg: Int,
    val monoFg: Int,
)

val LocalColors = staticCompositionLocalOf { lumenColors(false, false, Color(LumenSettings.DEFAULT_ACCENT)) }

fun lumenColors(dark: Boolean, black: Boolean, accent: Color): LumenColors = when {
    black -> LumenColors(
        dark = true, black = true, accent = accent,
        panel = Color(0x991A1A1A), drawer = Color.Black, drawerOverBlur = Color(0x99000000),
        card = Color(0xFF141414), text = Color(0xFFEDEDED), subText = Color(0xFF8C8C8C),
        divider = Color(0xFF222222), field = Color(0xFF161616), scrim = Color(0x99000000),
        monoBg = Color(0xFF161616).toArgb(), monoFg = accent.copy(alpha = 1f).toArgb(),
    )
    dark -> LumenColors(
        dark = true, black = false, accent = accent,
        panel = Color(0x66303034), drawer = Color(0xE6121214), drawerOverBlur = Color(0x8C121214),
        card = Color(0xFF242427), text = Color(0xFFF2F2F3), subText = Color(0xFF9A9AA0),
        divider = Color(0xFF34343A), field = Color(0xFF2A2A2E), scrim = Color(0x66000000),
        monoBg = Color(0xFF2A2A2E).toArgb(), monoFg = accent.toArgb(),
    )
    else -> LumenColors(
        dark = false, black = false, accent = accent,
        panel = Color(0x8CFFFFFF), drawer = Color(0xEBF6F6F7), drawerOverBlur = Color(0x99F6F6F7),
        card = Color(0xFFFFFFFF), text = Color(0xFF161618), subText = Color(0xFF6E6E73),
        divider = Color(0xFFE4E4E8), field = Color(0xFFEAEAED), scrim = Color(0x33000000),
        monoBg = Color(0xFFEFEFF2).toArgb(), monoFg = accent.toArgb(),
    )
}

@Composable
fun LumenTheme(settings: LumenSettings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.theme) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.BLACK -> true
        ThemeMode.SYSTEM -> systemDark
    }
    val black = settings.theme == ThemeMode.BLACK
    val accent = Color(settings.accent)
    val colors = remember(dark, black, accent) { lumenColors(dark, black, accent) }
    val scheme = remember(colors) {
        if (colors.dark) darkColorScheme(
            primary = accent, onPrimary = Color.White, background = if (black) Color.Black else Color(0xFF121214),
            surface = colors.card, onSurface = colors.text, onBackground = colors.text,
            surfaceVariant = colors.field, onSurfaceVariant = colors.subText, outline = colors.divider,
        ) else lightColorScheme(
            primary = accent, onPrimary = Color.White, background = Color(0xFFF6F6F7),
            surface = colors.card, onSurface = colors.text, onBackground = colors.text,
            surfaceVariant = colors.field, onSurfaceVariant = colors.subText, outline = colors.divider,
        )
    }
    val glass = remember(settings.glass, settings.glassLevel) { Glass(settings.glass, settings.glassLevel) }
    CompositionLocalProvider(LocalColors provides colors, LocalGlass provides glass) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
