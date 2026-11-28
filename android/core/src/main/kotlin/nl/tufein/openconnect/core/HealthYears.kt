// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlin.math.roundToInt

/**
 * One calendar year of all-day health data (v1.21.0, D1): the averages per day with the number of days they stand on.
 * A figure is null when fewer than [HealthYearsCalculator.MIN_DAYS] days had a reading, so a year with a week of data does
 * not pass for a year.
 */
data class YearHealth(
    val year: Int,
    val avgSteps: Int?,
    val stepDays: Int,
    val avgSleepH: Double?,
    val sleepNights: Int,
    val avgRestingHr: Double?,
    val restingDays: Int,
)

/** [from] to [to] for the two latest years that have the figure: positive means more steps, more sleep, a higher resting rate. */
data class YearChange(val from: Int, val to: Int, val steps: Int?, val sleepH: Double?, val restingHr: Double?)

/**
 * Steps, sleep and resting heart rate year after year. Days without a reading do not count (a watch left on the charger
 * reports no steps, and a day with 0 steps is that, not a day of lying still), and the current year is only as far as it has
 * got, so compare years with that in mind: a winter-only year is not a summer year.
 */
object HealthYearsCalculator {
    const val MIN_DAYS = 14

    /** The years with at least one figure, oldest first. */
    fun compute(dailies: List<DailySummary>, sleeps: List<SleepSummary>): List<YearHealth> {
        val steps = dailies.filter { it.steps > 0 }.groupBy { it.date.year }
        val resting = dailies.filter { (it.restingHr ?: 0) > 0 }.groupBy { it.date.year }
        val sleep = sleeps.filter { it.durationS > 0 }.groupBy { it.date.year }
        val years = (steps.keys + resting.keys + sleep.keys).toSortedSet()
        return years.mapNotNull { y ->
            val s = steps[y].orEmpty()
            val r = resting[y].orEmpty()
            val n = sleep[y].orEmpty()
            val row = YearHealth(
                year = y,
                avgSteps = s.takeIf { it.size >= MIN_DAYS }?.let { list -> list.sumOf { it.steps.toLong() }.toDouble().div(list.size).roundToInt() },
                stepDays = s.size,
                avgSleepH = n.takeIf { it.size >= MIN_DAYS }?.let { list -> list.sumOf { it.durationS.toLong() }.toDouble() / list.size / 3600.0 },
                sleepNights = n.size,
                avgRestingHr = r.takeIf { it.size >= MIN_DAYS }?.let { list -> list.sumOf { it.restingHr!!.toLong() }.toDouble() / list.size },
                restingDays = r.size,
            )
            row.takeIf { it.avgSteps != null || it.avgSleepH != null || it.avgRestingHr != null }
        }
    }

    /** The change from the year before to the latest year, per figure: each figure compares the two latest years that have it. */
    fun change(years: List<YearHealth>): YearChange? {
        if (years.size < 2) return null
        fun <T> last2(pick: (YearHealth) -> T?): Pair<YearHealth, YearHealth>? {
            val have = years.filter { pick(it) != null }
            return if (have.size >= 2) have[have.size - 2] to have.last() else null
        }
        val steps = last2 { it.avgSteps }?.let { (a, b) -> b.avgSteps!! - a.avgSteps!! }
        val sleep = last2 { it.avgSleepH }?.let { (a, b) -> b.avgSleepH!! - a.avgSleepH!! }
        val rhr = last2 { it.avgRestingHr }?.let { (a, b) -> b.avgRestingHr!! - a.avgRestingHr!! }
        if (steps == null && sleep == null && rhr == null) return null
        return YearChange(years[years.size - 2].year, years.last().year, steps, sleep, rhr)
    }
}
