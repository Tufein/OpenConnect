package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.20.0 (C4): training paces from a VO2max. */
class DanielsPacesTest {
    @Test
    fun `speed is the inverse of the oxygen cost`() {
        for (oxygen in listOf(20.0, 35.0, 44.0, 50.0, 60.0)) {
            assertEquals(oxygen, Vo2Max.oxygenCost(DanielsPaces.speedFor(oxygen)), 1e-9)
        }
    }

    @Test
    fun `a VO2max of 50 gives the threshold pace of the Daniels table, about 4 15 a kilometre`() {
        assertEquals(255.0, assertNotNullValue(DanielsPaces.thresholdPace(50.0)), 3.0)
    }

    @Test
    fun `the five paces run from easy to repetition, each faster than the one before`() {
        val paces = DanielsPaces.paces(50.0)
        assertEquals(PaceKind.entries.toList(), paces.map { it.kind })
        for ((slower, faster) in paces.zipWithNext()) assertTrue(faster.slowest < slower.slowest && faster.fastest < slower.fastest, "${faster.kind} is faster than ${slower.kind}")
        for (p in paces) assertTrue(p.fastest <= p.slowest, "${p.kind}: the quick end is quicker")
    }

    @Test
    fun `a fitter runner gets faster paces on every row`() {
        val fit = DanielsPaces.paces(60.0)
        val average = DanielsPaces.paces(45.0)
        for ((a, b) in fit.zip(average)) assertTrue(a.fastest < b.fastest && a.slowest < b.slowest, "${a.kind}")
    }

    @Test
    fun `an impossible VO2max gives nothing`() {
        assertTrue(DanielsPaces.paces(10.0).isEmpty())
        assertTrue(DanielsPaces.paces(120.0).isEmpty())
        assertEquals(null, DanielsPaces.thresholdPace(0.0))
    }

    private fun assertNotNullValue(v: Double?): Double = v ?: error("expected a pace")
}
