package io.github.connectan.lumen.ui

import io.github.connectan.lumen.island.AppGuard
import io.github.connectan.lumen.data.DrawerSpeed
import android.os.SystemClock
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.view.View
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.unit.IntSize
import io.github.connectan.lumen.Graph
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.FolderItem
import io.github.connectan.lumen.data.GestureAction
import io.github.connectan.lumen.data.HomeItem
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.MotionSpeed
import io.github.connectan.lumen.data.WidgetItem
import io.github.connectan.lumen.data.appendToHome
import io.github.connectan.lumen.data.containsApp
import io.github.connectan.lumen.data.insertInDock
import io.github.connectan.lumen.data.insertOnPage
import io.github.connectan.lumen.data.merge
import io.github.connectan.lumen.data.moveWidget
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.data.removeItem
import io.github.connectan.lumen.data.removeWidget
import io.github.connectan.lumen.data.grid
import io.github.connectan.lumen.data.placement
import io.github.connectan.lumen.data.placeAt
import io.github.connectan.lumen.data.pinned
import io.github.connectan.lumen.data.tidied
import io.github.connectan.lumen.data.renameFolder
import io.github.connectan.lumen.data.updateWidget
import io.github.connectan.lumen.system.Haptics
import io.github.connectan.lumen.system.Sys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

enum class Screen { HOME, SETTINGS, WIDGETS, WALLPAPERS, ADD_APPS }

/** Where a dragged or long-pressed item came from. */
enum class Source {
    PAGE, DOCK, FOLDER, DRAWER, RECENTS;

    /** False for lists that aren't part of the Home layout (drawer, recent apps): nothing to remove. */
    val inLayout: Boolean get() = this == PAGE || this == DOCK || this == FOLDER
}

sealed class DropTarget {
    data class Page(val page: Int, val index: Int) : DropTarget()
    data class Dock(val index: Int) : DropTarget()
    data class Merge(val targetId: String) : DropTarget()
    /** Free placement: grid cell [index] of [page], empty or not. */
    data class Cell(val page: Int, val index: Int) : DropTarget()
    data object Remove : DropTarget()
    /** One of the window zones shown at the top while an app is dragged. */
    data class Window(val mode: WindowMode) : DropTarget()
}

/** Top-left zone = split screen, top-right zone = floating window. */
enum class WindowMode { SPLIT, FLOAT }

/** Where a new widget goes. [page] is a Home page index (not a pager index). */
sealed class WidgetTarget {
    data class Home(val page: Int) : WidgetTarget()
    data object Side : WidgetTarget()
}

/** Implemented by the activity: binding and configuring widgets needs activity results. */
interface WidgetActions {
    fun requestAddWidget(info: AppWidgetProviderInfo, target: WidgetTarget)
    fun reconfigureWidget(widgetId: Int)
}

class MenuState(val app: AppInfo?, val item: HomeItem, val source: Source, val anchor: Rect, val folderId: String?)

class WidgetMenuState(val widget: WidgetItem, val onSide: Boolean, val anchor: Rect)

class OpenFolder(val id: String, val origin: Rect) {
    val progress = Animatable(0f)
}

/** Drag-and-drop state. Positions are in root (window) coordinates. */
/** The icon just let go of: where it was on screen, so its new cell can fly in from there. */
class Landing(val id: String, val topLeft: Offset, val at: Long)

class DragState {
    var armed by mutableStateOf(false)
    var active by mutableStateOf(false)
    var item by mutableStateOf<HomeItem?>(null)
    var source = Source.PAGE
    var startPos = Offset.Zero
    var grab = Offset.Zero
    var pos by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<DropTarget?>(null)

    /** A reorder waiting a moment before it applies, so icons don't slip away before you can drop onto them. */
    var pending by mutableStateOf<DropTarget?>(null)
    var edge by mutableIntStateOf(0)
    /** Edit mode before this drag started (a drag turns it on; opening in a window turns it back off). */
    var editBefore = false
    /**
     * Where the item sat when the drag began (Home page or dock). Until it is over a new spot —
     * and while it hovers a window zone or nothing — its old slot stays open, and letting go
     * there puts it back exactly where it was.
     */
    var origin by mutableStateOf<DropTarget?>(null)

