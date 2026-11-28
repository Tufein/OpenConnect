package nl.tufein.openconnect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.DuplicateGroup
import nl.tufein.openconnect.core.IdleTail

const val DOUBLES_TAG = "doubles-card"
const val DOUBLES_MERGE_TAG = "doubles-merge"
const val DOUBLES_KEEP_TAG = "doubles-keep"
const val HISTORY_UNDO_TAG = "history-undo"
const val STOP_CUT_TAG = "stop-cut"

/** Only the newest groups are listed; the rest are counted, so a big import does not make the tab endless. */
private const val MAX_GROUPS_SHOWN = 10

/**
 * v1.29.0 (E6): the duplicates report on the Activities tab. Each group shows every recording with where it came
 * from, so the person can open them and see for themselves before merging or saying they are not the same.
 */
@Composable
fun DoublesCard(
    groups: List<DuplicateGroup>,
    onMerge: (List<String>) -> Unit,
    onKeepApart: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    FoldableCard("activities-doubles", stringResource(R.string.doubles_title, groups.size), Modifier.testTag(DOUBLES_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                stringResource(R.string.doubles_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (group in groups.take(MAX_GROUPS_SHOWN)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Fmt.dateTime(group.start), style = MaterialTheme.typography.titleSmall)
                    for (activity in group.activities) DoubleLine(activity, onOpen)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(onClick = { onMerge(group.activities.map { it.id }) }, modifier = Modifier.testTag(DOUBLES_MERGE_TAG)) {
                            Text(stringResource(R.string.doubles_merge))
                        }
                        SecondaryButton(onClick = { onKeepApart(group.key) }, modifier = Modifier.testTag(DOUBLES_KEEP_TAG)) {
                            Text(stringResource(R.string.doubles_keep))
                        }
                    }
                }
            }
            if (groups.size > MAX_GROUPS_SHOWN) {
                Text(stringResource(R.string.doubles_more, groups.size - MAX_GROUPS_SHOWN), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DoubleLine(activity: Activity, onOpen: (String) -> Unit) {
    val numbers = buildList {
        if (activity.distanceM > 0) add(Fmt.km(activity.distanceM) + " km")
        if (activity.durationS > 0) add(Fmt.duration(activity.durationS))
        activity.avgHr?.let { add("$it bpm") }
        activity.deviceName?.let { add(it) }
    }.joinToString("  ·  ")
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onOpen(activity.id) },
    ) {
        Text(
            sourceLabel(activity.source) + " · " + activity.name.ifBlank { stringResource(sportLabel(activity.sport)) },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
        if (numbers.isNotEmpty()) {
            Text(numbers, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** v1.29.0: the last merge or cut, with a way back. */
@Composable
fun HistoryUndoBar(undo: HistoryUndo, onUndo: () -> Unit) {
    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(if (undo.edit == HistoryEdit.MERGED) R.string.history_merged else R.string.history_trimmed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(onClick = onUndo, modifier = Modifier.testTag(HISTORY_UNDO_TAG)) { Text(stringResource(R.string.history_undo)) }
        }
    }
}

/** v1.29.0 (E3): a recording that went on after the training ended, offered to be cut off. */
@Composable
fun ForgottenStopCard(tail: IdleTail, onCut: () -> Unit) {
    SurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.stop_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.stop_body, ((tail.seconds + 30) / 60).toInt()), style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(onClick = onCut, modifier = Modifier.testTag(STOP_CUT_TAG)) { Text(stringResource(R.string.stop_cut)) }
        }
    }
}
