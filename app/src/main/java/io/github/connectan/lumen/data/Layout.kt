package io.github.connectan.lumen.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

val LumenJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

// ── model ────────────────────────────────────────────────────────────────────

@Serializable
sealed class HomeItem {
    abstract val id: String
}

@Serializable
@SerialName("app")
data class AppItem(val key: String) : HomeItem() {
    override val id: String get() = key
}

@Serializable
@SerialName("folder")
data class FolderItem(override val id: String, val name: String, val apps: List<String>) : HomeItem()

/** A hosted app widget. On Home it spans the full width and [rows] grid rows; on the side card it is [heightDp] tall. */
@Serializable
data class WidgetItem(val widgetId: Int, val provider: String, val rows: Int = 2, val heightDp: Int = 180)

/**
 * One Home page: widgets stacked at the top (full width), icons below in reading order —
 * index i of [items] sits at column i % cols, row (widgetRows + i / cols).
 */
@Serializable
data class HomePage(
    val items: List<HomeItem> = emptyList(),
    val widgets: List<WidgetItem> = emptyList(),
    /** Free placement only: the grid cell (reading order, below the widgets) each icon was put in. */
    val cells: Map<String, Int> = emptyMap(),
) {
    val widgetRows: Int get() = widgets.sumOf { it.rows }
    fun isEmpty() = items.isEmpty() && widgets.isEmpty()
}

/** A card on the side card page. */
@Serializable
sealed class SideCard {
    abstract val key: String
}

@Serializable
@SerialName("builtin")
data class BuiltinCard(val kind: String) : SideCard() {
    override val key: String get() = kind

    companion object {
        const val MUSIC = "music"
        const val CAMERA = "camera"
        /** Music was removed (official widgets do it better); old saved cards are skipped. */
        val ALL = listOf(CAMERA)
    }
}

@Serializable
@SerialName("widget")
data class WidgetCard(val widget: WidgetItem) : SideCard() {
    override val key: String get() = "w${widget.widgetId}"
}

@Serializable
data class HomeLayout(
    val pages: List<HomePage> = listOf(HomePage()),
    val dock: List<HomeItem> = emptyList(),
    val side: List<SideCard> = BuiltinCard.ALL.map { BuiltinCard(it) },
    val seeded: Boolean = false,
)

val HomeLayout.sideCards: List<SideCard>
    get() = side.filterNot { it is BuiltinCard && it.kind !in BuiltinCard.ALL }

// ── pure operations ──────────────────────────────────────────────────────────

fun HomeLayout.allItems(): Sequence<HomeItem> = pages.asSequence().flatMap { it.items } + dock.asSequence()

fun HomeLayout.containsApp(key: String): Boolean = allItems().any {
    (it is AppItem && it.key == key) || (it is FolderItem && key in it.apps)
}

fun HomeLayout.folder(id: String): FolderItem? = allItems().firstOrNull { it.id == id } as? FolderItem

fun HomeLayout.allWidgetIds(): Set<Int> =
    (pages.flatMap { p -> p.widgets.map { it.widgetId } } + side.filterIsInstance<WidgetCard>().map { it.widget.widgetId }).toSet()

/** Icon cells a page has under its widgets. */
fun HomePage.capacity(rows: Int, cols: Int): Int = cols * (rows - widgetRows).coerceAtLeast(0)

/**
 * The cell of each of this page's icons under free placement: the one it was put in, or else the
 * first one free (past the last cell only when the page is over-full).
 */
fun HomePage.placement(rows: Int, cols: Int): Map<String, Int> {
    val cap = capacity(rows, cols)
    val taken = HashSet<Int>()
    val out = LinkedHashMap<String, Int>()
    items.forEach { item -> cells[item.id]?.let { if (it in 0 until cap && taken.add(it)) out[item.id] = it } }
    var next = 0
    items.forEach { item ->
        if (item.id !in out) {
            while (!taken.add(next)) next++
            out[item.id] = next
        }
    }
    return out
}

/** The page as its cells, gaps included, up to the last icon. */
fun HomePage.grid(rows: Int, cols: Int): List<HomeItem?> {
    val at = placement(rows, cols)
    val out = MutableList<HomeItem?>((at.values.maxOrNull() ?: -1) + 1) { null }
    items.forEach { out[at.getValue(it.id)] = it }
    return out
}

