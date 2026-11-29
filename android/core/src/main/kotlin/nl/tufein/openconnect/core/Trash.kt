package nl.tufein.openconnect.core

import java.time.Duration
import java.time.Instant

/** v1.35.0 (E4): an activity in the trash, and when it was put there. Listings give it with an empty track. */
data class TrashedActivity(val activity: Activity, val trashedAt: Instant) {
    /** The moment it goes for good. */
    val goneAt: Instant get() = trashedAt.plus(Trash.KEEP)
}

/**
 * v1.35.0 (E4): what the trash promises. A deleted activity stays [KEEP] (30 days) and can be put back with its track,
 * name and sport as they were. While it is there no sync or archive import brings it back as a "new" activity
 * ([Repository.hasActivityNear]); once it is gone for good, it is as if it was never there.
 */
object Trash {
    val KEEP: Duration = Duration.ofDays(30)

    /** Whole days left before [item] goes for good, rounded up; 0 when it is due. */
    fun daysLeft(item: TrashedActivity, now: Instant): Int {
        val left = Duration.between(now, item.goneAt)
        if (left.isNegative || left.isZero) return 0
        val days = left.toDays()
        return (if (left.minusDays(days).isZero) days else days + 1).toInt()
    }

    /** The moment before which everything in the trash is due to go. */
    fun dueBefore(now: Instant): Instant = now.minus(KEEP)
}

/**
 * True when an activity that starts within [seconds] of [start] is already here, or in the trash: syncs and the archive
 * import use it so the same run is never stored twice and a deleted one is not fetched again while it can be put back.
 */
fun Repository.hasActivityNear(start: Instant, seconds: Long): Boolean =
    listActivities(start = start.minusSeconds(seconds), end = start.plusSeconds(seconds + 1), limit = 1).isNotEmpty() ||
        trashHolds(start.minusSeconds(seconds), start.plusSeconds(seconds + 1))
