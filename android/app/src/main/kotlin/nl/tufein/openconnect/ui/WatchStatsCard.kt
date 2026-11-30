package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Activity

/**
 * v1.69.0: the rows of the stats card, as a string resource and its value: the elapsed time (only when there was a
 * pause), the time in motion with the pace or speed over it, the best pace or top speed, the descent and the
 * temperature. Empty when the watch wrote none of these.
 */
internal fun watchStatRows(activity: Activity): List<Pair<Int, String>> {
    val s = activity.stats ?: return emptyList()
    val pace = activity.sport.usesPace()
    val rows = ArrayList<Pair<Int, String>>()
    s.elapsedS?.takeIf { it >= activity.durationS + 1 }?.let { rows += R.string.stats_elapsed to Fmt.duration(it) }
    s.movingS?.takeIf { it > 0 }?.let { moving ->
        rows += R.string.stats_moving to Fmt.duration(moving)
        if (activity.distanceM >= 100) {
            rows += if (pace) {
                R.string.stats_moving_pace to Fmt.pace(moving / (activity.distanceM / 1000.0)) + " /km"
            } else {
                R.string.stats_moving_speed to Fmt.speedKmh(activity.distanceM / moving) + " km/h"
            }
        }
    }
    s.maxSpeedMps?.let { top ->
        rows += if (pace) R.string.stats_best_pace to Fmt.pace(1000.0 / top) + " /km" else R.string.stats_max_speed to Fmt.speedKmh(top) + " km/h"
    }
    s.descentM?.let { rows += R.string.stats_descent to "$it m" }
    s.avgTempC?.let { rows += R.string.stats_temp_avg to "$it °C" }
    val low = s.minTempC
    val high = s.maxTempC
    if (low != null && high != null) rows += R.string.stats_temp_range to "$low °C – $high °C"
    return rows
}

/** v1.69.0: shown when the watch wrote something the card shows. */
fun hasWatchStats(activity: Activity): Boolean = watchStatRows(activity).isNotEmpty()

/** v1.69.0: more of what the watch wrote for an activity, like the stats in Garmin Connect, one row per number. */
@Composable
fun WatchStatsCard(activity: Activity) {
    FoldableCard("activity-stats", stringResource(R.string.stats_title)) {
        for ((label, value) in watchStatRows(activity)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(stringResource(R.string.stats_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
