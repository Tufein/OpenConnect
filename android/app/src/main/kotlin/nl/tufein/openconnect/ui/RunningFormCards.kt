// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.BlockKind
import nl.tufein.openconnect.core.FormLap
import nl.tufein.openconnect.core.IntervalBlock
import nl.tufein.openconnect.core.Intervals
import nl.tufein.openconnect.core.RunningForm
import nl.tufein.openconnect.core.SplitComparison
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Plus or minus whole seconds: "+0:05" slower, "-0:12" faster, "0:00" equal. */
internal fun signedSeconds(seconds: Double): String {
    val rounded = seconds.roundToInt()
    val sign = if (rounded > 0) "+" else if (rounded < 0) "-" else ""
    val mag = abs(rounded)
    return sign + (mag / 60) + ":" + (mag % 60).toString().padStart(2, '0')
}

@Composable
private fun Cell(text: String, modifier: Modifier = Modifier, muted: Boolean = false, color: androidx.compose.ui.graphics.Color? = null, maxLines: Int = 1) {
    Text(
        text,
        style = if (muted) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
        color = color ?: if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        modifier = modifier,
    )
}

/**
 * Pace, grade-adjusted pace, cadence and stride of a run (v1.19.0): the three figures of the whole run on top, a row per
 * kilometre under them. A column the watch gave nothing for (no elevation, no cadence) is left out rather than shown as dashes.
 */
