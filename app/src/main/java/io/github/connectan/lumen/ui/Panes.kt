package io.github.connectan.lumen.ui

import io.github.connectan.lumen.data.HomePage
import io.github.connectan.lumen.data.WidgetItem
import io.github.connectan.lumen.data.grid

/**
 * What one screenful column of Home shows: a whole page, or in a short window (landscape, or a
 * window half the screen) half of one. [rows] high; [widgets] on top, then [count] icon slots of
 * page [page] starting at [start].
 */
class Pane(val page: Int, val widgets: List<WidgetItem>, val rows: Int, val start: Int, val count: Int) {
    val widgetRows: Int get() = widgets.sumOf { minOf(it.rows, rows) }
}

/**
 * Cuts the saved (portrait) pages into panes. The layout itself is not changed. With [compact], a
 * page whose second half would be empty takes only one pane, so what follows moves up beside it.
 */
fun panesOf(
    pages: List<HomePage>, cols: Int, rows: Int, halves: Boolean, compact: Boolean = false, free: Boolean = false,
): List<Pane> = pages.flatMapIndexed { page, p ->
    if (!halves) return@flatMapIndexed listOf(Pane(page, p.widgets, rows, 0, cols * (rows - p.widgetRows)))
    val half = (rows + 1) / 2
    // A widget is never cut: one that does not fit under the last moves to the next pane.
    val groups = mutableListOf(mutableListOf<WidgetItem>())
    var used = 0
    p.widgets.forEach { w ->
        val h = minOf(w.rows, half)
        if (used + h > half) { groups.add(mutableListOf()); used = 0 }
        groups.last().add(w)
        used += h
    }
    while (groups.size < 2) groups.add(mutableListOf())
    var slot = 0
    val panes = groups.map { widgets ->
        val free = cols * (half - widgets.sumOf { minOf(it.rows, half) })
        Pane(page, widgets, half, slot, free).also { slot += free }
    }
    // Under free placement an icon can sit far down the page with nothing before it.
    val filled = if (free) p.grid(rows, cols).size else p.items.size
    if (!compact) panes else panes.filterIndexed { i, pane -> i == 0 || pane.widgets.isNotEmpty() || filled > pane.start }
}
