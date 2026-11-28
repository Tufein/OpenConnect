// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.AdviceLevel
import nl.tufein.openconnect.core.AdviceLimit
import nl.tufein.openconnect.core.CoachNote
import nl.tufein.openconnect.core.LoadStatus
import nl.tufein.openconnect.core.OfflineCoachNotes
import nl.tufein.openconnect.core.PlanVerdict
import nl.tufein.openconnect.core.RampLevel
import nl.tufein.openconnect.core.TrainingState
import nl.tufein.openconnect.core.WarningLevel
import nl.tufein.openconnect.core.reports.CoachDisclosure

/**
 * The coach without an AI (v1.22.0): a look back on the week and advice for today, from rules over your own numbers, each
 * sentence with the source it comes from under it. Nothing is sent anywhere.
 */
@Composable
fun OfflineCoachCard(notes: OfflineCoachNotes) {
    SurfaceCard(accent = MaterialTheme.colorScheme.secondary) {
        Text(stringResource(R.string.coach_off_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.coach_off_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (notes.isEmpty) {
            Text(stringResource(R.string.coach_off_nothing), style = MaterialTheme.typography.bodyMedium)
            return@SurfaceCard
        }
        if (notes.lookBack.isNotEmpty()) {
            Text(stringResource(R.string.coach_off_lookback), style = MaterialTheme.typography.titleSmall)
            for (note in notes.lookBack) NoteRow(note)
        }
        if (notes.today.isNotEmpty()) {
            Text(stringResource(R.string.coach_off_today), style = MaterialTheme.typography.titleSmall)
            for (note in notes.today) NoteRow(note)
        }
    }
}

@Composable
private fun NoteRow(note: CoachNote) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (note.careful) {
            Text(stringResource(R.string.coach_off_careful), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
        Text(noteText(note), style = MaterialTheme.typography.bodyMedium)
        Text(noteSource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The sentence of a note, in the language of the app. Most reuse the wording of the card the same number has elsewhere. */
@Composable
internal fun noteText(note: CoachNote): String = when (note) {
    is CoachNote.Plan -> stringResource(
        when (note.verdict) {
            PlanVerdict.AHEAD -> R.string.coach_off_plan_ahead
            PlanVerdict.ON_PLAN -> R.string.coach_off_plan_on
            PlanVerdict.SLIGHTLY_BEHIND -> R.string.coach_off_plan_slightly
            PlanVerdict.FAR_BEHIND -> R.string.coach_off_plan_far
        },
        note.week,
    )
    is CoachNote.Goals -> stringResource(R.string.coach_off_goals, note.reached, note.total)
    is CoachNote.Load -> stringResource(
        when (note.status) {
            LoadStatus.LIGHT -> R.string.load_light_text
            LoadStatus.STEADY -> R.string.load_steady_text
            LoadStatus.HEAVY -> R.string.load_heavy_text
            LoadStatus.OVERREACHING -> R.string.load_overreaching_text
        },
    )
    is CoachNote.Ramp -> stringResource(
        when (note.level) {
            RampLevel.LOW -> R.string.ramp_text_low
            RampLevel.STEADY -> R.string.ramp_text_steady
            RampLevel.HIGH -> R.string.ramp_text_high
            RampLevel.SPIKE -> R.string.ramp_text_spike
        },
    )
    is CoachNote.Advice -> stringResource(
        R.string.coach_off_advice,
        stringResource(
            when (note.level) {
                AdviceLevel.REST -> R.string.advice_rest
                AdviceLevel.EASY -> R.string.advice_easy
                AdviceLevel.NORMAL -> R.string.advice_normal
                AdviceLevel.PUSH -> R.string.advice_push
            },
        ),
        stringResource(
            when (note.limitedBy) {
                AdviceLimit.READINESS -> R.string.advice_reason_readiness
                AdviceLimit.FORM -> R.string.advice_reason_form
                AdviceLimit.BOTH -> R.string.advice_reason_both
                AdviceLimit.NONE -> R.string.advice_reason_none
                AdviceLimit.ILLNESS -> R.string.advice_reason_ill
            },
        ),
    )
    is CoachNote.Status -> stringResource(
        when (note.state) {
            TrainingState.PRODUCTIVE -> R.string.status_text_productive
            TrainingState.MAINTAINING -> R.string.status_text_maintaining
            TrainingState.RECOVERY -> R.string.status_text_recovery
            TrainingState.UNPRODUCTIVE -> R.string.status_text_unproductive
            TrainingState.OVERREACHING -> R.string.status_text_overreaching
            TrainingState.DETRAINING -> R.string.status_text_detraining
        },
    )
    is CoachNote.Warning ->
        if (note.level == WarningLevel.STRONG) stringResource(R.string.warning_strong) else stringResource(R.string.warning_mild, note.days)
}

/** The line under a note that says where it comes from, with the numbers behind it. */
@Composable
internal fun noteSource(note: CoachNote): String = when (note) {
    is CoachNote.Plan -> stringResource(R.string.coach_src_plan, note.week, note.actualKm, note.plannedKm)
    is CoachNote.Goals -> stringResource(R.string.coach_src_goals)
    is CoachNote.Load -> stringResource(R.string.coach_src_load, note.ratio)
    is CoachNote.Ramp -> stringResource(R.string.coach_src_ramp, note.ratio)
    is CoachNote.Advice -> stringResource(R.string.coach_src_advice)
    is CoachNote.Status -> stringResource(R.string.coach_src_status, note.loadRatio)
    is CoachNote.Warning -> stringResource(R.string.coach_src_warning, note.days)
}

/**
 * "What goes to the AI?" (v1.22.0): the exact text the next question sends, for Claude or Gemini, folded away until
 * you open it. It follows what is typed in the box, and it is the request itself, not a description of it.
 */
@Composable
fun CoachDisclosureCard(disclosure: () -> CoachDisclosure) {
    FoldableCard(key = "coach_disclosure", title = stringResource(R.string.coach_disclose_title), initiallyOpen = false) {
        Text(stringResource(R.string.coach_disclose_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(disclosure().text, style = MaterialTheme.typography.bodySmall)
    }
}
