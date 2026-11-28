package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Trash
import nl.tufein.openconnect.core.TrashedActivity
import java.time.Instant

const val TRASH_TAG = "trash-card"
const val TRASH_EMPTY_TAG = "trash-empty"
const val TRASH_EMPTY_SURE_TAG = "trash-empty-sure"
const val TRASH_EMPTY_CANCEL_TAG = "trash-empty-cancel"

fun trashRestoreTag(id: String) = "trash-restore-$id"

/** The most recently deleted are listed; the rest are counted, so a big clean-up does not make the tab endless. */
private const val MAX_TRASH_SHOWN = 20

/**
 * v1.35.0 (E4): the trash at the bottom of the Activities tab. Each deleted activity with where it came from and how many
 * days it has left, and *Put back*. Emptying asks once more on the card itself (no dialog), because it cannot be undone.
 */
@Composable
fun TrashCard(items: List<TrashedActivity>, onRestore: (String) -> Unit, onEmpty: () -> Unit, now: Instant = Instant.now()) {
    FoldableCard("activities-trash", stringResource(R.string.trash_title, items.size), Modifier.testTag(TRASH_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.trash_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (item in items.take(MAX_TRASH_SHOWN)) TrashLine(item, now, onRestore)
            if (items.size > MAX_TRASH_SHOWN) {
                Text(
                    stringResource(R.string.trash_more, items.size - MAX_TRASH_SHOWN),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            var sure by remember { mutableStateOf(false) }
            if (!sure) {
                QuietButton(onClick = { sure = true }, modifier = Modifier.testTag(TRASH_EMPTY_TAG)) {
                    Text(stringResource(R.string.trash_empty), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(stringResource(R.string.trash_empty_question), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        onClick = {
                            sure = false
                            onEmpty()
                        },
                        modifier = Modifier.testTag(TRASH_EMPTY_SURE_TAG),
                    ) { Text(stringResource(R.string.trash_empty_sure)) }
                    SecondaryButton(onClick = { sure = false }, modifier = Modifier.testTag(TRASH_EMPTY_CANCEL_TAG)) {
                        Text(stringResource(R.string.trash_empty_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashLine(item: TrashedActivity, now: Instant, onRestore: (String) -> Unit) {
    val activity = item.activity
    val days = Trash.daysLeft(item, now)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(activity.name.ifBlank { stringResource(sportLabel(activity.sport)) }, style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(sportLabel(activity.sport)) + " · " + Fmt.dateTime(activity.startTime) + " · " + sourceLabel(activity.source),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                pluralStringResource(R.plurals.trash_days_left, days, days),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SecondaryButton(onClick = { onRestore(activity.id) }, modifier = Modifier.testTag(trashRestoreTag(activity.id))) {
            Text(stringResource(R.string.trash_restore))
        }
    }
}
