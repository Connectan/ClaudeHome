package io.github.connectan.lumen.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.mascot.perch
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.FolderItem
import io.github.connectan.lumen.data.GestureAction
import io.github.connectan.lumen.data.HomeItem
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.icons.IconSpec
import kotlin.math.roundToInt

private val GridPad = 12.dp
/** How long the finger must rest after swiping up from the dock before recent apps open. */
private const val HOLD_MS = 340L

@Composable
fun HomeScreen(
    state: LauncherState,
    settings: LumenSettings,
    apps: AppsSnapshot,
    panes: List<Pane>,
    panesShown: Int,
    layout: HomeLayout,
    preview: Preview,
    pager: PagerState,
    spec: IconSpec,
    labelColor: Color,
) {
    val density = LocalDensity.current
    val pull = remember { FloatArray(1) }
    val threshold = with(density) { 56.dp.toPx() }
    val padPx = with(density) { GridPad.toPx() }
    val offset = state.sideOffset
    val landscape = state.landscape
    // Only the side card on screen: with two panes, a Home half is still there beside it.
    val onSide = pager.currentPage + panesShown <= offset
    // Dock and dots fade out toward the side card.
    val homeAlpha: () -> Float = { (pager.currentPage + pager.currentPageOffsetFraction - offset + panesShown).coerceIn(0f, 1f) }
    state.panePadPx = padPx
    val pageSize = remember(panesShown) {
        object : PageSize {
            override fun Density.calculateMainAxisPageSize(availableSpace: Int, pageSpacing: Int) = availableSpace / panesShown
        }
    }

    // Swipe up from the dock area and hold still → recent apps (the launcher's version of
    // "swipe up the bar and hold"). The timer only exists while the finger is down and moving.
    val scope = rememberCoroutineScope()
    val holdJob = remember { arrayOfNulls<Job>(1) }
    val hold = remember { BooleanArray(2) }            // [0] started near the dock, [1] fired
    val topInset = WindowInsets.systemBars.getTop(density)
    val holdMinPx = with(density) { 36.dp.toPx() }
    val bottomZonePx = with(density) { 40.dp.toPx() }
    val jitterPx = with(density) { 1.5.dp.toPx() }

    Column(
        Modifier
            .fillMaxSize()
            // Sideways, the camera cutout is at one side.
            .windowInsetsPadding(if (landscape) WindowInsets.systemBars.union(WindowInsets.displayCutout) else WindowInsets.systemBars)
            // Vertical swipes: up/down actions from settings. "Drawer" follows the finger.
            .draggable(
                orientation = Orientation.Vertical,
                enabled = !state.editMode && state.screen == Screen.HOME && !onSide,
                state = rememberDraggableState { d ->
                    if (hold[1]) return@rememberDraggableState
                    val followDrawer = state.settings.swipeUp == GestureAction.DRAWER
                    if (state.drawer.value > 0f || (followDrawer && d < 0f && pull[0] <= 0f)) state.dragDrawerBy(d) else pull[0] += d
                    if (hold[0] && kotlin.math.abs(d) > jitterPx) {
                        holdJob[0]?.cancel()
                        holdJob[0] = scope.launch {
                            delay(HOLD_MS)
                            val up = if (state.drawer.value > 0f) state.drawer.value * state.rootSize.height else -pull[0]
                            if (up > holdMinPx) {
                                hold[1] = true
                                state.haptics.heavy()
                                state.openRecents()
                            }
                        }
                    }
                },
                onDragStarted = { start ->
                    pull[0] = 0f
                    hold[1] = false
                    val dock = state.dockRect
                    val from = if (landscape) state.rootSize.height - bottomZonePx * 2 else dock.top - bottomZonePx
                    hold[0] = dock != Rect.Zero && start.y + topInset > from
                },
                onDragStopped = { v ->
                    holdJob[0]?.cancel()
                    if (hold[1]) {
                        hold[1] = false
                        return@draggable
                    }
                    when {
                        state.drawer.value > 0f -> state.settleDrawer(v)
                        pull[0] > threshold -> state.perform(state.settings.swipeDown)
                        pull[0] < -threshold -> state.perform(state.settings.swipeUp)
                    }
                },
            ),
    ) {
        // Portrait: pages, then the dock under them. Landscape: the dock stands to their right.
        val pages: @Composable ColumnScope.() -> Unit = {
            TopBar(state, labelColor, if (landscape) 40.dp else 56.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { c ->
                        val r = c.boundsInRoot()
                        state.gridRect = Rect(r.left + padPx, r.top, r.right - padPx, r.bottom)
                    },
            ) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    pageSize = pageSize,
                    beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pager,
                        snapAnimationSpec = state.motion(spring(dampingRatio = 0.86f, stiffness = state.stiff(380f))),
                    ),
                    key = { if (it < offset) "side" else panes.getOrNull(it - offset)?.let { p -> "${p.page}:${p.start}" } ?: it },
                ) { page ->
                    if (page < offset) {
                        SideCardPage(state, layout, settings, apps, spec, labelColor)
                    } else {
                        val pane = panes.getOrNull(page - offset) ?: return@HorizontalPager
                        val all = preview.pages.getOrElse(pane.page) { emptyList() }
                        val from = minOf(pane.start, all.size)
                        PageGrid(state, pane, all.subList(from, minOf(pane.start + pane.count, all.size)), settings, apps, spec, labelColor)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(22.dp).graphicsLayer { alpha = homeAlpha() }, contentAlignment = Alignment.Center) {
                // One dot per place the pager can rest.
                val homePages = pager.pageCount - offset - (panesShown - 1)
                if (settings.indicator && homePages > 1) PageIndicator(pager, labelColor, labelColor, offset, homePages)
            }
        }
        val dock: @Composable () -> Unit = {
            Box(Modifier.graphicsLayer { alpha = homeAlpha() }) {
                Dock(state, preview.dock, settings, apps, spec, labelColor, landscape)
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) { pages() }
                dock()
                Spacer(Modifier.width(8.dp))
            }
        } else {
            pages()
            HomeExtras.dock?.Strip(state, settings.mascot, homeAlpha)
            dock()
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** Empty on the idle Home. Edit mode: Settings / Done. While dragging: the remove target. */
@Composable
private fun TopBar(state: LauncherState, labelColor: Color, height: Dp) {
    val colors = LocalColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 20.dp)
            .onGloballyPositioned { state.removeRect = it.boundsInRoot() },
    ) {
        val drag = state.drag
        when {
            drag.active && drag.source.inLayout -> {
                val hot = drag.target == DropTarget.Remove
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .then(
                            if (hot) Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFFE5484D))
                            else Modifier.glass(RoundedCornerShape(20.dp), GlassRole.PANEL),
                        )
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                ) {
                    BasicText(
                        stringResource(R.string.remove_from_home),
                        style = TextStyle(color = if (hot) Color.White else labelColor, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    )
                }
            }
            state.editMode -> Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.edit_add_apps), null, labelColor) { state.openAppPicker() }
                    PillButton(stringResource(R.string.edit_settings), null, labelColor) { state.openSettings() }
                    PillButton(stringResource(R.string.widgets), null, labelColor) {
                        state.openWidgetPicker(WidgetTarget.Home(state.currentHomePage.coerceAtLeast(0)))
                    }
                }
                PillButton(stringResource(R.string.edit_done), colors.accent, Color.White) { state.exitEdit() }
            }
        }
    }
}

