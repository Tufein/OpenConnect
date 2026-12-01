@file:Suppress("UNNECESSARY_NOT_NULL_ASSERTION")
package nl.tufein.openconnect.core

import java.time.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.19.0 (C1, C6): grade-adjusted pace, cadence and stride length of a run. */
class RunningFormTest {
    private val start = Instant.parse("2026-06-01T07:00:00Z")

    /**
     * A run at a steady [speed] (m/s) over [km] kilometres, one point every [stepM] metres. [grade] gives the slope at a
     * distance (0.05 = a 5 percent climb); [cadence] is the Garmin value per point (per foot).
     */
    private fun run(
        km: Double,
        speed: Double = 3.0,
        stepM: Double = 10.0,
        grade: (Double) -> Double = { 0.0 },
        cadence: Int? = 84,
        withEle: Boolean = true,
    ): Activity {
        val n = (km * 1000 / stepM).toInt() + 1
        var ele = 100.0
        val track = ArrayList<TrackPoint>()
        for (i in 0 until n) {
            val d = i * stepM
            if (i > 0) ele += grade(d) * stepM
            track += TrackPoint(
                time = start.plusMillis((d / speed * 1000).toLong()),
                ele = if (withEle) ele else null,
                cadence = cadence,
                distanceM = d,
            )
        }
        return Activity(
            id = "r", sport = Sport.RUNNING, startTime = start, durationS = (n - 1) * stepM / speed, distanceM = (n - 1) * stepM, track = track,
        )
    }

    // ---- the cost curve ---------------------------------------------------------------------------------------

    @Test
    fun `flat ground costs 3 point 6 and is worth exactly one`() {
        assertEquals(3.6, GradeAdjustedPace.cost(0.0), 1e-9)
        assertEquals(1.0, GradeAdjustedPace.factor(0.0), 1e-9)
    }

    @Test
    fun `climbing costs more, and more the steeper it gets`() {
        val factors = listOf(0.0, 0.02, 0.05, 0.10, 0.20).map { GradeAdjustedPace.factor(it) }
        assertEquals(factors.sorted(), factors)
        assertEquals(1.3016, GradeAdjustedPace.factor(0.05), 0.001)
        assertEquals(1.6587, GradeAdjustedPace.factor(0.10), 0.001)
    }

    @Test
    fun `a gentle descent costs less than flat, a very steep one costs more again`() {
        assertEquals(0.7627, GradeAdjustedPace.factor(-0.05), 0.001)
        assertTrue(GradeAdjustedPace.factor(-0.10) < GradeAdjustedPace.factor(-0.05))
        assertTrue(GradeAdjustedPace.factor(-0.30) > GradeAdjustedPace.factor(-0.15), "braking on a very steep descent costs energy")
    }

    @Test
    fun `a slope beyond 30 percent is treated as 30 percent, so a glitch cannot run away`() {
        assertEquals(GradeAdjustedPace.factor(0.30), GradeAdjustedPace.factor(0.80), 1e-12)
        assertEquals(GradeAdjustedPace.factor(-0.30), GradeAdjustedPace.factor(-0.90), 1e-12)
    }

    // ---- the pace of a whole run ------------------------------------------------------------------------------

