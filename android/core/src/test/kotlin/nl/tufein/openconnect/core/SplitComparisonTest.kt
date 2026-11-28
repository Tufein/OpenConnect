package nl.tufein.openconnect.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.19.0 (C10): kilometre by kilometre against your best, or your last run, on the same route. */
class SplitComparisonTest {
    /** A run of [km] kilometres whose kilometre `i` (from 0) takes [kmSeconds]`[i]` seconds, one point every 10 m. */
    private fun run(id: String, start: String, kmSeconds: List<Double>, extraM: Double = 0.0): Activity {
        val begin = Instant.parse(start)
        val track = ArrayList<TrackPoint>()
        var t = 0.0
        track += TrackPoint(time = begin, distanceM = 0.0)
        for ((km, secs) in kmSeconds.withIndex()) {
            for (step in 1..100) {
                t += secs / 100
                track += TrackPoint(time = begin.plusMillis((t * 1000).toLong()), distanceM = km * 1000.0 + step * 10.0)
            }
        }
        if (extraM > 0) {
            val steps = (extraM / 10).toInt()
            val speed = 1000.0 / kmSeconds.last()
            for (step in 1..steps) {
                t += 10 / speed
                track += TrackPoint(time = begin.plusMillis((t * 1000).toLong()), distanceM = kmSeconds.size * 1000.0 + step * 10.0)
            }
        }
        return Activity(
            id = id, sport = Sport.RUNNING, startTime = begin, durationS = t,
            distanceM = track.last().distanceM!!, track = track,
        )
    }

    @Test
    fun `each kilometre is set against the same kilometre of the other run`() {
        val now = run("now", "2026-06-10T07:00:00Z", listOf(330.0, 320.0, 340.0))
        val best = run("best", "2026-05-01T07:00:00Z", listOf(325.0, 325.0, 325.0))
        val result = assertNotNull(SplitComparer.compare(now, best))
        assertEquals(best.id, result.other.id)
        assertEquals(listOf(1, 2, 3), result.splits.map { it.index })
        assertEquals(listOf(5.0, -5.0, 15.0), result.splits.map { it.delta }.map { Math.round(it).toDouble() })
        assertEquals(15.0, result.totalDelta, 0.5)
        assertEquals(1, result.fasterKilometres)
    }

    @Test
    fun `the shorter run decides how many kilometres are compared, and a partial kilometre is left out`() {
        val long = run("long", "2026-06-10T07:00:00Z", listOf(330.0, 330.0, 330.0, 330.0), extraM = 300.0)
        val short = run("short", "2026-05-01T07:00:00Z", listOf(325.0, 325.0))
        assertEquals(2, assertNotNull(SplitComparer.compare(long, short)).splits.size)
        assertEquals(2, assertNotNull(SplitComparer.compare(short, long)).splits.size)
    }

    @Test
    fun `a run without a full kilometre has nothing to compare`() {
        val tiny = run("tiny", "2026-06-10T07:00:00Z", listOf(330.0)).let { it.copy(track = it.track.take(50)) }
        val other = run("o", "2026-05-01T07:00:00Z", listOf(325.0, 325.0))
        assertNull(SplitComparer.compare(tiny, other))
        assertNull(SplitComparer.compare(other, tiny))
    }

    @Test
    fun `a run without distance cannot be compared`() {
        val flat = run("a", "2026-06-10T07:00:00Z", listOf(330.0, 330.0))
        val bare = flat.copy(track = emptyList())
        assertNull(SplitComparer.compare(flat, bare))
    }

    @Test
    fun `the previous run is the newest one before this run, not a later one`() {
        val now = run("now", "2026-06-10T07:00:00Z", listOf(330.0, 330.0))
        val older = run("older", "2026-03-01T07:00:00Z", listOf(330.0, 330.0))
        val newer = run("newer", "2026-05-20T07:00:00Z", listOf(330.0, 330.0))
        val later = run("later", "2026-07-01T07:00:00Z", listOf(330.0, 330.0))
        assertEquals("newer", SplitComparer.previous(now, listOf(older, later, newer))?.id)
        assertNull(SplitComparer.previous(now, listOf(later)))
        assertNull(SplitComparer.previous(now, emptyList()))
    }

    @Test
    fun `the best on the route is only offered when it is another run`() {
        val now = run("now", "2026-06-10T07:00:00Z", listOf(320.0, 320.0))
        val other = run("o", "2026-05-01T07:00:00Z", listOf(325.0, 325.0))
        val chasing = RouteHistory(total = 2, rank = 2, fastest = other, others = listOf(other), secondsSlowerThanBest = 5.0, secondsVersusAverage = 5.0)
        assertEquals("o", SplitComparer.best(now, chasing)?.id)
        val leading = RouteHistory(total = 2, rank = 1, fastest = now, others = listOf(other), secondsSlowerThanBest = 0.0, secondsVersusAverage = -5.0)
        assertNull(SplitComparer.best(now, leading), "this run is the fastest, so there is no best to chase")
    }
}
