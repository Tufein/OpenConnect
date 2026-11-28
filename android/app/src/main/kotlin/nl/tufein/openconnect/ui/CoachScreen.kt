package nl.tufein.openconnect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.ai.CoachMessage
import nl.tufein.openconnect.ai.CoachUi
import nl.tufein.openconnect.core.OfflineCoachNotes
import nl.tufein.openconnect.core.reports.CoachDisclosure

private val SUGGESTIONS = listOf(
    R.string.coach_suggest_adherence,
    R.string.coach_suggest_missed_week,
    R.string.coach_suggest_proposal,
    R.string.coach_suggest_current_week,
)

/**
 * A chat with an AI coach that sees only the current plan adherence and proposal (numbers, no GPS), through the Claude
 * or Gemini key you saved. Without a key there is nothing to ask, and the screen says how to add one.
 */
@Composable
fun CoachContent(
    state: CoachUi,
    active: ActiveAi,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onOpenAiSettings: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    /** The coach without an AI (v1.22.0): shown under the "needs a key" card, so it works with no key at all. */
    notes: OfflineCoachNotes = OfflineCoachNotes(emptyList(), emptyList()),
    /** What the next question would send, for the folded "What goes to the AI?" card; null leaves the card out. */
    disclose: ((String) -> CoachDisclosure)? = null,
) {
    if (!state.canAsk) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SurfaceCard(accent = MaterialTheme.colorScheme.tertiary) {
                    Text(stringResource(R.string.coach_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.coach_needs_key), style = MaterialTheme.typography.bodyMedium)
                    PrimaryButton(onClick = onOpenAiSettings) { Text(stringResource(R.string.coach_open_settings)) }
                }
            }
            item { OfflineCoachCard(notes) }
        }
        return
    }
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    // Keep the newest line in view: the intro card, the disclosure card, the suggestions (only while empty), the messages, the spinner, the error.
    val itemCount = 1 + (if (disclose != null) 1 else 0) + (if (state.messages.isEmpty()) 1 else 0) + state.messages.size + (if (state.busy) 1 else 0) + (if (state.error != null) 1 else 0)
    LaunchedEffect(itemCount) { if (state.messages.isNotEmpty()) listState.scrollToItem(itemCount - 1) }
    fun send(text: String) {
        if (text.isNotBlank() && !state.busy) {
            onAsk(text)
            draft = ""
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SurfaceCard(accent = MaterialTheme.colorScheme.tertiary) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.coach_title), style = MaterialTheme.typography.titleMedium)
                        if (state.messages.isNotEmpty()) {
                            QuietButton(onClick = onClear) { Text(stringResource(R.string.coach_new_chat)) }
                        }
                    }
                    Text(stringResource(R.string.coach_intro), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(if (active == ActiveAi.GEMINI) R.string.coach_via_gemini else R.string.coach_via_claude),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(stringResource(R.string.coach_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.usage?.let { used ->
                        Text(
                            stringResource(R.string.coach_usage_total, tokenCount(used.input), tokenCount(used.output)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (disclose != null) {
                item { CoachDisclosureCard { disclose(draft) } }
            }
            if (state.messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (id in SUGGESTIONS) {
                            val text = stringResource(id)
                            SecondaryButton(onClick = { send(text) }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text(text) }
                        }
                    }
                }
            }
            itemsIndexed(state.messages) { _, message -> Bubble(message) }
            if (state.busy) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PixelSpinner(Modifier.size(18.dp))
                        Text(stringResource(R.string.coach_thinking), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            state.error?.let { problem ->
                item { Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = contentPadding.calculateBottomPadding() + 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.coach_hint)) },
                maxLines = 3,
            )
            PrimaryButton(onClick = { send(draft) }, enabled = draft.isNotBlank() && !state.busy) { Text(stringResource(R.string.coach_send)) }
        }
    }
}

@Composable
private fun Bubble(message: CoachMessage) {
    val mine = message.role == "user"
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier
                .fillMaxWidth(if (mine) 0.85f else 1f)
                .background(if (mine) colors.primaryContainer else colors.surface, MaterialTheme.shapes.medium)
                .border(lineWidth(), inkColor().copy(alpha = if (mine) 1f else 0.5f), MaterialTheme.shapes.medium)
                .clip(MaterialTheme.shapes.medium)
                .padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mine) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                } else {
                    MarkdownText(message.text)
                    if (message.provider != null) {
                        Text(
                            stringResource(R.string.coach_footer, message.provider, message.model ?: "–"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    message.usage?.let { used ->
                        Text(
                            stringResource(R.string.coach_usage, tokenCount(used.input), tokenCount(used.output)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** A token count with the grouping of the person's language: 1,240 or 1.240. */
private fun tokenCount(n: Int): String = java.text.NumberFormat.getIntegerInstance().format(n)
