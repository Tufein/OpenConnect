// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import android.content.Context
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.PlanCalendar
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.SessionType

/**
 * The words of the plan's calendar file (v1.23.0, K2) in the language of [context] (the app's own language, not the
 * phone's), reusing the names and hints the Plan tab already shows for each kind of session.
 */
fun planCalendarWords(context: Context, goal: PlanGoal): PlanCalendar.Words {
    val title = context.getString(if (goal == PlanGoal.FIVE_K) R.string.plan_title_5k else R.string.plan_title_10k)
    return PlanCalendar.Words(
        calendarName = context.getString(R.string.plan_calendar_name, title),
        sessionNames = mapOf(
            SessionType.EASY to context.getString(R.string.session_easy),
            SessionType.LONG to context.getString(R.string.session_long),
            SessionType.TEMPO to context.getString(R.string.session_tempo),
            SessionType.INTERVALS to context.getString(R.string.session_intervals),
            SessionType.RACE to context.getString(R.string.session_race),
        ),
        sessionHints = mapOf(
            SessionType.EASY to context.getString(R.string.session_easy_hint),
            SessionType.LONG to context.getString(R.string.session_long_hint),
            SessionType.TEMPO to context.getString(R.string.session_tempo_hint),
            SessionType.INTERVALS to context.getString(R.string.session_intervals_hint),
            SessionType.RACE to context.getString(R.string.session_race_hint),
        ),
        category = context.getString(R.string.sport_running),
        weekLabel = { week, weeks -> context.getString(R.string.plan_week_x_of_y, week, weeks) },
    )
}
