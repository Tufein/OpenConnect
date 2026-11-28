// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

/** One kilometre of this run against the same kilometre of another: [delta] is positive when this run was slower. */
data class SplitDelta(val index: Int, val seconds: Double, val otherSeconds: Double) {
    val delta: Double get() = seconds - otherSeconds
}

/** This run set against [other], kilometre by kilometre, over the full kilometres both have. */
data class SplitComparison(val other: Activity, val splits: List<SplitDelta>) {
    /** Seconds over the compared kilometres; positive when this run was slower. */
    val totalDelta: Double get() = splits.sumOf { it.delta }
    val fasterKilometres: Int get() = splits.count { it.delta < 0 }
}

/**
 * Splits on the same route (v1.19.0, C10): where this run was faster or slower than your best, or than the one before it, per
 * kilometre. A partial last kilometre is left out (there is nothing equal to compare it with), and so is anything after the
 * shorter run ends.
 */
object SplitComparer {
    private const val FULL_KM_M = 995.0

    fun compare(target: Activity, other: Activity): SplitComparison? {
        val mine = BestEfforts.laps(target.track).filter { it.distanceM >= FULL_KM_M }
        val theirs = BestEfforts.laps(other.track).filter { it.distanceM >= FULL_KM_M }
        val n = minOf(mine.size, theirs.size)
        if (n == 0) return null
        return SplitComparison(other, (0 until n).map { SplitDelta(mine[it].index, mine[it].seconds, theirs[it].seconds) })
    }

    /** The newest of [others] that started before [target], or null when there is none. */
    fun previous(target: Activity, others: List<Activity>): Activity? =
        others.filter { it.startTime < target.startTime }.maxByOrNull { it.startTime }

    /** The fastest run on the route, when it is another run than [target]. */
    fun best(target: Activity, history: RouteHistory): Activity? = history.fastest.takeIf { it.id != target.id }
}
