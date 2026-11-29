package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.46.0 (D3): the Sleep Regularity Index from the nights that know when they began and ended. */
class SleepRegularityTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val today = LocalDate.parse("2026-06-30")

    /** A night that ends on [date], from [asleep] the evening (or night) before to [up] that morning, local time. */
    private fun night(date: LocalDate, asleep: LocalTime, up: LocalTime): SleepSummary {
        val startDay = if (asleep.isAfter(LocalTime.NOON)) date.minusDays(1) else date
        val start = startDay.atTime(asleep).atZone(zone).toInstant()
        val end = date.atTime(up).atZone(zone).toInstant()
        return SleepSummary(date, durationS = (end.epochSecond - start.epochSecond).toInt(), start = start, end = end)
    }

    private fun every(days: Int, pick: (Int) -> Pair<LocalTime, LocalTime>): List<SleepSummary> = (0 until days).map { i ->
        val (asleep, up) = pick(i)
        night(today.minusDays((days - 1 - i).toLong()), asleep, up)
    }

    private val t2300 = LocalTime.of(23, 0)
    private val t0700 = LocalTime.of(7, 0)

    @Test
    fun `the same times every day is 100 and regular`() {
        val r = SleepRegularityCalculator.compute(every(14) { t2300 to t0700 }, today, zone)!!
        assertEquals(100, r.index)
        assertEquals(13, r.pairs)
        assertEquals(SleepRegularityLevel.REGULAR, r.level)
        assertEquals(t2300, r.bedtime)
        assertEquals(t0700, r.wake)
    }

    @Test
    fun `two hours later every other night is mixed, and the number is the formula's`() {
        // per pair the state differs from 23:00 to 01:00 and from 07:00 to 09:00: 240 of 1440 minutes
        val r = SleepRegularityCalculator.compute(
            every(14) { i -> if (i % 2 == 0) t2300 to t0700 else LocalTime.of(1, 0) to LocalTime.of(9, 0) },
            today,
            zone,
        )!!
        assertEquals(67, r.index) // 200 x 1200/1440 - 100 = 66.67
        assertEquals(SleepRegularityLevel.MIXED, r.level)
    }

    @Test
    fun `night and day swapping is irregular and can go below zero`() {
        // 20:00 to 04:00 against 04:00 to 12:00: the same state only from 12:00 to 20:00, a third of the day
        val r = SleepRegularityCalculator.compute(
            every(10) { i -> if (i % 2 == 0) LocalTime.of(20, 0) to LocalTime.of(4, 0) else LocalTime.of(4, 0) to LocalTime.of(11, 59) },
            today,
            zone,
        )!!
        assertTrue(r.index < 0, "got ${r.index}")
        assertEquals(SleepRegularityLevel.IRREGULAR, r.level)
    }

    @Test
    fun `too few pairs, nights without times, gaps and impossible nights give nothing`() {
        assertNull(SleepRegularityCalculator.compute(every(5) { t2300 to t0700 }, today, zone), "4 pairs")
        // every other day missing: no pair of consecutive days at all
        val gappy = every(14) { t2300 to t0700 }.filterIndexed { i, _ -> i % 2 == 0 }
        assertNull(SleepRegularityCalculator.compute(gappy, today, zone))
        // nights from before v1.46.0 have no times
        val untimed = every(14) { t2300 to t0700 }.map { it.copy(start = null, end = null) }
        assertNull(SleepRegularityCalculator.compute(untimed, today, zone))
        // a 20-hour "night" and an end before the start are recording errors
        val broken = every(14) { t2300 to t0700 }.mapIndexed { i, n ->
            when {
                i % 2 == 0 -> n.copy(start = n.end!!.minusSeconds(20 * 3600L))
                else -> n.copy(start = n.end!!.plusSeconds(60))
            }
        }
        assertNull(SleepRegularityCalculator.compute(broken, today, zone))
        // nights older than two weeks do not count
        val old = every(30) { t2300 to t0700 }.take(16)
        assertNull(SleepRegularityCalculator.compute(old, today, zone))
    }

    @Test
    fun `the typical time goes round midnight`() {
        val moments = listOf(
            LocalDate.parse("2026-06-01").atTime(23, 30).atZone(zone).toInstant(),
            LocalDate.parse("2026-06-03").atTime(0, 30).atZone(zone).toInstant(),
        )
        assertEquals(LocalTime.MIDNIGHT, SleepRegularityCalculator.typicalTime(moments, zone))
        assertEquals(LocalTime.of(22, 45), SleepRegularityCalculator.typicalTime(listOf(Instant.parse("2026-06-01T20:45:00Z")), zone))
    }

    @Test
    fun `the change to winter time does not make a steady sleeper irregular`() {
        val autumn = LocalDate.parse("2026-11-02") // the clocks went back on 25 October
        val r = SleepRegularityCalculator.compute(
            (0 until 14).map { i -> night(autumn.minusDays((13 - i).toLong()), t2300, t0700) },
            autumn,
            zone,
        )!!
        assertTrue(r.index >= 99, "got ${r.index}")
        assertEquals(t2300, r.bedtime)
    }

    @Test
    fun `the consistency card gets the regularity only with a zone`() {
        val nights = every(14) { t2300 to t0700 }
        assertNull(SleepConsistencyCalculator.compute(nights, today)!!.regularity)
        assertEquals(100, SleepConsistencyCalculator.compute(nights, today, zone)!!.regularity!!.index)
    }
}
