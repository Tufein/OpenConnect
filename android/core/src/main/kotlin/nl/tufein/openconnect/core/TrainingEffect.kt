// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

/** Garmin's words for a Training Effect (0.0 to 5.0): what the activity did for your fitness. */
enum class EffectLevel { NONE, MINOR, MAINTAINING, IMPROVING, HIGHLY_IMPROVING, OVERREACHING }

/** Garmin's words for how hard an activity felt (the 1 to 10 the watch asks for afterwards). */
enum class EffortLevel { VERY_LIGHT, LIGHT, MODERATE, HARD, VERY_HARD, MAXIMUM }

/** Garmin's five answers to "how did you feel?", stored by the watch as 0, 25, 50, 75 and 100. */
enum class FeelLevel { VERY_WEAK, WEAK, NORMAL, STRONG, VERY_STRONG }

/**
 * v1.65.0 (B2): the Training Effect, the exercise load, the perceived effort and the feel a Garmin watch writes into an
 * activity's session (FIT `session` fields 24 `total_training_effect`, 137 `total_anaerobic_training_effect`,
 * 168 `training_load_peak`, 193 `workout_rpe` and 192 `workout_feel`). These are the watch's own numbers; Cercis only
 * reads them and puts Garmin's words to them.
 */
object TrainingEffects {
    const val MAX = 5.0

    /** The highest exercise load taken as real: far above what a day-long ultra gives, below any damaged value. */
    const val LOAD_MAX = 5_000.0

    fun level(value: Double): EffectLevel = when {
        value < 1.0 -> EffectLevel.NONE
        value < 2.0 -> EffectLevel.MINOR
        value < 3.0 -> EffectLevel.MAINTAINING
        value < 4.0 -> EffectLevel.IMPROVING
        value < 5.0 -> EffectLevel.HIGHLY_IMPROVING
        else -> EffectLevel.OVERREACHING
    }

    fun effortLevel(effort: Int): EffortLevel = when {
        effort <= 1 -> EffortLevel.VERY_LIGHT
        effort <= 3 -> EffortLevel.LIGHT
        effort <= 6 -> EffortLevel.MODERATE
        effort <= 8 -> EffortLevel.HARD
        effort == 9 -> EffortLevel.VERY_HARD
        else -> EffortLevel.MAXIMUM
    }

    fun feelLevel(feel: Int): FeelLevel = when {
        feel < 13 -> FeelLevel.VERY_WEAK
        feel < 38 -> FeelLevel.WEAK
        feel < 63 -> FeelLevel.NORMAL
        feel < 88 -> FeelLevel.STRONG
        else -> FeelLevel.VERY_STRONG
    }

    /** A Training Effect as FIT stores it, in tenths from 0 to 50; anything else is no value. */
    fun fromFit(raw: Long?): Double? = raw?.takeIf { it in 0..50 }?.let { it / 10.0 }

    /** FIT `workout_rpe`: the 0 to 10 scale times ten. 0 is "not answered": the watch asks from 1 to 10. */
    fun effortFromFit(raw: Long?): Int? = raw?.takeIf { it in 1..100 }?.let { ((it + 5) / 10).toInt().coerceIn(1, 10) }

    /** FIT `workout_feel`: 0 (very weak) to 100 (very strong). */
    fun feelFromFit(raw: Long?): Int? = raw?.takeIf { it in 0..100 }?.toInt()

    /** FIT `training_load_peak`: a signed 32-bit value with scale 65536; below 0 or above [LOAD_MAX] is no value. */
    fun loadFromFit(raw: Long?): Double? = raw?.takeIf { it >= 0 }?.let { it / 65_536.0 }?.takeIf { it <= LOAD_MAX }

    /** The load as FIT stores it, for an export. */
    fun loadToFit(value: Double?): Long? = load(value)?.let { Math.rint(it * 65_536.0).toLong() }

    /** A value from a backup or a database kept within what the watch can say, or nothing. */
    fun effect(value: Double?): Double? = value?.takeIf { it in 0.0..MAX }

    fun effort(value: Int?): Int? = value?.takeIf { it in 1..10 }

    fun feel(value: Int?): Int? = value?.takeIf { it in 0..100 }

    fun load(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..LOAD_MAX }
}
