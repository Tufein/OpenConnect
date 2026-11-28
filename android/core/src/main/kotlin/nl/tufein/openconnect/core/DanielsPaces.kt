// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlin.math.sqrt

enum class PaceKind { EASY, MARATHON, THRESHOLD, INTERVAL, REPETITION }

/** A training pace as a range in seconds per kilometre: [fastest] is the quicker end, [slowest] the slower one (equal for a single pace). */
data class DanielsPace(val kind: PaceKind, val fastest: Double, val slowest: Double)

/**
 * Training paces from a VO2max (v1.20.0, C4), the way Jack Daniels' tables do it: every kind of session is a share of
 * VO2max, and the speed that costs that much oxygen is found by inverting the oxygen-cost curve of [Vo2Max.oxygenCost].
 * The shares are 59 to 74 percent for easy running, 80 to 84 for marathon pace, 86 to 88 for threshold, 95 to 100 for
 * intervals and 105 to 110 for repetitions. A rule of thumb from one estimate that is itself a few ml off; it ignores heat,
 * hills and how you feel on the day.
 */
object DanielsPaces {
    private val SHARES = listOf(
        PaceKind.EASY to (0.59 to 0.74),
        PaceKind.MARATHON to (0.80 to 0.84),
        PaceKind.THRESHOLD to (0.86 to 0.88),
        PaceKind.INTERVAL to (0.95 to 1.00),
        PaceKind.REPETITION to (1.05 to 1.10),
    )

    /** The running speed in metres per minute that costs [oxygen] ml per kg per minute (the inverse of [Vo2Max.oxygenCost]). */
    fun speedFor(oxygen: Double): Double {
        val a = 0.000104
        val b = 0.182258
        val c = -4.60 - oxygen
        return (-b + sqrt(b * b - 4 * a * c)) / (2 * a)
    }

    /** Seconds per kilometre at [share] of [vo2max]. */
    fun paceAt(vo2max: Double, share: Double): Double = 60_000.0 / speedFor(vo2max * share)

    /** The five paces, easy first. Empty for a VO2max that is not a believable one (under 20 or over 90). */
    fun paces(vo2max: Double): List<DanielsPace> {
        if (vo2max !in 20.0..90.0) return emptyList()
        return SHARES.map { (kind, shares) -> DanielsPace(kind, paceAt(vo2max, shares.second), paceAt(vo2max, shares.first)) }
    }

    /** The threshold pace (88 percent of VO2max), the anchor of the pace zones. */
    fun thresholdPace(vo2max: Double): Double? = if (vo2max in 20.0..90.0) paceAt(vo2max, 0.88) else null
}
