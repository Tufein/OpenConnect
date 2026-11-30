// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps
import nl.tufein.openconnect.watch.AppsFailure
import nl.tufein.openconnect.watch.WatchAppsUi
import java.util.Locale

/**
 * v1.60.0 (B20): the Connect IQ apps on the current watch, as Garmin Connect lists them: watch faces, apps, activities,
 * widgets, data fields and music, each with its version and size, and the free space. The watch's own apps and
 * activities (the ones without a file) are counted, and shown on request. Only asking: nothing here changes the watch.
 */
@Composable
fun WatchAppsBody(
    ui: WatchAppsUi,
    watchName: String?,
    /** A sync or a send holds the link: the button waits. */
    busy: Boolean,
    onList: () -> Unit,
) {
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (watchName == null) {
            Text(stringResource(R.string.watch_apps_no_watch), style = small, color = quiet, modifier = Modifier.testTag("watch-apps-no-watch"))
            return@Column
        }
        Text(stringResource(R.string.watch_apps_note, watchName), style = small, color = quiet)
        SecondaryButton(
            onClick = onList,
            enabled = !ui.asking && !busy,
            modifier = Modifier.fillMaxWidth().testTag("watch-apps-list"),
        ) {
            Text(
                stringResource(
                    when {
                        ui.asking -> R.string.watch_apps_asking
                        ui.listing != null -> R.string.watch_apps_again
                        else -> R.string.watch_apps_list
                    },
                ),
            )
        }
        val failure = ui.failure
        if (failure != null) {
            Text(
                stringResource(
                    when (failure) {
                        AppsFailure.CANNOT_CONNECT -> R.string.watch_apps_cannot
                        AppsFailure.NO_ANSWER -> R.string.watch_apps_no_answer
                        AppsFailure.UNREADABLE -> R.string.watch_apps_unreadable
                        AppsFailure.BUSY -> R.string.watch_apps_busy
                    },
                ),
                style = small,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("watch-apps-failure"),
            )
        }
        val listing = ui.listing ?: return@Column
        AppsListing(listing, ui.atMillis)
    }
}

@Composable
private fun AppsListing(listing: GarminInstalledApps.Listing, atMillis: Long?) {
    val context = LocalContext.current
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var showOwn by rememberSaveable { mutableStateOf(false) }

    val facts = buildList {
        listing.freeBytes?.let { add(stringResource(R.string.watch_apps_free_space, watchAppSize(it))) }
        listing.freeSlots?.let { add(pluralStringResource(R.plurals.watch_apps_free_slots, it, it)) }
        atMillis?.let { add(stringResource(R.string.watch_apps_asked_at, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it)))) }
    }
    if (facts.isNotEmpty()) Text(facts.joinToString(", "), style = small, color = quiet, modifier = Modifier.testTag("watch-apps-free"))

    val fromStore = listing.apps.filter { !it.builtIn }
    val own = listing.apps.filter { it.builtIn }
    if (fromStore.isEmpty()) {
        Text(stringResource(R.string.watch_apps_none), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("watch-apps-none"))
    }
    Groups(fromStore, tag = "watch-apps-kind")
    if (own.isNotEmpty()) {
        Text(pluralStringResource(R.plurals.watch_apps_own, own.size, own.size), style = small, color = quiet, modifier = Modifier.testTag("watch-apps-own"))
        QuietButton(onClick = { showOwn = !showOwn }, modifier = Modifier.testTag("watch-apps-show-own")) {
            Text(stringResource(if (showOwn) R.string.watch_apps_hide_own else R.string.watch_apps_show_own))
        }
        if (showOwn) Groups(own, tag = "watch-apps-own-kind")
    }
}

/** One heading per kind, in the order of [GarminInstalledApps.Kind], with a line per app under it; [tag] starts each heading's tag. */
@Composable
private fun Groups(apps: List<GarminInstalledApps.App>, tag: String) {
    for ((kind, ofKind) in apps.groupBy { it.kind }.toSortedMap(compareBy { it.ordinal })) {
        Text(
            stringResource(kindTitle(kind), ofKind.size),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("$tag-${kind.name.lowercase()}"),
        )
        for (app in ofKind) {
            Text(
                appLine(app),
                style = MaterialTheme.typography.bodySmall,
                color = if (app.disabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun appLine(app: GarminInstalledApps.App): String {
    val parts = mutableListOf(app.name.ifBlank { stringResource(R.string.watch_apps_nameless) })
    app.version?.let { parts += stringResource(R.string.watch_apps_version, it) }
    app.sizeBytes?.let { parts += watchAppSize(it) }
    if (app.favorite) parts += stringResource(R.string.watch_apps_favorite)
    if (app.disabled) parts += stringResource(R.string.watch_apps_off)
    return parts.joinToString(", ")
}

private fun kindTitle(kind: GarminInstalledApps.Kind): Int = when (kind) {
    GarminInstalledApps.Kind.WATCH_FACE -> R.string.watch_apps_kind_face
    GarminInstalledApps.Kind.WATCH_APP -> R.string.watch_apps_kind_app
    GarminInstalledApps.Kind.ACTIVITY -> R.string.watch_apps_kind_activity
    GarminInstalledApps.Kind.WIDGET -> R.string.watch_apps_kind_widget
    GarminInstalledApps.Kind.DATA_FIELD -> R.string.watch_apps_kind_field
    GarminInstalledApps.Kind.MUSIC -> R.string.watch_apps_kind_music
    GarminInstalledApps.Kind.OTHER -> R.string.watch_apps_kind_other
}

/** Whole kilobytes below a megabyte, megabytes with one decimal above (in the phone's language), as a watch counts them (1024). */
internal fun watchAppSize(bytes: Long): String {
    val kilobytes = (bytes + 512) / 1024
    return if (kilobytes < 1024) "$kilobytes KB" else String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
}
