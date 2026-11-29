package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** One mark on the pace band: [seconds] after the start you pass [km]. */
data class PaceMark(val km: Double, val seconds: Int)

/** The week before the race goal (v1.37.0, C9): how many days are left, and the pace band for the target time. */
data class RaceWeek(val goal: RaceGoal, val daysToGo: Int, val band: List<PaceMark>, val halfway: PaceMark)

/** How the race went: the run on race day against the target. [diffSeconds] is negative when it was faster. */
data class RaceResult(val goal: RaceGoal, val run: Activity?, val seconds: Int?, val diffSeconds: Int?)

/**
 * Race day, worked out from the race goal and the runs that were recorded. A rule of thumb, not a coach:
 *
 * - The race week is the seven days before the race and race day itself ([week]).
 * - The pace band is the target time spread evenly over the distance ([band]): a mark every kilometre up to 10 km, every
 *   five kilometres for a half or a whole marathon, and always the finish. Even pacing is what most beginner advice
 *   suggests; it is also the easiest to check against a watch.
 * - The taper is as long as [SeasonPlanner.taperWeeks] says for the distance, counted back from race day. The plan that
 *   thinks along ([PlanAdaptation]) never moves missed training into it, nor into the week after the race ([protectedDays]).
 * - In the week after the race, [result] looks for the run on race day: a run that covered at least 95% of the distance.
 *   Its recorded time is compared with the target as it is, because a watch measures a course a little long or short.
 */
object RaceDay {
    const val WEEK_DAYS = 7
    const val RESULT_DAYS = 7
    const val SHARE = 0.95
    const val RECOVERY_DAYS = 7

    fun week(goal: RaceGoal?, today: LocalDate): RaceWeek? {
        goal ?: return null
        val days = ChronoUnit.DAYS.between(today, goal.date).toInt()
        if (days !in 0..WEEK_DAYS) return null
        return RaceWeek(goal, days, band(goal), mark(goal, goal.distance.km / 2))
    }

    fun band(goal: RaceGoal): List<PaceMark> {
        val total = goal.distance.km
        val step = if (total <= 10.0) 1.0 else 5.0
        val marks = ArrayList<PaceMark>()
        var km = step
        while (km < total - 1e-9) {
            marks += mark(goal, km)
            km += step
        }
        marks += PaceMark(total, goal.targetSeconds)
        return marks
    }

    private fun mark(goal: RaceGoal, km: Double) = PaceMark(km, (goal.targetSeconds * km / goal.distance.km).roundToInt())

    /**
     * The days the plan that thinks along keeps free: the taper before the race and the week after it, when you recover.
     * Null without a goal.
     */
    fun protectedDays(goal: RaceGoal?): ClosedRange<LocalDate>? = goal?.let {
        it.date.minusDays(7L * SeasonPlanner.taperWeeks(it.distance) - 1)..it.date.plusDays(RECOVERY_DAYS.toLong())
    }

    fun result(goal: RaceGoal?, runs: List<Activity>, today: LocalDate): RaceResult? {
        goal ?: return null
        val after = ChronoUnit.DAYS.between(goal.date, today).toInt()
        if (after !in 0..RESULT_DAYS) return null
        val run = runs.asSequence()
            .filter { it.sport == Sport.RUNNING }
            .filter { it.startTime.atZone(ZoneOffset.UTC).toLocalDate() == goal.date }
            .filter { it.distanceM >= goal.distance.meters * SHARE }
            .filter { it.durationS > 0.0 }
            // The run closest to the distance, so a warm-up or a long day around it does not count as the race.
            .minByOrNull { abs(it.distanceM - goal.distance.meters) }
        if (run == null) return if (after == 0) null else RaceResult(goal, null, null, null)
        val seconds = floor(run.durationS).toInt()
        return RaceResult(goal, run, seconds, seconds - goal.targetSeconds)
    }
}
