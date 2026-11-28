// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.retro

import nl.tufein.openconnect.core.Achievements
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.GoalKind
import nl.tufein.openconnect.core.LookBackCalculator
import nl.tufein.openconnect.core.RecordEvent
import nl.tufein.openconnect.core.TrophyKey
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.WeeklySummary
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * What to celebrate when the numbers are worked out again after new data. One message at a time, in this order: one to
 * three new trophies, a level that went up by one or two (both since v1.16.0), a new record, and a weekly goal that has
 * just been reached (both since v1.24.0). More trophies or levels at once is history arriving (demo data, an archive
 * import, a restored backup), not a workout, so then everything stays quiet; and the first look after opening the app
 * has nothing to compare with.
 */
sealed class LevelUp {
    abstract val tune: Chiptune.Tune

    /** New trophies, in the order the trophy screen shows them. */
    data class Trophies(val keys: List<TrophyKey>) : LevelUp() {
        override val tune: Chiptune.Tune get() = Chiptune.RECORD
    }

    /** The level that was just reached. */
    data class Level(val level: Int) : LevelUp() {
        override val tune: Chiptune.Tune get() = Chiptune.GOAL
    }

    /** One to [MAX_RECORDS] records that new activities beat just now, per sport and in the order distance, time, climbing, pace. */
    data class Records(val events: List<RecordEvent>) : LevelUp() {
        override val tune: Chiptune.Tune get() = Chiptune.RECORD
    }

    /** Weekly goals that were reached by the newest data, in the order the cards show them. */
    data class GoalsReached(val kinds: List<GoalKind>) : LevelUp() {
        override val tune: Chiptune.Tune get() = Chiptune.GOAL
    }

    companion object {
        const val MAX_TROPHIES = 3
        const val MAX_LEVELS = 2

        /** One activity can beat all four records of its sport, so four at once is still a workout. */
        const val MAX_RECORDS = 4

        /** Trophies and levels only (v1.16.0). [next] adds records and goals. */
        fun between(before: Achievements?, after: Achievements): LevelUp? {
            if (before == null || arrivingHistory(before, after)) return null
            val fresh = freshTrophies(before, after)
            if (fresh.isNotEmpty()) return Trophies(fresh)
            val levels = after.player.level - before.player.level
            if (levels > 0) return Level(after.player.level)
            return null
        }

        /** Everything to celebrate after new data, the most important thing first; null when there is nothing or when history arrived. */
        fun next(before: Milestones?, after: Milestones): LevelUp? {
            if (before == null || arrivingHistory(before.achievements, after.achievements)) return null
            between(before.achievements, after.achievements)?.let { return it }
            records(before, after)?.let { return it }
            return goals(before, after)
        }

        private fun freshTrophies(before: Achievements, after: Achievements): List<TrophyKey> {
            val had = before.trophies.filter { it.unlocked }.map { it.key }.toSet()
            return after.trophies.filter { it.unlocked && it.key !in had }.map { it.key }.sortedBy { it.ordinal }
        }

        /** Too many trophies or levels in one go is an import or a restore, not a workout. */
        private fun arrivingHistory(before: Achievements, after: Achievements): Boolean =
            freshTrophies(before, after).size > MAX_TROPHIES || after.player.level - before.player.level > MAX_LEVELS

        /**
         * A record counts when the activity that beat it is new since [before] and recent: a run that was already there,
         * or one from last month that a late sync brought in, is not what just happened. A deleted best run letting the
         * next one "beat" an older mark therefore stays quiet too.
         */
        private fun records(before: Milestones, after: Milestones): Records? {
            val fresh = after.recentRecords
                .filter { it.activityId !in before.recentActivityIds }
                .sortedWith(compareBy({ it.sport.ordinal }, { it.kind.ordinal }))
            if (fresh.isEmpty() || fresh.size > MAX_RECORDS) return null
            return Records(fresh)
        }

        /** Goals reached since [before] in the same week, with the same targets; a new week starts from nothing. */
        private fun goals(before: Milestones, after: Milestones): GoalsReached? {
            if (before.goals != after.goals) return null
            val had = if (before.weekStart == after.weekStart) before.reachedGoals else emptySet()
            val fresh = after.reachedGoals.filter { it !in had }.sortedBy { it.ordinal }
            return if (fresh.isEmpty()) null else GoalsReached(fresh)
        }
    }
}

/**
 * What a level-up compares between two looks: the trophies and level, the records beaten in the last [RECENT_DAYS] days
 * with the ids of the activities of those days, and the weekly goals reached this week. It holds a week of records and
 * ids, not the history, so keeping the last look in memory stays small however much is stored.
 */
data class Milestones(
    val achievements: Achievements,
    val recentRecords: List<RecordEvent>,
    val recentActivityIds: Set<String>,
    val weekStart: LocalDate,
    val goals: WeeklyGoals,
    val reachedGoals: Set<GoalKind>,
) {
    companion object {
        const val RECENT_DAYS = 7L

        fun of(achievements: Achievements, activities: List<Activity>, week: WeeklySummary, goals: WeeklyGoals, today: LocalDate): Milestones {
            val from = today.minusDays(RECENT_DAYS)
            val recentIds = activities.filter { it.startTime.atZone(ZoneOffset.UTC).toLocalDate() >= from }.map { it.id }.toSet()
            return Milestones(
                achievements = achievements,
                recentRecords = LookBackCalculator.recordTimeline(activities).filter { it.date >= from },
                recentActivityIds = recentIds,
                weekStart = week.weekStart,
                goals = goals,
                reachedGoals = goals.progress(week).reachedKinds,
            )
        }
    }
}
