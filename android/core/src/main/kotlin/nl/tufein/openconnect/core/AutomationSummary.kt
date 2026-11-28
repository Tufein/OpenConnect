package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * v1.30.0 (K3): the short summary that Tasker, Home Assistant and other automation apps on this phone can read.
 *
 * When the person switches it on, the app sends it as a broadcast with the action [ACTION] each time its numbers
 * change. It is read-only: the app never takes a command back, and it has no receiver that other apps could call.
 * The extras are plain numbers and short words, so a Tasker variable (`%steps`) or a Home Assistant attribute can use
 * them directly. Only what is known is sent; a missing value is left out rather than sent as zero.
 *
 * What it never contains: names of activities, GPS points or a route, the journal, notes, keys, or anything about other
 * people. Any app on the phone that listens for [ACTION] can read it, which is why it is off until switched on and
 * why the privacy page says so.
 */
object AutomationSummary {
    const val ACTION = "nl.tufein.openconnect.SUMMARY"

    /** Goes up when a key changes meaning or disappears; a new key does not change it. */
    const val VERSION = 1

    /** Every key the summary can carry, in the order it is built; the privacy page and the docs list these. */
    val KEYS = listOf(
        "version", "date", "steps", "resting_hr", "hrv_ms", "body_battery", "readiness", "sleep_minutes", "sleep_score",
        "advice", "week_km", "week_activities", "last_sport", "last_start", "last_km", "last_minutes",
    )

    fun build(
        date: LocalDate,
        today: DailySummary?,
        readiness: Int?,
        sleep: SleepSummary?,
        advice: AdviceLevel?,
        week: WeeklySummary?,
        last: Activity?,
    ): Map<String, Any> = buildMap {
        put("version", VERSION)
        put("date", date.toString())
        today?.takeIf { it.date == date }?.let { day ->
            if (day.steps > 0) put("steps", day.steps)
            day.restingHr?.let { put("resting_hr", it) }
            day.hrvMs?.let { put("hrv_ms", it) }
            day.bodyBatteryHigh?.let { put("body_battery", it) }
        }
        readiness?.let { put("readiness", it) }
        sleep?.takeIf { it.durationS > 0 }?.let { put("sleep_minutes", (it.durationS / 60.0).roundToInt()) }
        sleep?.score?.let { put("sleep_score", it) }
        advice?.let { put("advice", it.name.lowercase()) }
        week?.let {
            put("week_km", round2(it.totalDistanceM / 1000.0))
            put("week_activities", it.activityCount)
        }
        last?.let {
            put("last_sport", it.sport.key)
            put("last_start", Instant.ofEpochSecond(it.startTime.epochSecond).toString())
            if (it.distanceM > 0) put("last_km", round2(it.distanceM / 1000.0))
            if (it.durationS > 0) put("last_minutes", (it.durationS / 60.0).roundToInt())
        }
    }

    /**
     * The summary for [today] from what is stored: the day's numbers, the night that ended on it, readiness, today's
     * advice (with [unwell] from the journal, as on Home), this week and the newest activity. The same numbers Home
     * shows, worked out the same way, so a background sync can send it without the app being open.
     */
    fun of(repo: Repository, stats: StatsService, today: LocalDate, unwell: Boolean = false): Map<String, Any> {
        val day = repo.listDaily(today, today).lastOrNull()
        val sleep = repo.listSleep(today, today).lastOrNull()
        val readiness = day?.let {
            ReadinessCalculator.compute(it, sleep, repo.listDaily(it.date.minusDays(ReadinessCalculator.BASELINE_DAYS.toLong()), it.date.minusDays(1)))
        }
        val activities = repo.listActivities(limit = 10_000)
        val form = FormCalculator.compute(activities, today)
        val advice = TodayAdviceCalculator.compute(readiness, form?.status, unwell)
        return build(today, day, readiness?.score, sleep, advice?.level, stats.weeklySummary(today), activities.maxByOrNull { it.startTime })
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}