@Composable
internal fun RunningFormCard(form: RunningForm) {
    FoldableCard("activity-form", stringResource(R.string.running_form_title)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            form.gapPace?.let { gap ->
                Column(Modifier.weight(1f)) {
                    Cell(stringResource(R.string.form_gap), muted = true, maxLines = 2)
                    Text(Fmt.pace(gap) + " /km", style = MaterialTheme.typography.titleMedium)
                    Cell(stringResource(R.string.form_as_run, Fmt.pace(form.flatPace)), muted = true)
                }
            }
            form.avgSpm?.let { spm ->
                Column(Modifier.weight(1f)) {
                    Cell(stringResource(R.string.form_cadence), muted = true)
                    Text("$spm " + stringResource(R.string.form_unit_spm), style = MaterialTheme.typography.titleMedium)
                }
            }
            form.strideM?.let { stride ->
                Column(Modifier.weight(1f)) {
                    Cell(stringResource(R.string.form_stride), muted = true, maxLines = 2)
                    Text(Fmt.twoDecimals(stride) + " m", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        val showGap = form.laps.any { it.gapPace != null }
        val showCadence = form.laps.any { it.spm != null }
        if (form.laps.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Cell(stringResource(R.string.lap_km), Modifier.weight(0.6f), muted = true)
                Cell(stringResource(R.string.lap_pace), Modifier.weight(1f), muted = true)
                if (showGap) {
                    Cell(stringResource(R.string.form_gap_short), Modifier.weight(1f), muted = true)
                    Cell(stringResource(R.string.form_slope), Modifier.weight(0.9f), muted = true)
                }
                if (showCadence) {
                    Cell(stringResource(R.string.form_unit_spm), Modifier.weight(0.8f), muted = true)
                    Cell(stringResource(R.string.form_stride), Modifier.weight(1f), muted = true)
                }
            }
            for (lap in form.laps) FormRow(lap, showGap, showCadence)
        }
        Text(stringResource(R.string.running_form_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FormRow(lap: FormLap, showGap: Boolean, showCadence: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Cell(if (lap.distanceM < 995) Fmt.km(lap.distanceM) else lap.index.toString(), Modifier.weight(0.6f))
        Cell(Fmt.pace(lap.pace), Modifier.weight(1f))
        if (showGap) {
            Cell(lap.gapPace?.let { Fmt.pace(it) } ?: "–", Modifier.weight(1f))
            Cell(lap.gradePct?.let { (if (it > 0) "+" else "") + Fmt.oneDecimal(it) + "%" } ?: "–", Modifier.weight(0.9f))
        }
        if (showCadence) {
            Cell(lap.spm?.toString() ?: "–", Modifier.weight(0.8f))
            Cell(lap.strideM?.let { Fmt.twoDecimals(it) + " m" } ?: "–", Modifier.weight(1f))
        }
    }
}

/** This run against your best, or the run before it, on the same route: a row per kilometre with the difference in seconds. */
@Composable
internal fun SplitCompareCard(best: SplitComparison?, previous: SplitComparison?) {
    FoldableCard("activity-splits-vs", stringResource(R.string.splits_vs_title)) {
        best?.let { SplitCompareTable(stringResource(R.string.splits_vs_best, Fmt.date(it.other.startTime.atZone(ZoneId.systemDefault()).toLocalDate())), it) }
        previous?.let { SplitCompareTable(stringResource(R.string.splits_vs_previous, Fmt.date(it.other.startTime.atZone(ZoneId.systemDefault()).toLocalDate())), it) }
    }
}

@Composable
private fun SplitCompareTable(title: String, comparison: SplitComparison) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Cell(stringResource(R.string.lap_km), Modifier.weight(0.6f), muted = true)
            Cell(stringResource(R.string.splits_vs_this), Modifier.weight(1f), muted = true)
            Cell(stringResource(R.string.splits_vs_other), Modifier.weight(1f), muted = true)
            Cell(stringResource(R.string.splits_vs_diff), Modifier.weight(1f), muted = true)
        }
        for (split in comparison.splits) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Cell(split.index.toString(), Modifier.weight(0.6f))
                Cell(Fmt.duration(split.seconds), Modifier.weight(1f))
                Cell(Fmt.duration(split.otherSeconds), Modifier.weight(1f))
                // Faster is good news and slower is not, but only a colour; the sign says the same for anyone who cannot see it.
                Cell(signedSeconds(split.delta), Modifier.weight(1f), color = if (split.delta < 0) colors.primary else colors.onSurface)
            }
        }
        val total = comparison.totalDelta
        val text = if (total >= 0) R.string.splits_vs_total_slower else R.string.splits_vs_total_faster
        Text(
            stringResource(text, Fmt.duration(abs(total)), comparison.splits.size, comparison.fasterKilometres),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

/** The warm-up, efforts, recoveries and cool-down found in a run (v1.19.0): one line per block. */
@Composable
internal fun IntervalsCard(intervals: Intervals) {
    FoldableCard("activity-intervals", stringResource(R.string.intervals_title)) {
        val fastPace = intervals.fastPace
        val slowPace = intervals.slowPace
        if (fastPace != null && slowPace != null) {
            Text(stringResource(R.string.intervals_summary, intervals.fastCount, Fmt.pace(fastPace), Fmt.pace(slowPace)), style = MaterialTheme.typography.bodyMedium)
        } else if (fastPace != null) {
            Text(stringResource(R.string.intervals_summary_no_rest, intervals.fastCount, Fmt.pace(fastPace)), style = MaterialTheme.typography.bodyMedium)
        }
        var effort = 0
        for (block in intervals.blocks) {
            if (block.kind == BlockKind.FAST) effort++
            IntervalRow(block, effort)
        }
        Text(stringResource(R.string.intervals_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun IntervalRow(block: IntervalBlock, effort: Int) {
    val label = when (block.kind) {
        BlockKind.WARM_UP -> stringResource(R.string.intervals_warm_up)
        BlockKind.FAST -> stringResource(R.string.intervals_fast, effort)
        BlockKind.SLOW -> stringResource(R.string.intervals_slow)
        BlockKind.COOL_DOWN -> stringResource(R.string.intervals_cool_down)
    }
    val emphasis = if (block.kind == BlockKind.FAST) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Cell(label, Modifier.weight(1.3f), color = emphasis)
        Cell(Fmt.duration(block.durationS), Modifier.weight(0.8f))
        Cell(block.pace?.let { Fmt.pace(it) + " /km" } ?: "–", Modifier.weight(1.1f))
        Cell(block.avgHr?.let { "$it bpm" } ?: "–", Modifier.weight(0.9f))
    }
}
