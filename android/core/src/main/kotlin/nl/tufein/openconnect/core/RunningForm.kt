// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.reports.cumulativeDistance
import kotlin.math.roundToInt

/**
 * Grade-adjusted pace (GAP, v1.19.0, C1): what a pace on a slope is worth on flat ground. It uses the energy cost of
 * running on a gradient that Minetti and colleagues measured (J. Appl. Physiol. 2002): a polynomial in the grade (0.05 is a
 * 5 percent climb) with 3.6 J per kg per metre on the flat. One metre at grade `i` is worth `cost(i) / cost(0)` flat metres,
 * so the same effort gives a faster flat pace when it climbs and a slower one when it descends.
 *
 * This is a rule of thumb, not a measurement of you: the curve is an average over trained runners on a treadmill, it knows
 * nothing about braking on a technical descent or about heat, and Strava and Garmin use curves of their own that differ a few
 * percent. The grade is clamped to plus or minus 30 percent, beyond which the measurements stop.
 */
object GradeAdjustedPace {
    const val FLAT_COST = 3.6
    const val MAX_GRADE = 0.30

    /** Energy cost of one metre per kg at [grade], clamped to [MAX_GRADE] on either side. */
    fun cost(grade: Double): Double {
        val i = grade.coerceIn(-MAX_GRADE, MAX_GRADE)
        return ((((155.4 * i - 30.4) * i - 43.3) * i + 46.3) * i + 19.5) * i + FLAT_COST
    }

    /** How many flat metres one metre at [grade] is worth: 1 on the flat, more uphill, less on a gentle downhill. */
    fun factor(grade: Double): Double = cost(grade) / FLAT_COST
}

/**
 * One kilometre of a run (the last one may be shorter): the pace as run, the pace it is worth on the flat, the average slope,
 * and, when the watch gave a cadence, the steps a minute and the stride length. Null fields mean "not recorded".
 */
data class FormLap(
    val index: Int,
    val distanceM: Double,
    val seconds: Double,
    val pace: Double,
    val gapPace: Double?,
    /** Average slope in percent over the kilometre: positive is up. */
    val gradePct: Double?,
    val spm: Int?,
    val strideM: Double?,
)

/** Pace, grade-adjusted pace, cadence and stride length of one run. [laps] can be empty for a run shorter than 100 m past a kilometre. */
data class RunningForm(
    val laps: List<FormLap>,
    /** Seconds per kilometre over the whole track, as run. */
    val flatPace: Double,
    /** Seconds per kilometre worth on the flat; null when the track has no elevation. */
    val gapPace: Double?,
    /** Steps a minute while moving; null when the watch recorded no cadence. */
    val avgSpm: Int?,
    /** Metres per step; null when there is no cadence. */
    val strideM: Double?,
) {
    val hasGap: Boolean get() = gapPace != null
}

/**
 * Works out [RunningForm] for a run (v1.19.0, C1 and C6) from its track. Only runs get one: the cost curve and the cadence
 * rule are for running. Nothing is stored; it is worked out when the activity opens.
 *
 * Cadence: Garmin watches record running cadence per foot (strides a minute), so about 84 means 168 steps a minute. When the
 * average is below 120 it is doubled; a source that already gives steps a minute (170 and up) is left alone. Cyclists' pedal
 * cadence is not touched because this is only for runs. Samples of 0 (standing still) are left out of the average.
 */
object RunningFormCalculator {
    private const val GRADE_WINDOW_M = 30.0
    private const val MIN_GRADE_SPAN_M = 10.0
    private const val MIN_ELEVATION_SHARE = 0.8
    private const val MIN_CADENCE_SHARE = 0.3
    private const val ONE_FOOT_BELOW_SPM = 120.0
    private const val LAP_M = 1000.0
    private const val MIN_LAP_M = 100.0

    /** What one stretch of the track adds up to: flat-equivalent metres, slope times metres, and the cadence while moving. */
    private class RawLap(val index: Int, val distanceM: Double, val seconds: Double, val bucket: Bucket)

    private class Bucket {
        var equivalentM = 0.0
        var gradeM = 0.0
        var cadenceSeconds = 0.0
        var cadenceWeighted = 0.0
        var cadenceMetres = 0.0
    }

