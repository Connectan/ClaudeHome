package io.github.connectan.lumen.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.WidgetItem
import io.github.connectan.lumen.system.LumenWidgetView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * A hosted app widget. Long-press opens its menu. In edit mode a cover blocks the widget's own
 * touches and offers the same menu plus a remove badge.
 */
@Composable
fun HostedWidget(state: LauncherState, w: WidgetItem, onSide: Boolean, modifier: Modifier) {
    val g = state.graph
    val colors = LocalColors.current
    val density = LocalDensity.current
    val changed by g.widgets.changed.collectAsState()
    val info = remember(w.widgetId, changed) { g.widgets.info(w.widgetId) }
    val holder = remember { CoordHolder() }
    fun openMenu() {
        state.widgetMenu = WidgetMenuState(w, onSide, holder.bounds() ?: androidx.compose.ui.geometry.Rect.Zero)
    }

    Box(modifier.onGloballyPositioned { holder.coords = it }) {
        if (info == null) {
            Column(
                Modifier.fillMaxSize().glass(RoundedCornerShape(22.dp), GlassRole.PANEL).padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(stringResource(R.string.widget_unavailable), style = TextStyle(color = colors.subText, fontSize = 13.sp))
                Spacer(Modifier.height(8.dp))
                PillButton(stringResource(R.string.remove), colors.field, colors.text) { state.removeWidget(w.widgetId) }
            }
        } else {
            var widgetSize by remember(w.widgetId) { mutableStateOf<Pair<Float, Float>?>(null) }
            AndroidView(
                factory = { ctx -> g.widgets.host.createView(ctx, w.widgetId, info) },
                update = { v ->
                    (v as? LumenWidgetView)?.onLongPress = { openMenu() }
                    widgetSize?.let { (wDp, hDp) -> updateWidgetSize(v, wDp, hDp) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp))
                    .onSizeChanged { size ->
                        // Tell the widget its real size (dp) so it can pick a matching layout.
                        val wDp = with(density) { size.width.toDp().value }
                        val hDp = with(density) { size.height.toDp().value }
                        widgetSize = wDp to hDp
                    },
            )
            if (state.editMode && !onSide) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.scrim.copy(alpha = 0.12f))
                        .iconGestures(onTap = { openMenu() }, onLongPress = { openMenu() }),
                )
                RemoveBadge(Modifier.align(Alignment.TopStart).offset((-4).dp, (-4).dp)) { state.removeWidget(w.widgetId) }
            }
        }
    }
}

/** Called on layout size changes only (placing / resizing a widget), never on a schedule. */
@Suppress("DEPRECATION")
private fun updateWidgetSize(view: AppWidgetHostView, wDp: Float, hDp: Float) {
    // The host view subtracts its own widget padding here; reporting the raw box made widgets draw too large.
    try {
        if (Build.VERSION.SDK_INT >= 31) view.updateAppWidgetSize(Bundle(), listOf(SizeF(wDp, hDp)))
        else view.updateAppWidgetSize(Bundle(), wDp.toInt(), hDp.toInt(), wDp.toInt(), hDp.toInt())
    } catch (_: Exception) {}
}

