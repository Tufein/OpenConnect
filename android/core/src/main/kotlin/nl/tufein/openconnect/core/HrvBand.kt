// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.sqrt

enum class HrvPosition { BELOW, IN, ABOVE }

/** One night's heart-rate variability in milliseconds and where it sits against your own normal band. */
data class HrvNight(val date: LocalDate, val ms: Int, val position: HrvPosition)

/**
 * Your own normal band for heart-rate variability (v1.21.0, D2): [normal] is the average of the 28 nights before the nights
 * shown, [low] and [high] one standard deviation either side of it (never closer than 5 percent of [normal], so a very steady
 * sleeper does not get a band thinner than the sensor's noise). [nights] are the last 14 days that have a value, oldest first.
 */
data class HrvBand(val low: Double, val high: Double, val normal: Double, val nights: List<HrvNight>)

/**
 * The band is made from nights that came *before* the ones judged against it, so a bad week cannot pull its own band down.
 * It needs [MIN_BASELINE] nights of baseline and [MIN_SHOWN] shown nights; fewer gives null, not a guess. It is OpenConnect's own
 * reading of the numbers your watch reports, not Garmin's HRV status, and not medical advice.
 */
object HrvBandCalculator {
    const val BASELINE_DAYS = 28
    const val SHOW_DAYS = 14
    const val MIN_BASELINE = 14
    const val MIN_SHOWN = 3
    private const val MIN_HALF_WIDTH = 0.05

    fun compute(dailies: List<DailySummary>, today: LocalDate): HrvBand? {
        val showFrom = today.minusDays((SHOW_DAYS - 1).toLong())
        val baseFrom = showFrom.minusDays(BASELINE_DAYS.toLong())
        fun value(d: DailySummary) = d.hrvMs?.takeIf { it > 0 }
        val baseline = dailies.filter { it.date >= baseFrom && it.date < showFrom }.mapNotNull { value(it)?.toDouble() }
        val shown = dailies.filter { it.date in showFrom..today }.sortedBy { it.date }.mapNotNull { d -> value(d)?.let { d.date to it } }
        if (baseline.size < MIN_BASELINE || shown.size < MIN_SHOWN) return null
        val mean = baseline.average()
        val sd = sqrt(baseline.sumOf { (it - mean) * (it - mean) } / baseline.size)
        val half = max(sd, mean * MIN_HALF_WIDTH)
        val low = mean - half
        val high = mean + half
        return HrvBand(low, high, mean, shown.map { (date, ms) -> HrvNight(date, ms, if (ms < low) HrvPosition.BELOW else if (ms > high) HrvPosition.ABOVE else HrvPosition.IN) })
    }
}
