// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.time.LocalDate

enum class SignalDirection { LOWER, STABLE, HIGHER }

/** The last week of a signal against the four weeks before it: [recent] and [normal] are averages, [days] the days in [recent]. */
data class SignalTrend(val recent: Double, val normal: Double, val days: Int, val direction: SignalDirection) {
    val change: Double get() = recent - normal
}

/**
 * Breathing and blood oxygen (v1.21.0, D6): [respiration] in breaths a minute and [spo2] in percent, each null when there were
 * too few readings to say anything. [lowestSpo2] is the lowest reading of the last week and [lowDays] the days of that week
 * in which the watch saw a value under [BreathingCalculator.LOW_SPO2].
 */
data class Breathing(val respiration: SignalTrend?, val spo2: SignalTrend?, val lowestSpo2: Int?, val lowDays: Int)

/**
 * A trend with a "no measurement" rule: a signal needs [MIN_RECENT] readings in the last week and [MIN_NORMAL] in the four
 * weeks before, otherwise it is absent and the screen says so instead of drawing a line through two points. Values that no
 * body can have (0 percent oxygen, 90 breaths a minute) are sensor errors and are left out. A wrist sensor is a rough
 * instrument, a single low reading says little, and none of this is a diagnosis.
 */
object BreathingCalculator {
    const val RECENT_DAYS = 7
    const val NORMAL_DAYS = 28
    const val MIN_RECENT = 4
    const val MIN_NORMAL = 10

    /** Breaths a minute and percentage points that count as a change. */
    const val RESPIRATION_STEP = 1.0
    const val SPO2_STEP = 1.0

    /** Under this a reading is noted, not judged. */
    const val LOW_SPO2 = 90

    private val RESPIRATION_RANGE = 4.0..50.0
    private val SPO2_RANGE = 70..100

    private fun trend(dailies: List<DailySummary>, today: LocalDate, step: Double, pick: (DailySummary) -> Double?): SignalTrend? {
        val recentFrom = today.minusDays((RECENT_DAYS - 1).toLong())
        val normalFrom = recentFrom.minusDays(NORMAL_DAYS.toLong())
        val recent = dailies.filter { it.date in recentFrom..today }.mapNotNull(pick)
        val normal = dailies.filter { it.date >= normalFrom && it.date < recentFrom }.mapNotNull(pick)
        if (recent.size < MIN_RECENT || normal.size < MIN_NORMAL) return null
        val r = recent.average()
        val n = normal.average()
        val direction = when {
            r - n <= -step -> SignalDirection.LOWER
            r - n >= step -> SignalDirection.HIGHER
            else -> SignalDirection.STABLE
        }
        return SignalTrend(r, n, recent.size, direction)
    }

    fun compute(dailies: List<DailySummary>, today: LocalDate): Breathing? {
        val respiration = trend(dailies, today, RESPIRATION_STEP) { d -> d.respirationAvg?.takeIf { it in RESPIRATION_RANGE } }
        val spo2 = trend(dailies, today, SPO2_STEP) { d -> d.spo2Avg?.takeIf { it in SPO2_RANGE }?.toDouble() }
        val week = dailies.filter { it.date in today.minusDays((RECENT_DAYS - 1).toLong())..today }
        val mins = week.mapNotNull { d -> d.spo2Min?.takeIf { it in SPO2_RANGE } }
        val lowDays = week.count { d -> d.spo2Min?.let { it in SPO2_RANGE && it < LOW_SPO2 } == true }
        if (respiration == null && spo2 == null && mins.isEmpty()) return null
        return Breathing(respiration, spo2, mins.minOrNull(), lowDays)
    }
}