/** Widget menu: size, order, settings, remove. */
@Composable
fun WidgetMenu(state: LauncherState, m: WidgetMenuState) {
    val colors = LocalColors.current
    val g = state.graph
    val info = remember(m.widget.widgetId) { g.widgets.info(m.widget.widgetId) }
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.widgetMenu = null } }) {
        Layout(
            content = {
                Column(
                    Modifier
                        .width(248.dp)
                        .glass(RoundedCornerShape(22.dp), GlassRole.CARD)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(vertical = 6.dp),
                ) {
                    val size = if (m.onSide) "${m.widget.heightDp} dp" else stringResource(R.string.rows_n, m.widget.rows)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(stringResource(R.string.widget_size) + "  " + size, style = TextStyle(color = colors.text, fontSize = 15.sp), modifier = Modifier.weight(1f))
                        StepChip(Sym.MINUS) { state.resizeWidget(m.widget.widgetId, m.onSide, -1) }
                        Spacer(Modifier.width(8.dp))
                        StepChip(Sym.PLUS) { state.resizeWidget(m.widget.widgetId, m.onSide, +1) }
                    }
                    MenuLine(stringResource(R.string.move_up)) { state.moveWidget(m.widget.widgetId, -1) }
                    MenuLine(stringResource(R.string.move_down)) { state.moveWidget(m.widget.widgetId, +1) }
                    if (info?.configure != null) MenuLine(stringResource(R.string.widget_settings)) {
                        state.widgetMenu = null
                        state.widgetActions?.reconfigureWidget(m.widget.widgetId)
                    }
                    MenuLine(stringResource(R.string.remove)) { state.removeWidget(m.widget.widgetId) }
                }
            },
        ) { measurables, constraints ->
            val p = measurables.first().measure(Constraints())
            val x = (m.anchor.center.x - p.width / 2f).roundToInt().coerceIn(margin, maxOf(margin, constraints.maxWidth - p.width - margin))
            val below = (m.anchor.top + margin * 2).roundToInt()
            val y = below.coerceIn(margin * 4, maxOf(margin * 4, constraints.maxHeight - p.height - margin * 4))
            layout(constraints.maxWidth, constraints.maxHeight) { p.place(x, y) }
        }
    }
}

@Composable
private fun StepChip(sym: Sym, onClick: () -> Unit) {
    val colors = LocalColors.current
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { SymIcon(sym, colors.text, 16.dp) }
}

@Composable
fun MenuLine(text: String, onClick: () -> Unit) {
    BasicText(
        text,
        style = TextStyle(color = LocalColors.current.text, fontSize = 15.sp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

/** Full-screen list of every widget on the device, grouped by app, with previews. */
@Composable
fun WidgetPicker(state: LauncherState) {
    val colors = LocalColors.current
    val ctx = LocalContext.current
    val g = state.graph
    val density = ctx.resources.displayMetrics.densityDpi
    val providers by produceState(initialValue = emptyList<AppWidgetProviderInfo>()) {
        value = withContext(Dispatchers.Default) { g.widgets.providers() }
    }
    val bars = WindowInsets.systemBars.asPaddingValues()
    Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = bars.calculateTopPadding() + 8.dp, bottom = bars.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable { state.screen = Screen.HOME }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SymIcon(Sym.BACK, colors.accent, 18.dp)
                    BasicText(stringResource(R.string.back), style = TextStyle(color = colors.accent, fontSize = 15.sp))
                }
                BasicText(
                    stringResource(if (state.widgetTarget is WidgetTarget.Side) R.string.add_widget_side else R.string.add_widget_home),
                    style = TextStyle(color = colors.text, fontSize = 28.sp, fontWeight = FontWeight.Medium),
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp),
                )
            }
            if (providers.isEmpty()) item {
                BasicText(stringResource(R.string.loading), style = TextStyle(color = colors.subText, fontSize = 14.sp), modifier = Modifier.padding(8.dp))
            }
            items(providers, key = { it.provider.flattenToString() + it.profile.hashCode() }) { info ->
                val preview by produceState<ImageBitmap?>(initialValue = null, info) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            (info.loadPreviewImage(ctx, density) ?: info.loadIcon(ctx, density))?.let { d ->
                                val w = d.intrinsicWidth.coerceIn(1, 600); val h = d.intrinsicHeight.coerceIn(1, 600)
                                val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                                d.setBounds(0, 0, w, h); d.draw(android.graphics.Canvas(b)); b.asImageBitmap()
                            }
                        }.getOrNull()
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.card)
                        .clickable { state.widgetActions?.requestAddWidget(info, state.widgetTarget) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).background(colors.field), contentAlignment = Alignment.Center) {
                        preview?.let { Image(it, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit) }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(info.loadLabel(ctx.packageManager), style = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        BasicText(g.widgets.appLabel(info), style = TextStyle(color = colors.subText, fontSize = 13.sp), maxLines = 1)
                        val dm = ctx.resources.displayMetrics
                        BasicText(
                            "${(info.minWidth / dm.density).roundToInt()} × ${(info.minHeight / dm.density).roundToInt()} dp",
                            style = TextStyle(color = colors.subText, fontSize = 12.sp),
                        )
                    }
                }
            }
        }
    }
}
