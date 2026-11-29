package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * v1.49.0 (A8): the edges the mutation tests found unchecked. PIT turned a `<` into `<=` in these places and every test
 * still passed, so a number right on a border could have changed its verdict unseen. Each test sits exactly on one border.
 */
class InsightBoundariesTest {
    // ------------------------------------------------------------------------------------------- training load

    private val today = LocalDate.parse("2026-06-30")

    /** No heart rate, so the load is simply minutes x 2. */
    private fun plain(daysAgo: Long, minutes: Int) = Activity(
        id = "p-$daysAgo-$minutes",
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = minutes * 60.0,
        distanceM = 0.0,
    )

    private fun withHr(avgHr: Int) = plain(0, 60).copy(avgHr = avgHr)

    @Test
    fun `each effort weight starts exactly at its share of the highest heart rate`() {
        fun weight(avg: Int) = TrainingLoadCalculator.activityLoad(withHr(avg), maxHr = 100) / 60.0
        assertEquals(1.0, weight(59))
        assertEquals(1.5, weight(60), "60% is the second band")
        assertEquals(1.5, weight(69))
        assertEquals(2.0, weight(70))
        assertEquals(3.0, weight(80))
        assertEquals(4.0, weight(90))
        assertEquals(2.0, TrainingLoadCalculator.activityLoad(withHr(60), maxHr = 0) / 60.0, "no highest heart rate: steady")
    }

    @Test
    fun `thirteen days of history is enough, twelve is not`() {
        assertNotNull(TrainingLoadCalculator.compute(listOf(plain(13, 30), plain(0, 30)), today))
        assertNull(TrainingLoadCalculator.compute(listOf(plain(12, 30), plain(0, 30)), today))
    }

    @Test
    fun `the week is the last seven days and the month the last twenty-eight`() {
        val load = assertNotNull(TrainingLoadCalculator.compute(listOf(plain(28, 10), plain(27, 10), plain(7, 10), plain(6, 10)), today))
        assertEquals(20.0, load.acute, "day 6 counts, day 7 belongs to the week before")
        assertEquals(15.0, load.chronicWeekly, "days 6, 7 and 27 count, day 28 is outside: 60 / 4")
        assertEquals(today.minusDays(6) to 20.0, load.weeks.last())
    }

    @Test
    fun `nothing in the last four weeks gives no verdict`() {
        assertNull(TrainingLoadCalculator.compute(listOf(plain(40, 60), plain(30, 60)), today))
        assertNull(TrainingLoadCalculator.compute(listOf(plain(20, 0), plain(0, 0)), today), "only zero-minute entries")
    }

    @Test
    fun `a ratio right on a border gets the calmer verdict`() {
        fun status(acuteMinutes: Int, earlierMinutes: Int) =
            assertNotNull(TrainingLoadCalculator.compute(listOf(plain(20, earlierMinutes), plain(0, acuteMinutes)), today)).let { it.ratio to it.status }
        // ratio = A / ((A + B) / 4), loads are minutes x 2
        assertEquals(0.8 to LoadStatus.STEADY, status(30, 120)) // 60 / 75
        assertEquals(1.3 to LoadStatus.STEADY, status(13, 27)) // 26 / 20
        assertEquals(1.5 to LoadStatus.HEAVY, status(15, 25)) // 30 / 20
    }

    // --------------------------------------------------------------------------------------------- sleep regularity

    private val zone = ZoneId.of("Europe/Brussels")

    private fun night(date: LocalDate, asleep: LocalTime, hours: Long, extraSeconds: Long = 0): SleepSummary {
        val startDay = if (asleep.isAfter(LocalTime.NOON)) date.minusDays(1) else date
        val start = startDay.atTime(asleep).atZone(zone).toInstant()
        val end = start.plusSeconds(hours * 3600 + extraSeconds)
        return SleepSummary(date, durationS = (end.epochSecond - start.epochSecond).toInt(), start = start, end = end)
    }

    private fun nights(count: Int, pick: (Int) -> SleepSummary?): List<SleepSummary> = (0 until count).mapNotNull(pick)

    private fun day(i: Int, count: Int) = today.minusDays((count - 1 - i).toLong())

    @Test
    fun `five pairs of days are enough, four are not`() {
        val six = nights(6) { i -> night(day(i, 6), LocalTime.of(23, 0), 8) }
        assertEquals(5, assertNotNull(SleepRegularityCalculator.compute(six, today, zone)).pairs)
        assertNull(SleepRegularityCalculator.compute(six.drop(1), today, zone))
    }

    @Test
    fun `a night of no length is ignored and one of exactly sixteen hours counts`() {
        val zero = nights(6) { i -> night(day(i, 6), LocalTime.of(23, 0), if (i == 0) 0 else 8) }
        assertNull(SleepRegularityCalculator.compute(zero, today, zone), "the zero night leaves four pairs")
        val long = nights(6) { i -> night(day(i, 6), LocalTime.of(20, 0), if (i == 0) 16 else 8) }
        assertEquals(5, assertNotNull(SleepRegularityCalculator.compute(long, today, zone)).pairs)
        val tooLong = nights(6) { i -> night(day(i, 6), LocalTime.of(20, 0), if (i == 0) 16 else 8, extraSeconds = if (i == 0) 1 else 0) }
        assertNull(SleepRegularityCalculator.compute(tooLong, today, zone))
    }

    @Test
    fun `an index of exactly 80 is regular and of exactly 60 mixed`() {
        // each pair differs by the shift at both ends: 2 x 72 minutes gives 200 x 1296/1440 - 100 = 80
        fun shifted(minutes: Long) = nights(14) { i ->
            night(day(i, 14), if (i % 2 == 0) LocalTime.of(23, 0) else LocalTime.of(23, 0).plusMinutes(minutes), 8)
        }
        val eighty = assertNotNull(SleepRegularityCalculator.compute(shifted(72), today, zone))
        assertEquals(80, eighty.index)
        assertEquals(SleepRegularityLevel.REGULAR, eighty.level)
        val sixty = assertNotNull(SleepRegularityCalculator.compute(shifted(144), today, zone))
        assertEquals(60, sixty.index)
        assertEquals(SleepRegularityLevel.MIXED, sixty.level)
    }
}
