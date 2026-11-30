// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.BuildConfig
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.watch.ble.FeatureState
import nl.tufein.openconnect.core.watch.ble.WatchFeature
import nl.tufein.openconnect.watch.WatchCheck

/**
 * v1.59.0: the watch check. One line per watch feature: did this watch take part, and how far did it get, with the time.
 * "Copy the check" puts the same list as plain English text on the clipboard, to send to whoever builds the app; it holds
 * the watch's model and software and the states, nothing from a notification, an appointment, a place or a reading.
 */
@Composable
fun WatchCheckBody(report: WatchCheck.Report, onClear: () -> Unit = {}) {
    val context = LocalContext.current
    val time = android.text.format.DateFormat.getTimeFormat(context)
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.watch_check_note), style = small, color = quiet)
        val watch = report.watch
        Text(
            if (watch == null) stringResource(R.string.watch_check_no_watch) else stringResource(R.string.watch_check_watch, watch),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("watch-check-watch"),
        )
        for (feature in WatchFeature.entries) {
            val seen = report.features[feature]
            val name = stringResource(featureName(feature))
            val state = if (seen == null) {
                stringResource(R.string.watch_check_not_seen)
            } else {
                stringResource(stateText(seen.state), time.format(java.util.Date(seen.atMillis)))
            }
            val bad = seen?.state == FeatureState.PROBLEM || seen?.state == FeatureState.REFUSED
            Text(
                "${mark(seen?.state)} $name: $state",
                style = small,
                color = if (bad) MaterialTheme.colorScheme.error else quiet,
                modifier = Modifier.testTag("watch-check-${feature.key}"),
            )
        }
        SecondaryButton(
            onClick = {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                val text = WatchCheck.text(report, BuildConfig.VERSION_NAME)
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Cercis watch check", text))
                android.widget.Toast.makeText(context, R.string.watch_check_copied, android.widget.Toast.LENGTH_SHORT).show()
            },
            enabled = !report.isEmpty,
            modifier = Modifier.fillMaxWidth().testTag("watch-check-copy"),
        ) {
            Text(stringResource(R.string.watch_check_copy))
        }
        QuietButton(onClick = onClear, enabled = !report.isEmpty, modifier = Modifier.testTag("watch-check-clear")) {
            Text(stringResource(R.string.watch_check_clear))
        }
    }
}

/** Plain marks that every font has, as on the forwarding checks: the Handheld look has no icons. */
private fun mark(state: FeatureState?): String = when (state) {
    FeatureState.WORKS -> "[x]"
    FeatureState.ASKED -> "[~]"
    FeatureState.REFUSED -> "[-]"
    FeatureState.PROBLEM -> "[!]"
    null -> "[ ]"
}

private fun stateText(state: FeatureState): Int = when (state) {
    FeatureState.WORKS -> R.string.watch_check_works
    FeatureState.ASKED -> R.string.watch_check_asked
    FeatureState.REFUSED -> R.string.watch_check_refused
    FeatureState.PROBLEM -> R.string.watch_check_problem
}

private fun featureName(feature: WatchFeature): Int = when (feature) {
    WatchFeature.NOTIFICATIONS -> R.string.watch_check_f_notifications
    WatchFeature.CALENDAR -> R.string.watch_check_f_calendar
    WatchFeature.MUSIC -> R.string.watch_check_f_music
    WatchFeature.WEATHER -> R.string.watch_check_f_weather
    WatchFeature.FIND_PHONE -> R.string.watch_check_f_find_phone
    WatchFeature.FIND_WATCH -> R.string.watch_check_f_find_watch
    WatchFeature.HEART_RATE -> R.string.watch_check_f_heart_rate
    WatchFeature.STEPS -> R.string.watch_check_f_steps
    WatchFeature.CALORIES -> R.string.watch_check_f_calories
    WatchFeature.FLOORS -> R.string.watch_check_f_floors
    WatchFeature.BODY_BATTERY -> R.string.watch_check_f_body_battery
    WatchFeature.BREATHING -> R.string.watch_check_f_breathing
    WatchFeature.UPLOAD -> R.string.watch_check_f_upload
    WatchFeature.CONNECT_IQ -> R.string.watch_check_f_connect_iq
    WatchFeature.AUTO_SYNC -> R.string.watch_check_f_auto_sync
    WatchFeature.TIME -> R.string.watch_check_f_time
    WatchFeature.SETTINGS -> R.string.watch_check_f_settings
}
