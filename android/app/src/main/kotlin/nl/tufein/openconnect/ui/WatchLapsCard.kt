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
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.LapIntensity
import nl.tufein.openconnect.core.WatchLap
import nl.tufein.openconnect.core.WatchLaps

/** v1.68.0: shown when the watch recorded two laps or more, except for a pool swim, whose lengths card says more. */
fun hasWatchLaps(activity: Activity): Boolean = activity.laps.size >= 2 && activity.lengths.isEmpty()

/**
 * v1.68.0: the laps as the watch recorded them, like Garmin Connect's lap list: per lap the distance and time, then
 * the pace (or speed), heart rate, power and climb. For a workout each lap also says what its step was (warm-up,
 * interval, recovery); a plain run does not repeat "active" on every line.
 */
@Composable
fun WatchLapsCard(activity: Activity) {
    val laps = activity.laps
    val workout = WatchLaps.isWorkout(laps)
    val pace = activity.sport.usesPace()
    FoldableCard("activity-laps", stringResource(R.string.laps_title)) {
        Text(pluralStringResource(R.plurals.laps_summary, laps.size, laps.size), style = MaterialTheme.typography.bodyMedium)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            laps.forEachIndexed { i, lap -> LapRow(i + 1, lap, workout, pace) }
        }
        Text(stringResource(R.string.laps_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LapRow(number: Int, lap: WatchLap, workout: Boolean, pace: Boolean) {
    val first = listOfNotNull(
        lap.intensity?.takeIf { workout }?.let { intensityName(it) },
        lap.distanceM?.takeIf { it > 0 }?.let { Fmt.km(it) + " km" },
        lap.durationS?.takeIf { it > 0 }?.let { Fmt.duration(it) },
    )
    val second = listOfNotNull(
        if (pace) lap.paceSPerKm?.let { Fmt.pace(it) + " /km" } else lap.speedMps?.let { Fmt.speedKmh(it) + " km/h" },
        lap.avgHr?.let { "$it bpm" },
        lap.avgPower?.let { "$it W" },
        lap.ascentM?.takeIf { it > 0 }?.let { "+$it m" },
    )
    Row(Modifier.fillMaxWidth().testTag("lap-$number"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(first.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            if (second.isNotEmpty()) {
                Text(second.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun intensityName(intensity: LapIntensity): String = stringResource(
    when (intensity) {
        LapIntensity.ACTIVE -> R.string.lap_active
        LapIntensity.REST -> R.string.lap_rest
        LapIntensity.WARMUP -> R.string.lap_warmup
        LapIntensity.COOLDOWN -> R.string.lap_cooldown
        LapIntensity.RECOVERY -> R.string.lap_recovery
        LapIntensity.INTERVAL -> R.string.lap_interval
        LapIntensity.OTHER -> R.string.lap_other
    },
)
