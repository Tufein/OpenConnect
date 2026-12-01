package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.defaultName
import java.time.Instant
import kotlin.math.roundToInt

/**
 * v1.29.0 (E6): activities that are probably the same training recorded twice, across every source.
 *
 * The rule is the one the archive import already uses to leave a training alone ([ArchiveImport.NEAR_SECONDS]):
 * two activities that start within 90 seconds of each other are the same training. Ids differ between the watch, the
 * Garmin account, a file and a manual entry; start times do not. A group starts at its earliest activity and takes in
 * everything that starts within 90 seconds of that one, so a chain of starts a minute apart does not grow without end.
 *
 * Nothing is removed here. The report shows the groups, and the person merges them ([ActivityMerge]) or keeps them
 * apart; a group that was kept apart is remembered by its [DuplicateGroup.key] and not shown again, until a third copy
 * turns up and makes it a different group.
 */
object Duplicates {
    fun find(
        activities: List<Activity>,
        kept: Set<String> = emptySet(),
        nearSeconds: Long = ArchiveImport.NEAR_SECONDS,
    ): List<DuplicateGroup> {
        val sorted = activities.sortedWith(compareBy<Activity> { it.startTime }.thenBy { it.id })
        val groups = ArrayList<DuplicateGroup>()
        var i = 0
        while (i < sorted.size) {
            val first = sorted[i].startTime.epochSecond
            var j = i + 1
            while (j < sorted.size && sorted[j].startTime.epochSecond - first <= nearSeconds) j++
            if (j - i >= 2) groups += DuplicateGroup(sorted.subList(i, j).toList())
            i = j
        }
        return groups.filter { it.key !in kept }.sortedByDescending { it.start }
    }

    /** The kept-apart keys as one string for the settings, and back; blank lines are dropped. */
    fun encodeKept(kept: Set<String>): String = kept.sorted().joinToString("\n")

    fun decodeKept(text: String): Set<String> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

data class DuplicateGroup(val activities: List<Activity>) {
    /** The same for the same set of activities in any order; a third copy gives a new key. */
    val key: String get() = activities.map { it.id }.sorted().joinToString("|")

    val start: Instant get() = activities.minOf { it.startTime }
}

/** What a merge leaves: the one activity that stays (under the id of the one that was chosen) and the ids that go. */
data class MergedActivity(val activity: Activity, val removed: List<String>)

/**
 * v1.29.0 (E3): two recordings of the same training (the watch and the ring, a file and the account) become one.
 *
 * The recording that stays is [primary]: the one with GPS, then the longer track, then the one with heart rate, then
 * the longer one; a tie goes to the smaller id, so the choice is the same every time. It keeps its own id, source,
 * start and numbers. From the others it only takes what it lacks: a name where it has none or only the one the app
 * made up, a sport where it says "other", a duration, distance, climb, heart rate, calories or device where it has
 * none, and a whole track where it has none. When both have a track, heart rate, cadence and power that its points lack
 * are taken from the other track's nearest point, at most [MATCH_SECONDS] away. Nothing it does have is overwritten.
 */
object ActivityMerge {
    /** A point of the other track lends its heart rate only when it is at most this far away in time. */
    const val MATCH_SECONDS = 5L

    fun primary(group: List<Activity>): Activity = group.sortedWith(
        compareByDescending<Activity> { it.hasGps }
            .thenByDescending { it.track.size }
            .thenByDescending { it.avgHr != null }
            .thenByDescending { it.durationS }
            .thenBy { it.id },
    ).first()

    fun merge(group: List<Activity>): MergedActivity {
        require(group.size >= 2) { "a merge needs at least two activities, got ${group.size}" }
        require(group.map { it.id }.toSet().size == group.size) { "the same activity twice in one merge" }
        val keep = primary(group)
        val others = group.filter { it.id != keep.id }
        return MergedActivity(others.fold(keep, ::fill), others.map { it.id })
    }

    /** [keep] with what it lacks taken from [other]. */
    fun fill(keep: Activity, other: Activity): Activity {
        val track = when {
            keep.track.isEmpty() -> other.track
            other.track.isEmpty() -> keep.track
            else -> fillTrack(keep.track, other.track)
        }
        val hrs = track.mapNotNull { it.hr }
        val ownName = keep.name.isNotBlank() && keep.name != defaultName(keep)
        val otherName = other.name.isNotBlank() && other.name != defaultName(other)
        return keep.copy(
            name = if (!ownName && otherName) other.name else keep.name.ifBlank { other.name },
            sport = if (keep.sport == Sport.OTHER) other.sport else keep.sport,
            durationS = if (keep.durationS > 0) keep.durationS else other.durationS,
            distanceM = if (keep.distanceM > 0) keep.distanceM else other.distanceM,
            elevationGainM = if (keep.elevationGainM > 0) keep.elevationGainM else other.elevationGainM,
            avgHr = keep.avgHr ?: other.avgHr ?: hrs.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            maxHr = keep.maxHr ?: other.maxHr ?: hrs.maxOrNull(),
            calories = keep.calories ?: other.calories,
            deviceName = keep.deviceName ?: other.deviceName,
            track = track,
            // v1.65.0 (B2): only a watch knows these, and a merge keeps what either side had
            aerobicEffect = keep.aerobicEffect ?: other.aerobicEffect,
            anaerobicEffect = keep.anaerobicEffect ?: other.anaerobicEffect,
            perceivedEffort = keep.perceivedEffort ?: other.perceivedEffort,
            feel = keep.feel ?: other.feel,
            trainingLoad = keep.trainingLoad ?: other.trainingLoad,
            // v1.66.0 (C8): the sets of whichever recording has them
            sets = keep.sets.ifEmpty { other.sets },
            // v1.67.0 (C7): the pool and the lengths of whichever recording has them
            poolLengthM = keep.poolLengthM ?: other.poolLengthM,
            lengths = keep.lengths.ifEmpty { other.lengths },
            // v1.68.0: the watch's laps of whichever recording has them
            laps = keep.laps.ifEmpty { other.laps },
            // v1.69.0: the watch's stats of whichever recording has them
            stats = keep.stats ?: other.stats,
        )
    }