    fun compute(activity: Activity): RunningForm? {
        if (activity.sport != Sport.RUNNING) return null
        val track = activity.track
        val distances = cumulativeDistance(track) ?: return null
        val points = if (distances.size == track.size) track else track.filter { it.hasPosition }
        val n = points.size
        if (n < 2) return null

        val t = DoubleArray(n) { points[it].time.epochSecond + points[it].time.nano / 1e9 }
        val d = DoubleArray(n)
        var farthest = 0.0
        for (i in 0 until n) {
            farthest = maxOf(farthest, distances[i]) // a GPS glitch must not run the distance backwards
            d[i] = farthest
        }
        val totalM = d[n - 1] - d[0]
        val totalS = t[n - 1] - t[0]
        if (totalM < 1.0 || totalS <= 0.0) return null

        val ele = elevations(points)
        val grade = if (ele != null) grades(d, ele) else null
        val cadence = IntArray(n) { points[it].cadence?.takeIf { c -> c > 0 } ?: 0 }

        val laps = ArrayList<FormLap>()
        val total = Bucket()
        val rawLaps = ArrayList<RawLap>()
        var lap = Bucket()
        var boundary = LAP_M
        var lapStartT = t[0]
        var lapStartD = d[0]

        fun add(b: Bucket, portionM: Double, portionS: Double, i: Int) {
            val g = grade?.get(i) ?: 0.0
            b.equivalentM += portionM * GradeAdjustedPace.factor(g)
            b.gradeM += portionM * g
            if (cadence[i] > 0) {
                b.cadenceSeconds += portionS
                b.cadenceWeighted += cadence[i] * portionS
                b.cadenceMetres += portionM
            }
        }
        fun close(distanceM: Double, seconds: Double) {
            rawLaps += RawLap(rawLaps.size + 1, distanceM, seconds, lap)
            lap = Bucket()
        }

        for (i in 1 until n) {
            val segM = d[i] - d[i - 1]
            val segS = maxOf(0.0, t[i] - t[i - 1])
            add(total, segM, segS, i)
            var from = d[i - 1]
            while (d[i] >= boundary && d[i] > d[i - 1]) {
                add(lap, boundary - from, segS * (boundary - from) / segM, i)
                val crossT = t[i - 1] + (boundary - d[i - 1]) / segM * (t[i] - t[i - 1])
                close(boundary - lapStartD, crossT - lapStartT)
                lapStartT = crossT
                lapStartD = boundary
                from = boundary
                boundary += LAP_M
            }
            val restM = d[i] - from
            add(lap, restM, if (segM > 0) segS * restM / segM else segS, i)
        }
        if (d[n - 1] - lapStartD >= MIN_LAP_M) close(d[n - 1] - lapStartD, t[n - 1] - lapStartT)

        // The cadence unit is decided once for the whole run, so every kilometre uses the same rule.
        val movingSeconds = total.cadenceSeconds
        val cadenceUsable = movingSeconds >= MIN_CADENCE_SHARE * totalS
        val rawAverage = if (cadenceUsable) total.cadenceWeighted / movingSeconds else 0.0
        val stepsPerRaw = if (rawAverage in 1.0..ONE_FOOT_BELOW_SPM) 2.0 else 1.0

        fun stride(b: Bucket): Double? {
            val steps = b.cadenceWeighted * stepsPerRaw / 60.0
            return if (steps > 0 && b.cadenceMetres > 0) b.cadenceMetres / steps else null
        }
        fun spm(b: Bucket): Int? =
            if (b.cadenceSeconds > 0) (b.cadenceWeighted / b.cadenceSeconds * stepsPerRaw).roundToInt() else null

        for (raw in rawLaps) {
            val b = raw.bucket
            laps += FormLap(
                index = raw.index,
                distanceM = raw.distanceM,
                seconds = raw.seconds,
                pace = raw.seconds / (raw.distanceM / 1000.0),
                gapPace = if (ele != null && b.equivalentM > 0) raw.seconds / (b.equivalentM / 1000.0) else null,
                gradePct = if (ele != null && raw.distanceM > 0) b.gradeM / raw.distanceM * 100.0 else null,
                spm = if (cadenceUsable) spm(b) else null,
                strideM = if (cadenceUsable) stride(b) else null,
            )
        }
        return RunningForm(
            laps = laps,
            flatPace = totalS / (totalM / 1000.0),
            gapPace = if (ele != null && total.equivalentM > 0) totalS / (total.equivalentM / 1000.0) else null,
            avgSpm = if (cadenceUsable) spm(total) else null,
            strideM = if (cadenceUsable) stride(total) else null,
        )
    }

    /** The elevation per point with gaps filled from the previous point, or null when fewer than 80 percent of the points have one. */
    private fun elevations(points: List<TrackPoint>): DoubleArray? {
        val known = points.count { it.ele != null }
        if (known < MIN_ELEVATION_SHARE * points.size) return null
        val first = points.firstNotNullOf { it.ele }
        var last = first
        return DoubleArray(points.size) { i -> (points[i].ele ?: last).also { last = it } }
    }

    /** The slope at every point as a central difference over [GRADE_WINDOW_M] metres, so noise from one point does not count. */
    private fun grades(d: DoubleArray, e: DoubleArray): DoubleArray {
        val n = d.size
        val half = GRADE_WINDOW_M / 2
        val g = DoubleArray(n)
        var j = 0
        var k = 0
        for (i in 0 until n) {
            while (d[j] < d[i] - half) j++
            if (k < i) k = i
            while (k + 1 < n && d[k + 1] <= d[i] + half) k++
            val span = d[k] - d[j]
            g[i] = if (span >= MIN_GRADE_SPAN_M) ((e[k] - e[j]) / span).coerceIn(-GradeAdjustedPace.MAX_GRADE, GradeAdjustedPace.MAX_GRADE) else 0.0
        }
        return g
    }
}
