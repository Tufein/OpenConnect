// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.ZoneId

/** What was done on one earlier date that falls on today's day and month. */
data class OnThisDayYear(val yearsAgo: Int, val date: LocalDate, val activities: List<Activity>) {
    val distanceM: Double get() = activities.sumOf { it.distanceM }
    val durationS: Double get() = activities.sumOf { it.durationS }
}

/**
 * "On this day" (v1.18.0, E7): the workouts of this date one, two or more years ago, nearest year first. Nothing is stored:
 * it is worked out from the activities each time. A year with nothing on that date is left out rather than shown empty,
 * and only the nearest [MAX_YEARS] years are returned so the card stays small. Dates are the phone's own days ([zone]).
 * The 29th of February only matches other 29ths of February: a leap day is never mixed up with the 28th or 1 March.
 */
object OnThisDayCalculator {
    const val MAX_YEARS = 4

    fun compute(activities: List<Activity>, today: LocalDate, zone: ZoneId): List<OnThisDayYear> =
        activities.asSequence()
            .map { it to it.startTime.atZone(zone).toLocalDate() }
            .filter { (_, date) -> date.year < today.year && date.monthValue == today.monthValue && date.dayOfMonth == today.dayOfMonth }
            .groupBy({ it.second }, { it.first })
            .map { (date, same) -> OnThisDayYear(today.year - date.year, date, same.sortedBy { it.startTime }) }
            .sortedBy { it.yearsAgo }
            .take(MAX_YEARS)
}
