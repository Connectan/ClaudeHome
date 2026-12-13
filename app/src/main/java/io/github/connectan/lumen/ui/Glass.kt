package io.github.connectan.lumen.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.connectan.lumen.data.GlassStyle
import kotlin.random.Random

/**
 * Glass look for every launcher surface (dock, folders, menus, drawer, side cards, zones).
 *
 * Android can't blur the wallpaper behind one small view, so the glass is painted: a tinted fill,
 * light and rim gradients, and (frosted) a fixed grain texture. Real blur is added where the
 * platform allows it — behind the whole window while the drawer or a folder is open (see
 * [LauncherRoot]) — never on the idle Home. Everything here is drawn once per layout/size change;
 * nothing animates by itself.
 */
@Immutable
data class Glass(val style: GlassStyle, val level: Float) {
    val on: Boolean get() = style != GlassStyle.NONE

    /** Wallpaper blur behind the window while the drawer / a folder is open (px). */
    val windowBlurPx: Int
        get() = when (style) {
            GlassStyle.NONE -> 0
            GlassStyle.FROSTED -> (30 + 90 * level).toInt()
            GlassStyle.LIQUID -> (8 + 32 * level).toInt()
        }

    /** Blur of the Home icons under an open drawer / folder, at full open (px). */
    fun contentBlurPx(density: Density): Float = with(density) {
        when (style) {
            GlassStyle.NONE -> 0f
            GlassStyle.FROSTED -> (14 + 22 * level).dp.toPx()
            GlassStyle.LIQUID -> (4 + 10 * level).dp.toPx()
        }
    }
}

val LocalGlass = staticCompositionLocalOf { Glass(GlassStyle.NONE, 0.6f) }

/** PANEL: dock, pills, folder tiles (sit right on the wallpaper). CARD: menus, sheets, folder. FIELD: inputs on a card / drawer. */
enum class GlassRole { PANEL, CARD, FIELD }

private fun flatColor(c: LumenColors, role: GlassRole) = when (role) {
    GlassRole.PANEL -> c.panel
    GlassRole.CARD -> c.card
    GlassRole.FIELD -> c.field
}

/** Grain for frosted glass: a small tile of random light/dark specks, made once. */
private object Grain {
    val tile: ImageBitmap by lazy {
        val n = 96
        val rnd = Random(7)
        val px = IntArray(n * n) {
            val a = rnd.nextInt(0, 46)
            if (rnd.nextBoolean()) (a shl 24) or 0xFFFFFF else (a shl 24)
        }
        Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val brush: ShaderBrush by lazy { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
}

/**
 * Background for a surface in the current glass style. With glass off this is exactly the old
 * flat look: `clip(shape).background(flat)`.
 */
@Composable
fun Modifier.glass(shape: Shape, role: GlassRole = GlassRole.PANEL, flat: Color? = null): Modifier {
    val colors = LocalColors.current
    val g = LocalGlass.current
    val base = flat ?: flatColor(colors, role)
    if (!g.on) return clip(shape).background(base)
    val dark = colors.dark
    val l = g.level
    return clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val h = size.height
        val w = size.width
        when (g.style) {
            GlassStyle.FROSTED -> {
                val tint = when {
                    colors.black -> Color(0xFF0C0C0C)
                    dark -> Color(0xFF1E1E22)
                    else -> Color.White
                }
                val a = when (role) {
                    GlassRole.PANEL -> 0.30f + 0.40f * l
                    GlassRole.CARD -> 0.64f + 0.28f * l
                    GlassRole.FIELD -> 0.20f + 0.30f * l
                }
                val fill = Brush.verticalGradient(
                    0f to tint.copy(alpha = (a + 0.08f).coerceAtMost(1f)),
                    1f to tint.copy(alpha = (a - 0.05f).coerceAtLeast(0f)),
                )
                val grainAlpha = 0.35f + 0.65f * l
                val rim = Color.White.copy(alpha = if (dark) 0.08f + 0.10f * l else 0.40f + 0.30f * l)
                val rimW = 2.dp.toPx()   // half of it is clipped away → 1 dp line
                onDrawBehind {
                    drawOutline(outline, fill)
                    drawOutline(outline, Grain.brush, alpha = grainAlpha)
                    drawOutline(outline, rim, style = Stroke(rimW))
                }
            }
            GlassStyle.LIQUID -> {
                val tint = if (dark) Color(0xFF26262C) else Color.White
                // Stronger liquid glass = clearer body, brighter edges.
                val a = when (role) {
                    GlassRole.PANEL -> 0.24f - 0.14f * l
                    GlassRole.CARD -> 0.58f - 0.16f * l
                    GlassRole.FIELD -> 0.18f - 0.08f * l
                }
                val body = tint.copy(alpha = if (dark) a + 0.12f else a)
                val sheen = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (if (dark) 0.06f else 0.12f) + 0.30f * l),
                    0.45f to Color.Transparent,
                    endY = h,
                )
                val caustic = Brush.verticalGradient(
                    0.68f to Color.Transparent,
                    1f to Color.White.copy(alpha = 0.06f + 0.16f * l),
                    startY = 0f, endY = h,
                )
                val rim = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.30f + 0.55f * l),
                    0.5f to Color.White.copy(alpha = 0.05f),
                    1f to Color.White.copy(alpha = 0.18f + 0.30f * l),
                    start = Offset.Zero, end = Offset(w, h),
                )
                val inner = Color.Black.copy(alpha = if (dark) 0.25f * l else 0.08f * l)
                val rimW = (2.4f + 1.2f * l).dp.toPx()
                onDrawBehind {
                    drawOutline(outline, body)
                    drawOutline(outline, sheen)
                    drawOutline(outline, caustic)
                    drawOutline(outline, inner, style = Stroke(rimW * 2.2f))
                    drawOutline(outline, rim, style = Stroke(rimW))
                }
            }
            GlassStyle.NONE -> onDrawBehind { drawOutline(outline, base) }
        }
    }
}

/** Full-screen drawer background in the current style, keeping the user's opacity choice. */
@Composable
fun Modifier.drawerGlass(opacity: Float): Modifier {
    val colors = LocalColors.current
    val g = LocalGlass.current
    if (!g.on) return background(colors.drawer.copy(alpha = opacity))
    val l = g.level
    val tint = when {
        colors.black -> Color.Black
        colors.dark -> Color(0xFF121214)
        else -> Color(0xFFF6F6F7)
    }
    return when (g.style) {
        GlassStyle.FROSTED -> drawWithCache {
            val fill = tint.copy(alpha = opacity * (0.88f - 0.30f * l))
            onDrawBehind {
                drawRect(fill)
                drawRect(Grain.brush, alpha = 0.25f + 0.45f * l)
            }
        }
        else -> drawWithCache {
            val fill = tint.copy(alpha = opacity * (0.72f - 0.30f * l))
            val sheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = (if (colors.dark) 0.04f else 0.10f) + 0.14f * l),
                0.3f to Color.Transparent,
                endY = size.height,
            )
            onDrawBehind {
                drawRect(fill)
                drawRect(sheen)
            }
        }
    }
}

/** Blur for the Home layer under an open drawer / folder (Android 12+; null when there is nothing to blur). */
fun homeBlur(px: Float): RenderEffect? =
    if (Build.VERSION.SDK_INT >= 31 && px > 0.5f) BlurEffect(px, px, TileMode.Decal) else null
