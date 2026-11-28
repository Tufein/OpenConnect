package nl.tufein.openconnect.core

import java.time.Instant
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.19.0 (C2): fast and slow blocks found in a run without needing laps from the watch. */
class IntervalDetectorTest {
    private val start = Instant.parse("2026-06-01T07:00:00Z")

    /** A track from (speed in m/s, seconds, heart rate) pieces, one point a second, with a little steady wobble on the speed. */
    private fun track(vararg pieces: Triple<Double, Int, Int>, wobble: Double = 0.2): List<TrackPoint> {
        val points = ArrayList<TrackPoint>()
        var d = 0.0
        var s = 0
        points += TrackPoint(time = start, distanceM = 0.0, hr = pieces.first().third)
        for ((speed, seconds, hr) in pieces) {
            repeat(seconds) {
                s++
                d += maxOf(0.0, speed + wobble * sin(s * 0.7))
                points += TrackPoint(time = start.plusSeconds(s.toLong()), distanceM = d, hr = hr)
            }
        }
        return points
    }

    private fun fast(seconds: Int = 180) = Triple(4.5, seconds, 175)
    private fun slow(seconds: Int = 120) = Triple(2.5, seconds, 150)

    private val fiveByThreeMinutes = track(
        Triple(3.0, 600, 145),
        fast(), slow(), fast(), slow(), fast(), slow(), fast(), slow(), fast(),
        Triple(2.8, 300, 140),
    )

    @Test
    fun `five hard efforts with jog recoveries are found, with warm-up and cool-down`() {
        val result = assertNotNull(IntervalDetector.detect(fiveByThreeMinutes))
        assertEquals(
            listOf(
                BlockKind.WARM_UP, BlockKind.FAST, BlockKind.SLOW, BlockKind.FAST, BlockKind.SLOW, BlockKind.FAST,
                BlockKind.SLOW, BlockKind.FAST, BlockKind.SLOW, BlockKind.FAST, BlockKind.COOL_DOWN,
            ),
            result.blocks.map { it.kind },
        )
        assertEquals(5, result.fastCount)
        for (block in result.blocks.filter { it.kind == BlockKind.FAST }) {
            assertEquals(180.0, block.durationS, 15.0)
            assertEquals(810.0, block.distanceM, 60.0)
        }
        assertEquals(1000 / 4.5, assertNotNull(result.fastPace), 8.0)
        assertEquals(1000 / 2.5, assertNotNull(result.slowPace), 15.0)
    }

    @Test
    fun `blocks follow each other without gaps and start where the run starts`() {
        val result = assertNotNull(IntervalDetector.detect(fiveByThreeMinutes))
        assertEquals(0.0, result.blocks.first().startS, 0.001)
        for ((a, b) in result.blocks.zipWithNext()) assertEquals(a.startS + a.durationS, b.startS, 0.001)
        // 600 s warm-up, five 180 s efforts, four 120 s recoveries and 300 s of cool-down: 600 + 900 + 480 + 300 seconds.
        assertEquals(2280.0, result.blocks.sumOf { it.durationS }, 5.0)
    }

    @Test
    fun `heart rate of a block is the average of the points in it`() {
        val result = assertNotNull(IntervalDetector.detect(fiveByThreeMinutes))
        for (block in result.blocks.filter { it.kind == BlockKind.FAST }) assertEquals(175, block.avgHr)
        assertEquals(150, result.blocks.first { it.kind == BlockKind.SLOW }.avgHr)
    }

    @Test
    fun `a run that starts hard has no warm-up block`() {
        val result = assertNotNull(
            IntervalDetector.detect(track(fast(), slow(), fast(), slow(), fast(), slow())),
        )
        assertEquals(BlockKind.FAST, result.blocks.first().kind)
        assertEquals(BlockKind.COOL_DOWN, result.blocks.last().kind)
    }

    @Test
    fun `a steady run is not intervals`() {
        assertNull(IntervalDetector.detect(track(Triple(3.0, 1800, 150))))
    }

    @Test
    fun `a run that slowly speeds up is not intervals`() {
        val pieces = (0 until 30).map { Triple(2.5 + it * (1.0 / 29), 60, 150) }
        assertNull(IntervalDetector.detect(track(*pieces.toTypedArray())))
    }

    @Test
    fun `one long tempo block is not intervals, nor are two hard efforts`() {
        assertNull(IntervalDetector.detect(track(Triple(2.8, 600, 140), Triple(4.2, 1200, 170), Triple(2.8, 300, 140))))
        assertNull(IntervalDetector.detect(track(Triple(2.8, 600, 140), fast(), slow(), fast(), Triple(2.8, 300, 140))))
    }

    @Test
    fun `efforts shorter than half a minute do not count`() {
        val strides = track(Triple(3.0, 600, 145), *(1..6).flatMap { listOf(Triple(5.5, 20, 170), Triple(2.5, 60, 150)) }.toTypedArray())
        assertNull(IntervalDetector.detect(strides))
    }

    @Test
    fun `a stop at the lights is a slow block, not a crash`() {
        val withStop = track(
            Triple(3.0, 300, 145), fast(), slow(), Triple(0.0, 60, 120), fast(), slow(), fast(), Triple(2.8, 200, 140),
        )
        val result = assertNotNull(IntervalDetector.detect(withStop))
        assertEquals(3, result.fastCount)
    }

    @Test
    fun `a track that is too short or has no distance has no blocks`() {
        assertNull(IntervalDetector.detect(track(Triple(3.0, 60, 150))))
        assertNull(IntervalDetector.detect(emptyList()))
        assertNull(IntervalDetector.detect(fiveByThreeMinutes.map { it.copy(distanceM = null) }))
    }

    @Test
    fun `an interval run is recognised when the same run has noisier speed`() {
        val noisy = track(
            Triple(3.0, 600, 145), fast(), slow(), fast(), slow(), fast(), slow(), fast(),
            wobble = 0.6,
        )
        assertEquals(4, assertNotNull(IntervalDetector.detect(noisy)).fastCount)
        assertTrue(noisy.size > 1000)
    }
}
