// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/**
 * v1.27.0 (G7): the Retro style draws the heatmap as chunky blocks. [HeatGrid.coarsen] makes the blocks: every factor-by-factor
 * group of squares becomes one block, and the busiest square in the group sets how hot the block is.
 */
class HeatCoarsenTest {
    private fun grid(cols: Int, rows: Int, vararg cells: Triple<Int, Int, Int>, routes: Int = 3) =
        HeatGrid(cols, rows, cells.map { HeatCell(it.first, it.second, it.third) }, cells.maxOfOrNull { it.third } ?: 0, routes)

    @Test
    fun `a factor of one changes nothing`() {
        val g = grid(4, 4, Triple(0, 0, 2), Triple(3, 3, 5))
        assertSame(g, g.coarsen(1))
    }

    @Test
    fun `squares in the same block merge and the busiest one counts`() {
        val g = grid(4, 4, Triple(0, 0, 2), Triple(1, 0, 7), Triple(1, 1, 3), Triple(2, 2, 4))
        val c = g.coarsen(2)
        assertEquals(2, c.cols)
        assertEquals(2, c.rows)
        assertEquals(setOf(HeatCell(0, 0, 7), HeatCell(1, 1, 4)), c.cells.toSet())
    }

    @Test
    fun `an odd size rounds up so the last squares keep a block`() {
        val g = grid(5, 3, Triple(4, 2, 1))
        val c = g.coarsen(2)
        assertEquals(3, c.cols)
        assertEquals(2, c.rows)
        assertEquals(listOf(HeatCell(2, 1, 1)), c.cells)
    }

    @Test
    fun `the busiest count and the number of routes survive`() {
        val g = grid(8, 8, Triple(0, 0, 9), Triple(7, 7, 2), routes = 11)
        val c = g.coarsen(4)
        assertEquals(9, c.maxCount)
        assertEquals(11, c.routes)
        assertEquals(4, c.level(9), "the hottest block is still the top level")
    }

    @Test
    fun `no squares give no blocks`() {
        val c = HeatGrid(6, 6, emptyList(), 0, 0).coarsen(3)
        assertEquals(2, c.cols)
        assertEquals(emptyList(), c.cells)
        assertEquals(0, c.maxCount)
    }

    @Test
    fun `every block is inside the new grid`() {
        val cells = (0 until 48).flatMap { x -> (0 until 48).map { y -> Triple(x, y, 1 + (x * y) % 7) } }
        val c = grid(48, 48, *cells.toTypedArray()).coarsen(3)
        assertEquals(16, c.cols)
        assertEquals(256, c.cells.size)
        assertEquals(true, c.cells.all { it.x in 0 until c.cols && it.y in 0 until c.rows })
        assertEquals(c.cells.size, c.cells.map { it.x to it.y }.toSet().size, "one block per place")
    }

    @Test
    fun `a factor below one is refused`() {
        assertFailsWith<IllegalArgumentException> { grid(2, 2).coarsen(0) }
        assertFailsWith<IllegalArgumentException> { grid(2, 2).coarsen(-2) }
    }
}
