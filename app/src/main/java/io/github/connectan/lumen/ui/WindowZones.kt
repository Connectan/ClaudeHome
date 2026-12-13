package io.github.connectan.lumen.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.R

/**
 * Shown only while an app icon is dragged: top-left = split screen, top-right = floating window.
 * Sits in the same band as the remove target (which stays in the middle), so no Home cell is covered.
 * Composed on demand and animated once on appear — nothing here runs while Home is idle.
 */
@Composable
fun WindowZones(state: LauncherState) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, state.motion(spring(dampingRatio = 0.8f, stiffness = state.stiff(600f)))) }
    DisposableEffect(Unit) {
        onDispose { state.splitZoneRect = Rect.Zero; state.floatZoneRect = Rect.Zero }
    }
    val target = state.drag.target
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(56.dp)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .graphicsLayer {
                alpha = appear.value.coerceIn(0f, 1f)
                translationY = (1f - appear.value) * -16.dp.toPx()
            },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Zone(
            state, WindowMode.SPLIT, hot = target == DropTarget.Window(WindowMode.SPLIT),
            Modifier.weight(0.28f).onGloballyPositioned { state.splitZoneRect = it.boundsInRoot() },
        )
        Spacer(Modifier.weight(0.44f))
        Zone(
            state, WindowMode.FLOAT, hot = target == DropTarget.Window(WindowMode.FLOAT),
            Modifier.weight(0.28f).onGloballyPositioned { state.floatZoneRect = it.boundsInRoot() },
        )
    }
}

@Composable
private fun Zone(state: LauncherState, mode: WindowMode, hot: Boolean, modifier: Modifier) {
    val colors = LocalColors.current
    val grow by animateFloatAsState(if (hot) 1f else 0f, state.motion(spring(dampingRatio = 0.62f, stiffness = state.stiff(700f))), label = "zone")
    val fg = if (hot) Color.White else colors.text
    Box(
        modifier
            .fillMaxHeight()
            .graphicsLayer { val s = 1f + 0.06f * grow; scaleX = s; scaleY = s }
            .then(
                if (hot) Modifier.clip(RoundedCornerShape(18.dp)).background(colors.accent)
                else Modifier.glass(RoundedCornerShape(18.dp), GlassRole.CARD, flat = colors.card.copy(alpha = 0.92f)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            Canvas(Modifier.size(width = 16.dp, height = 24.dp)) {
                if (mode == WindowMode.SPLIT) drawSplitGlyph(fg) else drawFloatGlyph(fg)
            }
            Spacer(Modifier.width(7.dp))
            BasicText(
                stringResource(if (mode == WindowMode.SPLIT) R.string.zone_split else R.string.zone_float),
                style = TextStyle(color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A phone outline cut into two halves. */
private fun DrawScope.drawSplitGlyph(c: Color) {
    val r = CornerRadius(2.5.dp.toPx())
    val gap = 2.dp.toPx()
    val h = (size.height - gap) / 2f
    drawRoundRect(c, Offset.Zero, Size(size.width, h), r)
    drawRoundRect(c, Offset(0f, h + gap), Size(size.width, h), r)
}

/** A phone outline with a small window floating on it. */
private fun DrawScope.drawFloatGlyph(c: Color) {
    val stroke = 1.6.dp.toPx()
    drawRoundRect(c, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), CornerRadius(3.dp.toPx()), style = Stroke(stroke))
    val w = size.width * 0.62f
    val h = size.height * 0.42f
    drawRoundRect(c, Offset((size.width - w) / 2f, size.height * 0.2f), Size(w, h), CornerRadius(2.dp.toPx()))
}
