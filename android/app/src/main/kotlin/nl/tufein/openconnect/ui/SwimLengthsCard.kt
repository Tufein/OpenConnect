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
import nl.tufein.openconnect.core.SwimInterval
import nl.tufein.openconnect.core.SwimLength
import nl.tufein.openconnect.core.SwimStroke
import nl.tufein.openconnect.core.Swimming
import kotlin.math.roundToInt

/**
 * v1.67.0 (C7): the lengths of a pool swim as the watch recorded them, like Garmin Connect's list of intervals: per
 * stretch between two rests the stroke, the lengths, the distance, the time, the SWOLF and the rest after it; above them
 * the totals.
 */
@Composable
fun SwimLengthsCard(lengths: List<SwimLength>, poolM: Double?) {
    val pool = Swimming.pool(poolM)
    val summary = Swimming.summary(lengths, pool)
    FoldableCard("activity-swim", stringResource(R.string.swim_title)) {
        Text(
            listOfNotNull(
                pluralStringResource(R.plurals.swim_lengths, summary.lengths, summary.lengths),
                pool?.let { stringResource(R.string.swim_pool, metres(it)) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
        val details = listOfNotNull(
            summary.swolf?.let { stringResource(R.string.swim_swolf, it.roundToInt()) },
            summary.strokesPerLength?.roundToInt()?.let { pluralStringResource(R.plurals.swim_strokes, it, it) },
            summary.pace100S?.let { stringResource(R.string.swim_pace, Fmt.duration(it)) },
            summary.restS.takeIf { it > 0 }?.let { stringResource(R.string.set_rest, Fmt.duration(it)) },
        )
        if (details.isNotEmpty()) {
            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Swimming.intervals(lengths).forEachIndexed { i, interval -> IntervalRow(i + 1, interval, pool) }
        }
        if (summary.swolf != null) {
            Text(stringResource(R.string.swim_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun IntervalRow(number: Int, interval: SwimInterval, pool: Double?) {
    val summary = Swimming.summary(interval.lengths, pool)
    val parts = listOfNotNull(
        pluralStringResource(R.plurals.swim_lengths, summary.lengths, summary.lengths),
        summary.distanceM?.takeIf { it > 0 }?.let { stringResource(R.string.swim_metres, metres(it)) },
        summary.swimS.takeIf { it > 0 }?.let { Fmt.duration(it) },
        summary.swolf?.let { stringResource(R.string.swim_swolf, it.roundToInt()) },
        interval.restAfterS?.takeIf { it > 0 }?.let { stringResource(R.string.set_rest, Fmt.duration(it)) },
    )
    Row(Modifier.fillMaxWidth().testTag("interval-$number"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(strokeName(interval.stroke), style = MaterialTheme.typography.bodyMedium)
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Whole metres without a decimal (25, 1,500), anything else with one (22.9 for a pool of 25 yards). */
private fun metres(m: Double): String {
    val tenths = Math.rint(m * 10) / 10
    return if (tenths == Math.rint(tenths)) Fmt.thousands(tenths.roundToInt()) else Fmt.oneDecimal(tenths)
}

@Composable
private fun strokeName(stroke: SwimStroke?): String = stringResource(
    when (stroke) {
        null -> R.string.stroke_unknown
        SwimStroke.FREESTYLE -> R.string.stroke_freestyle
        SwimStroke.BACKSTROKE -> R.string.stroke_backstroke
        SwimStroke.BREASTSTROKE -> R.string.stroke_breaststroke
        SwimStroke.BUTTERFLY -> R.string.stroke_butterfly
        SwimStroke.DRILL -> R.string.stroke_drill
        SwimStroke.MIXED -> R.string.stroke_mixed
        SwimStroke.IM -> R.string.stroke_im
        SwimStroke.IM_BY_ROUND -> R.string.stroke_im_by_round
        SwimStroke.REVERSE_IM -> R.string.stroke_rimo
    },
)
