package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.ExerciseCategory
import nl.tufein.openconnect.core.StrengthSet
import nl.tufein.openconnect.core.StrengthSets
import kotlin.math.roundToInt

/**
 * v1.66.0 (C8): the sets of a strength workout as the watch recorded them, like Garmin Connect's list: per working set
 * the exercise, the repetitions and weight or the time, and the rest after it; above them the totals.
 */
@Composable
fun StrengthSetsCard(sets: List<StrengthSet>) {
    val summary = StrengthSets.summary(sets)
    FoldableCard("activity-sets", stringResource(R.string.sets_title)) {
        Text(
            pluralStringResource(R.plurals.sets_summary, summary.sets, summary.sets, reps(summary.reps)),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (summary.volumeKg > 0) {
            Text(
                stringResource(R.string.sets_volume, Fmt.thousands(summary.volumeKg.roundToInt())),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            var number = 0
            sets.forEachIndexed { i, set ->
                if (set.rest) return@forEachIndexed
                number++
                val restAfter = sets.getOrNull(i + 1)?.takeIf { it.rest }?.durationS
                SetRow(number, set, restAfter)
            }
        }
    }
}

@Composable
private fun reps(count: Int): String = pluralStringResource(R.plurals.sets_reps, count, count)

@Composable
private fun SetRow(number: Int, set: StrengthSet, restAfterS: Double?) {
    val weight = set.weightKg?.takeIf { it > 0 }
    val reps = set.reps?.takeIf { it > 0 }
    val parts = listOfNotNull(
        when {
            reps != null && weight != null -> stringResource(R.string.set_reps_weight, reps, kilos(weight))
            reps != null -> reps(reps)
            weight != null -> stringResource(R.string.set_weight, kilos(weight))
            else -> null
        },
        set.durationS?.takeIf { it > 0 }?.let { Fmt.duration(it) },
        restAfterS?.takeIf { it > 0 }?.let { stringResource(R.string.set_rest, Fmt.duration(it)) },
    )
    Row(Modifier.fillMaxWidth().testTag("set-$number"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(exerciseName(set.exercise), style = MaterialTheme.typography.bodyMedium)
            if (parts.isNotEmpty()) {
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Whole kilos without a decimal, a half or a quarter with one: 60, 62.5, 22.3. */
private fun kilos(kg: Double): String = if (kg == Math.rint(kg)) kg.roundToInt().toString() else Fmt.oneDecimal(kg)

@Composable
private fun exerciseName(category: ExerciseCategory?): String = stringResource(
    when (category) {
        null -> R.string.exercise_unknown
        ExerciseCategory.BENCH_PRESS -> R.string.exercise_bench_press
        ExerciseCategory.CALF_RAISE -> R.string.exercise_calf_raise
        ExerciseCategory.CARDIO -> R.string.exercise_cardio
        ExerciseCategory.CARRY -> R.string.exercise_carry
        ExerciseCategory.CHOP -> R.string.exercise_chop
        ExerciseCategory.CORE -> R.string.exercise_core
        ExerciseCategory.CRUNCH -> R.string.exercise_crunch
        ExerciseCategory.CURL -> R.string.exercise_curl
        ExerciseCategory.DEADLIFT -> R.string.exercise_deadlift
        ExerciseCategory.FLYE -> R.string.exercise_flye
        ExerciseCategory.HIP_RAISE -> R.string.exercise_hip_raise
        ExerciseCategory.HIP_STABILITY -> R.string.exercise_hip_stability
        ExerciseCategory.HIP_SWING -> R.string.exercise_hip_swing
        ExerciseCategory.HYPEREXTENSION -> R.string.exercise_hyperextension
        ExerciseCategory.LATERAL_RAISE -> R.string.exercise_lateral_raise
        ExerciseCategory.LEG_CURL -> R.string.exercise_leg_curl
        ExerciseCategory.LEG_RAISE -> R.string.exercise_leg_raise
        ExerciseCategory.LUNGE -> R.string.exercise_lunge
        ExerciseCategory.OLYMPIC_LIFT -> R.string.exercise_olympic_lift
        ExerciseCategory.PLANK -> R.string.exercise_plank
        ExerciseCategory.PLYO -> R.string.exercise_plyo
        ExerciseCategory.PULL_UP -> R.string.exercise_pull_up
        ExerciseCategory.PUSH_UP -> R.string.exercise_push_up
        ExerciseCategory.ROW -> R.string.exercise_row
        ExerciseCategory.SHOULDER_PRESS -> R.string.exercise_shoulder_press
        ExerciseCategory.SHOULDER_STABILITY -> R.string.exercise_shoulder_stability
        ExerciseCategory.SHRUG -> R.string.exercise_shrug
        ExerciseCategory.SIT_UP -> R.string.exercise_sit_up
        ExerciseCategory.SQUAT -> R.string.exercise_squat
        ExerciseCategory.TOTAL_BODY -> R.string.exercise_total_body
        ExerciseCategory.TRICEPS_EXTENSION -> R.string.exercise_triceps_extension
        ExerciseCategory.WARM_UP -> R.string.exercise_warm_up
        ExerciseCategory.RUN -> R.string.exercise_run
        ExerciseCategory.BIKE -> R.string.exercise_bike
        ExerciseCategory.CARDIO_SENSORS -> R.string.exercise_cardio_sensors
        ExerciseCategory.MOVE -> R.string.exercise_move
        ExerciseCategory.POSE -> R.string.exercise_pose
        ExerciseCategory.BANDED_EXERCISES -> R.string.exercise_banded_exercises
        ExerciseCategory.BATTLE_ROPE -> R.string.exercise_battle_rope
        ExerciseCategory.ELLIPTICAL -> R.string.exercise_elliptical
        ExerciseCategory.FLOOR_CLIMB -> R.string.exercise_floor_climb
        ExerciseCategory.INDOOR_BIKE -> R.string.exercise_indoor_bike
        ExerciseCategory.INDOOR_ROW -> R.string.exercise_indoor_row
        ExerciseCategory.LADDER -> R.string.exercise_ladder
        ExerciseCategory.SANDBAG -> R.string.exercise_sandbag
        ExerciseCategory.SLED -> R.string.exercise_sled
        ExerciseCategory.SLEDGE_HAMMER -> R.string.exercise_sledge_hammer
        ExerciseCategory.STAIR_STEPPER -> R.string.exercise_stair_stepper
        ExerciseCategory.SUSPENSION -> R.string.exercise_suspension
        ExerciseCategory.TIRE -> R.string.exercise_tire
        ExerciseCategory.RUN_INDOOR -> R.string.exercise_run_indoor
        ExerciseCategory.BIKE_OUTDOOR -> R.string.exercise_bike_outdoor
    },
)
