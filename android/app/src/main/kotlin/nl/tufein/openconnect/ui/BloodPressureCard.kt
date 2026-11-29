package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.BloodPressureReading
import nl.tufein.openconnect.core.BpCategory
import nl.tufein.openconnect.core.BpPair
import nl.tufein.openconnect.core.BpProblem
import nl.tufein.openconnect.core.BpSummary
import java.time.Instant

const val BLOOD_PRESSURE_TAG = "blood-pressure"

fun bpDeleteTag(time: Instant) = "bp-delete-${time.toEpochMilli()}"

@Composable
fun bpCategoryName(category: BpCategory): String = stringResource(
    when (category) {
        BpCategory.LOW -> R.string.bp_low
        BpCategory.NOT_RAISED -> R.string.bp_not_raised
        BpCategory.RAISED -> R.string.bp_raised
        BpCategory.HIGH -> R.string.bp_high
    },
)

private fun pair(p: BpPair) = "${p.systolic}/${p.diastolic}"

/**
 * v1.41.0 (D5): blood pressure on the Health tab, under weight and water. The latest reading with its category, the average
 * of the last 30 days, morning and evening apart (home measuring advice asks for both), the last readings with a way to
 * remove one, and three fields to type a new one. Readings from a monitor arrive through Health Connect. The categories are
 * the ESC guideline's and the card says it is a guide, not a diagnosis.
 */
@Composable
fun BloodPressureCard(
    summary: BpSummary?,
    readings: List<BloodPressureReading>,
    problem: BpProblem?,
    onSave: (Int, Int, Int?) -> Unit,
    onDelete: (Instant) -> Unit,
) {
    var systolic by rememberSaveable { mutableStateOf("") }
    var diastolic by rememberSaveable { mutableStateOf("") }
    var pulse by rememberSaveable { mutableStateOf("") }
    SurfaceCard(Modifier.testTag(BLOOD_PRESSURE_TAG)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bp_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (summary != null) {
                Text(pair(BpPair(summary.latest.systolic, summary.latest.diastolic)), style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("bp-latest"))
            }
        }
        if (summary == null) {
            Text(stringResource(R.string.bp_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val latest = summary.latest
            Text(
                bpCategoryName(summary.latestCategory) + (latest.pulse?.let { " · " + stringResource(R.string.bp_pulse_value, it) } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                pluralStringResource(R.plurals.bp_average, summary.count, summary.count, pair(summary.average), bpCategoryName(summary.averageCategory)),
                style = MaterialTheme.typography.bodySmall,
            )
            val parts = listOfNotNull(
                summary.morning?.let { stringResource(R.string.bp_morning, pair(it)) },
                summary.evening?.let { stringResource(R.string.bp_evening, pair(it)) },
            )
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (r in readings.take(5)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val from = if (r.source == BloodPressureReading.SOURCE_HEALTH_CONNECT) " · Health Connect" else ""
                        Text(
                            Fmt.dateTime(r.time) + "  " + pair(BpPair(r.systolic, r.diastolic)) + (r.pulse?.let { " · $it" } ?: "") + from,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        QuietButton(onClick = { onDelete(r.time) }, modifier = Modifier.testTag(bpDeleteTag(r.time))) {
                            Text(stringResource(R.string.bp_delete), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(systolic, { systolic = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.bp_systolic)) }, singleLine = true, keyboardOptions = numbers, modifier = Modifier.weight(1f).testTag("bp-systolic"))
            OutlinedTextField(diastolic, { diastolic = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.bp_diastolic)) }, singleLine = true, keyboardOptions = numbers, modifier = Modifier.weight(1f).testTag("bp-diastolic"))
            OutlinedTextField(pulse, { pulse = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.bp_pulse)) }, singleLine = true, keyboardOptions = numbers, modifier = Modifier.weight(1f).testTag("bp-pulse"))
        }
        val sys = systolic.toIntOrNull()
        val dia = diastolic.toIntOrNull()
        PrimaryButton(
            onClick = {
                onSave(sys!!, dia!!, pulse.toIntOrNull())
                systolic = ""
                diastolic = ""
                pulse = ""
            },
            enabled = sys != null && dia != null,
            modifier = Modifier.fillMaxWidth().testTag("bp-save"),
        ) { Text(stringResource(R.string.bp_save)) }
        if (problem != null) {
            Text(
                stringResource(if (problem == BpProblem.OUT_OF_RANGE) R.string.bp_problem_range else R.string.bp_problem_order),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("bp-problem"),
            )
        }
        Text(stringResource(R.string.bp_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
