package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.PaceMark
import nl.tufein.openconnect.core.RaceResult
import nl.tufein.openconnect.core.RaceWeek
import java.util.Locale
import kotlin.math.abs

const val RACE_WEEK_TAG = "race-week"
const val RACE_RESULT_TAG = "race-result"

fun raceBandTag(index: Int) = "race-band-$index"

/**
 * v1.37.0 (C9): the race week on top of the Plan tab, from seven days before the race goal up to race day. The countdown,
 * the target with its pace and halfway time, the pace band (when to pass each mark at an even pace), a few rules of thumb,
 * and that the plan keeps the taper free. Not foldable: in race week it is the main thing on the tab.
 */
@Composable
fun RaceWeekCard(week: RaceWeek) {
    val locale = currentLocale()
    val goal = week.goal
    val distance = stringResource(raceDistanceName(goal.distance))
    SurfaceCard(Modifier.testTag(RACE_WEEK_TAG), accent = MaterialTheme.colorScheme.primary) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.race_day_title), style = MaterialTheme.typography.titleMedium)
            Text(
                if (week.daysToGo == 0) {
                    stringResource(R.string.race_day_today, distance)
                } else {
                    pluralStringResource(R.plurals.race_day_countdown, week.daysToGo, week.daysToGo, distance)
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(
                    R.string.race_day_goal,
                    Fmt.duration(goal.targetSeconds.toDouble()),
                    Fmt.pace(goal.targetPaceSecondsPerKm()),
                    Fmt.duration(week.halfway.seconds.toDouble()),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.race_day_band),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                week.band.forEachIndexed { index, mark -> BandRow(index, mark, last = index == week.band.lastIndex, locale) }
            }
            Text(stringResource(R.string.race_day_tips), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.race_day_taper),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BandRow(index: Int, mark: PaceMark, last: Boolean, locale: Locale) {
    Row(Modifier.fillMaxWidth().testTag(raceBandTag(index)), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            if (last) stringResource(R.string.race_day_finish) else stringResource(R.string.race_day_mark, kmLabel(mark.km, locale)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(Fmt.duration(mark.seconds.toDouble()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** Whole kilometres without a decimal (5), the rest with one (21.1, or 21,1 in Dutch). */
private fun kmLabel(km: Double, locale: Locale): String =
    if (km == Math.rint(km)) km.toInt().toString() else Fmt.oneDecimal(km, locale)

/**
 * v1.37.0 (C9): in the week after the race goal, the run on race day against the target, or how to get it here when no
 * such run is recorded yet.
 */
@Composable
fun RaceResultCard(result: RaceResult) {
    val locale = currentLocale()
    val goal = result.goal
    val distance = stringResource(raceDistanceName(goal.distance))
    val day = Fmt.date(goal.date, locale)
    FoldableCard("plan-race-result", stringResource(R.string.race_result_title), Modifier.testTag(RACE_RESULT_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val run = result.run
            val seconds = result.seconds
            val diff = result.diffSeconds
            if (run == null || seconds == null || diff == null) {
                Text(stringResource(R.string.race_result_none, distance, day), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    stringResource(
                        R.string.race_result_line,
                        distance,
                        day,
                        Fmt.duration(seconds.toDouble()),
                        Fmt.twoDecimals(run.distanceM / 1000.0, locale),
                        Fmt.duration(goal.targetSeconds.toDouble()),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    when {
                        diff < 0 -> stringResource(R.string.race_result_faster, Fmt.duration(abs(diff).toDouble()))
                        diff == 0 -> stringResource(R.string.race_result_equal)
                        else -> stringResource(R.string.race_result_slower, Fmt.duration(diff.toDouble()))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (diff <= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
