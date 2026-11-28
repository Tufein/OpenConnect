// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * A lactate-threshold heart rate worked out from your own runs (v1.20.0, C3), as a proposal for zones. [bestHr] is the highest
 * average heart rate you held over [WINDOW_MINUTES] minutes in the last [ThresholdCalculator.DAYS] days and [lthr] is 95 percent of
 * it (the usual rule from a 20-minute test). [hard] is false when that best effort was under 85 percent of your maximum:
 * then you did not run hard enough to say, and [lthr] is a floor, not an estimate.
 */
data class ThresholdEstimate(
    val lthr: Int,
    val bestHr: Int,
    val activityId: String,
    val date: LocalDate,
    val hard: Boolean,
    /** Five zones as a share of [lthr]: under 85, 85 to 89, 90 to 94, 95 to 99 and 100 percent and up. */
    val zones: List<ZoneRange>,
) {
    companion object {
        const val WINDOW_MINUTES = 20
    }
}

/**
 * The threshold heart rate from the hardest 20 minutes of your recent runs. It is a rule of thumb: it needs a run in which you
 * held a hard, steady effort for 20 minutes (a race, a time trial or a tempo run), it assumes the heart rate was not inflated
 * by heat or a wrist sensor that locked on to your cadence, and it is only about you for running. It never changes your zones by
 * itself: it is shown next to them for you to adopt or not.
 */
object ThresholdCalculator {
    const val DAYS = 90
    const val WINDOW_S = 20 * 60
    const val FACTOR = 0.95
    const val HARD_SHARE = 0.85
    private const val MAX_GAP_S = 15
    private const val MIN_COVERAGE = 0.9
    private val ZONE_PERCENT = listOf(85, 90, 95, 100)

    /**
     * The highest average heart rate over any [windowS] seconds of [track], or null when the track is shorter or has too few
     * heart-rate samples in every window (a window needs 90 percent of its seconds covered). A sample counts for the seconds
     * until the next one but never for more than [MAX_GAP_S].
     */
    fun bestAverageHr(track: List<TrackPoint>, windowS: Int = WINDOW_S): Double? {
        if (track.size < 2) return null
        val t0 = track.first().time.epochSecond
        val length = (track.last().time.epochSecond - t0).toInt() + 1
        if (length < windowS) return null
        val hr = IntArray(length)
        for (i in track.indices) {
            val value = track[i].hr?.takeIf { it > 0 } ?: continue
            val from = (track[i].time.epochSecond - t0).toInt()
            val until = minOf(length, if (i + 1 < track.size) (track[i + 1].time.epochSecond - t0).toInt() else from + 1, from + MAX_GAP_S)
            for (s in from until maxOf(from + 1, until)) if (s in 0 until length) hr[s] = value
        }
        val sum = LongArray(length + 1)
        val count = IntArray(length + 1)
        for (s in 0 until length) {
            sum[s + 1] = sum[s] + hr[s]
            count[s + 1] = count[s] + if (hr[s] > 0) 1 else 0
        }
        var best: Double? = null
        for (s in 0..length - windowS) {
            val covered = count[s + windowS] - count[s]
            if (covered < MIN_COVERAGE * windowS) continue
            val average = (sum[s + windowS] - sum[s]).toDouble() / covered
            if (best == null || average > best) best = average
        }
        return best
    }

    /** The zones as heart-rate ranges for a threshold of [lthr]. */
    fun zones(lthr: Int): List<ZoneRange> {
        val limits = ZONE_PERCENT.map { (lthr * it + 50) / 100 } // whole percents: no floating-point half to trip over
        return listOf(
            ZoneRange(1, 0, limits[0] - 1),
            ZoneRange(2, limits[0], limits[1] - 1),
            ZoneRange(3, limits[1], limits[2] - 1),
            ZoneRange(4, limits[2], limits[3] - 1),
            ZoneRange(5, limits[3], null),
        )
    }

    /** The estimate from runs of the last [DAYS] days that carry their tracks; null when no run has 20 minutes of heart rate. */
    fun estimate(activities: List<Activity>, maxHr: Int, today: LocalDate): ThresholdEstimate? {
        if (maxHr <= 0) return null
        val from = today.minusDays((DAYS - 1).toLong())
        var best: Triple<Activity, Double, LocalDate>? = null
        for (a in activities) {
            if (a.sport != Sport.RUNNING) continue
            val day = a.startTime.atZone(ZoneOffset.UTC).toLocalDate()
            if (day.isBefore(from) || day.isAfter(today)) continue
            val hr = bestAverageHr(a.track) ?: continue
            if (best == null || hr > best.second) best = Triple(a, hr, day)
        }
        val (activity, hr, day) = best ?: return null
        val bestHr = hr.roundToInt()
        val lthr = (hr * FACTOR).roundToInt()
        return ThresholdEstimate(lthr, bestHr, activity.id, day, hard = hr >= HARD_SHARE * maxHr, zones = zones(lthr))
    }
}
