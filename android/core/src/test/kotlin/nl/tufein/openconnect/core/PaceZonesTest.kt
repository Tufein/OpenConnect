package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.20.0 (C4): pace zones from the threshold pace. */
class PaceZonesTest {
    private val threshold = 300.0 // 5:00 a km, 3.333 m/s
    private val start = Instant.parse("2026-06-01T07:00:00Z")

    /** A run from (speed m/s, seconds) pieces, one point a second, no wobble. */
    private fun run(vararg pieces: Pair<Double, Int>, sport: Sport = Sport.RUNNING, at: Instant = start): Activity {
        val track = ArrayList<TrackPoint>()
        var d = 0.0
        var s = 0
        track += TrackPoint(time = at, distanceM = 0.0)
        for ((speed, seconds) in pieces) repeat(seconds) {
            s++
            d += speed
            track += TrackPoint(time = at.plusSeconds(s.toLong()), distanceM = d)
        }
        return Activity(id = "r$at", sport = sport, startTime = at, durationS = s.toDouble(), distanceM = d, track = track)
    }

    @Test
    fun `a speed falls in the zone of its share of the threshold speed`() {
        val t = 1000.0 / threshold
        assertEquals(1, PaceZones.zoneOf(t * 0.70, t))
        assertEquals(2, PaceZones.zoneOf(t * 0.78, t))
        assertEquals(2, PaceZones.zoneOf(t * 0.87, t))
        assertEquals(3, PaceZones.zoneOf(t * 0.88, t))
        assertEquals(3, PaceZones.zoneOf(t * 0.95, t))
        assertEquals(4, PaceZones.zoneOf(t * 1.00, t))
        assertEquals(4, PaceZones.zoneOf(t * 1.03, t))
        assertEquals(5, PaceZones.zoneOf(t * 1.04, t))
        assertEquals(5, PaceZones.zoneOf(t * 1.30, t))
    }

    @Test
    fun `the ranges run from slow to fast and meet without gaps`() {
        val ranges = PaceZones.ranges(threshold)
        assertEquals(listOf(1, 2, 3, 4, 5), ranges.map { it.zone })
        assertNull(ranges[0].to, "zone 1 has no slow end")
        assertNull(ranges[4].from, "zone 5 has no quick end")
        for ((slower, faster) in ranges.zipWithNext()) assertEquals(slower.from!!, faster.to!!, 1e-9)
        assertEquals(300.0 / 0.96, ranges[3].to!!, 1e-9)
        assertEquals(300.0 / 1.04, ranges[3].from!!, 1e-9)
    }

    @Test
    fun `a run is split into the time it spent in each zone`() {
        val t = 1000.0 / threshold
        val a = run(t * 0.7 to 300, t * 1.0 to 600, t * 1.1 to 120)
        val times = assertNotNull(PaceZones.timeInZones(a, threshold))
        assertEquals(listOf(300.0, 0.0, 0.0, 600.0, 120.0), times.seconds.map { Math.round(it).toDouble() })
        assertEquals(1020.0, times.total, 6.0)
    }

    @Test
    fun `standing still and long pauses count for nothing`() {
        val t = 1000.0 / threshold
        val a = run(t * 1.0 to 300, 0.0 to 120, t * 1.0 to 300)
        val times = assertNotNull(PaceZones.timeInZones(a, threshold))
        assertEquals(600.0, times.total, 10.0)
        assertEquals(600.0, times.seconds[3], 10.0)
    }

    @Test
    fun `only runs and only tracks with distance get zones`() {
        assertNull(PaceZones.timeInZones(run(3.0 to 600, sport = Sport.CYCLING), threshold))
        assertNull(PaceZones.timeInZones(run(3.0 to 600).copy(track = emptyList()), threshold))
        assertNull(PaceZones.timeInZones(run(3.0 to 600), 0.0))
        assertNull(PaceZones.timeInZones(run(0.0 to 600), threshold), "nothing moved")
    }

    @Test
    fun `four weeks of runs are summed per week ending today`() {
        val today = LocalDate.parse("2026-06-28")
        val t = 1000.0 / threshold
        val thisWeek = run(t * 1.0 to 600, at = Instant.parse("2026-06-26T07:00:00Z"))
        val lastWeek = run(t * 0.8 to 900, at = Instant.parse("2026-06-20T07:00:00Z"))
        val tooOld = run(t * 1.0 to 600, at = Instant.parse("2026-05-01T07:00:00Z"))
        val ride = run(t * 1.0 to 600, sport = Sport.CYCLING, at = Instant.parse("2026-06-27T07:00:00Z"))
        val weeks = PaceZones.weeks(listOf(thisWeek, lastWeek, tooOld, ride), threshold, today)
        assertEquals(4, weeks.size)
        assertEquals(LocalDate.parse("2026-06-22"), weeks.last().start)
        assertEquals(1, weeks.last().runs)
        assertEquals(600.0, weeks.last().times.seconds[3], 10.0)
        assertEquals(1, weeks[2].runs)
        assertEquals(900.0, weeks[2].times.seconds[1], 15.0)
        assertTrue(weeks[0].runs == 0 && weeks[1].runs == 0)
    }
}