/** Writes down every icon's cell, so that moving one leaves the others where they are. */
fun HomeLayout.pinned(rows: Int, cols: Int) = copy(pages = pages.map { it.copy(cells = it.placement(rows, cols)) })

/**
 * Puts [item] in [cell] of [page]. An icon already there moves to [from] (the cell the item left on
 * this page), or else to the first free one. The page's list stays in reading order.
 */
fun HomeLayout.placeAt(page: Int, cell: Int, item: HomeItem, from: Int?, rows: Int, cols: Int): HomeLayout {
    val ps = pages.toMutableList()
    while (ps.size <= page) ps += HomePage()
    val p = ps[page]
    val at = LinkedHashMap(p.placement(rows, cols))
    val there = at.entries.firstOrNull { it.value == cell }?.key
    at[item.id] = cell
    if (there != null) {
        val used = at.filterKeys { it != there }.values.toHashSet()
        at[there] = if (from != null && from !in used) from else generateSequence(0) { it + 1 }.first { it !in used }
    }
    ps[page] = p.copy(items = (p.items + item).sortedBy { at.getValue(it.id) }, cells = at)
    return copy(pages = ps)
}

/** Lines everything up again, in the order it is on screen (top to bottom, left to right). */
fun HomeLayout.tidied(rows: Int, cols: Int) = copy(
    pages = pages.map { p ->
        val at = p.placement(rows, cols)
        p.copy(items = p.items.sortedBy { at.getValue(it.id) }, cells = emptyMap())
    },
)

private fun List<HomeItem>.withoutKey(key: String): List<HomeItem> = mapNotNull { item ->
    when {
        item is AppItem && item.key == key -> null
        item is FolderItem && key in item.apps -> {
            val rest = item.apps - key
            when (rest.size) {
                0 -> null
                1 -> AppItem(rest[0])           // a folder of one becomes the app itself
                else -> item.copy(apps = rest)
            }
        }
        else -> item
    }
}

private fun HomeLayout.mapItems(f: (List<HomeItem>) -> List<HomeItem>) =
    copy(pages = pages.map { it.copy(items = f(it.items)) }, dock = f(dock))

/** A folder and the app left of it (or made into it) stay in the same place. */
private fun HomeLayout.moveCell(from: String, to: String) =
    copy(pages = pages.map { p -> p.cells[from]?.let { p.copy(cells = p.cells - from + (to to it)) } ?: p })

/** Removes an app wherever it is (page, dock or folder). Empty pages are kept so indices stay valid. */
fun HomeLayout.removeKey(key: String): HomeLayout {
    val last = allItems().filterIsInstance<FolderItem>().firstOrNull { key in it.apps && it.apps.size == 2 }
    val out = mapItems { it.withoutKey(key) }
    return if (last == null) out else out.moveCell(last.id, last.apps.first { it != key })
}

fun HomeLayout.removeId(id: String) = mapItems { l -> l.filterNot { it.id == id } }

fun HomeLayout.removeItem(item: HomeItem) = when (item) {
    is AppItem -> removeKey(item.key)
    is FolderItem -> removeId(item.id)
}

fun HomeLayout.removePackage(pkg: String, serial: Long): HomeLayout {
    val gone = allItems().flatMap { if (it is FolderItem) it.apps.asSequence() else sequenceOf((it as AppItem).key) }
        .filter { it.startsWith("$pkg/") && it.endsWith("#$serial") }.toList()
    return gone.fold(this) { acc, k -> acc.removeKey(k) }
}

fun HomeLayout.insertOnPage(page: Int, index: Int, item: HomeItem): HomeLayout {
    val ps = pages.toMutableList()
    while (ps.size <= page) ps += HomePage()
    val p = ps[page].items.toMutableList()
    p.add(index.coerceIn(0, p.size), item)
    ps[page] = ps[page].copy(items = p)
    return copy(pages = ps)
}

fun HomeLayout.insertInDock(index: Int, item: HomeItem): HomeLayout {
    val d = dock.toMutableList()
    d.add(index.coerceIn(0, d.size), item)
    return copy(dock = d)
}

