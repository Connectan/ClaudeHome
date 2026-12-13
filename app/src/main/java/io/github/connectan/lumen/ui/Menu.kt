package io.github.connectan.lumen.ui

import android.content.pm.ShortcutInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.FolderItem
import io.github.connectan.lumen.data.containsApp
import io.github.connectan.lumen.system.Sys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Long-press menu: app shortcuts, then app info / uninstall / Home actions. */
@Composable
fun IconMenu(state: LauncherState, m: MenuState) {
    val colors = LocalColors.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val app = m.app
    val iconPx = with(density) { 22.dp.roundToPx() }
    val shortcuts by produceState(initialValue = emptyList<Pair<ShortcutInfo, ImageBitmap?>>(), app) {
        if (app != null) {
            value = withContext(Dispatchers.Default) {
                Sys.shortcuts(ctx, app).map { it to Sys.shortcutIcon(ctx, it, iconPx)?.asImageBitmap() }
            }
        }
    }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, state.motion(spring(dampingRatio = 0.8f, stiffness = 700f))) }
    val onHome = remember(m) { app != null && state.graph.layout.state.value.containsApp(app.key) }
    val margin = with(density) { 12.dp.roundToPx() }
    val topLimit = with(density) { 48.dp.roundToPx() }
    val placeAbove = remember(m) { booleanArrayOf(true) }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.menu = null } }) {
        Layout(
            content = {
                Column(
                    Modifier
                        .width(248.dp)
                        .graphicsLayer {
                            val v = appear.value
                            alpha = v.coerceIn(0f, 1f)
                            scaleX = 0.92f + 0.08f * v
                            scaleY = 0.92f + 0.08f * v
                            transformOrigin = TransformOrigin(0.5f, if (placeAbove[0]) 1f else 0f)
                        }
                        .glass(RoundedCornerShape(22.dp), GlassRole.CARD)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(vertical = 6.dp),
                ) {
                    shortcuts.forEach { (s, icon) ->
                        MenuRow(s.shortLabel?.toString() ?: s.`package`, icon) {
                            state.menu = null
                            Sys.startShortcut(state.view, s, null)
                        }
                    }
                    if (shortcuts.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(colors.divider))
                    val folder = m.item as? FolderItem
                    if (folder != null) MenuRow(stringResource(R.string.open_folder)) { state.openFolder(folder, m.anchor) }
                    if (app != null) MenuRow(stringResource(R.string.app_info)) { state.appInfo(app, m.anchor) }
                    if (app != null && !app.isSystem) MenuRow(stringResource(R.string.uninstall)) { state.uninstall(app, m.anchor) }
                    if (app != null) {
                        MenuRow(stringResource(R.string.open_split)) { state.openWindowed(app, WindowMode.SPLIT) }
                        MenuRow(stringResource(R.string.open_float)) { state.openWindowed(app, WindowMode.FLOAT) }
                    }
                    when (m.source) {
                        Source.DRAWER, Source.RECENTS -> if (app != null) {
                            if (!onHome) MenuRow(stringResource(R.string.add_to_home)) { state.addToHome(app) }
                            MenuRow(stringResource(R.string.hide_app)) { state.hideApp(app) }
                        }
                        else -> MenuRow(stringResource(R.string.remove_from_home)) { state.removeFromHome(m.item) }
                    }
                    if (m.source.inLayout && !state.editMode) MenuRow(stringResource(R.string.edit_home)) { state.enterEdit() }
                }
            },
        ) { measurables, constraints ->
            val p = measurables.first().measure(Constraints())
            val x = (m.anchor.center.x - p.width / 2f).roundToInt().coerceIn(margin, maxOf(margin, constraints.maxWidth - p.width - margin))
            val above = (m.anchor.top - p.height - margin).roundToInt()
            val useAbove = above > topLimit
            placeAbove[0] = useAbove
            val y = if (useAbove) above else (m.anchor.bottom + margin).roundToInt().coerceAtMost(constraints.maxHeight - p.height - margin)
            layout(constraints.maxWidth, constraints.maxHeight) { p.place(x, y) }
        }
    }
}

@Composable
private fun MenuRow(text: String, icon: ImageBitmap? = null, onClick: () -> Unit) {
    val colors = LocalColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
        }
        BasicText(text, style = TextStyle(color = colors.text, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
