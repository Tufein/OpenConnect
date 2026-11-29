package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Course
import nl.tufein.openconnect.core.Sport

const val ROUTE_CARD_TAG = "route-card"

/** What the route card can do; one bundle so the Plan tab's long parameter list grows by one, not five. */
data class RouteActions(
    val onPick: () -> Unit = {},
    val onSport: (Sport) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onClear: () -> Unit = {},
    /** v1.54.0 (B15): send over Bluetooth to the watch the app remembers; null while there is no such watch (the button stays away). */
    val onSendBluetooth: (() -> Unit)? = null,
    /** The percentage of the route the watch has confirmed while it goes over Bluetooth; null when nothing is being sent. */
    val sendingPercent: Int? = null,
)

/** The sports a course can be for: the ones a watch offers courses for, and the ones the app knows a pace for. */
val ROUTE_SPORTS = listOf(Sport.RUNNING, Sport.CYCLING, Sport.WALKING, Sport.HIKING)

/**
 * v1.39.0 (B8): a GPX route from somewhere else (a route planner, a friend, a race website) as a course on the watch. Pick
 * the file, say what sport it is for, then send it over USB into the watch's new-files folder, over Bluetooth to the watch the
 * app remembers (v1.54.0), or save it as a FIT file to copy yourself. Nothing leaves the phone except to the watch: the file
 * is read, turned into FIT and written to the watch or the chosen file.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteCard(route: Course?, actions: RouteActions) {
    val locale = currentLocale()
    FoldableCard("plan-route", stringResource(R.string.course_title), Modifier.testTag(ROUTE_CARD_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (route == null) {
                Text(
                    stringResource(R.string.course_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecondaryButton(onClick = actions.onPick, modifier = Modifier.fillMaxWidth().testTag("route-pick")) {
                    Text(stringResource(R.string.course_pick))
                }
                return@Column
            }
            Text(
                stringResource(R.string.course_loaded, route.name, Fmt.km(route.distanceM, locale), route.points.size),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("route-loaded"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (sport in ROUTE_SPORTS) {
                    PixelChip(
                        selected = route.sport == sport,
                        onClick = { actions.onSport(sport) },
                        label = { Text(stringResource(sportLabel(sport))) },
                        modifier = Modifier.testTag("route-sport-${sport.key}"),
                    )
                }
            }
            val sending = actions.sendingPercent != null
            PrimaryButton(onClick = actions.onSend, enabled = !sending, modifier = Modifier.fillMaxWidth().testTag("route-send")) {
                Text(stringResource(R.string.course_send))
            }
            // v1.54.0 (B15): the same course, without a cable
            actions.onSendBluetooth?.let { sendOverBluetooth ->
                SecondaryButton(onClick = sendOverBluetooth, enabled = !sending, modifier = Modifier.fillMaxWidth().testTag("route-send-bluetooth")) {
                    Text(stringResource(R.string.course_send_bluetooth))
                }
            }
            actions.sendingPercent?.let { percent ->
                Text(
                    stringResource(R.string.course_sending, percent),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("route-sending"),
                )
            }
            SecondaryButton(onClick = actions.onSave, modifier = Modifier.fillMaxWidth().testTag("route-save")) {
                Text(stringResource(R.string.course_save))
            }
            QuietButton(onClick = actions.onClear, modifier = Modifier.testTag("route-clear")) {
                Text(stringResource(R.string.course_clear))
            }
        }
    }
}