    internal fun fillTrack(keep: List<TrackPoint>, other: List<TrackPoint>): List<TrackPoint> {
        val sorted = other.sortedBy { it.time }
        val times = LongArray(sorted.size) { sorted[it].time.toEpochMilli() }
        val limit = MATCH_SECONDS * 1000
        return keep.map { p ->
            if (p.hr != null && p.cadence != null && p.power != null) return@map p
            val near = nearest(times, p.time.toEpochMilli(), limit) ?: return@map p
            val q = sorted[near]
            p.copy(hr = p.hr ?: q.hr, cadence = p.cadence ?: q.cadence, power = p.power ?: q.power)
        }
    }

    /** Index of the time nearest to [t], or null when the nearest is more than [limit] milliseconds away. */
    private fun nearest(times: LongArray, t: Long, limit: Long): Int? {
        if (times.isEmpty()) return null
        var lo = 0
        var hi = times.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] < t) lo = mid + 1 else hi = mid
        }
        val best = if (lo > 0 && t - times[lo - 1] <= times[lo] - t) lo - 1 else lo
        return best.takeIf { kotlin.math.abs(times[it] - t) <= limit }
    }
}

/** The end of a recording where nobody moved: from [cutAt] to the end, [seconds] long. */
data class IdleTail(val cutAt: Instant, val seconds: Long)

/**
 * v1.29.0 (E3): a forgotten stop. The watch kept recording while you stood at the door, drove home or sat on the bench.
 *
 * Found only on a GPS track: the last points that all lie within [RADIUS_M] of the very last point, together at least
 * [MIN_IDLE_SECONDS] long. Indoor activities, tracks without positions and a tail shorter than that are left alone,
 * because standing still for a minute at the end of a run is normal. [trim] cuts the track at the start of that tail
 * and works the totals out again from what is left.
 */
object ForgottenStop {
    const val RADIUS_M = 30.0
    const val MIN_IDLE_SECONDS = 5 * 60L

    fun find(activity: Activity): IdleTail? {
        val points = activity.track.filter { it.hasPosition }.sortedBy { it.time }
        if (points.size < 3) return null
        val last = points.last()
        var i = points.size - 1
        while (i > 0 && haversineM(points[i - 1].lat!!, points[i - 1].lon!!, last.lat!!, last.lon!!) <= RADIUS_M) i--
        // Nothing before the tail at all: the whole thing was standing still, which is not a forgotten stop.
        if (i == 0) return null
        val cutAt = points[i].time
        val seconds = last.time.epochSecond - cutAt.epochSecond
        return if (seconds >= MIN_IDLE_SECONDS) IdleTail(cutAt, seconds) else null
    }

    /**
     * The activity without anything after [cutAt]. Duration ends at the cut; distance is the recorded distance of the
     * last kept point when the track has one, otherwise the old distance minus what the GPS moved in the cut part;
     * heart rate is worked out again from the kept points when they carry it; calories shrink with the duration;
     * the climb stays (standing still adds nothing that counts).
     */
    fun trim(activity: Activity, cutAt: Instant): Activity {
        val kept = activity.track.filter { !it.time.isAfter(cutAt) }
        val cut = activity.track.filter { it.time.isAfter(cutAt) }
        if (cut.isEmpty() || kept.isEmpty()) return activity
        val duration = (cutAt.toEpochMilli() - activity.startTime.toEpochMilli()) / 1000.0
        if (duration <= 0) return activity
        val distance = kept.last().distanceM ?: (activity.distanceM - moved(listOf(kept.last()) + cut)).coerceAtLeast(0.0)
        val hrs = kept.mapNotNull { it.hr }
        val share = if (activity.durationS > 0) (duration / activity.durationS).coerceAtMost(1.0) else 1.0
        return activity.copy(
            durationS = if (activity.durationS > 0) minOf(activity.durationS, duration) else duration,
            distanceM = minOf(activity.distanceM.takeIf { it > 0 } ?: distance, distance),
            avgHr = if (hrs.isEmpty()) activity.avgHr else hrs.average().roundToInt(),
            maxHr = if (hrs.isEmpty()) activity.maxHr else hrs.max(),
            calories = activity.calories?.let { (it * share).roundToInt() },
            track = kept,
        )
    }

    private fun moved(points: List<TrackPoint>): Double =
        points.filter { it.hasPosition }.zipWithNext { a, b -> haversineM(a.lat!!, a.lon!!, b.lat!!, b.lon!!) }.sum()
}
