package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.37.0 (C9): race day, the pace band, the taper the plan keeps free, and how the race went. */
class RaceDayTest {
    private val raceDay = LocalDate.parse("2026-12-06")
    private val tenK = RaceGoal(raceDay, RaceDistance.K10, 50 * 60)

    private fun run(id: String, day: String, km: Double, seconds: Double, sport: Sport = Sport.RUNNING) = Activity(
        id = id,
        sport = sport,
        startTime = Instant.parse("${day}T09:00:00Z"),
        durationS = seconds,
        distanceM = km * 1000,
    )

    @Test
    fun theRaceWeekIsTheSevenDaysBeforeTheRaceAndRaceDayItself() {
        assertNull(RaceDay.week(tenK, raceDay.minusDays(8)), "eight days before: not yet")
        assertEquals(7, assertNotNull(RaceDay.week(tenK, raceDay.minusDays(7))).daysToGo)
        assertEquals(1, assertNotNull(RaceDay.week(tenK, raceDay.minusDays(1))).daysToGo)
        assertEquals(0, assertNotNull(RaceDay.week(tenK, raceDay)).daysToGo)
        assertNull(RaceDay.week(tenK, raceDay.plusDays(1)), "the day after is for the result")
        assertNull(RaceDay.week(null, raceDay))
    }

    @Test
    fun thePaceBandSpreadsTheTargetEvenlyWithAMarkEveryKilometreUpToTen() {
        val week = assertNotNull(RaceDay.week(tenK, raceDay.minusDays(3)))
        assertEquals((1..10).map { it.toDouble() }, week.band.map { it.km })
        assertEquals(300, week.band.first().seconds, "50 minutes over 10 km is 5:00 a kilometre")
        assertEquals(3000, week.band.last().seconds)
        assertEquals(PaceMark(5.0, 1500), week.halfway)

        val fiveK = RaceDay.band(RaceGoal(raceDay, RaceDistance.K5, 25 * 60 + 7))
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0), fiveK.map { it.km })
        assertEquals(listOf(301, 603, 904, 1206, 1507), fiveK.map { it.seconds }, "rounded to the second, the finish is the target")
    }

    @Test
    fun aHalfOrAWholeMarathonGetsAMarkEveryFiveKilometresAndTheFinish() {
        val half = RaceDay.band(RaceGoal(raceDay, RaceDistance.HALF, 2 * 3600))
        assertEquals(listOf(5.0, 10.0, 15.0, 20.0, RaceDistance.HALF.km), half.map { it.km })
        assertEquals(7200, half.last().seconds)
        assertEquals(1706, half.first().seconds, "5 km of 21.0975 km in two hours")

        val marathon = RaceDay.band(RaceGoal(raceDay, RaceDistance.MARATHON, 4 * 3600))
        assertEquals(listOf(5.0, 10.0, 15.0, 20.0, 25.0, 30.0, 35.0, 40.0, RaceDistance.MARATHON.km), marathon.map { it.km })
        assertEquals(14_400, marathon.last().seconds)
    }

    @Test
    fun theTaperIsCountedBackFromRaceDayAndTheWeekAfterIsKeptFreeToo() {
        assertEquals(LocalDate.parse("2026-11-30")..LocalDate.parse("2026-12-13"), RaceDay.protectedDays(tenK), "one week of taper for 10 km")
        assertEquals(
            LocalDate.parse("2026-11-23")..LocalDate.parse("2026-12-13"),
            RaceDay.protectedDays(tenK.copy(distance = RaceDistance.HALF)),
            "two weeks for a half marathon",
        )
        assertEquals(
            LocalDate.parse("2026-11-16")..LocalDate.parse("2026-12-13"),
            RaceDay.protectedDays(tenK.copy(distance = RaceDistance.MARATHON)),
            "three weeks for a marathon",
        )
        assertNull(RaceDay.protectedDays(null))
    }

    @Test
    fun theRaceIsTheRunOnRaceDayClosestToTheDistanceAndItsTimeIsComparedAsRecorded() {
        val runs = listOf(
            run("warm-up", "2026-12-06", 2.0, 720.0),
            run("race", "2026-12-06", 10.12, 49 * 60 + 12.6),
            run("the day before", "2026-12-05", 10.0, 2900.0),
            run("bike", "2026-12-06", 10.0, 1500.0, Sport.CYCLING),
        )
        val result = assertNotNull(RaceDay.result(tenK, runs, raceDay.plusDays(2)))
        assertEquals("race", result.run?.id)
        assertEquals(49 * 60 + 12, result.seconds)
        assertEquals(-48, result.diffSeconds, "48 seconds faster than the target")

        val slower = assertNotNull(RaceDay.result(tenK, listOf(run("race", "2026-12-06", 9.6, 3100.0)), raceDay))
        assertEquals(100, slower.diffSeconds, "9.6 km is within 95% of the distance")
    }

    @Test
    fun withoutARunTheResultSaysSoFromTheDayAfterAndAWeekLaterItIsGone() {
        val short = listOf(run("too short", "2026-12-06", 9.4, 2800.0))
        assertNull(RaceDay.result(tenK, short, raceDay), "on race day itself the race week card stays until the run is there")
        val none = assertNotNull(RaceDay.result(tenK, short, raceDay.plusDays(1)))
        assertNull(none.run)
        assertNull(none.diffSeconds)
        assertNotNull(RaceDay.result(tenK, short, raceDay.plusDays(7)))
        assertNull(RaceDay.result(tenK, short, raceDay.plusDays(8)))
        assertNull(RaceDay.result(tenK, short, raceDay.minusDays(1)))
        assertNull(RaceDay.result(null, short, raceDay))
    }
}
