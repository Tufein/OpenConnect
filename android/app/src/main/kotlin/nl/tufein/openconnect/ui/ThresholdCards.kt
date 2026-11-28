// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.DanielsPace
import nl.tufein.openconnect.core.PaceKind
import nl.tufein.openconnect.core.PaceZoneRange
import nl.tufein.openconnect.core.PaceZoneTimes
import nl.tufein.openconnect.core.ThresholdEstimate
import nl.tufein.openconnect.core.TrainingState
import nl.tufein.openconnect.core.TrainingStatus
import nl.tufein.openconnect.core.Vo2Trend
import nl.tufein.openconnect.core.WeekPaceZones
import kotlin.math.abs
import kotlin.math.roundToInt

private fun paceZoneName(zone: Int): Int = when (zone) {
    1 -> R.string.pace_zone_name_1
    2 -> R.string.pace_zone_name_2
    3 -> R.string.pace_zone_name_3
    4 -> R.string.pace_zone_name_4
    else -> R.string.pace_zone_name_5
}

private fun paceKindName(kind: PaceKind): Int = when (kind) {
    PaceKind.EASY -> R.string.pace_kind_easy
    PaceKind.MARATHON -> R.string.pace_kind_marathon
    PaceKind.THRESHOLD -> R.string.pace_kind_threshold
    PaceKind.INTERVAL -> R.string.pace_kind_interval
    PaceKind.REPETITION -> R.string.pace_kind_repetition
}

@Composable
private fun muted(): Color = MaterialTheme.colorScheme.onSurfaceVariant

/**
 * The heart rate at threshold, worked out from your own hardest 20 minutes (v1.20.0, C3), with the five zones that follow
 * from it. It is shown next to the zones from the maximum and never changes them. Without a run to base it on, the card
 * says what is needed instead.
 */
