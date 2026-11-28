package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.20.0 (C3): a threshold heart rate from your own hardest 20 minutes, as a proposal. */
class ThresholdEstimateTest {
    private val today = LocalDate.parse("2026-06-28")

    /** A run from (heart rate, seconds) pieces, one sample a second. */
    private fun run(id: String, iso: String, vararg pieces: Pair<Int?, Int>, sport: Sport = Sport.RUNNING): Activity {
        val start = Instant.parse(iso)
        val track = ArrayList<TrackPoint>()
        var s = 0
        for ((hr, seconds) in pieces) repeat(seconds) {
            track += TrackPoint(time = start.plusSeconds(s.toLong()), hr = hr)
            s++
        }
        return Activity(id = id, sport = sport, startTime = start, durationS = s.toDouble(), track = track)
    }

    @Test
    fun `the best 20 minutes is found wherever they are in the run`() {
        val track = run("a", "2026-06-20T07:00:00Z", 140 to 600, 175 to 1200, 150 to 600).track
        assertEquals(175.0, assertNotNull(ThresholdCalculator.bestAverageHr(track)), 0.01)
    }

    @Test
    fun `an effort of 20 minutes that is not one block still counts as an average`() {
        val track = run("a", "2026-06-20T07:00:00Z", 140 to 300, 180 to 600, 160 to 600, 140 to 300).track
        // The best window starts where the 180 starts: 600 s at 180 and 600 s at 160 make 170 on average.
        assertEquals(170.0, assertNotNull(ThresholdCalculator.bestAverageHr(track)), 0.01)
    }

    @Test
    fun `a run shorter than the window, or with too little heart rate, has no best`() {
        assertNull(ThresholdCalculator.bestAverageHr(run("a", "2026-06-20T07:00:00Z", 170 to 900).track))
        assertNull(ThresholdCalculator.bestAverageHr(run("a", "2026-06-20T07:00:00Z", null to 1800).track))
        assertNull(ThresholdCalculator.bestAverageHr(run("a", "2026-06-20T07:00:00Z", 170 to 300, null to 600, 170 to 300, null to 600).track), "half of every window has no heart rate")
        assertNull(ThresholdCalculator.bestAverageHr(emptyList()))
    }

    @Test
    fun `the threshold is 95 percent of the best 20 minutes`() {
        val activities = listOf(run("hard", "2026-06-20T07:00:00Z", 140 to 300, 178 to 1200, 150 to 300))
        val e = assertNotNull(ThresholdCalculator.estimate(activities, maxHr = 190, today))
        assertEquals(178, e.bestHr)
        assertEquals(169, e.lthr)
        assertEquals("hard", e.activityId)
        assertEquals(LocalDate.parse("2026-06-20"), e.date)
        assertTrue(e.hard, "178 of 190 is 94 percent")
    }

    @Test
    fun `an easy month only gives a floor and says so`() {
        val activities = listOf(run("easy", "2026-06-20T07:00:00Z", 145 to 2400))
        val e = assertNotNull(ThresholdCalculator.estimate(activities, maxHr = 190, today))
        assertEquals(138, e.lthr)
        assertTrue(!e.hard, "145 of 190 is 76 percent: not a hard effort")
    }

    @Test
    fun `the hardest of several runs wins, and old runs and other sports are left out`() {
        val activities = listOf(
            run("mid", "2026-06-10T07:00:00Z", 165 to 1500),
            run("best", "2026-06-15T07:00:00Z", 172 to 1500),
            run("old", "2026-02-01T07:00:00Z", 185 to 1500),
            run("ride", "2026-06-12T07:00:00Z", 190 to 1500, sport = Sport.CYCLING),
        )
        assertEquals("best", assertNotNull(ThresholdCalculator.estimate(activities, 190, today)).activityId)
    }

    @Test
    fun `without a maximum or a long enough run there is no estimate`() {
        assertNull(ThresholdCalculator.estimate(listOf(run("a", "2026-06-20T07:00:00Z", 170 to 1500)), maxHr = 0, today))
        assertNull(ThresholdCalculator.estimate(listOf(run("a", "2026-06-20T07:00:00Z", 170 to 600)), maxHr = 190, today))
        assertNull(ThresholdCalculator.estimate(emptyList(), 190, today))
    }

    @Test
    fun `the five zones are shares of the threshold and meet without gaps`() {
        val zones = ThresholdCalculator.zones(170)
        assertEquals(listOf(1, 2, 3, 4, 5), zones.map { it.zone })
        assertEquals(145, zones[1].from) // 85 percent of 170
        assertEquals(153, zones[2].from) // 90 percent
        assertEquals(162, zones[3].from) // 95 percent
        assertEquals(170, zones[4].from)
        assertNull(zones[4].to)
        for ((a, b) in zones.zipWithNext()) assertEquals(a.to!! + 1, b.from)
    }
}