    @Test
    fun `on flat ground the grade-adjusted pace is the pace`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(5.0)))
        assertEquals(1000 / 3.0, form.flatPace, 0.5)
        assertEquals(form.flatPace, assertNotNull(form.gapPace), 0.5)
    }

    @Test
    fun `a steady 5 percent climb at the same speed is worth a faster flat pace`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(5.0, grade = { 0.05 })))
        val expected = form.flatPace / GradeAdjustedPace.factor(0.05)
        assertEquals(expected, assertNotNull(form.gapPace), expected * 0.02)
        assertTrue(form.gapPace!! < form.flatPace)
    }

    @Test
    fun `a descent makes the grade-adjusted pace slower than the pace`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(5.0, grade = { -0.05 })))
        assertTrue(form.gapPace!! > form.flatPace)
    }

    @Test
    fun `an out-and-back over a hill gives back less than the climb cost`() {
        // Up 3 km at 5 percent, down 3 km at 5 percent, at one speed: the descent is worth less than the climb.
        val form = assertNotNull(RunningFormCalculator.compute(run(6.0, grade = { if (it < 3000) 0.05 else -0.05 })))
        val equalFlat = (GradeAdjustedPace.factor(0.05) + GradeAdjustedPace.factor(-0.05)) / 2
        assertEquals(form.flatPace / equalFlat, form.gapPace!!, form.flatPace * 0.02)
    }

    @Test
    fun `without elevation there is no grade-adjusted pace but the rest still works`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, withEle = false)))
        assertNull(form.gapPace)
        assertTrue(form.laps.all { it.gapPace == null && it.gradePct == null })
        assertEquals(3, form.laps.size)
    }

    @Test
    fun `a single glitch in the elevation cannot move the pace by more than a tenth`() {
        val clean = assertNotNull(RunningFormCalculator.compute(run(5.0)))
        val spiky = run(5.0)
        val glitched = spiky.copy(track = spiky.track.mapIndexed { i, p -> if (i == 200) p.copy(ele = p.ele!! + 60.0) else p })
        val form = assertNotNull(RunningFormCalculator.compute(glitched))
        assertTrue(abs(form.gapPace!! - clean.gapPace!!) < clean.gapPace!! * 0.10, "gap ${form.gapPace} against ${clean.gapPace}")
    }

    // ---- kilometre by kilometre -------------------------------------------------------------------------------

    @Test
    fun `the kilometres are the kilometres of the split table, with a last short one`() {
        val activity = run(2.5)
        val form = assertNotNull(RunningFormCalculator.compute(activity))
        val laps = BestEfforts.laps(activity.track)
        assertEquals(laps.size, form.laps.size)
        for ((a, b) in laps.zip(form.laps)) {
            assertEquals(a.index, b.index)
            assertEquals(a.distanceM, b.distanceM, 0.01)
            assertEquals(a.seconds, b.seconds, 0.01)
            assertEquals(a.pace, b.pace, 0.01)
        }
        assertEquals(3, form.laps.size)
        assertEquals(500.0, form.laps.last().distanceM, 1.0)
    }

    @Test
    fun `each kilometre has its own grade and its own grade-adjusted pace`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, grade = { if (it < 1000) 0.06 else if (it < 2000) 0.0 else -0.06 })))
        val (up, flat, down) = form.laps
        assertEquals(6.0, up.gradePct!!, 0.5)
        assertEquals(0.0, flat.gradePct!!, 0.5)
        assertEquals(-6.0, down.gradePct!!, 0.5)
        assertTrue(up.gapPace!! < up.pace && down.gapPace!! > down.pace)
        // The slope is smoothed over 30 m, so the first and last metres of the flat kilometre still feel the climb and the descent.
        assertEquals(flat.pace, flat.gapPace!!, 5.0)
    }

    // ---- cadence and stride -----------------------------------------------------------------------------------

    @Test
    fun `a Garmin cadence per foot is doubled to steps per minute`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, cadence = 84)))
        assertEquals(168, form.avgSpm)
        assertTrue(form.laps.all { it.spm == 168 })
    }

    @Test
    fun `a cadence that is already in steps per minute is left alone`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, cadence = 172)))
        assertEquals(172, form.avgSpm)
    }

    @Test
    fun `stride length is the distance per step`() {
        // 3 m/s at 168 steps a minute: 180 metres a minute over 168 steps = 1.07 m.
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, speed = 3.0, cadence = 84)))
        assertEquals(1.0714, assertNotNull(form.strideM), 0.01)
        assertEquals(1.0714, form.laps.first().strideM!!, 0.01)
    }

    @Test
    fun `no cadence means no cadence or stride`() {
        val form = assertNotNull(RunningFormCalculator.compute(run(3.0, cadence = null)))
        assertNull(form.avgSpm)
        assertNull(form.strideM)
        assertTrue(form.laps.all { it.spm == null && it.strideM == null })
    }

    @Test
    fun `zero cadence values (standing still) are not part of the average`() {
        val base = run(3.0, cadence = 84)
        val withStops = base.copy(track = base.track.mapIndexed { i, p -> if (i % 10 == 0) p.copy(cadence = 0) else p })
        assertEquals(168, assertNotNull(RunningFormCalculator.compute(withStops)).avgSpm)
    }

    // ---- when there is nothing to say -------------------------------------------------------------------------

    @Test
    fun `only runs get a running form`() {
        assertNull(RunningFormCalculator.compute(run(5.0).copy(sport = Sport.CYCLING)))
        assertNull(RunningFormCalculator.compute(run(5.0).copy(sport = Sport.WALKING)))
    }

    @Test
    fun `a track without distance or positions has no form`() {
        assertNull(RunningFormCalculator.compute(run(5.0).copy(track = emptyList())))
        val noDistance = run(5.0).let { a -> a.copy(track = a.track.map { it.copy(distanceM = null) }) }
        assertNull(RunningFormCalculator.compute(noDistance))
    }

    @Test
    fun `a very short run has no kilometre but still no crash`() {
        val form = RunningFormCalculator.compute(run(0.08))
        assertTrue(form == null || form.laps.isEmpty())
    }
}
