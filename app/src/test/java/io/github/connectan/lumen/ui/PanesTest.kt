package io.github.connectan.lumen.ui

import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.HomePage
import io.github.connectan.lumen.data.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PanesTest {
    @Test fun fullWindowShowsOnePanePerPage() {
        val p = panesOf(listOf(HomePage(), HomePage()), cols = 5, rows = 6, halves = false)
        assertEquals(listOf(0, 1), p.map { it.page })
        assertEquals(30, p[0].count)
    }

    @Test fun halvesSplitTheSlotsWithoutGapsOrOverlap() {
        val p = panesOf(listOf(HomePage()), cols = 5, rows = 6, halves = true)
        assertEquals(listOf(0, 15), p.map { it.start })
        assertEquals(listOf(15, 15), p.map { it.count })
    }

    @Test fun oddRowCountStillHoldsEveryIcon() {
        val p = panesOf(listOf(HomePage()), cols = 4, rows = 5, halves = true)
        assertEquals(24, p.sumOf { it.count })
    }

    @Test fun widgetsAreNeverCut() {
        val w = { id: Int -> WidgetItem(widgetId = id, provider = "p", rows = 2) }
        val p = panesOf(listOf(HomePage(widgets = listOf(w(1), w(2)))), cols = 5, rows = 6, halves = true)
        assertEquals(listOf(1, 1), p.map { it.widgets.size })
        assertEquals(10, p.sumOf { it.count })
    }

    @Test fun emptySecondHalfIsClosedUpWhenCompact() {
        val app = { i: Int -> AppItem("a$i") }
        val half = HomePage(items = List(15, app))
        val more = HomePage(items = List(16, app))
        val p = panesOf(listOf(half, more), cols = 5, rows = 6, halves = true, compact = true)
        assertEquals(listOf(0, 1, 1), p.map { it.page })
    }
}
