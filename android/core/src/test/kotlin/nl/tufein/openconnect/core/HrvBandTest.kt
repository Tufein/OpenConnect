package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.21.0 (D2): heart-rate variability against your own normal band. */
class HrvBandTest {
    private val today = LocalDate.parse("2026-06-30")

    /** A value per day for the [count] days ending [endOffset] days before today, alternating around [base] by [wobble]. */
    private fun series(count: Int, endOffset: Int, base: Int, wobble: Int = 0) = (0 until count).map {
        val date = today.minusDays((endOffset + count - 1 - it).toLong())
        DailySummary(date, hrvMs = base + if (it % 2 == 0) wobble else -wobble)
    }

    private val baseline = series(28, 14, base = 60, wobble = 5)

    @Test
    fun `the band is the mean of the 28 nights before the shown ones, one standard deviation either side`() {
        val band = assertNotNull(HrvBandCalculator.compute(baseline + series(14, 0, 60), today))
        assertEquals(60.0, band.normal, 1e-9)
        assertEquals(55.0, band.low, 1e-9)
        assertEquals(65.0, band.high, 1e-9)
    }

    @Test
    fun `each shown night is below, in or above the band`() {
        val shown = listOf(50, 55, 60, 65, 70).mapIndexed { i, v -> DailySummary(today.minusDays((4 - i).toLong()), hrvMs = v) }
        val band = assertNotNull(HrvBandCalculator.compute(baseline + shown, today))
        assertEquals(
            listOf(HrvPosition.BELOW, HrvPosition.IN, HrvPosition.IN, HrvPosition.IN, HrvPosition.ABOVE),
            band.nights.map { it.position },
            "the limits themselves count as in",
        )
        assertEquals(listOf(50, 55, 60, 65, 70), band.nights.map { it.ms })
        assertEquals(today.minusDays(4), band.nights.first().date, "oldest first")
    }

    @Test
    fun `a bad week cannot pull its own band down`() {
        val band = assertNotNull(HrvBandCalculator.compute(baseline + series(14, 0, 30), today))
        assertEquals(60.0, band.normal, 1e-9)
        assertTrue(band.nights.all { it.position == HrvPosition.BELOW })
    }

    @Test
    fun `a very steady sleeper still gets a band of 5 percent either way`() {
        val band = assertNotNull(HrvBandCalculator.compute(series(28, 14, 60) + series(14, 0, 60), today))
        assertEquals(57.0, band.low, 1e-9)
        assertEquals(63.0, band.high, 1e-9)
    }

    @Test
    fun `too little baseline or too few shown nights gives no band`() {
        assertNull(HrvBandCalculator.compute(series(13, 14, 60) + series(14, 0, 60), today), "13 baseline nights")
        assertNotNull(HrvBandCalculator.compute(series(14, 14, 60) + series(3, 0, 60), today), "14 and 3 is enough")
        assertNull(HrvBandCalculator.compute(baseline + series(2, 0, 60), today), "2 shown nights")
        assertNull(HrvBandCalculator.compute(emptyList(), today))
    }

    @Test
    fun `nights without a value and values of zero are skipped`() {
        val shown = series(14, 0, 60).mapIndexed { i, d -> if (i % 2 == 0) d.copy(hrvMs = null) else if (i == 1) d.copy(hrvMs = 0) else d }
        val band = assertNotNull(HrvBandCalculator.compute(baseline + shown, today))
        assertTrue(band.nights.all { it.ms > 0 })
        assertEquals(6, band.nights.size)
    }

    @Test
    fun `days outside the window are ignored`() {
        val old = series(10, 60, 20) // two months ago
        val band = assertNotNull(HrvBandCalculator.compute(old + baseline + series(14, 0, 60), today))
        assertEquals(60.0, band.normal, 1e-9)
    }
}