/** Drop an app onto [targetId]: app + app → new folder, app + folder → added to it. */
fun HomeLayout.merge(targetId: String, app: AppItem, folderName: String, newId: String): HomeLayout {
    val out = mapItems { list ->
        list.map { t ->
            when {
                t.id != targetId -> t
                t is AppItem -> if (t.key == app.key) t else FolderItem(newId, folderName, listOf(t.key, app.key))
                t is FolderItem -> if (app.key in t.apps) t else t.copy(apps = t.apps + app.key)
                else -> t
            }
        }
    }
    return if (out.folder(newId) != null) out.moveCell(targetId, newId) else out
}

fun HomeLayout.renameFolder(id: String, name: String) =
    mapItems { l -> l.map { if (it is FolderItem && it.id == id) it.copy(name = name) else it } }

fun HomeLayout.appendToHome(item: HomeItem, rows: Int, cols: Int): HomeLayout {
    val idx = pages.indexOfFirst { it.items.size < cols * (rows - it.widgetRows) }
    return if (idx >= 0) insertOnPage(idx, pages[idx].items.size, item) else copy(pages = pages + HomePage(listOf(item)))
}

// widgets

fun HomeLayout.addPageWidget(page: Int, w: WidgetItem): HomeLayout {
    val ps = pages.toMutableList()
    while (ps.size <= page) ps += HomePage()
    ps[page] = ps[page].copy(widgets = ps[page].widgets + w)
    return copy(pages = ps)
}

fun HomeLayout.addSideWidget(w: WidgetItem) = copy(side = side + WidgetCard(w))

fun HomeLayout.removeWidget(widgetId: Int) = copy(
    pages = pages.map { p -> p.copy(widgets = p.widgets.filterNot { it.widgetId == widgetId }) },
    side = side.filterNot { it is WidgetCard && it.widget.widgetId == widgetId },
)

fun HomeLayout.updateWidget(widgetId: Int, f: (WidgetItem) -> WidgetItem) = copy(
    pages = pages.map { p -> p.copy(widgets = p.widgets.map { if (it.widgetId == widgetId) f(it) else it }) },
    side = side.map { if (it is WidgetCard && it.widget.widgetId == widgetId) WidgetCard(f(it.widget)) else it },
)

/** Move a widget up (-1) or down (+1) within its page or the side card. */
fun HomeLayout.moveWidget(widgetId: Int, delta: Int): HomeLayout {
    fun <T> List<T>.moved(i: Int): List<T> {
        val j = (i + delta).coerceIn(0, lastIndex)
        if (i < 0 || i == j) return this
        return toMutableList().apply { add(j, removeAt(i)) }
    }
    return copy(
        pages = pages.map { p -> p.copy(widgets = p.widgets.moved(p.widgets.indexOfFirst { it.widgetId == widgetId })) },
        side = side.moved(side.indexOfFirst { it is WidgetCard && it.widget.widgetId == widgetId }),
    )
}

fun HomeLayout.moveSideCard(key: String, delta: Int): HomeLayout {
    val i = side.indexOfFirst { it.key == key }
    if (i < 0) return this
    val j = (i + delta).coerceIn(0, side.lastIndex)
    return copy(side = side.toMutableList().apply { add(j, removeAt(i)) })
}

fun HomeLayout.setBuiltinCard(kind: String, shown: Boolean): HomeLayout = when {
    shown && side.none { it is BuiltinCard && it.kind == kind } -> copy(side = side + BuiltinCard(kind))
    !shown -> copy(side = side.filterNot { it is BuiltinCard && it.kind == kind })
    else -> this
}

/**
 * Fits the layout to the grid: widgets keep at least one icon row free, icon overflow flows
 * into the next page, extra dock items move to the last page, empty pages disappear (one
 * page always remains), duplicates are dropped.
 */
