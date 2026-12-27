package io.github.connectan.lumen.ui

import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.HomePage
import io.github.connectan.lumen.data.grid
import io.github.connectan.lumen.data.merge
import io.github.connectan.lumen.data.placeAt
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.data.removeKey
import io.github.connectan.lumen.data.tidied
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreePlaceTest {
    private val a = AppItem("a")
    private val b = AppItem("b")
    private val c = AppItem("c")

    private fun home(vararg at: Pair<AppItem, Int>) =
        HomeLayout(pages = listOf(HomePage(at.map { it.first }, cells = at.associate { it.first.id to it.second })))

    @Test
    fun gapsStayAndANewIconTakesTheFirstOne() {
        assertEquals(listOf(a, b, null, null, null, c), HomePage(listOf(a, c, b), cells = mapOf("a" to 0, "c" to 5)).grid(5, 4))
    }

    @Test
    fun removingOneLeavesTheOthersInTheirCells() {
        val after = home(a to 0, b to 6, c to 9).removeKey("a").normalized(5, 4, 5)
        assertEquals(mapOf("b" to 6, "c" to 9), after.pages[0].cells)
    }

    @Test
    fun droppingOnATakenCellSwapsWithWhereItCameFrom() {
        val l = home(a to 2, b to 7)
        val moved = l.removeKey("a").placeAt(0, 7, a, 2, 5, 4).pages[0]
        assertEquals(mapOf("a" to 7, "b" to 2), moved.cells)
        assertEquals(listOf(b, a), moved.items)
    }

    @Test
    fun aFolderStandsWhereItsTargetStood() {
        val folder = home(a to 11).merge("a", b, "F", "f1")
        assertEquals(11, folder.pages[0].cells["f1"])
        assertEquals(11, folder.removeKey("b").pages[0].cells["a"])
    }

    @Test
    fun tidyingClosesTheGapsInScreenOrder() {
        val tidy = home(a to 17, b to 3, c to 1).tidied(5, 4).pages[0]
        assertEquals(listOf("c", "b", "a"), tidy.items.map { it.id })
        assertTrue(tidy.cells.isEmpty())
    }

    @Test
    fun aSidewaysPaneShowsAnIconFarDownThePageWithoutAnEmptyHalfBeforeIt() {
        val pages = home(a to 19).pages
        val shown = panesOf(pages, 4, 5, halves = true, compact = true, free = true)
        assertEquals(1, shown.size)
        assertTrue(shown.single().start > 0)
        assertEquals(1, panesOf(pages, 4, 5, halves = true, compact = true).size)
    }

    @Test
    fun onlyRepeatedJoltsAreAShake() {
        val s = ShakeCounter()
        assertTrue(!s.add(2.5f, 1000) && !s.add(1.0f, 1200) && !s.add(2.5f, 1300))
        assertTrue(s.add(2.5f, 1500))
        val walk = ShakeCounter()
        assertTrue((0..20).none { walk.add(1.6f, 1000L + it * 300) })
    }
}