/** [bg] null = a glass pill (the translucent panel style); otherwise a solid colour. */
@Composable
fun PillButton(text: String, bg: Color?, fg: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .then(if (bg == null) Modifier.glass(shape, GlassRole.PANEL) else Modifier.clip(shape).background(bg))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        BasicText(text, style = TextStyle(color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium))
    }
}

/**
 * One pane of Home (a page, or half of one): widgets on top (full width), icons below. Icons are
 * positioned by index and spring to new cells, so neighbours glide out of the way while something
 * is dragged over them.
 */
@Composable
private fun PageGrid(
    state: LauncherState,
    pane: Pane,
    items: List<HomeItem?>,
    settings: LumenSettings,
    apps: AppsSnapshot,
    spec: IconSpec,
    labelColor: Color,
) {
    val doubleTap = settings.doubleTap
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(horizontal = GridPad)
            .pointerInput(doubleTap) {
                detectTapGestures(
                    onLongPress = { if (!state.editMode) { state.haptics.heavy(); state.homeMenu = true } },
                    onTap = { if (state.editMode) state.exitEdit() },
                    onDoubleTap = if (doubleTap != GestureAction.NONE) { _ -> state.perform(state.settings.doubleTap) } else null,
                )
            },
    ) {
        val cols = settings.cols
        val rows = pane.rows
        val cw = maxWidth / cols
        val ch = maxHeight / rows
        val cwPx = constraints.maxWidth / cols.toFloat()
        val chPx = constraints.maxHeight / rows.toFloat()

        var rowAt = 0
        pane.widgets.forEach { w ->
            val top = rowAt
            val high = minOf(w.rows, rows)
            key("w${w.widgetId}") {
                Box(
                    Modifier
                        .offset { IntOffset(0, (top * chPx).roundToInt()) }
                        .size(maxWidth, ch * high)
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .perch(state, "w${w.widgetId}"),
                ) {
                    HostedWidget(state, w, onSide = false, modifier = Modifier.fillMaxSize())
                }
            }
            rowAt += high
        }
        val firstRow = rowAt

        items.forEachIndexed { i, item ->
            if (item != null) key(item.id) {
                val target = IntOffset(((i % cols) * cwPx).roundToInt(), ((firstRow + i / cols) * chPx).roundToInt())
                val off by animateIntOffsetAsState(
                    target,
                    state.motion(spring(dampingRatio = 0.8f, stiffness = state.stiff(480f), visibilityThreshold = IntOffset.VisibilityThreshold)),
                    label = "cell",
                )
                Box(Modifier.offset { off }.size(cw, ch), contentAlignment = Alignment.Center) {
                    ItemCell(state, item, Source.PAGE, apps, spec, settings, labelColor, settings.labels)
                }
            }
        }
    }
}