    /** Last Home/dock slot the item was placed over during this drag. */
    var slot by mutableStateOf<DropTarget?>(null)

    /**
     * The slot Home shows as open. Over a folder target the last slot stays open, so the icons
     * don't shift away under the finger; over nothing or a window zone the origin opens again.
     */
    val shownTarget: DropTarget?
        get() = when (val t = target) {
            is DropTarget.Page, is DropTarget.Dock, is DropTarget.Cell -> t
            is DropTarget.Merge -> slot ?: origin
            DropTarget.Remove -> null
            null, is DropTarget.Window -> origin
        }

    fun reset() {
        armed = false; active = false; item = null; target = null; pending = null; edge = 0; origin = null; slot = null
    }
}

/** What Home shows: icons of each page, with a hole where a dragged item would land. */
class Preview(val pages: List<List<HomeItem?>>, val dock: List<HomeItem?>)

fun buildPreview(
    layout: HomeLayout, dragged: HomeItem?, target: DropTarget?, free: Boolean = false, rows: Int = 0, cols: Int = 0,
): Preview {
    if (dragged == null) return Preview(layout.pages.map { if (free) it.grid(rows, cols) else it.items }, layout.dock)
    val base = layout.removeItem(dragged)
    // A displaced icon is shown where the drop would send it.
    val placed = if (target is DropTarget.Cell) {
        val from = layout.pages.getOrNull(target.page)?.takeIf { p -> p.items.any { it.id == dragged.id } }?.placement(rows, cols)?.get(dragged.id)
        base.placeAt(target.page, target.index, dragged, from, rows, cols).removeItem(dragged)
    } else base
    val pages: MutableList<List<HomeItem?>> = placed.pages.map { if (free) it.grid(rows, cols) else it.items }.toMutableList()
    var dock: List<HomeItem?> = base.dock
    when (target) {
        is DropTarget.Page -> {
            while (pages.size <= target.page) pages += emptyList<HomeItem?>()
            pages[target.page] = pages[target.page].toMutableList().apply { add(target.index.coerceIn(0, size), null) }
        }
        is DropTarget.Dock -> dock = dock.toMutableList().apply { add(target.index.coerceIn(0, size), null) }
        else -> Unit
    }
    return Preview(pages, dock)
}

/**
 * All launcher UI state and the actions that change it. Lives as long as the activity's
 * composition; [scope] carries the composition's frame clock, so animations run here.
 */
private const val GUARD_MS = 350L

