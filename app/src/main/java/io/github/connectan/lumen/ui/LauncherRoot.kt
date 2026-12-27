package io.github.connectan.lumen.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import io.github.connectan.lumen.BuildConfig

import android.content.res.Configuration
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.GlassStyle
import io.github.connectan.lumen.data.HomePage
import io.github.connectan.lumen.mascot.MascotLayer
import io.github.connectan.lumen.mascot.PetControl
import io.github.connectan.lumen.mascot.petTouch
import kotlin.math.roundToInt
import io.github.connectan.lumen.data.LabelColor
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.Seeder
import io.github.connectan.lumen.data.allWidgetIds
import io.github.connectan.lumen.data.folder
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.icons.IconSpec
import io.github.connectan.lumen.system.Sys
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LauncherRoot(state: LauncherState, settings: LumenSettings, wallpaperDarkText: Boolean, window: Window) {
    val g = state.graph
    val apps by g.apps.state.collectAsState()
    val layout by g.layout.state.collectAsState()
    val colors = LocalColors.current
    val density = LocalDensity.current
    val ctx = LocalContext.current
    val sideOffset = if (settings.sideCard) 1 else 0

    // A short window (landscape, or half the screen) shows Home in halves of a page; if it is wide
    // enough, two halves side by side.
    val config = LocalConfiguration.current
    val halves = config.screenHeightDp < 600
    val landscape = halves && config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val panesShown = if (halves && config.screenWidthDp >= 600) 2 else 1
    SideEffect {
        state.landscape = landscape
        state.panesShown = panesShown
        state.settings = settings
        state.apps = apps
        state.sideOffset = sideOffset
        state.edgePx = with(density) { 28.dp.toPx() }
        state.iconPx = with(density) { settings.iconSize.dp.toPx() }
        // Label block = 6 dp gap + 15 sp per line (see Label in Cells.kt).
        state.labelPx = if (settings.labels) with(density) { 6.dp.toPx() + 15.sp.toPx() * settings.labelLines } else 0f
    }

    val iconGlass = if (settings.glassIcons) settings.glass else GlassStyle.NONE
    val glassStep = (settings.glassLevel * 10).roundToInt()
    val spec = remember(settings.shape, settings.corner, settings.iconSize, settings.monochrome, settings.glyphIcons, colors, density, iconGlass, glassStep) {
        IconSpec(
            shape = settings.shape,
            corner = settings.corner,
            sizePx = with(density) { settings.iconSize.dp.roundToPx() },
            mono = settings.monochrome && Build.VERSION.SDK_INT >= 33,
            monoBg = colors.monoBg,
            monoFg = colors.monoFg,
            glass = iconGlass,
            glassStep = glassStep,
            glassDark = colors.dark,
            glyph = BuildConfig.NOTHING && settings.glyphIcons,
        )
    }

    // Icons: render everything once in the background after the app list or the style changes.
    LaunchedEffect(spec, apps) { if (apps.loaded) g.icons.prewarm(apps.list, spec) }
    // First run: a sensible Home from the system's default apps.
    LaunchedEffect(apps.loaded, layout.seeded) {
        if (apps.loaded && !layout.seeded) g.layout.update {
            if (it.seeded) it else Seeder.seed(ctx, apps, settings.rows, settings.cols, settings.dockCount, it)
        }
    }
    // Grid size changed: reflow.
    LaunchedEffect(settings.rows, settings.cols, settings.dockCount) {
        g.layout.update { it.normalized(settings.rows, settings.cols, settings.dockCount) }
    }
    // Widget ids the host still holds but the layout no longer uses (e.g. after an import).
    LaunchedEffect(Unit) { g.widgets.prune(layout.allWidgetIds()) }

    val drag = state.drag
    val dragActive = drag.active
    val extraPage = dragActive && layout.pages.lastOrNull()?.isEmpty() == false
    // Empty halves are closed up, except while icons are being arranged: they are places to drop into.
    val compact = !dragActive && !state.editMode
    val panes = remember(layout, extraPage, halves, compact, settings.cols, settings.rows, settings.freePlace) {
        panesOf(if (extraPage) layout.pages + HomePage() else layout.pages, settings.cols, settings.rows, halves, compact, settings.freePlace)
    }
    val pageCount = sideOffset + panes.size
    // Pager positions mean something else after turning the phone: start again on the same Home page.
    val lastHome = remember { intArrayOf(0) }
    val pager = key(halves) {
        val first = sideOffset + panes.indexOfFirst { it.page == lastHome[0] }.coerceAtLeast(0)
        rememberPagerState(initialPage = first) { pageCount }
    }
    SideEffect { state.pager = pager; state.panes = panes }
    LaunchedEffect(pager, panes) {
        snapshotFlow { pager.currentPage }.collect { state.currentHomePage.let { if (it >= 0) lastHome[0] = it } }
    }
    // Side card switched on/off: keep showing the same Home page.
    val lastOffset = remember { intArrayOf(sideOffset) }
    LaunchedEffect(sideOffset) {
        val prev = lastOffset[0]
        lastOffset[0] = sideOffset
        if (prev != sideOffset) pager.scrollToPage((pager.currentPage + sideOffset - prev).coerceIn(sideOffset, maxOf(sideOffset, pageCount - 1)))
    }

    // While the item is over nothing (or a window zone) its old slot stays open, so it visibly has
    // a place to go back to. A folder's app simply stays in its folder until it lands somewhere.
    val shown = drag.shownTarget
    val dragItem = drag.item
    val keepInPlace = drag.source == Source.FOLDER && shown == null
    val preview = remember(layout, dragActive, dragItem, shown, keepInPlace, settings.freePlace, settings.rows, settings.cols) {
        buildPreview(layout, if (dragActive && !keepInPlace) dragItem else null, shown, settings.freePlace, settings.rows, settings.cols)
    }

    val drawerShown by remember { derivedStateOf { state.drawer.value > 0f } }
    val blurSupported = remember { Sys.blurSupported(ctx) }
    val glass = LocalGlass.current
    // Real blur comes with the glass styles; "default" (no glass) keeps the plain dim (CLAUDE.md: blur off by default).
    val blurOn = glass.on && blurSupported
    val homeBlurMax = if (glass.on) glass.contentBlurPx(density) else 0f
    val darkLabels = when (settings.labelColor) {
        LabelColor.AUTO -> wallpaperDarkText
        LabelColor.DARK -> true
        LabelColor.LIGHT -> false
    }
    val labelColor = if (darkLabels) Color(0xFF1B1B1D) else Color.White

    val pet = remember { PetControl() }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { state.rootSize = it }
            .then(HomeExtras.dock?.touch(state, settings.mascot) ?: Modifier)
            .petTouch(pet)
            .dragObserver(state),
    ) {
        // Glass: under an open drawer or folder the Home icons blur too, following the open amount.
        // Read in the layer block only, so this costs nothing (no recomposition) and is off when closed.
        Box(
            Modifier.fillMaxSize().then(
                if (homeBlurMax > 0f) Modifier.graphicsLayer {
                    val p = if (state.recents) 1f
                    else maxOf(state.drawer.value, state.folder?.progress?.value ?: 0f).coerceIn(0f, 1f)
                    renderEffect = homeBlur(homeBlurMax * p)
                } else Modifier,
            ),
        ) {
            HomeScreen(state, settings, apps, panes, panesShown, layout, preview, pager, spec, labelColor)
            MascotLayer(state, settings.mascot && settings.island && HomeExtras.dock == null, pet)
            HomeExtras.dock?.Overlay(state, settings.mascot)
        }
        // Built once, a moment after start, so opening only has to move it — not build it first.
        var warm by remember { mutableStateOf(false) }
        LaunchedEffect(apps.loaded) { if (apps.loaded) { delay(900); warm = true } }
        if (warm || drawerShown) Drawer(state, settings, apps, spec, blurOn)

        val open = state.folder
        if (open != null) {
            val f = layout.folder(open.id)
            if (f != null) FolderOverlay(state, open, f, apps, spec, settings)
            else LaunchedEffect(open) { state.folder = null }
        }
        if (state.recents) RecentsSheet(state, apps, spec, settings)
        state.menu?.let { IconMenu(state, it) }
        state.widgetMenu?.let { WidgetMenu(state, it) }
        if (state.homeMenu) HomeMenuSheet(state)
        if (dragActive && dragItem is AppItem && (settings.windowZones || drag.source == Source.RECENTS)) WindowZones(state)
        if (dragActive) DragGhost(state, apps, spec, settings)
        when (state.screen) {
            Screen.SETTINGS -> SettingsScreen(state, settings, apps, layout, spec)
            Screen.WIDGETS -> WidgetPicker(state)
            Screen.WALLPAPERS -> WallpaperPicker(state)
            Screen.ADD_APPS -> AddApps(state, settings, apps, layout, spec)
            Screen.HOME -> Unit
        }
    }

    // Listening only while there is something a shake could tidy.
    ShakeDetector(state.editMode && settings.freePlace && state.screen == Screen.HOME) { state.tidy() }

    // Launchers never exit on Back; it only closes the top layer.
    BackHandler { state.onBack() }

    // Holding a dragged icon at the screen edge turns the page (one-shot delay, only while dragging).
    // The turn runs in its own scope: if the finger leaves the edge (or the page counter ticks over
    // halfway) while the pager is moving, this effect restarts, and a turn that belonged to it would be
    // cut off there, leaving the pages stuck between two.
    val turnScope = rememberCoroutineScope()
    val edge = drag.edge
    LaunchedEffect(edge, dragActive) {
        while (dragActive && edge != 0) {
            delay(550)
            val next = pager.currentPage + edge
            if (next !in sideOffset until pager.pageCount) break
            turnScope.launch {
                if (state.animationsOff) pager.scrollToPage(next)
                else pager.animateScrollToPage(next, animationSpec = spring(dampingRatio = 0.86f, stiffness = state.stiff(380f)))
            }.join()
            state.haptics.tick()
            state.dragTo(drag.pos)
        }
    }

    // A reorder applies after a short hold, so you can still reach an icon to make a folder.
    val pending = drag.pending
    LaunchedEffect(pending) {
        if (pending != null) {
            delay(170)
            state.applyPending(pending)
        }
    }

    // Status/navigation bar icons: dark on light surfaces, light on dark ones.
    val lightBars = when (state.screen) {
        Screen.SETTINGS, Screen.WIDGETS, Screen.WALLPAPERS, Screen.ADD_APPS -> !colors.dark
        Screen.HOME -> if (drawerShown) !colors.dark else darkLabels
    }
    LaunchedEffect(lightBars) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }

    // Glass styles: wallpaper blur behind the window while the drawer or a folder is open (Android 12+).
    val folderOpen = state.folder != null
    val blurNow = blurOn && (drawerShown || folderOpen || state.recents)
    val blurRadius = glass.windowBlurPx
    LaunchedEffect(blurNow, blurRadius) {
        if (Build.VERSION.SDK_INT >= 31) {
            if (blurNow) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = blurRadius }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
        }
    }
}