fun HomeLayout.normalized(rows: Int, cols: Int, dockCap: Int): HomeLayout {
    val seen = HashSet<String>()
    fun unique(item: HomeItem): HomeItem? = when (item) {
        is AppItem -> if (seen.add(item.key)) item else null
        is FolderItem -> {
            val apps = item.apps.filter { seen.add(it) }
            when (apps.size) { 0 -> null; 1 -> AppItem(apps[0]); else -> item.copy(apps = apps) }
        }
    }
    val newDock = dock.mapNotNull(::unique)
    val overflow = newDock.drop(dockCap)

    // Widgets: clamp heights; a page whose widgets need more than rows-1 rows spills widgets to a new page.
    val maxW = (rows - 1).coerceAtLeast(1)
    val src = ArrayList<HomePage>()
    for (p in pages) {
        var used = 0
        val keep = ArrayList<WidgetItem>()
        val spill = ArrayList<WidgetItem>()
        for (w in p.widgets) {
            val r = w.rows.coerceIn(1, maxW)
            if (used + r <= maxW) { keep += w.copy(rows = r); used += r } else spill += w.copy(rows = r)
        }
        src += HomePage(p.items.mapNotNull(::unique), keep, p.cells)
        var rest: List<WidgetItem> = spill
        while (rest.isNotEmpty()) {
            var u = 0
            val take = rest.takeWhile { u += it.rows; u <= maxW }.ifEmpty { listOf(rest.first()) }
            src += HomePage(emptyList(), take)
            rest = rest.drop(take.size)
        }
    }

    val out = ArrayList<HomePage>()
    var carry: List<HomeItem> = emptyList()
    for ((i, page) in src.withIndex()) {
        val cap = cols * (rows - page.widgetRows)
        var items = carry + page.items
        if (i == src.lastIndex) items = items + overflow
        carry = if (items.size > cap) items.drop(cap) else emptyList()
        val kept = items.take(cap)
        val ids = kept.mapTo(HashSet()) { it.id }
        out += page.copy(items = kept, cells = page.cells.filterKeys { it in ids })
    }
    if (src.isEmpty()) carry = overflow
    while (carry.isNotEmpty()) { out += HomePage(carry.take(rows * cols)); carry = carry.drop(rows * cols) }
    val pagesOut = out.filterNot { it.isEmpty() }.ifEmpty { listOf(HomePage()) }
    return copy(pages = pagesOut, dock = newDock.take(dockCap))
}

// ── storage: one JSON file, atomic writes ────────────────────────────────────

class LayoutStore(ctx: Context, private val scope: CoroutineScope, private val io: CoroutineDispatcher) {
    private val file = AtomicFile(File(ctx.filesDir, "home_layout_v2.json"))
    private val _state = MutableStateFlow(read())
    val state: StateFlow<HomeLayout> = _state

    private fun read(): HomeLayout = try {
        LumenJson.decodeFromString(HomeLayout.serializer(), file.readFully().decodeToString())
    } catch (e: Exception) {
        HomeLayout()
    }

    fun update(transform: (HomeLayout) -> HomeLayout) {
        val old = _state.value
        val new = transform(old)
        if (new != old) replace(new)
    }

    fun replace(layout: HomeLayout) {
        _state.value = layout
        val text = LumenJson.encodeToString(HomeLayout.serializer(), layout)
        scope.launch(io) {
            val out = file.startWrite()
            try {
                out.write(text.encodeToByteArray())
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
            }
        }
    }
}

// ── first run ────────────────────────────────────────────────────────────────

object Seeder {
    /** Dock: phone, messages, browser, camera. Page 1: the system's everyday apps. */
    fun seed(ctx: Context, apps: AppsSnapshot, rows: Int, cols: Int, dockCap: Int, keep: HomeLayout): HomeLayout {
        val pm = ctx.packageManager
        fun appFor(intent: Intent): AppInfo? {
            val pkg = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                ?: return null
            if (pkg == "android") return null // the chooser, not a real default
            return apps.list.firstOrNull { it.pkg == pkg && !it.isWork }
        }
        fun category(c: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, c)

        val dock = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        ).mapNotNull(::appFor).distinctBy { it.key }.take(dockCap)

        val page = listOf(
            Intent(Settings.ACTION_SETTINGS),
            category(Intent.CATEGORY_APP_GALLERY),
            category(Intent.CATEGORY_APP_CALENDAR),
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            category(Intent.CATEGORY_APP_CONTACTS),
            category(Intent.CATEGORY_APP_EMAIL),
            category(Intent.CATEGORY_APP_MAPS),
            category(Intent.CATEGORY_APP_MUSIC),
            category(Intent.CATEGORY_APP_CALCULATOR),
            category(Intent.CATEGORY_APP_MARKET),
        ).mapNotNull(::appFor).distinctBy { it.key }.filter { a -> dock.none { it.key == a.key } }.take(rows * cols)

        return keep.copy(
            pages = listOf(HomePage(page.map { AppItem(it.key) })),
            dock = dock.map { AppItem(it.key) },
            seeded = true,
        )
    }
}
