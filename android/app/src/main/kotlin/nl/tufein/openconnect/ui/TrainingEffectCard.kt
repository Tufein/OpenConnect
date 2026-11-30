package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.EffectLevel
import nl.tufein.openconnect.core.EffortLevel
import nl.tufein.openconnect.core.FeelLevel
import nl.tufein.openconnect.core.TrainingEffects

/** Whether [activity] has anything for [TrainingEffectCard]: only an activity from a watch that worked it out or asked. */
fun hasTrainingEffect(activity: Activity): Boolean =
    activity.aerobicEffect != null || activity.anaerobicEffect != null || activity.trainingLoad != null ||
        activity.perceivedEffort != null || activity.feel != null

/**
 * v1.65.0 (B2): what the watch worked out for an activity (Training Effect, aerobic and anaerobic, 0 to 5, and the
 * exercise load) and what the person answered on it afterwards (how hard it felt, how they felt), as Garmin Connect
 * shows them.
 */
@Composable
fun TrainingEffectCard(activity: Activity) {
    FoldableCard("activity-effect", stringResource(R.string.effect_title)) {
        activity.aerobicEffect?.let { EffectLine(R.string.effect_aerobic, it, OpenConnectColors.metrics.heart) }
        activity.anaerobicEffect?.let { EffectLine(R.string.effect_anaerobic, it, OpenConnectColors.metrics.stress) }
        activity.trainingLoad?.let { load ->
            Text(stringResource(R.string.effect_load, Math.round(load).toInt()), style = MaterialTheme.typography.bodyMedium)
        }
        activity.perceivedEffort?.let { effort ->
            Text(
                stringResource(R.string.effect_effort, effort, stringResource(effortWord(TrainingEffects.effortLevel(effort)))),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        activity.feel?.let { feel ->
            Text(stringResource(R.string.effect_feel, stringResource(feelWord(TrainingEffects.feelLevel(feel)))), style = MaterialTheme.typography.bodyMedium)
        }
        if (activity.aerobicEffect != null || activity.anaerobicEffect != null) {
            Text(stringResource(R.string.effect_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (activity.trainingLoad != null) {
            Text(stringResource(R.string.effect_load_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EffectLine(label: Int, value: Double, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(label, Fmt.oneDecimal(value), stringResource(effectWord(TrainingEffects.level(value)))),
            style = MaterialTheme.typography.bodyMedium,
        )
        SegmentBar((value / TrainingEffects.MAX).toFloat(), color, Modifier.fillMaxWidth().height(10.dp), segments = 10)
    }
}

private fun effectWord(level: EffectLevel): Int = when (level) {
    EffectLevel.NONE -> R.string.effect_level_none
    EffectLevel.MINOR -> R.string.effect_level_minor
    EffectLevel.MAINTAINING -> R.string.effect_level_maintaining
    EffectLevel.IMPROVING -> R.string.effect_level_improving
    EffectLevel.HIGHLY_IMPROVING -> R.string.effect_level_highly_improving
    EffectLevel.OVERREACHING -> R.string.effect_level_overreaching
}

private fun effortWord(level: EffortLevel): Int = when (level) {
    EffortLevel.VERY_LIGHT -> R.string.effort_very_light
    EffortLevel.LIGHT -> R.string.effort_light
    EffortLevel.MODERATE -> R.string.effort_moderate
    EffortLevel.HARD -> R.string.effort_hard
    EffortLevel.VERY_HARD -> R.string.effort_very_hard
    EffortLevel.MAXIMUM -> R.string.effort_maximum
}

private fun feelWord(level: FeelLevel): Int = when (level) {
    FeelLevel.VERY_WEAK -> R.string.feel_very_weak
    FeelLevel.WEAK -> R.string.feel_weak
    FeelLevel.NORMAL -> R.string.feel_normal
    FeelLevel.STRONG -> R.string.feel_strong
    FeelLevel.VERY_STRONG -> R.string.feel_very_strong
}
