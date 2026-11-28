// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

/** Where your fitness is heading: the VO2max estimates of the last eight weeks, newer half against older half. */
enum class Vo2Trend { UP, FLAT, DOWN, UNKNOWN }

/** What the last weeks of training did for you, in plain words. The order is roughly from good to worrying. */
enum class TrainingState {
    /** Steady or heavy load and your fitness is going up. */
    PRODUCTIVE,

    /** Steady or heavy load and your fitness holds. */
    MAINTAINING,

    /** A lighter week than usual: rest, fitness not (yet) falling. */
    RECOVERY,

    /** Normal load but fitness is falling: something other than training is in the way (sleep, stress, illness, heat). */
    UNPRODUCTIVE,

    /** A big jump in load, or heavy load while fitness falls: the body is not keeping up. */
    OVERREACHING,

    /** Two light weeks in a row and fitness falling: too little training to hold what you had. */
    DETRAINING,
}

/**
 * The training status (v1.20.0, C5): [state] with the two things it was decided from, the load of [TrainingLoadCalculator]
 * and the [trend] of the VO2max estimates. [vo2Change] is the move in ml/kg/min between the older and the newer half of the
 * estimates, null while there are too few of them.
 */
data class TrainingStatus(
    val state: TrainingState,
    val load: LoadStatus,
    val loadRatio: Double,
    val trend: Vo2Trend,
    val vo2Change: Double?,
)

/**
 * A rule table, in the spirit of the training status on a Garmin watch but OpenConnect's own: load against the last four weeks
 * on one axis, the move of the VO2max estimate on the other.
 *
 * | load \ fitness | up | flat or unknown | down |
 * |---|---|---|---|
 * | light | recovery | recovery | detraining if last week was light too, else recovery |
 * | steady | productive | maintaining | unproductive |
 * | heavy | productive | maintaining | overreaching |
 * | overreaching | overreaching | overreaching | overreaching |
 *
 * The VO2max estimate is a few ml either way, so a move counts only from [TREND_STEP] ml, and only with [MIN_ESTIMATES]
 * estimates (two halves of two). It is a rule of thumb that cannot see sleep, illness or heat, and not medical advice.
 */
object TrainingStatusCalculator {
    const val MIN_ESTIMATES = 4
    const val TREND_STEP = 1.0

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Median of the newer half minus median of the older half of the estimates (oldest first); null below [MIN_ESTIMATES]. */
    fun vo2Change(vo2: Vo2Summary?): Double? {
        val e = vo2?.estimates?.sortedBy { it.date }?.map { it.vo2max } ?: return null
        if (e.size < MIN_ESTIMATES) return null
        val half = e.size / 2
        return median(e.takeLast(half)) - median(e.take(half))
    }

    fun trend(change: Double?): Vo2Trend = when {
        change == null -> Vo2Trend.UNKNOWN
        change >= TREND_STEP -> Vo2Trend.UP
        change <= -TREND_STEP -> Vo2Trend.DOWN
        else -> Vo2Trend.FLAT
    }

    /** True when the week before this one was light as well: under 80 percent of the average week of the last four. */
    private fun twoLightWeeks(load: TrainingLoad): Boolean {
        val before = load.weeks.getOrNull(load.weeks.size - 2)?.second ?: return false
        return before < RampRateCalculator.LOW_BELOW * load.chronicWeekly
    }

    fun decide(load: TrainingLoad, trend: Vo2Trend): TrainingState = when (load.status) {
        LoadStatus.OVERREACHING -> TrainingState.OVERREACHING
        LoadStatus.HEAVY -> when (trend) {
            Vo2Trend.UP -> TrainingState.PRODUCTIVE
            Vo2Trend.DOWN -> TrainingState.OVERREACHING
            else -> TrainingState.MAINTAINING
        }
        LoadStatus.STEADY -> when (trend) {
            Vo2Trend.UP -> TrainingState.PRODUCTIVE
            Vo2Trend.DOWN -> TrainingState.UNPRODUCTIVE
            else -> TrainingState.MAINTAINING
        }
        LoadStatus.LIGHT -> if (trend == Vo2Trend.DOWN && twoLightWeeks(load)) TrainingState.DETRAINING else TrainingState.RECOVERY
    }

    /** The status, or null while there is no [load] (it needs two weeks of activities). A missing [vo2] only makes the trend unknown. */
    fun compute(load: TrainingLoad?, vo2: Vo2Summary?): TrainingStatus? {
        if (load == null) return null
        val change = vo2Change(vo2)
        val trend = trend(change)
        return TrainingStatus(decide(load, trend), load.status, load.ratio, trend, change)
    }
}