@Composable
private fun Dock(
    state: LauncherState,
    items: List<HomeItem?>,
    settings: LumenSettings,
    apps: AppsSnapshot,
    spec: IconSpec,
    labelColor: Color,
    vertical: Boolean,
) {
    val colors = LocalColors.current
    val iconDp = settings.iconSize.dp
    val show = items.isNotEmpty() || state.drag.active
    Box(
        (if (vertical) Modifier.fillMaxHeight().padding(vertical = 10.dp).width(iconDp + 26.dp)
        else Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(iconDp + 26.dp))
            .onGloballyPositioned { state.dockRect = it.boundsInRoot() }
            .then(if (show) Modifier.glass(RoundedCornerShape(30.dp), GlassRole.PANEL) else Modifier),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val length = if (vertical) constraints.maxHeight else constraints.maxWidth
            val slotPx = length / settings.dockCount.toFloat()
            val startPx = (length - items.size * slotPx) / 2f
            val slotDp = (if (vertical) maxHeight else maxWidth) / settings.dockCount
            items.forEachIndexed { i, item ->
                if (item != null) key(item.id) {
                    val along = (startPx + i * slotPx).roundToInt()
                    val target = if (vertical) IntOffset(0, along) else IntOffset(along, 0)
                    val off by animateIntOffsetAsState(
                        target,
                        state.motion(spring(dampingRatio = 0.8f, stiffness = state.stiff(480f), visibilityThreshold = IntOffset.VisibilityThreshold)),
                        label = "dock",
                    )
                    val cell = if (vertical) Modifier.fillMaxWidth().height(slotDp) else Modifier.width(slotDp).fillMaxHeight()
                    Box(Modifier.offset { off }.then(cell), contentAlignment = Alignment.Center) {
                        ItemCell(state, item, Source.DOCK, apps, spec, settings, labelColor, showLabel = false)
                    }
                }
            }
        }
    }
}

/** The item under the finger, slightly lifted. Positioned in the layout phase only. */
@Composable
fun DragGhost(state: LauncherState, apps: AppsSnapshot, spec: IconSpec, settings: LumenSettings) {
    val item = state.drag.item ?: return
    val iconDp = settings.iconSize.dp
    // Picked up: a short springy lift, then it holds still.
    val lift = remember { Animatable(1f) }
    LaunchedEffect(Unit) { lift.animateTo(1.18f, state.motion(spring(dampingRatio = 0.45f, stiffness = state.stiff(700f)))) }
    Box(
        Modifier
            .offset { (state.drag.pos - state.drag.grab).round() }
            .size(iconDp)
            .graphicsLayer { scaleX = lift.value; scaleY = lift.value },
    ) {
        when (item) {
            is AppItem -> apps.byKey[item.key]?.let { AppIconImage(it, spec, iconDp) }
            is FolderItem -> FolderTile(item, apps, spec, settings, iconDp)
        }
    }
}

/**
 * Long-press on an empty spot: wallpaper, widgets, settings, edit — every customization is one
 * tap away from Home.
 */
@Composable
fun HomeMenuSheet(state: LauncherState) {
    val colors = LocalColors.current
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, state.motion(spring(dampingRatio = 0.82f, stiffness = state.stiff(520f)))) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }
            .background(colors.scrim)
            .pointerInput(Unit) { detectTapGestures { state.homeMenu = false } },
    ) {
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .graphicsLayer { translationY = (1f - appear.value) * 80.dp.toPx() }
                .glass(RoundedCornerShape(30.dp), GlassRole.CARD)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(vertical = 18.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            SheetTile(Sym.IMAGE, stringResource(R.string.wallpaper)) { state.openWallpaperPicker() }
            SheetTile(Sym.GRID, stringResource(R.string.widgets)) {
                state.openWidgetPicker(WidgetTarget.Home(state.currentHomePage.coerceAtLeast(0)))
            }
            SheetTile(Sym.STACK, stringResource(R.string.g_recents)) { state.openRecents() }
            SheetTile(Sym.GEAR, stringResource(R.string.home_settings)) { state.openSettings() }
            SheetTile(Sym.PENCIL, stringResource(R.string.edit_home)) { state.enterEdit() }
        }
    }
}

@Composable
private fun SheetTile(glyph: Sym, label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).glass(RoundedCornerShape(18.dp), GlassRole.FIELD), contentAlignment = Alignment.Center) {
            SymIcon(glyph, colors.accent, 24.dp)
        }
        Spacer(Modifier.height(8.dp))
        BasicText(label, style = TextStyle(color = colors.text, fontSize = 11.sp, textAlign = TextAlign.Center), maxLines = 2)
    }
}
