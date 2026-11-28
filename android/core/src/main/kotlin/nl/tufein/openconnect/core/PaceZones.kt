// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.reports.cumulativeDistance
import java.time.LocalDate
import java.time.ZoneOffset

/** Seconds spent in pace zone 1 to 5 (index 0 to 4). */
data class PaceZoneTimes(val seconds: List<Double> = List(PaceZones.ZONES) { 0.0 }) {
    val total: Double get() = seconds.sum()

    operator fun plus(other: PaceZoneTimes) = PaceZoneTimes(seconds.zip(other.seconds) { a, b -> a + b })
}

/** One pace zone as a range of seconds per kilometre: [from] is the quick end (null for zone 5, no limit) and [to] the slow end (null for zone 1). */
data class PaceZoneRange(val zone: Int, val from: Double?, val to: Double?)

/** One week of runs: [start] is its first day. */
data class WeekPaceZones(val start: LocalDate, val times: PaceZoneTimes, val runs: Int)

/**
 * Pace zones next to the heart-rate zones (v1.20.0, C4). The five zones are shares of the threshold speed: under 78 percent
 * (zone 1, recovery), 78 to 88 (zone 2, easy aerobic), 88 to 96 (zone 3, steady), 96 to 104 (zone 4, threshold) and over 104
 * percent (zone 5, hard). The threshold comes from the VO2max estimate ([DanielsPaces.thresholdPace]). They are rules of thumb
 * in the spirit of Friel's pace zones and not Garmin's.
 *
 * The time in a zone is worked out from the track in stretches of at least five seconds, so that one jumpy GPS fix does not
 * give a 2-minute-a-kilometre second. Standing still (under 0.5 m/s) and long gaps (over 30 s, a pause) count for nothing.
 */
object PaceZones {
    const val ZONES = 5
    private val LIMITS = listOf(0.78, 0.88, 0.96, 1.04)
    private const val MIN_STRETCH_S = 5.0
    private const val MAX_GAP_S = 30.0
    private const val MOVING_MPS = 0.5
    const val WEEKS = 4

    /** The zone (1 to 5) of a speed in m/s against the threshold speed in m/s. */
    fun zoneOf(speedMps: Double, thresholdMps: Double): Int = 1 + LIMITS.count { speedMps >= it * thresholdMps }

    fun ranges(thresholdPaceSPerKm: Double): List<PaceZoneRange> {
        val paces = LIMITS.map { thresholdPaceSPerKm / it } // slow end of zones 2 to 5 ... as pace they get quicker
        return listOf(
            PaceZoneRange(1, from = paces[0], to = null),
            PaceZoneRange(2, from = paces[1], to = paces[0]),
            PaceZoneRange(3, from = paces[2], to = paces[1]),
            PaceZoneRange(4, from = paces[3], to = paces[2]),
            PaceZoneRange(5, from = null, to = paces[3]),
        )
    }

    /** Time per zone of a run; null when the track has no distance or nothing moved. */
    fun timeInZones(activity: Activity, thresholdPaceSPerKm: Double): PaceZoneTimes? {
        if (activity.sport != Sport.RUNNING || thresholdPaceSPerKm <= 0) return null
        val track = activity.track
        val distances = cumulativeDistance(track) ?: return null
        val points = if (distances.size == track.size) track else track.filter { it.hasPosition }
        if (points.size < 2) return null
        val thresholdMps = 1000.0 / thresholdPaceSPerKm
        val seconds = MutableList(ZONES) { 0.0 }
        var any = false
        var anchor = 0
        var farthest = distances[0]
        for (i in 1 until points.size) {
            farthest = maxOf(farthest, distances[i])
            val dt = (points[i].time.toEpochMilli() - points[anchor].time.toEpochMilli()) / 1000.0
            if (dt < MIN_STRETCH_S) continue
            val dd = farthest - maxOf(distances[anchor], 0.0).coerceAtMost(farthest)
            if (dt <= MAX_GAP_S) {
                val speed = dd / dt
                if (speed >= MOVING_MPS) {
                    seconds[zoneOf(speed, thresholdMps) - 1] += dt
                    any = true
                }
            }
            anchor = i
        }
        return if (any) PaceZoneTimes(seconds) else null
    }

    /** The last [WEEKS] blocks of 7 days ending [today], oldest first, from runs that carry their tracks. */
    fun weeks(activities: List<Activity>, thresholdPaceSPerKm: Double, today: LocalDate): List<WeekPaceZones> =
        (WEEKS - 1 downTo 0).map { i ->
            val end = today.minusDays(i * 7L)
            val start = end.minusDays(6)
            var times = PaceZoneTimes()
            var runs = 0
            for (a in activities) {
                val day = a.startTime.atZone(ZoneOffset.UTC).toLocalDate()
                if (day.isBefore(start) || day.isAfter(end)) continue
                val t = timeInZones(a, thresholdPaceSPerKm) ?: continue
                times += t
                runs++
            }
            WeekPaceZones(start, times, runs)
        }
}