@Composable
internal fun ThresholdCard(estimate: ThresholdEstimate?) {
    FoldableCard("zones-threshold", stringResource(R.string.threshold_title)) {
        if (estimate == null) {
            Text(stringResource(R.string.threshold_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringResource(R.string.threshold_value, estimate.lthr), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.threshold_from, estimate.bestHr, Fmt.date(estimate.date)),
                style = MaterialTheme.typography.bodySmall,
                color = muted(),
            )
            if (!estimate.hard) Text(stringResource(R.string.threshold_easy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.threshold_zones_title), style = MaterialTheme.typography.labelLarge)
            for (r in estimate.zones) {
                val to = r.to
                Text(
                    if (to == null) stringResource(R.string.threshold_zone_top, r.zone, r.from) else stringResource(R.string.threshold_zone_range, r.zone, r.from, to),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(stringResource(R.string.threshold_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}

/** One bar per pace zone: how long, and how much of the time that is. */
@Composable
internal fun PaceZoneBars(times: PaceZoneTimes) {
    val total = times.total
    for (zone in 1..times.seconds.size) {
        val seconds = times.seconds[zone - 1]
        val share = if (total > 0) seconds / total else 0.0
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("P$zone", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(28.dp))
            SegmentBar(share.toFloat(), ZONE_COLORS[zone - 1], Modifier.weight(1f).height(10.dp), segments = 20)
            Text(
                stringResource(R.string.zones_bar_value, Fmt.duration(seconds), (share * 100).roundToInt()),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.width(96.dp),
            )
        }
    }
}

@Composable
private fun PaceRangeLine(r: PaceZoneRange) {
    val name = stringResource(paceZoneName(r.zone))
    val from = r.from
    val to = r.to
    val text = when {
        to == null && from != null -> stringResource(R.string.pace_zone_slow, r.zone, name, Fmt.pace(from))
        from == null && to != null -> stringResource(R.string.pace_zone_fast, r.zone, name, Fmt.pace(to))
        from != null && to != null -> stringResource(R.string.pace_zone_range, r.zone, name, Fmt.pace(from), Fmt.pace(to))
        else -> return
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

/** The five pace zones from the threshold pace, and how the runs of the last seven days divided over them (v1.20.0, C4). */
@Composable
internal fun PaceZonesCard(vo2max: Double?, thresholdPace: Double, ranges: List<PaceZoneRange>, weeks: List<WeekPaceZones>) {
    FoldableCard("zones-pace", stringResource(R.string.pace_zones_title)) {
        Text(
            stringResource(R.string.pace_zones_threshold, Fmt.pace(thresholdPace), vo2max?.let { Fmt.oneDecimal(it) } ?: "–"),
            style = MaterialTheme.typography.bodyMedium,
        )
        for (r in ranges) PaceRangeLine(r)
        Text(stringResource(R.string.zones_week_title), style = MaterialTheme.typography.labelLarge)
        val week = weeks.lastOrNull()
        if (week == null || week.times.total <= 0.0) {
            Text(stringResource(R.string.pace_zones_week_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            PaceZoneBars(week.times)
        }
        val earlier = weeks.dropLast(1).reversed().filter { it.runs > 0 }
        if (earlier.isNotEmpty()) {
            Text(stringResource(R.string.zones_earlier_title), style = MaterialTheme.typography.labelLarge)
            for (w in earlier) {
                Text(
                    stringResource(R.string.pace_zones_earlier_line, Fmt.shortDate(w.start), Fmt.duration(w.times.total), w.runs),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(stringResource(R.string.pace_zones_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}

/** Easy, marathon, threshold, interval and repetition pace from the VO2max estimate (v1.20.0, C4). */
@Composable
internal fun TrainingPacesCard(vo2max: Double?, paces: List<DanielsPace>) {
    FoldableCard("zones-paces", stringResource(R.string.paces_title)) {
        vo2max?.let { Text(stringResource(R.string.paces_from, Fmt.oneDecimal(it)), style = MaterialTheme.typography.bodySmall, color = muted()) }
        for (p in paces) {
            Text(
                stringResource(R.string.paces_range, stringResource(paceKindName(p.kind)), Fmt.pace(p.fastest), Fmt.pace(p.slowest)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(stringResource(R.string.paces_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}

/** The time one run spent in each pace zone, under its heart-rate zones. */
@Composable
internal fun ActivityPaceZonesCard(times: PaceZoneTimes, thresholdPace: Double) {
    FoldableCard("activity-pace-zones", stringResource(R.string.pace_zones_activity_title)) {
        PaceZoneBars(times)
        Text(
            stringResource(R.string.pace_zones_activity_threshold, Fmt.pace(thresholdPace)),
            style = MaterialTheme.typography.bodySmall,
            color = muted(),
        )
    }
}

private fun stateLabel(s: TrainingState): Int = when (s) {
    TrainingState.PRODUCTIVE -> R.string.status_productive
    TrainingState.MAINTAINING -> R.string.status_maintaining
    TrainingState.RECOVERY -> R.string.status_recovery
    TrainingState.UNPRODUCTIVE -> R.string.status_unproductive
    TrainingState.OVERREACHING -> R.string.status_overreaching
    TrainingState.DETRAINING -> R.string.status_detraining
}

private fun stateText(s: TrainingState): Int = when (s) {
    TrainingState.PRODUCTIVE -> R.string.status_text_productive
    TrainingState.MAINTAINING -> R.string.status_text_maintaining
    TrainingState.RECOVERY -> R.string.status_text_recovery
    TrainingState.UNPRODUCTIVE -> R.string.status_text_unproductive
    TrainingState.OVERREACHING -> R.string.status_text_overreaching
    TrainingState.DETRAINING -> R.string.status_text_detraining
}

/** What the last weeks of training did for you (v1.20.0, C5): one word, why, and the two numbers behind it. Lives on the Form tab. */
@Composable
internal fun TrainingStatusCard(status: TrainingStatus) {
    val colors = MaterialTheme.colorScheme
    val metrics = OpenConnectColors.metrics
    val tint = when (status.state) {
        TrainingState.PRODUCTIVE -> metrics.readiness
        TrainingState.MAINTAINING -> metrics.distance
        TrainingState.RECOVERY -> metrics.sleep
        TrainingState.UNPRODUCTIVE, TrainingState.DETRAINING -> metrics.stress
        TrainingState.OVERREACHING -> colors.error
    }
    SurfaceCard(accent = tint) {
        Text(stringResource(R.string.status_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(stateLabel(status.state)), style = MaterialTheme.typography.titleLarge, color = tint)
        Text(stringResource(stateText(status.state)), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.status_load, Fmt.oneDecimal(status.loadRatio)), style = MaterialTheme.typography.bodySmall)
        val change = status.vo2Change
        val trend = when (status.trend) {
            Vo2Trend.UP -> stringResource(R.string.status_vo2_up, Fmt.oneDecimal(abs(change ?: 0.0)))
            Vo2Trend.DOWN -> stringResource(R.string.status_vo2_down, Fmt.oneDecimal(abs(change ?: 0.0)))
            Vo2Trend.FLAT -> stringResource(R.string.status_vo2_flat)
            Vo2Trend.UNKNOWN -> stringResource(R.string.status_vo2_unknown)
        }
        Text(trend, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.status_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