class LauncherState(
    val graph: Graph,
    val scope: CoroutineScope,
    val haptics: Haptics,
    val view: View,
) {
    var screen by mutableStateOf(Screen.HOME)
    var settingsSection by mutableStateOf<String?>(null)
    var widgetTarget: WidgetTarget = WidgetTarget.Side
    var editMode by mutableStateOf(false)
    val drawer = Animatable(0f)
    var query by mutableStateOf("")
    var focusSearch by mutableStateOf(false)
    var menu by mutableStateOf<MenuState?>(null)
    var widgetMenu by mutableStateOf<WidgetMenuState?>(null)
    var homeMenu by mutableStateOf(false)
    var folder by mutableStateOf<OpenFolder?>(null)
    /** "Recent apps" sheet: drag a card up into the split / floating zones. */
    var recents by mutableStateOf(false)
    val drag = DragState()
    var widgetActions: WidgetActions? = null

    /** System animator scale 0, or "reduce motion" on → every transition snaps. */
    var systemAnimationsOff = false
    val animationsOff: Boolean get() = systemAnimationsOff || settings.reduceMotion

    // Kept current from composition.
    var settings = LumenSettings()
    var apps = AppsSnapshot.EMPTY
    var pager: PagerState? = null
    /** A short window wider than tall: the dock moves to the side. */
    var landscape by mutableStateOf(false)
    /** How the Home pages are cut up for this window, left to right (the side card is not in it). */
    var panes: List<Pane> = emptyList()
    /** Panes on screen at once: 2 when a short window is wide enough for two halves. */
    var panesShown = 1
    /** Padding at each side of a pane. */
    var panePadPx = 0f
    /** 1 when the side card occupies pager page 0. */
    var sideOffset = 0

    /** Icons stay in the grid cell they are dropped in, gaps and all, instead of closing up. */
    val freePlacing: Boolean get() = settings.freePlace

    /** The page icons are added to from edit mode. */
    var addTarget = 0

    // Geometry in root coordinates: written on layout, read only during gestures.
    var gridRect = Rect.Zero
    /** Tops the companion can stand on, as icons and widgets report them (root coordinates). */
    val perches = HashMap<String, Rect>()
    var dockRect = Rect.Zero
    /** The camera card on the widget page, unclipped; far above the screen once scrolled out of the list. */
    var cameraCard by mutableStateOf<Rect?>(null)
    /** The widget page's date line, the other place to stand there; reported like the card. */
    var dateLine by mutableStateOf<Rect?>(null)
    /** Where the widget page's list begins: what scrolls above it is cut off. */
    var sideTop = 0f
    var removeRect = Rect.Zero
    /** Window zones; Rect.Zero while they are not shown. */
    var splitZoneRect = Rect.Zero
    var floatZoneRect = Rect.Zero
    var rootSize = IntSize.Zero
    var edgePx = 0f
    var iconPx = 0f
    /** Height of the label block under an icon (0 without labels). */
    var labelPx = 0f

    private val layout: HomeLayout get() = graph.layout.state.value

    /** Home page shown by the pager (its leftmost pane), or -1 on the side card. */
    val currentHomePage: Int get() {
        val i = (pager?.currentPage ?: sideOffset) - sideOffset
        // With two panes the side card can lead while a Home half is on screen beside it.
        return panes.getOrNull(if (i < 0 && i + panesShown > 0) 0 else i)?.page ?: -1
    }

    // ── motion ──────────────────────────────────────────────────────────────

    fun <T> motion(spec: AnimationSpec<T>): AnimationSpec<T> = if (animationsOff) snap() else spec

    /** Stiffness scaled by the "motion speed" setting. */
    fun stiff(base: Float): Float = base * when (settings.motion) {
        MotionSpeed.SLOW -> 0.55f
        MotionSpeed.NORMAL -> 1f
        MotionSpeed.FAST -> 1.7f
    }

    // ── drawer ──────────────────────────────────────────────────────────────

    /** No overshoot, and it stops as soon as the eye cannot tell, so no frames are spent on a tail. */
    private fun drawerSpring(closing: Boolean) = spring(
        dampingRatio = 1f,
        stiffness = stiff(
            when (settings.drawerSpeed) {
                DrawerSpeed.NORMAL -> 600f
                DrawerSpeed.FAST -> 1500f
                DrawerSpeed.FASTEST -> 3200f
            },
        ) * if (closing) 1.25f else 1f,
        visibilityThreshold = 0.002f,
    )

    fun openDrawer(search: Boolean = false) {
        menu = null; homeMenu = false
        if (search || settings.drawerKeyboard) focusSearch = true
        scope.launch { drawer.animateTo(1f, motion(drawerSpring(closing = false))) }
    }

    fun closeDrawer(instant: Boolean = false) {
        focusSearch = false
        scope.launch {
            if (instant || animationsOff) drawer.snapTo(0f) else drawer.animateTo(0f, drawerSpring(closing = true))
            query = ""
        }
    }

    /** Finger moved by [deltaPx] (positive = down) while dragging the drawer. */
    fun dragDrawerBy(deltaPx: Float) {
        val h = max(1, rootSize.height)
        scope.launch { drawer.snapTo((drawer.value - deltaPx / h).coerceIn(0f, 1f)) }
    }

    /** Finger lifted with [velocity] px/s (positive = down): open or close, following the fling. */
    fun settleDrawer(velocity: Float) {
        val open = if (abs(velocity) > 900f) velocity < 0f else drawer.value > 0.45f
        val h = max(1, rootSize.height)
        if (open && settings.drawerKeyboard) focusSearch = true
        scope.launch {
            if (animationsOff) drawer.snapTo(if (open) 1f else 0f)
            else drawer.animateTo(if (open) 1f else 0f, drawerSpring(closing = !open), initialVelocity = -velocity / h)
            if (!open) { query = ""; focusSearch = false }
        }
    }

    // ── gestures ────────────────────────────────────────────────────────────

    fun perform(action: GestureAction) {
        when (action) {
            GestureAction.NONE -> Unit
            GestureAction.DRAWER -> openDrawer()
            GestureAction.SEARCH -> openDrawer(search = true)
            GestureAction.NOTIFICATIONS -> Sys.expandNotifications(view.context)
            GestureAction.SETTINGS -> openSettings()
            GestureAction.RECENTS -> openRecents()
        }
    }

    fun openRecents() {
        menu = null; homeMenu = false; widgetMenu = null
        if (drawer.value > 0f) closeDrawer(instant = true)
        if (editMode) exitEdit()
        if (!recents) haptics.click()
        recents = true
    }

    fun closeRecents() { recents = false }

    /** Opens [app] split / floating straight away (recent-app card menu, icon menu). */
    fun openWindowed(app: AppInfo, mode: WindowMode) {
        menu = null
        recents = false
        haptics.click()
        when (mode) {
            WindowMode.SPLIT -> Sys.launchSplit(view, app)
            WindowMode.FLOAT -> Sys.launchFloating(view, app)
        }
        graph.usage.record(app.key)
    }

    fun openSettings(section: String? = null) {
        menu = null; homeMenu = false; widgetMenu = null
        settingsSection = section
        screen = Screen.SETTINGS
    }

    fun openWidgetPicker(target: WidgetTarget) {
        menu = null; homeMenu = false
        widgetTarget = target
        screen = Screen.WIDGETS
    }

    /** Opens the phone's own camera app (or one of its own shortcuts) — no in-launcher camera UI. */
    fun startIntent(intent: android.content.Intent) {
        try {
            view.context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(view.context, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun openWallpaperPicker() {
        homeMenu = false
        screen = Screen.WALLPAPERS
    }

    // ── apps ────────────────────────────────────────────────────────────────

    fun launch(app: AppInfo, bounds: Rect?) {
        val rect = bounds?.toAndroidRect()
        // PayPay: accessibility off first, and a moment for the system to take it in before it looks.
        if (app.pkg in AppGuard.PACKAGES && AppGuard.pause(view.context, fromHome = true)) view.postDelayed({ Sys.launch(view, app, rect) }, GUARD_MS)
        else Sys.launch(view, app, rect)
        graph.usage.record(app.key)
        menu = null
        recents = false
        if (drawer.value > 0f) closeDrawer(instant = true)
        folder?.let { f -> scope.launch { f.progress.snapTo(0f); if (folder === f) folder = null } }
    }

    fun appInfo(app: AppInfo, bounds: Rect?) { menu = null; Sys.appInfo(view, app, bounds?.toAndroidRect()) }
    fun uninstall(app: AppInfo, bounds: Rect?) { menu = null; Sys.uninstall(view, app, bounds?.toAndroidRect()) }

    fun hideApp(app: AppInfo) {
        menu = null
        scope.launch { graph.settings.update { it.copy(hidden = it.hidden + app.key) } }
    }

    // ── folders ─────────────────────────────────────────────────────────────

    fun openFolder(item: FolderItem, origin: Rect) {
        menu = null
        val f = OpenFolder(item.id, origin)
        folder = f
        scope.launch { f.progress.animateTo(1f, motion(spring(dampingRatio = 0.78f, stiffness = stiff(380f)))) }
    }

    fun closeFolder() {
        val f = folder ?: return
        scope.launch {
            f.progress.animateTo(0f, motion(spring(dampingRatio = 1f, stiffness = stiff(520f))))
            if (folder === f) folder = null
        }
    }

    fun renameFolder(id: String, name: String) = graph.layout.update { it.renameFolder(id, name) }

    // ── edit mode ───────────────────────────────────────────────────────────

    fun enterEdit() {
        menu = null; homeMenu = false; widgetMenu = null
        if (editMode) return
        editMode = true
        haptics.heavy()
    }

    fun exitEdit() {
        editMode = false
        normalize()
    }

    fun normalize() {
        val s = settings
        graph.layout.update { it.normalized(s.rows, s.cols, s.dockCount) }
    }

    fun removeFromHome(item: HomeItem) {
        menu = null
        val s = settings
        graph.layout.update { it.removeItem(item).normalized(s.rows, s.cols, s.dockCount) }
    }

    fun addToHome(app: AppInfo) {
        menu = null
        val s = settings
        if (layout.containsApp(app.key)) {
            Toast.makeText(view.context, R.string.already_on_home, Toast.LENGTH_SHORT).show(); return
        }
        graph.layout.update { it.appendToHome(AppItem(app.key), s.rows, s.cols).normalized(s.rows, s.cols, s.dockCount) }
        haptics.click()
    }

    /** Edit mode's "add apps": the list of every app, adding to the page that was showing. */
    fun openAppPicker() {
        addTarget = currentHomePage.coerceAtLeast(0)
        screen = Screen.ADD_APPS
    }

    fun addFromPicker(app: AppInfo) {
        val s = settings
        if (layout.containsApp(app.key)) return
        graph.layout.update { l ->
            val page = l.pages.getOrNull(addTarget)
            val item = AppItem(app.key)
            if (page != null && page.items.size < s.cols * (s.rows - page.widgetRows)) {
                // Under free placement the icons already there keep their places; the new one takes a gap.
                (if (freePlacing) l.pinned(s.rows, s.cols) else l).insertOnPage(addTarget, page.items.size, item)
            } else l.appendToHome(item, s.rows, s.cols)
        }
        haptics.click()
    }

    /** The phone was shaken while editing: line the icons up. */
    fun tidy() {
        if (!editMode || drag.active) return
        val s = settings
        graph.layout.update { it.tidied(s.rows, s.cols) }
        haptics.heavy()
        Toast.makeText(view.context, R.string.tidied, Toast.LENGTH_SHORT).show()
    }

    // ── widgets ─────────────────────────────────────────────────────────────

    fun removeWidget(id: Int) {
        widgetMenu = null
        val s = settings
        graph.layout.update { it.removeWidget(id).normalized(s.rows, s.cols, s.dockCount) }
        graph.widgets.delete(id)
    }

    fun resizeWidget(id: Int, onSide: Boolean, delta: Int) {
        val s = settings
        graph.layout.update { l ->
            l.updateWidget(id) { w ->
                if (onSide) w.copy(heightDp = (w.heightDp + delta * 40).coerceIn(80, 520))
                else w.copy(rows = (w.rows + delta).coerceIn(1, s.rows - 1))
            }.normalized(s.rows, s.cols, s.dockCount)
        }
        widgetMenu = widgetMenu?.let { m -> layoutWidget(id)?.let { WidgetMenuState(it, m.onSide, m.anchor) } }
    }

    fun moveWidget(id: Int, delta: Int) {
        graph.layout.update { it.moveWidget(id, delta) }
        widgetMenu = null
    }

    private fun layoutWidget(id: Int): WidgetItem? =
        layout.pages.flatMap { it.widgets }.firstOrNull { it.widgetId == id }
            ?: layout.side.filterIsInstance<io.github.connectan.lumen.data.WidgetCard>().map { it.widget }.firstOrNull { it.widgetId == id }

    // ── long press & drag ───────────────────────────────────────────────────

    fun onLongPress(item: HomeItem, app: AppInfo?, source: Source, bounds: Rect, pointer: Offset, folderId: String? = null) {
        haptics.heavy()
        homeMenu = false
        menu = MenuState(app, item, source, bounds, folderId)
        drag.item = item
        drag.source = source
        drag.startPos = pointer
        drag.grab = pointer - bounds.topLeft
        drag.pos = pointer
        drag.target = null
        drag.active = false
        drag.armed = true
    }

    /** The finger moved after a long press: the menu gives way to a drag. */
    fun beginDrag() {
        menu = null
        drag.editBefore = editMode
        if (freePlacing) { val s = settings; graph.layout.update { it.pinned(s.rows, s.cols) } }
        drag.origin = originOf(drag.item, drag.source)
        drag.active = true
        when (drag.source) {
            Source.DRAWER -> closeDrawer(instant = true)
            Source.RECENTS -> recents = false
            Source.FOLDER -> folder?.let { f -> scope.launch { f.progress.snapTo(0f); if (folder === f) folder = null } }
            else -> Unit
        }
        // Dragging from the side card page makes no sense: jump to the first Home page.
        pager?.let { p -> if (p.currentPage < sideOffset) scope.launch { p.scrollToPage(sideOffset) } }
        editMode = true
        haptics.tick()
    }

    private fun originOf(item: HomeItem?, source: Source): DropTarget? {
        if (item == null) return null
        val lay = layout
        return when (source) {
            Source.PAGE -> lay.pages.withIndex().firstNotNullOfOrNull { (pi, p) ->
                p.items.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }?.let {
                    if (freePlacing) DropTarget.Cell(pi, p.placement(settings.rows, settings.cols).getValue(item.id)) else DropTarget.Page(pi, it)
                }
            }
            Source.DOCK -> lay.dock.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }?.let { DropTarget.Dock(it) }
            else -> null
        }
    }

    /** Window zones apply to apps only (a folder can't open in a window). */
    val zonesShown: Boolean
        get() = (settings.windowZones || drag.source == Source.RECENTS) && drag.active && drag.item is AppItem

    private fun zoneAt(finger: Offset): WindowMode? {
        if (!zonesShown) return null
        // Each zone reaches out to its screen corner, so a quick flick into the corner still lands.
        val s = splitZoneRect
        if (s != Rect.Zero && finger.y <= s.bottom && finger.x <= s.right) return WindowMode.SPLIT
        val f = floatZoneRect
        if (f != Rect.Zero && finger.y <= f.bottom && finger.x >= f.left) return WindowMode.FLOAT
        return null
    }

    fun dragTo(p: Offset) {
        drag.pos = p
        val t = computeTarget(p)
        drag.edge = when {
            t is DropTarget.Window -> 0          // corner zones must not turn the page
            landscape && dockRect.contains(p) -> 0
            p.x < edgePx -> -1
            p.x > rootSize.width - edgePx -> 1
            else -> 0
        }
        if (t == drag.target) { drag.pending = null; return }
        if (t != null && t == drag.pending) return       // same spot: let the short wait run on
        val reorder = t is DropTarget.Page || t is DropTarget.Dock || t is DropTarget.Cell
        val current = drag.shownTarget
        if (reorder && (current is DropTarget.Page || current is DropTarget.Dock || current is DropTarget.Cell || current is DropTarget.Merge)) {
            // Moving between icons: wait a beat (applied by LauncherRoot) so a folder drop stays possible.
            drag.pending = t
        } else {
            drag.pending = null
            drag.target = t
            if (reorder) drag.slot = t
            if (t is DropTarget.Merge || t == DropTarget.Remove || t is DropTarget.Window) haptics.tick()
        }
    }

    /** Called after the short hold: the pending reorder becomes the target. */
    fun applyPending(t: DropTarget) {
        if (drag.active && drag.pending == t) {
            drag.target = t
            drag.slot = t
            drag.pending = null
        }
    }

    fun endDrag() {
        val item = drag.item
        val t = drag.pending ?: drag.target
        drag.active.let { active ->
            val left = originCell((t as? DropTarget.Cell)?.page)
            if (active && item != null && !animationsOff && (t is DropTarget.Page || t is DropTarget.Dock || t is DropTarget.Cell || t == null)) {
                landed = Landing(item.id, drag.pos - drag.grab, SystemClock.uptimeMillis())
            }
            // Drop the drag overlay first; a window launch waits one frame so it is gone before Home pauses.
            drag.reset()
            if (active && item != null && t != null) {
                if (t is DropTarget.Window) view.post { commitDrop(item, t) } else commitDrop(item, t, left)
            }
        }
    }

    var landed: Landing? = null

    fun cancelArm() {
        drag.armed = false
        if (!drag.active) drag.item = null
    }

    private fun withHole(base: List<HomeItem>, hole: Int?): List<HomeItem?> =
        if (hole == null) base else base.toMutableList<HomeItem?>().apply { add(hole.coerceIn(0, size), null) }

    /**
     * [finger] decides the remove zone; everything else uses the center of the dragged icon,
     * which is what the eye lines up with another icon when making a folder.
     */
    private fun computeTarget(finger: Offset): DropTarget? {
        val item = drag.item ?: return null
        val s = settings
        zoneAt(finger)?.let { return DropTarget.Window(it) }
        if (drag.source.inLayout && removeRect != Rect.Zero && finger.y < removeRect.bottom) return DropTarget.Remove
        val base = layout.removeItem(item)
        val isApp = item is AppItem
        // The open slot on screen (the origin while nothing new is targeted) — hit tests follow what is drawn.
        val current = drag.shownTarget
        val merging = (drag.target as? DropTarget.Merge)?.targetId
        val p = finger - drag.grab + Offset(iconPx / 2f, iconPx / 2f)

        // Folder target: the icon's core starts one (≈80 % of the icon), but once on it you can wobble
        // out to 60 % of the icon size before it lets go. The rest of each cell is for reordering.
        fun mergeHit(id: String, dx: Float, dy: Float): Boolean =
            if (merging == id) abs(dx) < iconPx * 0.6f && abs(dy) < iconPx * 0.6f
            else abs(dx) < iconPx * 0.4f && abs(dy) < iconPx * 0.45f

        if (dockRect.contains(p)) {
            val shown = withHole(base.dock, (current as? DropTarget.Dock)?.index)
            // The dock is a row at the bottom, or a column at the side in landscape.
            val length = if (landscape) dockRect.height else dockRect.width
            val slot = length / s.dockCount
            val start = (if (landscape) dockRect.top else dockRect.left) + (length - shown.size * slot) / 2f
            val rel = ((if (landscape) p.y else p.x) - start) / slot
            val cell = floor(rel).toInt()
            val under = shown.getOrNull(cell)
            val cx = start + (cell + 0.5f) * slot
            val dx = if (landscape) p.x - dockRect.center.x else p.x - cx
            val dy = if (landscape) p.y - cx else p.y - dockRect.center.y
            if (isApp && under != null && mergeHit(under.id, dx, dy)) return DropTarget.Merge(under.id)
            if (under == null && cell in shown.indices) return current
            if (base.dock.size >= s.dockCount) return null
            return DropTarget.Dock(cell.coerceIn(0, base.dock.size))
        }

        val g = gridRect
        if (g.width <= 0f || p.y < g.top || p.y > g.bottom) return null
        // Which pane is under the icon: with two on screen, the left or the right one.
        val paneW = (g.width + 2 * panePadPx) / panesShown
        val slotInView = ((p.x - (g.left - panePadPx)) / paneW).toInt().coerceIn(0, panesShown - 1)
        val pane = panes.getOrNull((pager?.currentPage ?: sideOffset) - sideOffset + slotInView) ?: return null
        val left = g.left + slotInView * paneW
        val page = pane.page
        val list = base.pages.getOrNull(page)?.items ?: emptyList()
        val widgetRows = pane.widgetRows
        val cap = s.cols * (s.rows - (base.pages.getOrNull(page)?.widgetRows ?: 0))
        // Under free placement: the cells exactly as they are drawn just now.
        val shown = if (freePlacing) buildPreview(layout, item, current, true, s.rows, s.cols).pages.getOrElse(page) { emptyList() }
        else withHole(list, (current as? DropTarget.Page)?.takeIf { it.page == page }?.index)
        val cw = (paneW - 2 * panePadPx) / s.cols
        val ch = g.height / pane.rows
        val fx = ((p.x - left) / cw).coerceIn(0f, s.cols - 0.001f)
        val fyAll = ((p.y - g.top) / ch).coerceIn(0f, pane.rows - 0.001f)
        if (fyAll < widgetRows) return null                       // over a widget
        val fy = fyAll - widgetRows
        val col = fx.toInt()
        val row = fy.toInt()
        val cell = pane.start + row * s.cols + col
        val under = shown.getOrNull(cell)
        // Center of the icon drawn in that cell (icon + label block are centered in the cell).
        val cx = left + (col + 0.5f) * cw
        val cy = g.top + (widgetRows + row) * ch + (ch - iconPx - labelPx) / 2f + iconPx / 2f
        if (isApp && under != null && mergeHit(under.id, p.x - cx, p.y - cy)) return DropTarget.Merge(under.id)
        if (freePlacing) {
            // Any cell of the grid, empty or taken (the icon there makes room); a full page takes no newcomer.
            val here = drag.origin as? DropTarget.Cell
            return if (cell >= cap || (list.size >= cap && here?.page != page)) null else DropTarget.Cell(page, cell)
        }
        if (under == null && cell in shown.indices) return current
        if (list.size >= cap) return null
        return DropTarget.Page(page, cell.coerceAtMost(list.size))
    }

    /** The cell the dragged icon left on [page], for whatever it displaces to take. */
    private fun originCell(page: Int?): Int? = (drag.origin as? DropTarget.Cell)?.takeIf { it.page == page }?.index

    private fun commitDrop(item: HomeItem, t: DropTarget, left: Int? = null) {
        if (t is DropTarget.Window) { openInWindow(item, t.mode); return }
        val s = settings
        val folderName = graph.app.getString(R.string.folder_default)
        graph.layout.update { lay ->
            val base = lay.removeItem(item)
            var next = when (t) {
                is DropTarget.Page -> base.insertOnPage(t.page, t.index, item)
                is DropTarget.Dock -> base.insertInDock(t.index, item)
                is DropTarget.Merge -> if (item is AppItem) base.merge(t.targetId, item, folderName, newFolderId()) else lay
                DropTarget.Remove -> base
                is DropTarget.Cell -> base.placeAt(t.page, t.index, item, left, s.rows, s.cols)
                is DropTarget.Window -> lay
            }
            // Never lose an app: if the target vanished (e.g. its folder collapsed), park it on Home.
            if (t != DropTarget.Remove && item is AppItem && !next.containsApp(item.key)) next = next.appendToHome(item, s.rows, s.cols)
            next.normalized(s.rows, s.cols, s.dockCount)
        }
        haptics.click()
    }

    /** Dropped on a window zone: the layout stays as it was and the app opens split / floating. */
    private fun openInWindow(item: HomeItem, mode: WindowMode) {
        val app = (item as? AppItem)?.let { apps.byKey[it.key] } ?: return
        if (!drag.editBefore) exitEdit()
        openWindowed(app, mode)
    }

    private fun newFolderId() = "f" + java.lang.Long.toString(System.nanoTime(), 36)

    // ── system keys ─────────────────────────────────────────────────────────

    /** Back closes the top-most layer; Home never leaves. */
    fun onBack() {
        when {
            drag.active -> drag.reset()
            screen == Screen.SETTINGS && settingsSection != null -> settingsSection = null
            screen != Screen.HOME -> screen = Screen.HOME
            menu != null -> menu = null
            recents -> recents = false
            widgetMenu != null -> widgetMenu = null
            homeMenu -> homeMenu = false
            folder != null -> closeFolder()
            drawer.value > 0f -> closeDrawer()
            editMode -> exitEdit()
        }
    }

    /** Home pressed while already home: close everything, then go to the first Home page. */
    fun onHome() {
        val wasIdle = screen == Screen.HOME && menu == null && widgetMenu == null && !homeMenu &&
            folder == null && drawer.value == 0f && !editMode && !recents
        drag.reset()
        recents = false
        screen = Screen.HOME
        settingsSection = null
        menu = null; widgetMenu = null; homeMenu = false
        if (folder != null) closeFolder()
        if (drawer.value > 0f) closeDrawer()
        if (editMode) exitEdit()
        if (wasIdle) pager?.let { p ->
            if (p.currentPage != sideOffset) scope.launch { if (animationsOff) p.scrollToPage(sideOffset) else p.animateScrollToPage(sideOffset) }
        }
    }
}

