package nl.tufein.openconnect.ui

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.watch.SkipReason
import nl.tufein.openconnect.notify.CheckState
import nl.tufein.openconnect.notify.ForwardAccess
import nl.tufein.openconnect.notify.ForwardCheckId
import nl.tufein.openconnect.notify.ForwardChecks
import nl.tufein.openconnect.notify.ForwardHint
import nl.tufein.openconnect.notify.ForwardPhase
import nl.tufein.openconnect.notify.ForwardTrail
import nl.tufein.openconnect.notify.ForwardUi
import nl.tufein.openconnect.sync.WorkManagerBackgroundSync
import nl.tufein.openconnect.sync.WorkManagerBleBackgroundSync
import nl.tufein.openconnect.watch.AutoSyncOutcome
import nl.tufein.openconnect.watch.AutoSyncSeen
import nl.tufein.openconnect.watch.BleSensor
import nl.tufein.openconnect.watch.CompanionState
import nl.tufein.openconnect.core.watch.BleSync
import nl.tufein.openconnect.watch.FindFailure
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.GarminStep
import nl.tufein.openconnect.watch.SyncFailure
import nl.tufein.openconnect.watch.SyncSource
import nl.tufein.openconnect.watch.SyncStatus
import nl.tufein.openconnect.watch.WatchFinding
import nl.tufein.openconnect.watch.WatchInfo
import nl.tufein.openconnect.watch.WatchUi
import nl.tufein.openconnect.watch.bluetoothPermissions
import nl.tufein.openconnect.watch.hasBluetoothPermissions
import nl.tufein.openconnect.watch.hasCalendarPermission

