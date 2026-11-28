package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.21.0 (D6): breathing and blood oxygen as a trend with a "no measurement" rule. */
class BreathingTest {
    private val today = LocalDate.parse("2026-06-30")

    /** One day per entry for [count] days ending [endOffset] days before today. */
    private fun days(count: Int, endOffset: Int, make: (Int) -> DailySummary): List<DailySummary> =
        (0 until count).map { i -> make(i).copy(date = today.minusDays((endOffset + count - 1 - i).toLong())) }

    private fun resp(count: Int, endOffset: Int, value: Double) = days(count, endOffset) { DailySummary(today, respirationAvg = value) }
    private fun spo2(count: Int, endOffset: Int, avg: Int, min: Int? = null) = days(count, endOffset) { DailySummary(today, spo2Avg = avg, spo2Min = min) }

    @Test
    fun `breathing compares the last week with the four weeks before`() {
        val b = assertNotNull(BreathingCalculator.compute(resp(28, 7, 14.0) + resp(7, 0, 15.5), today))
        val r = assertNotNull(b.respiration)
        assertEquals(15.5, r.recent, 1e-9)
        assertEquals(14.0, r.normal, 1e-9)
        assertEquals(1.5, r.change, 1e-9)
        assertEquals(SignalDirection.HIGHER, r.direction)
        assertEquals(7, r.days)
    }

    @Test
    fun `a step of one counts either way and less is stable`() {
        fun dir(recent: Double) = assertNotNull(BreathingCalculator.compute(resp(28, 7, 14.0) + resp(7, 0, recent), today)?.respiration).direction
        assertEquals(SignalDirection.HIGHER, dir(15.0))
        assertEquals(SignalDirection.STABLE, dir(14.9))
        assertEquals(SignalDirection.STABLE, dir(13.1))
        assertEquals(SignalDirection.LOWER, dir(13.0))
    }

    @Test
    fun `too few readings means no trend rather than a line through two points`() {
        assertNull(BreathingCalculator.compute(resp(28, 7, 14.0) + resp(3, 0, 20.0), today), "3 recent readings")
        assertNull(BreathingCalculator.compute(resp(9, 7, 14.0) + resp(7, 0, 20.0), today), "9 normal readings")
        assertNotNull(BreathingCalculator.compute(resp(10, 7, 14.0) + resp(4, 0, 20.0), today), "10 and 4 is enough")
        assertNull(BreathingCalculator.compute(emptyList(), today))
    }

    @Test
    fun `oxygen is a trend of its own and the lowest reading of the week is noted`() {
        val normal = spo2(28, 7, 96)
        val week = spo2(7, 0, 95, min = 91).mapIndexed { i, d -> if (i == 3) d.copy(spo2Min = 86) else d }
        val b = assertNotNull(BreathingCalculator.compute(normal + week, today))
        val s = assertNotNull(b.spo2)
        assertEquals(SignalDirection.LOWER, s.direction)
        assertEquals(-1.0, s.change, 1e-9)
        assertEquals(86, b.lowestSpo2)
        assertEquals(1, b.lowDays)
        assertNull(b.respiration, "no breathing readings at all")
    }

    @Test
    fun `values no body can have are sensor errors and are left out`() {
        val bad = spo2(28, 7, 96) + days(7, 0) { DailySummary(today, spo2Avg = 0, spo2Min = 0, respirationAvg = 90.0) }
        val b = BreathingCalculator.compute(bad, today)
        assertNull(b, "a week of zeros and nonsense is no measurement")
        val mixed = spo2(28, 7, 96) + spo2(5, 2, 97) + days(2, 0) { DailySummary(today, spo2Avg = 0, spo2Min = 0) }
        val ok = assertNotNull(BreathingCalculator.compute(mixed, today))
        assertEquals(5, assertNotNull(ok.spo2).days)
        assertNull(ok.lowestSpo2)
    }

    @Test
    fun `a lowest reading alone is still reported when the trend has too little data`() {
        val b = assertNotNull(BreathingCalculator.compute(spo2(3, 0, 95, min = 92), today))
        assertNull(b.spo2)
        assertEquals(92, b.lowestSpo2)
        assertEquals(0, b.lowDays)
    }

    @Test
    fun `days older than a week do not count towards the lowest reading`() {
        val old = days(1, 10) { DailySummary(today, spo2Avg = 95, spo2Min = 70) }
        assertNull(BreathingCalculator.compute(old, today))
    }
}