@Composable
fun WatchScreen(
    ui: WatchUi,
    /** The charge of the watch and the ring, shown at the top. */
    battery: BatteriesUi = BatteriesUi(),
    onBack: () -> Unit,
    onSearchUsb: () -> Unit,
    onRead: (WatchInfo) -> Unit,
    onScan: () -> Unit,
    onConnect: (BleSensor) -> Unit,
    onStopLive: () -> Unit,
    onSaveLive: (name: String) -> Unit,
    onAutoLive: (Boolean) -> Unit = {},
    onReadFolder: (Uri) -> Unit,
    onFindGarmin: () -> Unit = {},
    onStopFindGarmin: () -> Unit = {},
    onSyncGarmin: (GarminBleWatch) -> Unit = {},
    onForgetGarmin: () -> Unit = {},
    onUseGarmin: (GarminBleWatch) -> Unit = {},
    onForgetOtherGarmin: (GarminBleWatch) -> Unit = {},
    onGarminArchive: (Boolean) -> Unit = {},
    onGarminFindPhone: (Boolean) -> Unit = {},
    onGarminCalendar: (Boolean) -> Unit = {},
    onGarminMusic: (Boolean) -> Unit = {},
    onGarminWeather: (Boolean) -> Unit = {},
    onGarminLiveSteps: (Boolean) -> Unit = {},
    onGarminLiveStats: (Boolean) -> Unit = {},
    onSearchWeatherPlace: (String) -> Unit = {},
    onChooseWeatherPlace: (nl.tufein.openconnect.core.weather.WeatherPlace) -> Unit = {},
    onForgetWeatherPlace: () -> Unit = {},
    onFindMyWatch: () -> Unit = {},
    onStopFindMyWatch: () -> Unit = {},
    onGarminBackground: (Boolean) -> Unit = {},
    /** v2.4.1 (B3): ask Android again to link the remembered watch (the status line's button). */
    onCompanionRepair: () -> Unit = {},
    /** v1.61.0 (B21): sync when the watch asks for it. */
    onWatchAutoSync: (Boolean) -> Unit = {},
    forward: ForwardUi = ForwardUi(),
    /** What forwarding did, line by line, for "What is happening?". */
    forwardLog: List<ForwardTrail.Line> = emptyList(),
    onForwardEnabled: (Boolean) -> Unit = {},
    onForwardApps: () -> Unit = {},
    onForwardTest: () -> Unit = {},
    onForwardReconnect: () -> Unit = {},
    onForwardHide: (Boolean) -> Unit = {},
    onForwardScreenOff: (Boolean) -> Unit = {},
    /** Asked whenever the screen is shown again, so a permission given in Android's settings is noticed. */
    onForwardRefresh: () -> Unit = {},
    /** v1.60.0 (B20): asks the current watch for its Connect IQ apps. */
    onListWatchApps: () -> Unit = {},
    /** v1.59.0: which watch features the watch has taken part in, and a way to start the check over. */
    watchCheck: nl.tufein.openconnect.watch.WatchCheck.Report = nl.tufein.openconnect.watch.WatchCheck.Report(),
    onClearWatchCheck: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
) {
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        permissionDenied = !granted.values.all { it }
        if (!permissionDenied) onScan()
    }
    // The Garmin card asks for the same permissions, then carries on with what was tapped.
    var afterGarminPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val garminPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        permissionDenied = !granted.values.all { it }
        if (!permissionDenied) afterGarminPermission?.invoke()
        afterGarminPermission = null
    }
    fun withBluetooth(action: () -> Unit) {
        if (hasBluetoothPermissions(context)) {
            action()
        } else {
            afterGarminPermission = action
            garminPermissionLauncher.launch(bluetoothPermissions())
        }
    }
    // v1.42.0 (B4): the calendar switch asks Android's calendar permission first and only switches on when it is given
    var calendarDenied by remember { mutableStateOf(false) }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        calendarDenied = !granted
        if (granted) onGarminCalendar(true)
    }
    fun withCalendar(on: Boolean) {
        calendarDenied = false
        if (!on || hasCalendarPermission(context)) onGarminCalendar(on) else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) onReadFolder(tree)
    }
    val liveName = stringResource(R.string.watch_live_name)

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PixelIconButton(onClick = onBack) {
                PixelIcon(PixelIcons.ArrowLeft, contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(R.string.watch_title), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        }
        item {
            BatteryCard(battery)
        }
        item {
            FoldableCard("watch-ble", stringResource(R.string.watch_ble_title), accent = MaterialTheme.colorScheme.primary) {
                Text(stringResource(R.string.watch_ble_body), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.watch_ble_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                GarminBleControls(
                    ui = ui,
                    permissionDenied = permissionDenied,
                    onFind = { withBluetooth(onFindGarmin) },
                    onStopFind = onStopFindGarmin,
                    onSync = { watch -> withBluetooth { onSyncGarmin(watch) } },
                    onForget = onForgetGarmin,
                    onUse = onUseGarmin,
                    onForgetOther = onForgetOtherGarmin,
                    onArchive = onGarminArchive,
                    onFindPhone = onGarminFindPhone,
                    onCalendar = { on -> withCalendar(on) },
                    calendarDenied = calendarDenied,
                    onMusic = onGarminMusic,
                    onWeather = onGarminWeather,
                    onLiveSteps = onGarminLiveSteps,
                    onLiveStats = onGarminLiveStats,
                    onSearchWeatherPlace = onSearchWeatherPlace,
                    onChooseWeatherPlace = onChooseWeatherPlace,
                    onForgetWeatherPlace = onForgetWeatherPlace,
                    onFindMyWatch = { withBluetooth(onFindMyWatch) },
                    onStopFindMyWatch = onStopFindMyWatch,
                    onBackground = onGarminBackground,
                    onRepairCompanion = onCompanionRepair,
                    onAutoSync = onWatchAutoSync,
                )
            }
        }
        item {
            FoldableCard("watch-forward", stringResource(R.string.forward_title)) {
                ForwardControls(
                    ui = forward,
                    log = forwardLog,
                    onEnabled = { on -> withBluetoothThen(on, ::withBluetooth, onForwardEnabled) },
                    onApps = onForwardApps,
                    onTest = onForwardTest,
                    onReconnect = onForwardReconnect,
                    onHide = onForwardHide,
                    onScreenOff = onForwardScreenOff,
                    onAllowBluetooth = { withBluetooth(onForwardRefresh) },
                    onRefresh = onForwardRefresh,
                )
            }
        }
        item {
            // v1.60.0 (B20): folded until opened; the watch is only asked when the person presses the button
            FoldableCard("watch-apps", stringResource(R.string.watch_apps_title), initiallyOpen = false) {
                WatchAppsBody(
                    ui.garmin.apps,
                    ui.garmin.remembered?.name,
                    busy = ui.sync is SyncStatus.Running,
                    onList = { withBluetooth(onListWatchApps) },
                )
            }
        }
        item {
            // v1.59.0: folded until opened, so the screen stays as it was for anyone not trying features out
            FoldableCard("watch-check", stringResource(R.string.watch_check_title), initiallyOpen = false) {
                WatchCheckBody(watchCheck, onClearWatchCheck)
            }
        }
        item {
            FoldableCard("watch-together", stringResource(R.string.watch_together_title)) {
                Text(stringResource(R.string.watch_together_body), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            FoldableCard("watch-usb", stringResource(R.string.watch_usb_title)) {
                Text(stringResource(R.string.watch_usb_body), style = MaterialTheme.typography.bodyMedium)
                UsbControls(ui, onSearchUsb, onRead)
            }
        }
        item {
            FoldableCard("watch-folder", stringResource(R.string.watch_folder_title)) {
                Text(stringResource(R.string.watch_folder_body), style = MaterialTheme.typography.bodyMedium)
                SecondaryButton(
                    onClick = { folderPicker.launch(null) },
                    enabled = ui.sync !is SyncStatus.Running,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.watch_folder_pick)) }
            }
        }
        item {
            FoldableCard("watch-live", stringResource(R.string.watch_live_title)) {
                Text(stringResource(R.string.watch_live_body), style = MaterialTheme.typography.bodyMedium)
                SwitchRow(checked = ui.autoLive, onCheckedChange = onAutoLive) {
                    Text(stringResource(R.string.watch_live_auto), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(R.string.watch_live_auto_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LiveControls(
                    live = ui.live,
                    permissionDenied = permissionDenied,
                    onScan = {
                        if (hasBluetoothPermissions(context)) onScan() else permissionLauncher.launch(bluetoothPermissions())
                    },
                    onConnect = onConnect,
                    onStop = onStopLive,
                    onSave = { onSaveLive(liveName) },
                )
            }
        }
        item {
            Text(
                stringResource(R.string.watch_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Switching forwarding on first asks for the Bluetooth permission (the connection needs it), then for the permission to
 * show the persistent notification on Android 13 and newer. Switching off needs nothing.
 */
private fun withBluetoothThen(on: Boolean, withBluetooth: (() -> Unit) -> Unit, set: (Boolean) -> Unit) {
    if (on) withBluetooth { set(true) } else set(false)
}

@Composable
private fun ForwardControls(
    ui: ForwardUi,
    log: List<ForwardTrail.Line>,
    onEnabled: (Boolean) -> Unit,
    onApps: () -> Unit,
    onTest: () -> Unit,
    onReconnect: () -> Unit,
    onHide: (Boolean) -> Unit,
    onScreenOff: (Boolean) -> Unit,
    onAllowBluetooth: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    // Notification access and the Bluetooth permission are given in Android's own screens: look again on return.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        onRefresh()
        onPauseOrDispose { }
    }
    // The persistent notification needs Android 13's notification permission; without it forwarding works but shows none.
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onEnabled(true) }
    Text(stringResource(R.string.forward_body), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.forward_one_phone), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
    SwitchRow(
        checked = ui.enabled,
        onCheckedChange = { on ->
            val needsAsk = on && android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (needsAsk) notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else onEnabled(on)
        },
    ) {
        Text(stringResource(R.string.forward_switch), style = MaterialTheme.typography.bodyMedium)
    }
    if (!ui.enabled) return

    when (ui.phase) {
        ForwardPhase.NEEDS_ACCESS -> {
            Text(stringResource(R.string.forward_needs_access), style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(onClick = { context.startActivity(ForwardAccess.accessSettingsIntent(context)) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.forward_allow_access))
            }
            if (ForwardAccess.mayNeedRestrictedSettings) {
                Text(stringResource(R.string.forward_restricted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SecondaryButton(onClick = { context.startActivity(ForwardAccess.appDetailsIntent(context)) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.forward_open_app_info))
                }
            }
        }
        ForwardPhase.NEEDS_WATCH -> Text(stringResource(R.string.forward_needs_watch), style = MaterialTheme.typography.bodyMedium)
        ForwardPhase.NEEDS_BLUETOOTH -> {
            Text(stringResource(R.string.forward_needs_bluetooth), style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(onClick = onAllowBluetooth, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.forward_allow_bluetooth)) }
        }
        ForwardPhase.CONNECTING -> {
            Text(stringResource(R.string.forward_connecting, ui.watchName.orEmpty()), style = MaterialTheme.typography.bodyMedium)
            PixelProgress(Modifier.fillMaxWidth())
        }
        ForwardPhase.CONNECTED -> {
            Text(stringResource(R.string.forward_connected, ui.watchName.orEmpty()), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.forward_sent_count, ui.sent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ui.lastSentAt?.let { at ->
                Text(stringResource(R.string.forward_last_sent, Fmt.time(at)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ForwardPhase.WAITING -> {
            val watch = ui.watchName ?: stringResource(R.string.forward_watch_fallback)
            Text(
                if (ui.error.isNullOrBlank()) stringResource(R.string.forward_waiting, watch) else stringResource(R.string.forward_waiting_detail, watch, ui.error),
                style = MaterialTheme.typography.bodyMedium,
            )
            SecondaryButton(onClick = onReconnect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.forward_try_now)) }
        }
        ForwardPhase.PROBLEM -> {
            val watch = ui.watchName ?: stringResource(R.string.forward_watch_fallback)
            Text(stringResource(R.string.forward_problem, watch, ui.error.orEmpty()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            SecondaryButton(onClick = onReconnect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.forward_try_now)) }
        }
        ForwardPhase.OFF -> Unit
    }
    ForwardHints(ui)

    SecondaryButton(onClick = onApps, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.forward_choose_apps, ui.apps.size))
    }
    if (ui.phase == ForwardPhase.CONNECTED) {
        SecondaryButton(onClick = onTest, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.forward_test)) }
    }
    SwitchRow(checked = ui.hideContent, onCheckedChange = onHide) {
        Text(stringResource(R.string.forward_hide), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.forward_hide_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SwitchRow(checked = ui.onlyWhenScreenOff, onCheckedChange = onScreenOff) {
        Text(stringResource(R.string.forward_screen_off), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.forward_screen_off_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // "It did not arrive" has an answer: the reason the last notification was held back
    ui.lastSkipped?.let { reason ->
        Text(
            stringResource(R.string.forward_skipped, stringResource(skipText(reason))),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    ForwardDetails(ui, log)
}

/** What to try, picked from what the steps found: the first thing a person wants to know when it does not work. */
@Composable
private fun ForwardHints(ui: ForwardUi) {
    val context = LocalContext.current
    for (hint in ForwardChecks.hints(ui, ForwardAccess.garminConnectInstalled(context))) {
        Text(stringResource(hintText(hint)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        when (hint) {
            ForwardHint.LISTENER_NOT_STARTED ->
                SecondaryButton(onClick = { context.startActivity(ForwardAccess.accessSettingsIntent(context)) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.forward_allow_access))
                }
            ForwardHint.ALLOW_OWN_NOTIFICATION ->
                SecondaryButton(onClick = { context.startActivity(ForwardAccess.notificationSettingsIntent(context)) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.forward_open_notification_settings))
                }
            ForwardHint.BATTERY ->
                SecondaryButton(onClick = { context.startActivity(ForwardAccess.batterySettingsIntent()) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.forward_open_battery))
                }
            else -> Unit
        }
    }
}

private fun hintText(hint: ForwardHint): Int = when (hint) {
    ForwardHint.LISTENER_NOT_STARTED -> R.string.forward_hint_listener
    ForwardHint.NOTHING_SEEN -> R.string.forward_hint_nothing_seen
    ForwardHint.CLOSE_GARMIN_CONNECT -> R.string.forward_hint_garmin_connect
    ForwardHint.BATTERY -> R.string.forward_hint_battery
    ForwardHint.WATCH_NOT_ASKING -> R.string.forward_hint_not_asking
    ForwardHint.WATCH_SAID_NO -> R.string.forward_hint_said_no
    ForwardHint.WATCH_IGNORES -> R.string.forward_hint_ignores
    ForwardHint.WATCH_SILENT -> R.string.forward_hint_silent
    ForwardHint.CHOOSE_APPS -> R.string.forward_hint_choose_apps
    ForwardHint.ALLOW_OWN_NOTIFICATION -> R.string.forward_hint_own_notification
}

/**
 * "What is happening?": every step a notification goes through with where it stands, how many were held back and why,
 * and the last lines of the log, which can be copied. Folded away until asked for.
 */
@Composable
private fun ForwardDetails(ui: ForwardUi, log: List<ForwardTrail.Line>) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    SecondaryButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (open) R.string.forward_details_hide else R.string.forward_details_show))
    }
    if (!open) return

    for (check in ForwardChecks.of(ui)) {
        val label = stringResource(checkLabel(check.id))
        val detail = when (check.id) {
            ForwardCheckId.CONNECTION -> when {
                ui.phase == ForwardPhase.CONNECTING -> ui.connectStep?.let { stringResource(stepText(it)) }
                else -> check.detail
            }
            ForwardCheckId.DELIVERY ->
                if (ui.notify.announced > 0) stringResource(R.string.forward_check_delivery_detail, ui.notify.announced, ui.notify.acknowledged, ui.notify.asked, ui.notify.answered) else null
            ForwardCheckId.SEEN -> check.detail?.let { stringResource(R.string.forward_check_seen_detail, it) }
            else -> check.detail
        }
        Text(
            "${checkMark(check.state)} $label" + (detail?.let { ": $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = if (check.state == CheckState.FAIL) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (ui.notify.waiting > 0) {
        Text(
            stringResource(R.string.forward_check_waiting, ui.notify.waiting),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (ui.skippedBy.isNotEmpty()) {
        val top = ui.skippedBy.entries.sortedByDescending { it.value }.take(4)
        val words = top.map { stringResource(skipText(it.key)) } // read here: stringResource cannot be called inside a lambda
        val counts = top.indices.joinToString(", ") { "${words[it]} ×${top[it].value}" }
        Text(stringResource(R.string.forward_skipped_counts, counts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val header = stringResource(R.string.forward_log_header)
    val shown = log.takeLast(LOG_LINES_SHOWN)
    if (shown.isEmpty()) {
        Text(stringResource(R.string.forward_log_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text(
            ForwardTrail.format(shown, header),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SecondaryButton(
        onClick = {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(header, ForwardTrail.format(log, header)))
            android.widget.Toast.makeText(context, R.string.forward_log_copied, android.widget.Toast.LENGTH_SHORT).show()
        },
        enabled = log.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.forward_log_copy))
    }
}

private const val LOG_LINES_SHOWN = 14

/** Plain marks that every font has: the Handheld look has no icons. */
private fun checkMark(state: CheckState): String = when (state) {
    CheckState.OK -> "[x]"
    CheckState.WARN -> "[~]"
    CheckState.FAIL -> "[!]"
    CheckState.WAIT -> "[…]"
    CheckState.UNKNOWN -> "[ ]"
}

private fun checkLabel(id: ForwardCheckId): Int = when (id) {
    ForwardCheckId.ACCESS -> R.string.forward_check_access
    ForwardCheckId.LISTENER -> R.string.forward_check_listener
    ForwardCheckId.SEEN -> R.string.forward_check_seen
    ForwardCheckId.BLUETOOTH -> R.string.forward_check_bluetooth
    ForwardCheckId.OWN_NOTIFICATION -> R.string.forward_check_own_notification
    ForwardCheckId.WATCH_KNOWN -> R.string.forward_check_watch_known
    ForwardCheckId.CONNECTION -> R.string.forward_check_connection
    ForwardCheckId.WATCH_ASKED -> R.string.forward_check_watch_asked
    ForwardCheckId.DELIVERY -> R.string.forward_check_delivery
}

private fun stepText(step: GarminStep): Int = when (step) {
    GarminStep.PAIRING -> R.string.forward_step_pairing
    GarminStep.CONNECTING -> R.string.forward_step_connecting
    GarminStep.HANDSHAKE -> R.string.forward_step_handshake
}

private fun skipText(reason: SkipReason): Int = when (reason) {
    SkipReason.OFF -> R.string.forward_skip_off
    SkipReason.OWN_APP -> R.string.forward_skip_own_app
    SkipReason.APP_NOT_CHOSEN -> R.string.forward_skip_app_not_chosen
    SkipReason.ONGOING -> R.string.forward_skip_ongoing
    SkipReason.GROUP_SUMMARY -> R.string.forward_skip_group_summary
    SkipReason.LOCAL_ONLY -> R.string.forward_skip_local_only
    SkipReason.CALL -> R.string.forward_skip_call
    SkipReason.LOW_IMPORTANCE -> R.string.forward_skip_low_importance
    SkipReason.DO_NOT_DISTURB -> R.string.forward_skip_do_not_disturb
    SkipReason.EMPTY -> R.string.forward_skip_empty
    SkipReason.SCREEN_ON -> R.string.forward_skip_screen_on
    SkipReason.DUPLICATE -> R.string.forward_skip_duplicate
    SkipReason.NOT_CONNECTED -> R.string.forward_skip_not_connected
    SkipReason.WATCH_OFF -> R.string.forward_skip_watch_off
}

@Composable
private fun UsbControls(ui: WatchUi, onSearch: () -> Unit, onRead: (WatchInfo) -> Unit) {
    val running = ui.sync is SyncStatus.Running
    if (ui.watches.isEmpty()) {
        Text(stringResource(R.string.watch_usb_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (watch in ui.watches) {
        PrimaryButton(onClick = { onRead(watch) }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.watch_read_button, watch.name))
        }
    }
    SecondaryButton(onClick = onSearch, enabled = !running, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.watch_usb_search))
    }
    // v2.4.1 (B3): a presence run is the same Bluetooth sync, so its result shows here too, not on the USB card
    if (ui.syncSource != SyncSource.GARMIN_BLE && ui.syncSource != SyncSource.PRESENCE) SyncResult(ui.sync, ui.syncSource)
}

@Composable
private fun GarminBleControls(
    ui: WatchUi,
    permissionDenied: Boolean,
    onFind: () -> Unit,
    onStopFind: () -> Unit,
    onSync: (GarminBleWatch) -> Unit,
    onForget: () -> Unit,
    onUse: (GarminBleWatch) -> Unit = {},
    onForgetOther: (GarminBleWatch) -> Unit = {},
    onArchive: (Boolean) -> Unit,
    onBackground: (Boolean) -> Unit,
    /** v2.4.1 (B3): ask Android again to link the remembered watch. */
    onRepairCompanion: () -> Unit = {},
    onFindPhone: (Boolean) -> Unit,
    onCalendar: (Boolean) -> Unit = {},
    calendarDenied: Boolean = false,
    onMusic: (Boolean) -> Unit = {},
    onWeather: (Boolean) -> Unit = {},
    onLiveSteps: (Boolean) -> Unit = {},
    onLiveStats: (Boolean) -> Unit = {},
    onSearchWeatherPlace: (String) -> Unit = {},
    onChooseWeatherPlace: (nl.tufein.openconnect.core.weather.WeatherPlace) -> Unit = {},
    onForgetWeatherPlace: () -> Unit = {},
    onFindMyWatch: () -> Unit = {},
    onStopFindMyWatch: () -> Unit = {},
    onAutoSync: (Boolean) -> Unit = {},
) {
    val g = ui.garmin
    val running = ui.sync is SyncStatus.Running
    g.remembered?.let { watch ->
        PrimaryButton(onClick = { onSync(watch) }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.watch_ble_sync, watch.name))
        }
        // v1.53.0 (B13): the phone makes this watch ring; while it is asking or ringing the same button stops it
        val looking = g.finding != WatchFinding.IDLE
        SecondaryButton(
            onClick = if (looking) onStopFindMyWatch else onFindMyWatch,
            enabled = looking || !running,
            modifier = Modifier.fillMaxWidth().testTag("watch-find-my-watch"),
        ) { Text(stringResource(if (looking) R.string.watch_find_my_watch_stop else R.string.watch_find_my_watch)) }
        val line = when {
            g.finding == WatchFinding.ASKING -> R.string.watch_find_my_watch_asking
            g.finding == WatchFinding.RINGING -> R.string.watch_find_my_watch_ringing
            g.findFailure == FindFailure.CANNOT_CONNECT -> R.string.watch_find_my_watch_cannot
            g.findFailure == FindFailure.NO_ANSWER -> R.string.watch_find_my_watch_no_answer
            g.findFailure == FindFailure.REFUSED -> R.string.watch_find_my_watch_refused
            else -> null
        }
        if (line != null) {
            Text(
                stringResource(line),
                style = MaterialTheme.typography.bodySmall,
                color = if (g.findFailure != null && !looking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("watch-find-my-watch-line"),
            )
        }
    }
    SecondaryButton(
        onClick = if (g.searching) onStopFind else onFind,
        enabled = !running,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(if (g.searching) R.string.watch_ble_stop else R.string.watch_ble_find)) }
    if (permissionDenied) {
        Text(stringResource(R.string.watch_live_permission), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    if (g.searching && g.found.isEmpty()) {
        Text(stringResource(R.string.watch_ble_searching), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // what the search covers, once there is a search: kept out of the card's top so the cards below it stay where they were
    if (g.searching || g.found.isNotEmpty()) {
        Text(stringResource(R.string.watch_ble_families), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    OtherWatches(g.others, running, onUse, onForgetOther)
    val known = setOfNotNull(g.remembered?.address) + g.others.map { it.address }
    for (watch in g.found.filter { it.address !in known }) {
        SecondaryButton(onClick = { onSync(watch) }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text(if (watch.paired) stringResource(R.string.watch_ble_paired, watch.name) else watch.name)
        }
        // a model that is not on the list the sync was made for says so, instead of promising what nobody has tried
        when (watch.bleSync) {
            BleSync.UNKNOWN -> BleHint(R.string.watch_ble_hint_unknown)
            BleSync.NEEDS_NEWER_PROTOCOL -> BleHint(R.string.watch_ble_hint_newer)
            else -> Unit
        }
    }
    g.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (running && (ui.syncSource == SyncSource.GARMIN_BLE || ui.syncSource == SyncSource.PRESENCE) && g.step != null) {
        Text(
            when (g.step) {
                GarminStep.PAIRING -> stringResource(R.string.watch_ble_step_pairing)
                GarminStep.CONNECTING -> stringResource(R.string.watch_ble_step_connecting)
                GarminStep.HANDSHAKE -> stringResource(R.string.watch_ble_step_handshake)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        PixelProgress(Modifier.fillMaxWidth())
    } else if (ui.syncSource == SyncSource.GARMIN_BLE || ui.syncSource == SyncSource.PRESENCE) {
        SyncResult(ui.sync, ui.syncSource)
    }
    SwitchRow(checked = g.archiveAfterRead, onCheckedChange = onArchive) {
        Text(stringResource(R.string.watch_ble_archive), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_ble_archive_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SwitchRow(checked = g.background, onCheckedChange = onBackground, enabled = g.remembered != null) {
        Text(stringResource(R.string.watch_ble_background), style = MaterialTheme.typography.bodyMedium)
        // v2.4.1: both jobs' periods come from their constants, so this note cannot drift from what is scheduled
        Text(
            stringResource(
                R.string.watch_ble_background_note,
                WorkManagerBleBackgroundSync.INTERVAL_HOURS,
                WorkManagerBackgroundSync.INTERVAL_MINUTES,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    CompanionStatusLine(g, onRepairCompanion)
    // v1.61.0 (B21): the watch asks over the connection notifications keep open; the line says when it last asked
    SwitchRow(checked = g.autoSync, onCheckedChange = onAutoSync, modifier = Modifier.testTag("watch-auto-sync")) {
        Text(stringResource(R.string.watch_auto_sync), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_auto_sync_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (g.autoSync) AutoSyncLine(g.autoSyncSeen)
    SwitchRow(checked = g.findPhone, onCheckedChange = onFindPhone, modifier = Modifier.testTag("watch-find-phone")) {
        Text(stringResource(R.string.watch_find_phone), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_find_phone_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SwitchRow(checked = g.calendar, onCheckedChange = onCalendar, modifier = Modifier.testTag("watch-calendar")) {
        Text(stringResource(R.string.watch_calendar), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_calendar_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (calendarDenied) {
        Text(
            stringResource(R.string.watch_calendar_denied),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("watch-calendar-denied"),
        )
    }
    // v1.45.0 (B6): no permission to ask; the note says the track needs the notification access forwarding uses
    SwitchRow(checked = g.music, onCheckedChange = onMusic, modifier = Modifier.testTag("watch-music")) {
        Text(stringResource(R.string.watch_music), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_music_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // v1.51.0: the watch names the place itself, so there is no permission to ask; the line shows the last weather it was given
    SwitchRow(checked = g.weather, onCheckedChange = onWeather, modifier = Modifier.testTag("watch-weather")) {
        Text(stringResource(R.string.watch_weather), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_weather_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (g.weather) {
        val sent = g.lastWeather
        Text(
            if (sent == null) {
                stringResource(R.string.watch_weather_none)
            } else {
                val language = LocalConfiguration.current.locales[0].language
                val sky = nl.tufein.openconnect.core.weather.Sky.entries.firstOrNull { it.key == sent.skyKey }
                    ?.let { nl.tufein.openconnect.core.weather.WeatherWords.forLanguage(language).of(it).lowercase() }
                val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(sent.atMillis))
                if (sky == null) stringResource(R.string.watch_weather_last_plain, sent.tempC, time) else stringResource(R.string.watch_weather_last, sent.tempC, sky, time)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("watch-weather-last"),
        )
        WeatherPlaceBody(g, onSearchWeatherPlace, onChooseWeatherPlace, onForgetWeatherPlace)
    }
    // v1.57.0: the steps the watch counts today, live; no permission, and the count stays in memory
    SwitchRow(checked = g.liveSteps, onCheckedChange = onLiveSteps, modifier = Modifier.testTag("watch-live-steps")) {
        Text(stringResource(R.string.watch_live_steps), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_live_steps_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (g.liveSteps) {
        val steps = g.lastSteps
        Text(
            if (steps == null) {
                stringResource(R.string.watch_live_steps_none)
            } else {
                val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(steps.atMillis))
                val count = java.text.NumberFormat.getIntegerInstance().format(steps.steps)
                if (steps.goal == null) {
                    stringResource(R.string.watch_live_steps_last_plain, count, time)
                } else {
                    stringResource(R.string.watch_live_steps_last, count, java.text.NumberFormat.getIntegerInstance().format(steps.goal), time)
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("watch-live-steps-last"),
        )
    }
    // v1.58.0: calories, floors, Body Battery and breathing, live; each line only once the watch has reported that value
    SwitchRow(checked = g.liveStats, onCheckedChange = onLiveStats, modifier = Modifier.testTag("watch-live-stats")) {
        Text(stringResource(R.string.watch_live_stats), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.watch_live_stats_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (g.liveStats) {
        LiveStatsLines(g.lastStats)
    }
    if (g.remembered != null && !running) {
        QuietButton(onClick = onForget) { Text(stringResource(R.string.watch_ble_forget)) }
    }
}

/**
 * v1.58.0: what the watch reported of the calories, floors, Body Battery and breathing, one line each with its own time,
 * or one line saying that nothing has come yet. Memory only: this is health data.
 */
@Composable
private fun LiveStatsLines(stats: nl.tufein.openconnect.core.watch.ble.LiveStats) {
    val context = LocalContext.current
    val time = { atMillis: Long -> android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(atMillis)) }
    val number = java.text.NumberFormat.getIntegerInstance()
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    if (stats.isEmpty) {
        Text(stringResource(R.string.watch_live_stats_none), style = style, color = color, modifier = Modifier.testTag("watch-live-stats-none"))
        return
    }
    stats.calories?.let { seen ->
        // local copies: a property of a class from the core module cannot be smart-cast
        val total = seen.value.total
        val active = seen.value.active
        Text(
            if (active == null) {
                stringResource(R.string.watch_live_stats_calories_plain, number.format(total), time(seen.atMillis))
            } else {
                stringResource(R.string.watch_live_stats_calories, number.format(total), number.format(active), time(seen.atMillis))
            },
            style = style, color = color, modifier = Modifier.testTag("watch-live-stats-calories"),
        )
    }
    stats.floors?.let { seen ->
        val climbed = seen.value.climbed
        val descended = seen.value.descended
        val goal = seen.value.goal
        Text(
            if (goal == null) {
                stringResource(R.string.watch_live_stats_floors_plain, number.format(climbed), number.format(descended), time(seen.atMillis))
            } else {
                stringResource(R.string.watch_live_stats_floors, number.format(climbed), number.format(descended), number.format(goal), time(seen.atMillis))
            },
            style = style, color = color, modifier = Modifier.testTag("watch-live-stats-floors"),
        )
    }
    stats.bodyBattery?.let { seen ->
        Text(
            stringResource(R.string.watch_live_stats_battery, number.format(seen.value), time(seen.atMillis)),
            style = style, color = color, modifier = Modifier.testTag("watch-live-stats-battery"),
        )
    }
    stats.breathing?.let { seen ->
        Text(
            stringResource(R.string.watch_live_stats_breathing, number.format(seen.value), time(seen.atMillis)),
            style = style, color = color, modifier = Modifier.testTag("watch-live-stats-breathing"),
        )
    }
}

/**
 * v1.47.0 (B11): the watches synced before. A tap makes one the current watch (sync, notifications, music and the
 * battery then go to that one) without syncing; it syncs with the big button above, as always.
 */
@Composable
private fun OtherWatches(
    others: List<GarminBleWatch>,
    running: Boolean,
    onUse: (GarminBleWatch) -> Unit,
    onForget: (GarminBleWatch) -> Unit,
) {
    if (others.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag("watch-others"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.watch_others_title), style = MaterialTheme.typography.titleSmall)
        for (watch in others) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SecondaryButton(
                    onClick = { onUse(watch) },
                    enabled = !running,
                    modifier = Modifier.weight(1f).testTag("watch-use-" + watch.address),
                ) { Text(stringResource(R.string.watch_others_use, watch.name)) }
                QuietButton(onClick = { onForget(watch) }, enabled = !running, modifier = Modifier.testTag("watch-forget-" + watch.address)) {
                    Text(stringResource(R.string.watch_others_forget))
                }
            }
        }
        Text(stringResource(R.string.watch_others_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BleHint(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SyncResult(sync: SyncStatus, source: SyncSource) {
    val ble = source == SyncSource.GARMIN_BLE || source == SyncSource.PRESENCE
    when (sync) {
        SyncStatus.Idle -> Unit
        is SyncStatus.Running -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sync.total == 0) {
                Text(stringResource(R.string.watch_sync_opening), style = MaterialTheme.typography.bodyMedium)
                PixelProgress(Modifier.fillMaxWidth())
            } else {
                Text(stringResource(R.string.watch_sync_progress, minOf(sync.done + 1, sync.total), sync.total), style = MaterialTheme.typography.bodyMedium)
                PixelProgress(progress = { sync.done / sync.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                Text(sync.current, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is SyncStatus.Done -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val r = sync.report
            Text(stringResource(R.string.watch_done_title, sync.device), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.watch_done_files, r.filesRead, r.filesSkipped), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.watch_done_activities, r.activitiesAdded, r.activitiesKnown), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.watch_done_days, r.daysUpdated, r.nightsUpdated), style = MaterialTheme.typography.bodyMedium)
            if (r.errors.isNotEmpty()) {
                Text(stringResource(R.string.watch_done_errors, r.errors.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Text(r.errors.take(3).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is SyncStatus.Failed -> Text(
            when (sync.reason) {
                SyncFailure.NOT_FOUND -> stringResource(R.string.watch_fail_not_found)
                SyncFailure.NO_PERMISSION -> stringResource(R.string.watch_fail_permission)
                SyncFailure.CANNOT_OPEN ->
                    if (ble) stringResource(R.string.watch_fail_ble_open, sync.detail ?: "") else stringResource(R.string.watch_fail_open)
                SyncFailure.NO_FILES -> stringResource(if (ble) R.string.watch_fail_ble_files else R.string.watch_fail_files)
                SyncFailure.NO_FILES_IN_FOLDER -> stringResource(R.string.watch_fail_folder_files)
                SyncFailure.NOT_PAIRED -> stringResource(R.string.watch_fail_not_paired)
                SyncFailure.OTHER -> stringResource(R.string.watch_fail_other, sync.detail ?: "")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * v2.4.1 (B3): where the CompanionDeviceManager association stands, under the background switch that asks for it.
 * Without a remembered watch the switch above stays greyed, and this line says why. A failure shows this app's own
 * localized line first, then the system's words untranslated (Android gives no localized error to show instead);
 * while the switch is on, *Link again* asks once more. A run the presence event scheduled lands in the log as its
 * own source, so the night test can be read back without a notification from the app.
 */
@Composable
private fun CompanionStatusLine(g: GarminBleUi, onRepair: () -> Unit) {
    if (g.remembered == null) {
        Text(
            stringResource(R.string.watch_ble_background_needs_watch),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("watch-companion-needs-watch"),
        )
        return
    }
    val standing = g.companionState
    val failed = standing is CompanionState.Failed
    Text(
        when (standing) {
            CompanionState.Unsupported -> stringResource(R.string.watch_companion_unsupported)
            CompanionState.NotAssociated -> stringResource(R.string.watch_companion_not_associated)
            CompanionState.Pairing -> stringResource(R.string.watch_companion_pairing)
            CompanionState.Associated -> stringResource(R.string.watch_companion_associated)
            is CompanionState.Failed -> stringResource(R.string.watch_companion_failed)
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("watch-companion-status"),
    )
    if (standing is CompanionState.Failed) {
        standing.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("watch-companion-failed-detail"),
            )
        }
    }
    if (g.background && (failed || standing == CompanionState.NotAssociated)) {
        SecondaryButton(onClick = onRepair, modifier = Modifier.fillMaxWidth().testTag("watch-companion-repair")) {
            Text(stringResource(R.string.watch_companion_repair))
        }
    }
}

/** v1.61.0 (B21): when the watch last asked for a sync and what became of it, or that it has not asked since the app started. */
@Composable
private fun AutoSyncLine(seen: AutoSyncSeen?) {
    val context = LocalContext.current
    val text = if (seen == null) {
        stringResource(R.string.watch_auto_sync_never)
    } else {
        val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(seen.askedAtMillis))
        stringResource(
            when (seen.outcome) {
                AutoSyncOutcome.WAITING -> R.string.watch_auto_sync_waiting
                AutoSyncOutcome.SYNCING -> R.string.watch_auto_sync_syncing
                AutoSyncOutcome.SYNCED -> R.string.watch_auto_sync_synced
                AutoSyncOutcome.FAILED -> R.string.watch_auto_sync_failed
                AutoSyncOutcome.BUSY -> R.string.watch_auto_sync_busy
            },
            time,
        )
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("watch-auto-sync-last"),
    )
}
