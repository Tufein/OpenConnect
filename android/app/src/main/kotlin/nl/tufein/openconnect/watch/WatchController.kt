package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.tufein.openconnect.core.Repository
import nl.tufein.openconnect.core.SyncLog
import nl.tufein.openconnect.core.SyncLogEntry
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.watch.HeartRateMeasurement
import nl.tufein.openconnect.core.watch.LiveHeartRate
import nl.tufein.openconnect.core.watch.WatchSyncProgress
import nl.tufein.openconnect.core.watch.WatchHeartProfile
import nl.tufein.openconnect.core.watch.WatchSyncReport
import nl.tufein.openconnect.core.watch.WatchSyncService
import nl.tufein.openconnect.core.watch.ble.GarminSyncRequest
import nl.tufein.openconnect.core.watch.ble.LiveStats
import nl.tufein.openconnect.core.weather.PlaceSearch
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.core.weather.WeatherService
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

enum class SyncFailure { NOT_FOUND, NO_PERMISSION, CANNOT_OPEN, NO_FILES, NO_FILES_IN_FOLDER, NOT_PAIRED, OTHER }

/** How a background Bluetooth attempt ended, for the job to decide whether to try again. */
enum class BleBackgroundOutcome { SKIPPED, SYNCED, RETRY, FAILED }

/** Which card started the sync, so its result shows there. */
enum class SyncSource { USB, FOLDER, GARMIN_BLE }

/** v1.53.0 (B13): where "find my watch" is: nothing, asking the watch (connecting, waiting for its answer), or the watch rings. */
enum class WatchFinding { IDLE, ASKING, RINGING }

/**
 * How long each part of "find my watch" lasts: the watch gets [answerMs] to say it rings (a silent watch ends the round
 * with [FindFailure.NO_ANSWER]), the round ends [ringMs] after it started (the watch rings for a minute by itself, see
 * `GarminFindWatch.DEFAULT_TIMEOUT_SEC`), and a stop keeps a connection of its own open [closeGraceMs] so the message
 * leaves. Tests give short ones.
 */
data class FindTimings(val answerMs: Long = 15_000, val ringMs: Long = 65_000, val closeGraceMs: Long = 1_500)

/** Why "find my watch" did not make the watch ring. */
enum class FindFailure { CANNOT_CONNECT, NO_ANSWER, REFUSED }

/** v1.60.0 (B20): why the list of Connect IQ apps did not come. */
enum class AppsFailure { CANNOT_CONNECT, NO_ANSWER, UNREADABLE, BUSY }

/**
 * v1.60.0 (B20): the Connect IQ apps on the current watch, once asked: [listing] with the moment it came, or why it did not.
 * Kept in memory only; a failure leaves the last list in place.
 */
data class WatchAppsUi(
    val asking: Boolean = false,
    val listing: nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing? = null,
    val atMillis: Long? = null,
    val failure: AppsFailure? = null,
)

/** The Bluetooth sync with a Garmin watch: looking for watches, the one remembered, and how far a connection is. */
data class GarminBleUi(
    val searching: Boolean = false,
    val found: List<GarminBleWatch> = emptyList(),
    val remembered: GarminBleWatch? = null,
    /** v1.47.0 (B11): the other watches synced before, last used first; one tap makes one the current watch. */
    val others: List<GarminBleWatch> = emptyList(),
    val step: GarminStep? = null,
    val error: String? = null,
    /** Switch: mark files as synced on the watch after they were stored. */
    val archiveAfterRead: Boolean = false,
    /** Switch (experimental): look for the watch in the background. */
    val background: Boolean = false,
    /** v2.4.0 (B3): the watch paired for background sync, if any; only the remembered watch can be associated. */
    val companion: CompanionAssociation = CompanionAssociation.None,
    /** v2.4.0 (B3): true when this phone can pair a watch for background sync (Android 13 or newer). */
    val companionAvailable: Boolean = false,
    /** v2.4.0 (B3): true while Android is watching for the associated watch to appear. */
    val companionObserving: Boolean = false,
    /** Switch (v1.33.0): ring when the watch looks for the phone. */
    val findPhone: Boolean = true,
    /** Switch (v1.42.0): today's and tomorrow's appointments to the watch. */
    val calendar: Boolean = false,
    /** Switch (v1.45.0): the watch's music controls and what plays. */
    val music: Boolean = false,
    /** Switch (v1.51.0): weather for the watch's weather widget, looked up on the phone. */
    val weather: Boolean = false,
    /** The last weather the watch was given, or null when none yet. */
    val lastWeather: LastWeather? = null,
    /** Switch (v1.57.0): the steps the watch counts today, live, while the connection is open. */
    val liveSteps: Boolean = false,
    /** The last steps the watch reported (memory only), or null when none yet. */
    val lastSteps: LiveSteps? = null,
    /** Switch (v1.58.0): calories, floors, Body Battery and breathing, live, while the connection is open. */
    val liveStats: Boolean = false,
    /** The newest of each of those the watch reported (memory only); empty when none yet. */
    val lastStats: LiveStats = LiveStats(),
    /** v1.56.0 (B14): the place the person chose for when the watch names none, or null. */
    val weatherPlace: WeatherPlace? = null,
    /** v1.56.0 (B14): where a search for such a place stands. */
    val placeSearch: PlaceSearchUi = PlaceSearchUi.Idle,
    /** v1.53.0 (B13): the phone asked the current watch to ring. */
    val finding: WatchFinding = WatchFinding.IDLE,
    val findFailure: FindFailure? = null,
    /** v1.60.0 (B20): the Connect IQ apps on the current watch (memory only). */
    val apps: WatchAppsUi = WatchAppsUi(),
    /** Switch (v1.61.0, B21): sync when the watch asks for it. On by default. */
    val autoSync: Boolean = true,
    /** v1.61.0: when the watch last asked for a sync and what became of it (memory only); null until it asks. */
    val autoSyncSeen: AutoSyncSeen? = null,
)

/** v1.61.0 (B21): what became of the watch's last request for a sync. */
enum class AutoSyncOutcome {
    /** The phone waits a moment (for the watch to finish writing, or for the pause between two automatic syncs). */
    WAITING,
    SYNCING,

    /** The sync ran; it may have found nothing new. */
    SYNCED,
    FAILED,

    /** The connection was busy with something else, twice: the next request tries again. */
    BUSY,
}

/** v1.61.0 (B21): when the watch last asked for a sync (milliseconds) and what became of it. */
data class AutoSyncSeen(val askedAtMillis: Long, val outcome: AutoSyncOutcome)

/** v1.61.0 (B21): how an automatic sync waits; the tests make it short. */
data class AutoSyncTimings(
    /** After the watch asks, so it has finished writing its file and the connection is quiet. */
    val settleMs: Long = 2_000L,
    /** The least time between two automatic syncs; requests in between make one sync at its end. */
    val cooldownMs: Long = 2 * 60_000L,
    /** Each automatic sync in a row that found nothing new doubles that pause, up to this. */
    val maxCooldownMs: Long = 60 * 60_000L,
    /** When the connection is busy (a sync, a send, find my watch), one more try after this. */
    val retryMs: Long = 60_000L,
)

/** v1.56.0 (B14): a search for the place that the weather on the watch is for, when the watch names none. */
sealed interface PlaceSearchUi {
    /** Nothing asked yet, or the person chose a place (or left the list). */
    data object Idle : PlaceSearchUi

    data object Searching : PlaceSearchUi

    /** The service answered; [places] is empty when it knows no place by that name. */
    data class Found(val places: List<WeatherPlace>) : PlaceSearchUi

    /** The service could not be reached or sent something unreadable. */
    data object Failed : PlaceSearchUi
}

/** v1.54.0 (B15): how sending files to the remembered watch over Bluetooth ended. */
sealed interface SendOutcome {
    /** The watch took the files (or had them already); see [UploadReport]. */
    data class Done(val report: UploadReport) : SendOutcome

    /** No Garmin watch is remembered on Bluetooth yet. */
    data object NoWatch : SendOutcome

    /** Something else is using the link to the watch (a sync, a find-my-watch round, another send). */
    data object Busy : SendOutcome

    /** No connection could be made: Bluetooth is off, the permission is missing, the watch is not near. */
    data object CannotConnect : SendOutcome

    /** The watch said no, or the link broke on the way; [report] is what went through before. */
    data class Failed(val why: WatchUploadException.Why, val report: UploadReport) : SendOutcome
}

sealed interface SyncStatus {
    data object Idle : SyncStatus

    data class Running(val device: String, val done: Int, val total: Int, val current: String) : SyncStatus

    data class Done(val device: String, val report: WatchSyncReport) : SyncStatus

    data class Failed(val reason: SyncFailure, val detail: String? = null) : SyncStatus
}

/** [RECONNECTING]: the sensor went away and the phone is trying to reach it again; the recording goes on. */
enum class LivePhase { IDLE, SCANNING, CONNECTING, STREAMING, RECONNECTING, STOPPED }

data class LiveUi(
    val phase: LivePhase = LivePhase.IDLE,
    val sensors: List<BleSensor> = emptyList(),
    val sensorName: String? = null,
    val bpm: Int? = null,
    val min: Int? = null,
    val avg: Int? = null,
    val max: Int? = null,
    val rmssdMs: Int? = null,
    val seconds: Long = 0,
    val hasData: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    /** How many times in a row the phone has tried to reach the sensor again; 0 while it is connected. */
    val reconnectAttempt: Int = 0,
)

data class WatchUi(
    val watches: List<WatchInfo> = emptyList(),
    val sync: SyncStatus = SyncStatus.Idle,
    val live: LiveUi = LiveUi(),
    val syncSource: SyncSource = SyncSource.USB,
    val garmin: GarminBleUi = GarminBleUi(),
    /** Start the remembered live sensor (or look for one) when the app opens. On by default. */
    val autoLive: Boolean = true,
)

/**
 * Everything the Watch screen does: find a watch on USB (or read a folder of watch files) and copy its data, and
 * show a live heart rate from a Bluetooth sensor (a Garmin watch in "broadcast heart rate" mode, or a chest strap).
 * A sensor that drops out is reconnected a few times, and what was recorded so far is kept.
 * It has no Android types in it: the phone's USB, folders and Bluetooth sit behind [WatchLink], [FolderLink] and
 * [HeartRateLink].
 */
class WatchController(
    private val repo: Repository,
    private val usb: WatchLink,
    private val ble: HeartRateLink,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val now: () -> Instant = { Instant.now() },
    /** Called after something was written to the repository, so screens can reload. */
    private val onDataChanged: () -> Unit = {},
    private val folder: FolderLink = FolderLink { throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN) },
    /** How many times a lost sensor is tried again before the recording is stopped. */
    private val maxReconnects: Int = 5,
    /** Garmin's own Bluetooth protocol, for syncing a watch without a cable. */
    private val garminBle: GarminBleLink = NoGarminBleLink,
    private val garminMemory: GarminWatchMemory = InMemoryGarminWatchMemory(),
    /** Told how every sync ended, for the sync log. */
    private val onSynced: (SyncLogEntry) -> Unit = {},
    private val garminOptions: GarminBleOptions = InMemoryGarminBleOptions(),
    /** Told whether the background Bluetooth job is wanted, which is when the switch is on. */
    private val onBleBackgroundWanted: (Boolean) -> Unit = {},
    /** v2.4.0 (B3): Android's CompanionDeviceManager, behind the trigger seam; tests pass a fake, older phones get the no-op. */
    private val companionTrigger: CompanionSyncTrigger = NoCompanionSyncTrigger,
    /** v2.4.0 (B3): where the association is kept; the app passes the settings-backed one. */
    private val companionStore: CompanionAssociationStore = InMemoryCompanionAssociationStore(),
    /** Waits before reconnect attempt number [attempt] (1, 2, ...). Tests replace it. */
    private val reconnectDelay: suspend (attempt: Int) -> Unit = { attempt -> delay(minOf(2_000L * attempt, 10_000L)) },
    /** Keeps the recording alive while the screen is off. The real one shows a notification; tests use a fake. */
    private val keeper: LiveRecordingKeeper = NoLiveRecordingKeeper,
    /** The sensor that last streamed, and whether the app may start it without a tap. */
    private val liveMemory: LiveSensorMemory = InMemoryLiveSensorMemory(),
    private val liveOptions: LiveOptions = InMemoryLiveOptions(),
    /**
     * v1.47.0 (B11): the current watch changed from the first to the second (either may be null). The app moves the
     * battery reading with it and lets the notification connection move to the new watch.
     */
    private val onWatchChanged: (GarminBleWatch?, GarminBleWatch?) -> Unit = { _, _ -> },
    private val findTimings: FindTimings = FindTimings(),
    /** v1.61.0 (B21): how an automatic sync waits (see [AutoSyncTimings]). */
    private val autoSyncTimings: AutoSyncTimings = AutoSyncTimings(),
    /** v1.61.0: a line for the log on the Watch screen; the app gives the forwarding trail, which the watch check reads. */
    private val log: (String) -> Unit = {},
    /**
     * v1.63.0 (B23): the switch *Sync when the watch asks* changed; the app tells the watch over the open connection whether
     * it may upload new files by itself. Every new connection tells it anyway.
     */
    private val onAutoSyncChanged: (Boolean) -> Unit = {},
    /**
     * v1.64.0 (B10): the heart-rate settings in the newest activity file a sync read; the app keeps them for the Zones
     * tab, which offers the watch's maximum. Nothing is taken over without the person.
     */
    private val onHeartProfile: (WatchHeartProfile) -> Unit = {},
    /**
     * v1.56.0 (B14): the places that fit a typed name (at most five), looked up in the weather service; called on [io],
     * and it throws when the network fails. Tests give a fake, the app gives [PlaceSearch].
     */
    private val searchPlaces: (String) -> List<WeatherPlace> = { emptyList() },
) {
    private val _state = MutableStateFlow(
        WatchUi(
            garmin = GarminBleUi(
                remembered = garminMemory.load(),
                others = garminMemory.others(),
                archiveAfterRead = garminOptions.archiveAfterRead,
                background = garminOptions.background,
                companion = companionStore.load(),
                companionAvailable = companionTrigger.available,
                companionObserving = companionTrigger.observing,
                findPhone = garminOptions.findPhone,
                calendar = garminOptions.calendar,
                music = garminOptions.music,
                weather = garminOptions.weather,
                lastWeather = garminOptions.lastWeather,
                liveSteps = garminOptions.liveSteps,
                lastSteps = garminOptions.lastSteps,
                liveStats = garminOptions.liveStats,
                lastStats = garminOptions.lastStats,
                weatherPlace = garminOptions.weatherPlace,
                autoSync = garminOptions.autoSync,
            ),
            autoLive = liveOptions.autoStart,
        ),
    )

    /** True while the recording notification is shown; [keep] moves it with the live state. */
    private var keeping = false

    init {
        onBleBackgroundWanted(garminOptions.background)
        // v2.4.0 (B3): an association left from before keeps being watched, but only for the remembered watch
        // and only while the background switch is on; an association for another watch is dropped, not kept.
        val stored = companionStore.load()
        if (stored is CompanionAssociation.Associated) {
            if (stored.address != garminMemory.load()?.address) {
                companionStore.clear()
                _state.update { it.copy(garmin = it.garmin.copy(companion = CompanionAssociation.None)) }
            } else if (garminOptions.background && companionTrigger.available) {
                companionTrigger.startObserving(stored)
                _state.update { it.copy(garmin = it.garmin.copy(companionObserving = companionTrigger.observing)) }
            }
        }
        // A recording keeps a notification (and so the process) alive while it streams or reconnects, and lets it go
        // as soon as the recording ends. Watching the state covers every path: start, stop, and the last failed retry.
        scope.launch {
            _state.map { it.live }.distinctUntilChanged().collect { keep(it) }
        }
    }
    val state: StateFlow<WatchUi> = _state.asStateFlow()

    /** Shows, refreshes or removes the recording notification as [live] moves between streaming and stopped. */
    private fun keep(live: LiveUi) {
        val recording = live.phase == LivePhase.STREAMING || live.phase == LivePhase.RECONNECTING
        if (recording) {
            if (!keeping) {
                keeping = true
                keeper.start(live) { stopLive() }
            } else {
                keeper.update(live)
            }
        } else if (keeping) {
            keeping = false
            keeper.stop()
        }
    }

    // ------------------------------------------------------------------------------------- USB

    fun refreshUsb() {
        _state.update { it.copy(watches = usb.attached()) }
    }

    fun syncUsb(info: WatchInfo) = startSync(info.name, SyncFailure.NO_FILES, SyncSource.USB, refreshAfter = true) { usb.open(info) }

    /** Reads the watch files in a folder the user picked ([treeUri] is what the folder picker returned). */
    fun syncFolder(treeUri: String) =
        startSync("", SyncFailure.NO_FILES_IN_FOLDER, SyncSource.FOLDER, refreshAfter = false) { folder.open(treeUri) }

    /** Starts a sync unless one is running; false when it did not start. [onResult] hears how it ended (v1.61.0). */
    private fun startSync(
        name: String,
        whenEmpty: SyncFailure,
        source: SyncSource,
        refreshAfter: Boolean,
        onResult: (SyncStatus) -> Unit = {},
        open: suspend () -> OpenedWatch,
    ): Boolean {
        if (!claimSync(name, source)) return false
        scope.launch(io) {
            try {
                // Not inside update { }: that lambda is run again when another thread changed the state meanwhile.
                val result = runSync(whenEmpty, open)
                publish(source, result, refreshAfter)
                onResult(result)
            } finally {
                // A cancelled worker skips publish, so clear Running here or every later sync waits for ever.
                if (_state.value.sync is SyncStatus.Running) _state.update { it.copy(sync = SyncStatus.Idle) }
                releaseSync()
            }
        }
        return true
    }

    private fun publish(source: SyncSource, result: SyncStatus, refreshAfter: Boolean) {
        onSynced(logEntry(source, result))
        _state.update { it.copy(sync = result, garmin = it.garmin.copy(step = null)) }
        if (refreshAfter) refreshUsb()
    }

    private fun logEntry(source: SyncSource, result: SyncStatus): SyncLogEntry {
        val key = when (source) {
            SyncSource.USB -> SyncLog.SOURCE_USB
            SyncSource.FOLDER -> SyncLog.SOURCE_FOLDER
            SyncSource.GARMIN_BLE -> SyncLog.SOURCE_BLE
        }
        return when (result) {
            is SyncStatus.Done -> {
                val r = result.report
                SyncLogEntry(now(), key, ok = true, added = r.activitiesAdded + r.daysUpdated + r.nightsUpdated, detail = if (r.cancelled) "cancelled" else "")
            }
            is SyncStatus.Failed -> SyncLogEntry(now(), key, ok = false, detail = listOfNotNull(result.reason.name, result.detail).joinToString(": "))
            else -> SyncLogEntry(now(), key, ok = false, detail = "unknown")
        }
    }

    // ------------------------------------------------------------------------ Garmin Bluetooth

    private var garminSearch: AutoCloseable? = null

    /** Looks for Garmin watches: the ones Android has paired first, then any nearby. */
    fun findGarmin() {
        stopFindGarmin()
        _state.update { it.copy(garmin = it.garmin.copy(searching = true, found = emptyList(), error = null)) }
        garminSearch = garminBle.find(
            onFound = { watch ->
                _state.update { ui ->
                    val g = ui.garmin
                    if (g.found.any { it.address == watch.address }) ui else ui.copy(garmin = g.copy(found = g.found + watch))
                }
            },
            onError = { message ->
                stopFindGarmin()
                _state.update { it.copy(garmin = it.garmin.copy(error = message)) }
            },
        )
    }

    fun stopFindGarmin() {
        garminSearch?.close()
        garminSearch = null
        _state.update { it.copy(garmin = it.garmin.copy(searching = false)) }
    }

    /** Pairs if needed, connects and copies what is new on the watch, like a USB sync. */
    fun syncGarmin(watch: GarminBleWatch) {
        startGarminSync(watch)
    }

    /** Syncs [watch] over Bluetooth; false when it could not start. [onResult] hears how it ended (v1.61.0). */
    private fun startGarminSync(watch: GarminBleWatch, onResult: (SyncStatus) -> Unit = {}): Boolean {
        // v1.54.0: files are going to the watch over the link it has room for; v1.60.0: or the list of apps is asked
        if (synchronized(lock) { sendingFiles || askingApps }) return false
        stopFindGarmin()
        return startSync(watch.name, SyncFailure.NO_FILES, SyncSource.GARMIN_BLE, refreshAfter = false, onResult = onResult) {
            val opened = garminBle.open(watch) { step -> _state.update { it.copy(garmin = it.garmin.copy(step = step)) } }
            makeCurrent(watch.copy(paired = true))
            _state.update { it.copy(garmin = it.garmin.copy(step = null)) }
            opened
        }
    }

    // ------------------------------------------------------------------------ v1.61.0 (B21): sync when the watch asks

    /** An automatic sync waiting to start (guarded by [lock]); a request while one waits is part of that one. */
    private var autoSyncJob: Job? = null

    /** When that waiting sync is due (epoch milliseconds, guarded by [lock]). */
    private var autoSyncDueAt = 0L

    /** When the last automatic sync started (epoch milliseconds, guarded by [lock]); 0 is never. */
    private var lastAutoSyncAt = 0L

    /** Automatic syncs in a row that found nothing new (guarded by [lock]); each doubles the pause before the next. */
    private var quietAutoSyncs = 0

    fun setWatchAutoSync(on: Boolean) {
        garminOptions.autoSync = on
        if (!on) synchronized(lock) { autoSyncJob?.cancel() }
        _state.update { it.copy(garmin = it.garmin.copy(autoSync = on, autoSyncSeen = if (on) it.garmin.autoSyncSeen else null)) }
        // v1.63.0 (B23): the watch hears it too, so it stops (or starts) asking
        runCatching { onAutoSyncChanged(on) }
    }

    /**
     * v1.61.0 (B21): the watch at [address] asks for a sync. With the switch on, a request [GarminSyncRequest.worthSyncing]
     * from the current watch starts a sync after [AutoSyncTimings.settleMs], the same sync as the Sync button (it reads
     * through the open notification connection). Automatic syncs keep [AutoSyncTimings.cooldownMs] between them, doubled
     * after each one in a row that found nothing new, so a watch that keeps asking cannot keep the phone busy; *Sync* chosen
     * on the watch itself does not wait for that pause. Called on a Bluetooth thread: it only starts a coroutine.
     */
    fun watchAsksSync(address: String, request: GarminSyncRequest) {
        if (!garminOptions.autoSync || !request.worthSyncing) return
        val watch = _state.value.garmin.remembered ?: return
        if (!watch.address.equals(address, ignoreCase = true)) return
        val asked = now().toEpochMilli()
        val manual = request.type == GarminSyncRequest.Type.MANUAL
        val job = synchronized(lock) {
            if (autoSyncJob?.isActive == true) {
                // one is waiting already and will fetch this too; only the person's own request cuts a long pause short
                if (!manual || autoSyncDueAt - asked <= autoSyncTimings.settleMs) return
                autoSyncJob?.cancel()
            }
            val pause = if (manual || lastAutoSyncAt == 0L) {
                0L
            } else {
                val cooldown = (autoSyncTimings.cooldownMs shl quietAutoSyncs.coerceAtMost(10)).coerceAtMost(autoSyncTimings.maxCooldownMs)
                cooldown - (asked - lastAutoSyncAt)
            }
            val wait = maxOf(autoSyncTimings.settleMs, pause)
            autoSyncDueAt = asked + wait
            scope.launch(start = CoroutineStart.LAZY) {
                delay(wait)
                runAutoSync(watch, asked, retry = true)
            }.also { autoSyncJob = it }
        }
        showAutoSync(watch, asked, AutoSyncOutcome.WAITING)
        job.start()
    }

    private suspend fun runAutoSync(watch: GarminBleWatch, asked: Long, retry: Boolean) {
        // the person may have switched the feature off or chosen another watch while it waited
        if (!garminOptions.autoSync || _state.value.garmin.remembered?.address != watch.address) return
        val busy = synchronized(lock) { sendingFiles || askingApps || finding != null } || _state.value.sync is SyncStatus.Running
        if (busy || !startAutoSync(watch, asked)) {
            if (retry) {
                delay(autoSyncTimings.retryMs)
                return runAutoSync(watch, asked, retry = false)
            }
            log("auto sync: skipped, the connection was busy")
            showAutoSync(watch, asked, AutoSyncOutcome.BUSY)
        }
    }

    /**
     * Starts the sync itself; false when something else took the connection first. The card and the log say so before
     * the sync starts, because a sync can end before the call that started it returns.
     */
    private fun startAutoSync(watch: GarminBleWatch, asked: Long): Boolean {
        val before = synchronized(lock) { lastAutoSyncAt.also { lastAutoSyncAt = now().toEpochMilli() } }
        showAutoSync(watch, asked, AutoSyncOutcome.SYNCING)
        log("auto sync: the watch asked, syncing")
        val started = startGarminSync(watch, onResult = { result -> afterAutoSync(watch, asked, result) })
        if (!started) {
            synchronized(lock) { lastAutoSyncAt = before }
            showAutoSync(watch, asked, AutoSyncOutcome.WAITING)
        }
        return started
    }

    private fun afterAutoSync(watch: GarminBleWatch, asked: Long, result: SyncStatus) {
        val nothingNew = (result is SyncStatus.Done && result.report.filesRead == 0) ||
            (result is SyncStatus.Failed && result.reason == SyncFailure.NO_FILES)
        synchronized(lock) { quietAutoSyncs = if (nothingNew) quietAutoSyncs + 1 else 0 }
        val ok = result is SyncStatus.Done || nothingNew
        log(
            when {
                result is SyncStatus.Done -> result.report.let { "auto sync: done, ${it.activitiesAdded} activities, ${it.daysUpdated} days, ${it.nightsUpdated} nights" }
                nothingNew -> "auto sync: done, nothing new"
                result is SyncStatus.Failed -> "auto sync: failed (${result.reason.name.lowercase()})"
                else -> "auto sync: failed"
            },
        )
        showAutoSync(watch, asked, if (ok) AutoSyncOutcome.SYNCED else AutoSyncOutcome.FAILED)
    }

    private fun showAutoSync(watch: GarminBleWatch, asked: Long, outcome: AutoSyncOutcome) {
        _state.update { s ->
            // a newer request already has the line; the switch may have gone off, or another watch become current, meanwhile
            val seen = s.garmin.autoSyncSeen
            val stale = !s.garmin.autoSync || s.garmin.remembered?.address != watch.address || (seen != null && seen.askedAtMillis > asked)
            if (stale) s else s.copy(garmin = s.garmin.copy(autoSyncSeen = AutoSyncSeen(asked, outcome)))
        }
    }

    fun setGarminArchive(on: Boolean) {
        garminOptions.archiveAfterRead = on
        _state.update { it.copy(garmin = it.garmin.copy(archiveAfterRead = on)) }
    }

    fun setGarminFindPhone(on: Boolean) {
        garminOptions.findPhone = on
        _state.update { it.copy(garmin = it.garmin.copy(findPhone = on)) }
    }

    fun setGarminCalendar(on: Boolean) {
        garminOptions.calendar = on
        _state.update { it.copy(garmin = it.garmin.copy(calendar = on)) }
    }

    /** v1.45.0 (B6): takes effect on the open connection at once since v2.0.0-rc.4; a new connection asks the watch anyway. */
    fun setGarminMusic(on: Boolean) {
        garminOptions.music = on
        _state.update { it.copy(garmin = it.garmin.copy(music = on)) }
        garminBle.refreshMusic()
    }

    /** v1.51.0: takes effect at the next connection, like music; the watch asks for weather when it wants some. */
    fun setGarminWeather(on: Boolean) {
        garminOptions.weather = on
        _state.update { it.copy(garmin = it.garmin.copy(weather = on)) }
    }

    /**
     * v1.57.0: takes effect at the next connection, like music and weather. Switching it off forgets the last count at once,
     * and a count that arrives on the old connection afterwards is not kept (the link checks the switch).
     */
    fun setGarminLiveSteps(on: Boolean) {
        garminOptions.liveSteps = on
        if (!on) garminOptions.lastSteps = null
        _state.update { it.copy(garmin = it.garmin.copy(liveSteps = on, lastSteps = garminOptions.lastSteps)) }
    }

    /** The watch reported its steps: show how many and when. */
    fun refreshSteps() {
        _state.update { it.copy(garmin = it.garmin.copy(lastSteps = garminOptions.lastSteps)) }
    }

    /**
     * v1.58.0: calories, floors, Body Battery and breathing, live: takes effect at the next connection. Switching it off
     * forgets what was shown at once, and a reading that arrives on the old connection afterwards is not kept (the link
     * checks the switch).
     */
    fun setGarminLiveStats(on: Boolean) {
        garminOptions.liveStats = on
        if (!on) garminOptions.lastStats = LiveStats()
        _state.update { it.copy(garmin = it.garmin.copy(liveStats = on, lastStats = garminOptions.lastStats)) }
    }

    /** The watch reported one of those values: show it and when. */
    fun refreshStats() {
        _state.update { it.copy(garmin = it.garmin.copy(lastStats = garminOptions.lastStats)) }
    }

    /** The link gave the watch weather: show when and what. */
    fun refreshWeather() {
        _state.update { it.copy(garmin = it.garmin.copy(lastWeather = garminOptions.lastWeather)) }
    }

    // ------------------------------------------------------------------------- the place for the weather (v1.56.0, B14)

    private var placeSearchJob: Job? = null

    /**
     * Looks for places that fit [query] and shows them; only the typed name leaves the phone. A name too short to ask
     * about, or a new search while one runs, leaves the list as the last answer made it. Never throws.
     */
    fun searchWeatherPlace(query: String) {
        val text = query.trim()
        if (text.length < PlaceSearch.MIN_QUERY) return
        placeSearchJob?.cancel()
        setPlaceSearch(PlaceSearchUi.Searching)
        placeSearchJob = scope.launch {
            val outcome = try {
                PlaceSearchUi.Found(withContext(io) { searchPlaces(text) }.take(PlaceSearch.MAX_RESULTS))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlaceSearchUi.Failed
            }
            setPlaceSearch(outcome)
        }
    }

    /** The person picked [place] from the list: it becomes the place for the weather when the watch names none. */
    fun chooseWeatherPlace(place: WeatherPlace) {
        placeSearchJob?.cancel()
        val kept = place.copy(latitude = WeatherService.round(place.latitude), longitude = WeatherService.round(place.longitude))
        if (!WeatherService.valid(kept.latitude, kept.longitude)) return
        garminOptions.weatherPlace = kept
        _state.update { it.copy(garmin = it.garmin.copy(weatherPlace = kept, placeSearch = PlaceSearchUi.Idle)) }
    }

    /** Forgets the chosen place: a question without a place is left alone again. */
    fun forgetWeatherPlace() {
        placeSearchJob?.cancel()
        garminOptions.weatherPlace = null
        _state.update { it.copy(garmin = it.garmin.copy(weatherPlace = null, placeSearch = PlaceSearchUi.Idle)) }
    }

    private fun setPlaceSearch(search: PlaceSearchUi) {
        _state.update { it.copy(garmin = it.garmin.copy(placeSearch = search)) }
    }

    // ------------------------------------------------------------------------- find my watch (v1.53.0, B13)

    /** One round of "find my watch": the ringer once the link gave it, so the next call can stop or let it go. */
    private class Finding {
        @Volatile var ringer: WatchRinger? = null
        @Volatile var timer: kotlinx.coroutines.Job? = null
    }

    private var finding: Finding? = null

    /** True while [sendFiles] holds the link (guarded by [lock]); a sync, a find-my-watch round and a second send wait for it. */
    private var sendingFiles = false

    /** True while a sync holds the one slot (guarded by [lock]); checked and set together, so two starts cannot both win. */
    private var syncClaimed = false

    /** v1.60.0: true while [listWatchApps] waits for the watch (guarded by [lock]). */
    private var askingApps = false

    /**
     * v1.60.0 (B20): asks the current watch which Connect IQ apps it has (over the notification connection when one is open,
     * otherwise over a connection of its own). One question at a time, and none while files are sent or the watch is asked
     * to ring: the watch has room for one phone. Only asks; nothing on the watch changes.
     */
    fun listWatchApps() {
        val watch = _state.value.garmin.remembered ?: return
        val busy = synchronized(lock) {
            if (askingApps) return
            val busy = sendingFiles || finding != null || _state.value.sync is SyncStatus.Running
            if (!busy) askingApps = true
            busy
        }
        if (busy) {
            _state.update { it.copy(garmin = it.garmin.copy(apps = it.garmin.apps.copy(failure = AppsFailure.BUSY))) }
            return
        }
        _state.update { it.copy(garmin = it.garmin.copy(apps = it.garmin.apps.copy(asking = true, failure = null))) }
        scope.launch {
            var listing: nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing? = null
            var failure: AppsFailure? = null
            try {
                listing = garminBle.installedApps(
                    watch,
                    onStep = { step -> _state.update { it.copy(garmin = it.garmin.copy(step = step)) } },
                )
            } catch (e: CancellationException) {
                synchronized(lock) { askingApps = false }
                _state.update { it.copy(garmin = it.garmin.copy(step = null, apps = it.garmin.apps.copy(asking = false))) }
                throw e
            } catch (e: WatchAppsException) {
                failure = if (e.unreadable) AppsFailure.UNREADABLE else AppsFailure.NO_ANSWER
            } catch (e: Exception) {
                // a link that failed in a way it did not foresee still ends as a message, never as a crash
                failure = AppsFailure.CANNOT_CONNECT
            }
            synchronized(lock) { askingApps = false }
            _state.update { s ->
                // the person may have switched watches meanwhile: a list belongs to the watch it came from
                if (s.garmin.remembered?.address != watch.address) {
                    s.copy(garmin = s.garmin.copy(step = null, apps = WatchAppsUi()))
                } else if (listing != null) {
                    s.copy(garmin = s.garmin.copy(step = null, apps = WatchAppsUi(listing = listing, atMillis = now().toEpochMilli())))
                } else {
                    s.copy(garmin = s.garmin.copy(step = null, apps = s.garmin.apps.copy(asking = false, failure = failure)))
                }
            }
        }
    }

    /**
     * v1.54.0 (B15): puts [files] on the remembered Garmin watch over Bluetooth (a course, a workout), one after the other.
     * [onProgress] gets the percentage of all the bytes the watch has confirmed. One send at a time, and none while a sync or a
     * find-my-watch round holds the link: the watch has room for one phone. Never throws: every way it can end is a [SendOutcome].
     */
    suspend fun sendFiles(files: List<WatchUpload>, onProgress: (Int) -> Unit = {}): SendOutcome {
        val watch = _state.value.garmin.remembered ?: return SendOutcome.NoWatch
        if (files.isEmpty()) return SendOutcome.Done(UploadReport.NOTHING)
        synchronized(lock) {
            if (sendingFiles || askingApps || finding != null || _state.value.sync is SyncStatus.Running) return SendOutcome.Busy
            sendingFiles = true
        }
        try {
            val report = garminBle.upload(
                watch, files, onProgress,
                onStep = { step -> _state.update { it.copy(garmin = it.garmin.copy(step = step)) } },
            )
            return SendOutcome.Done(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WatchUploadException) {
            return SendOutcome.Failed(e.why, e.done)
        } catch (e: Exception) {
            // a link that failed in a way it did not foresee still ends as a message, never as a crash
            return SendOutcome.CannotConnect
        } finally {
            synchronized(lock) { sendingFiles = false }
            _state.update { it.copy(garmin = it.garmin.copy(step = null)) }
        }
    }

    /**
     * v1.53.0 (B13): asks the current watch to ring. The phone connects (or uses the connection notifications already
     * hold), asks, and waits [FindTimings.answerMs] for the watch to say it rings; a watch that stays silent ends the round with
     * [FindFailure.NO_ANSWER]. The watch rings by itself for a minute; the round ends then too.
     */
    fun findMyWatch() {
        val watch = _state.value.garmin.remembered ?: return
        val round = Finding()
        synchronized(lock) {
            if (finding != null || sendingFiles || askingApps) return
            finding = round
        }
        _state.update { it.copy(garmin = it.garmin.copy(finding = WatchFinding.ASKING, findFailure = null)) }
        round.timer = scope.launch {
            val ringer = try {
                garminBle.findWatch(
                    watch,
                    onRinging = { ringing -> onWatchRinging(round, ringing) },
                    onStep = { step -> if (isCurrent(round)) _state.update { it.copy(garmin = it.garmin.copy(step = step)) } },
                )
            } catch (e: CancellationException) {
                endFinding(round, null)
                throw e
            } catch (e: Exception) {
                // a link that failed in a way it did not foresee still ends as a message, never as a crash
                endFinding(round, FindFailure.CANNOT_CONNECT)
                return@launch
            }
            round.ringer = ringer
            _state.update { it.copy(garmin = it.garmin.copy(step = null)) }
            if (!isCurrent(round)) {
                // stopped or answered while the connection was being made: let it go
                runCatching { ringer.close() }
                return@launch
            }
            delay(findTimings.answerMs)
            if (isCurrent(round) && _state.value.garmin.finding == WatchFinding.ASKING) {
                runCatching { ringer.stop() } // in case it only answers late
                endFinding(round, FindFailure.NO_ANSWER)
            }
            delay((findTimings.ringMs - findTimings.answerMs).coerceAtLeast(0))
            endFinding(round, null)
        }
    }

    /** Asks the watch to stop ringing, and ends the round; the connection is let go a moment later so the question leaves. */
    fun stopFindMyWatch() {
        val round = synchronized(lock) { finding } ?: return
        runCatching { round.ringer?.stop() }
        endFinding(round, null)
    }

    private fun isCurrent(round: Finding) = synchronized(lock) { finding === round }

    private fun onWatchRinging(round: Finding, ringing: Boolean) {
        if (!isCurrent(round)) return
        if (ringing) {
            _state.update { it.copy(garmin = it.garmin.copy(finding = WatchFinding.RINGING)) }
        } else {
            // false while still asking: the watch refused; false while it rings: it stopped, which is nothing to complain about
            val asking = _state.value.garmin.finding == WatchFinding.ASKING
            endFinding(round, if (asking) FindFailure.REFUSED else null)
        }
    }

    private fun endFinding(round: Finding, failure: FindFailure?) {
        synchronized(lock) {
            if (finding !== round) return
            finding = null
        }
        // the round's own timer has nothing left to do (when it is the one ending the round, this is its last step)
        round.timer?.cancel()
        _state.update { it.copy(garmin = it.garmin.copy(finding = WatchFinding.IDLE, findFailure = failure, step = null)) }
        val ringer = round.ringer ?: return
        scope.launch {
            delay(findTimings.closeGraceMs)
            runCatching { ringer.close() }
        }
    }

    /** Experimental: asks Android to look for the remembered watch about every three hours, with the app closed. */
    fun setGarminBackground(on: Boolean) {
        garminOptions.background = on
        onBleBackgroundWanted(on)
        if (!on) {
            // switching the background off removes the pairing too; the three-hour job is cancelled by the callback above
            disassociateCompanion()
        } else {
            // switching it back on resumes watching for an association that is still there
            val stored = companionStore.load()
            val remembered = garminMemory.load()
            if (stored is CompanionAssociation.Associated && remembered != null && stored.address == remembered.address && companionTrigger.available) {
                companionTrigger.startObserving(stored)
                _state.update { it.copy(garmin = it.garmin.copy(companionObserving = companionTrigger.observing)) }
            }
        }
        _state.update { it.copy(garmin = it.garmin.copy(background = on)) }
    }

    /**
     * v2.4.0 (B3): Android's pairing flow finished for [address] with [associationId]. Only the remembered
     * watch is kept: a different address is refused, removed from Android, and never replaces the
     * remembered watch. Returns true when the association was kept and is being watched (while the
     * background switch is on; otherwise it is kept and starts watching when the switch goes on).
     */
    fun companionAssociated(address: String, associationId: String): Boolean {
        val watch = garminMemory.load() ?: return false
        if (address != watch.address) {
            companionTrigger.disassociate(associationId)
            if (companionStore.load() is CompanionAssociation.None) {
                _state.update { it.copy(garmin = it.garmin.copy(companion = CompanionAssociation.WrongAddress(address))) }
            }
            return false
        }
        if (!companionTrigger.available) return false
        val associated = CompanionAssociation.Associated(address, associationId)
        companionStore.save(associated)
        if (garminOptions.background) companionTrigger.startObserving(associated)
        _state.update { it.copy(garmin = it.garmin.copy(companion = associated, companionObserving = companionTrigger.observing)) }
        return true
    }

    /**
     * v2.4.0 (B3): the associated watch appeared nearby. One background sync, through the same claim
     * as the WorkManager job and the watch's own automatic sync, and only for the remembered watch.
     * A NOT_FOUND here is not re-fired: the next appearance or the three-hour job picks it up.
     */
    suspend fun companionDeviceAppeared(address: String): BleBackgroundOutcome {
        val watch = garminMemory.load() ?: return BleBackgroundOutcome.SKIPPED
        if (!garminOptions.background) return BleBackgroundOutcome.SKIPPED
        val stored = companionStore.load()
        if (stored !is CompanionAssociation.Associated || stored.address != address || stored.address != watch.address) return BleBackgroundOutcome.SKIPPED
        return syncGarminInBackground()
    }

    /** v2.4.0 (B3): the watch went away. Never cancels a running sync; it finishes on its own and releases the claim in `finally`. */
    fun companionDeviceDisappeared(address: String) = Unit

    /**
     * v2.4.0 (B3): stops watching and removes the association, from Android and from the settings.
     * The WorkManager job is untouched: it is the fallback, and it keeps running while the companion
     * trigger is active and after it is gone.
     */
    fun disassociateCompanion() {
        val stored = companionStore.load()
        companionTrigger.stopObserving()
        if (stored is CompanionAssociation.Associated) companionTrigger.disassociate(stored.associationId)
        companionStore.clear()
        _state.update { it.copy(garmin = it.garmin.copy(companion = CompanionAssociation.None, companionObserving = false)) }
    }

    /**
     * One background attempt, for the job: the remembered watch only (nothing is searched for or paired without the
     * person), run to the end on the caller's thread. A watch that is simply not in range is worth a retry later.
     */
    suspend fun syncGarminInBackground(): BleBackgroundOutcome {
        val watch = garminMemory.load()
        if (!garminOptions.background || watch == null) return BleBackgroundOutcome.SKIPPED
        // The remembered address only: no scan, and no location permission. Also keep the watch's own automatic sync
        // (B21) and a find-my-watch round from fighting the background job for the link.
        if (!claimSync(watch.name, SyncSource.GARMIN_BLE, respectAutoSync = true)) return BleBackgroundOutcome.SKIPPED
        return try {
            val result = withContext(io) { runSync(SyncFailure.NO_FILES) { garminBle.open(watch.copy(paired = true)) } }
            publish(SyncSource.GARMIN_BLE, result, refreshAfter = false)
            when {
                result is SyncStatus.Done -> BleBackgroundOutcome.SYNCED
                result is SyncStatus.Failed && result.reason == SyncFailure.NOT_FOUND -> BleBackgroundOutcome.RETRY
                result is SyncStatus.Failed && result.reason == SyncFailure.NO_FILES -> BleBackgroundOutcome.SYNCED // nothing new
                else -> BleBackgroundOutcome.FAILED
            }
        } finally {
            // A stopped worker cancels inside runSync: reset the card before letting the claim go, or it stays Running.
            if (_state.value.sync is SyncStatus.Running) _state.update { it.copy(sync = SyncStatus.Idle) }
            releaseSync()
        }
    }

    /**
     * Takes the one sync slot under [lock], so a check-then-set race cannot start two syncs. With [respectAutoSync] the
     * background job also yields to the watch's own automatic sync (B21) and its cooldown, and counts as one itself.
     * The state change stays a pure copy inside the lock: it calls nothing that could take the lock again.
     */
    private fun claimSync(name: String, source: SyncSource, respectAutoSync: Boolean = false): Boolean = synchronized(lock) {
        if (syncClaimed || sendingFiles || askingApps || finding != null) return@synchronized false
        if (respectAutoSync) {
            if (autoSyncJob?.isActive == true) return@synchronized false
            val at = now().toEpochMilli()
            if (lastAutoSyncAt != 0L && at - lastAutoSyncAt < autoSyncTimings.cooldownMs) return@synchronized false
            lastAutoSyncAt = at
        }
        syncClaimed = true
        _state.update { it.copy(sync = SyncStatus.Running(name, 0, 0, ""), syncSource = source) }
        true
    }

    private fun releaseSync() {
        synchronized(lock) { syncClaimed = false }
    }

    /**
     * Forgets the remembered watch (Android's pairing stays; remove it in the phone's Bluetooth settings). Since v1.47.0
     * the watch used before it, if there is one, becomes the current watch.
     */
    fun forgetGarmin() {
        val before = garminMemory.load() ?: return
        disassociateCompanion()
        val others = garminMemory.others()
        val next = others.firstOrNull()
        garminMemory.save(next)
        garminMemory.saveOthers(others.drop(1))
        // a question still on its way keeps the button waiting; its answer is dropped, since it belongs to the watch before
        _state.update { it.copy(garmin = it.garmin.copy(remembered = next, others = others.drop(1), apps = WatchAppsUi(asking = it.garmin.apps.asking), autoSyncSeen = null)) }
        onWatchChanged(before, next)
    }

    /** v1.47.0 (B11): makes [watch], one synced before, the current watch again, without syncing it. */
    fun useGarmin(watch: GarminBleWatch) {
        if (_state.value.sync is SyncStatus.Running) return
        makeCurrent(watch.copy(paired = true))
    }

    /** v1.47.0 (B11): forgets one of the other watches; the current one stays. */
    fun forgetOtherGarmin(watch: GarminBleWatch) {
        val others = garminMemory.others().filter { it.address != watch.address }
        garminMemory.saveOthers(others)
        _state.update { it.copy(garmin = it.garmin.copy(others = others)) }
    }

    /** The current watch becomes [watch]; the one before goes to the front of the others, and the list stays short. */
    private fun makeCurrent(watch: GarminBleWatch) {
        val before = garminMemory.load()
        // v2.4.0 (B3): the old watch's pairing does not follow the switch; the new watch needs its own opt-in
        if (before?.address != watch.address) disassociateCompanion()
        val others = (listOfNotNull(before) + garminMemory.others())
            .filter { it.address != watch.address }
            .distinctBy { it.address }
            .take(GarminWatchMemory.MAX_OTHERS)
        garminMemory.save(watch)
        garminMemory.saveOthers(others)
        _state.update {
            val moved = before?.address != watch.address
            val apps = if (moved) WatchAppsUi(asking = it.garmin.apps.asking) else it.garmin.apps
            // v1.61.0: the line about the last request for a sync belongs to the watch that asked
            it.copy(garmin = it.garmin.copy(remembered = watch, others = others, apps = apps, autoSyncSeen = if (moved) null else it.garmin.autoSyncSeen))
        }
        if (before?.address != watch.address) onWatchChanged(before, watch)
    }

    private suspend fun runSync(whenEmpty: SyncFailure, open: suspend () -> OpenedWatch): SyncStatus {
        val opened = try {
            open()
        } catch (e: WatchLinkException) {
            return SyncStatus.Failed(
                when (e.reason) {
                    WatchLinkException.Reason.NOT_FOUND -> SyncFailure.NOT_FOUND
                    WatchLinkException.Reason.NO_PERMISSION -> SyncFailure.NO_PERMISSION
                    WatchLinkException.Reason.CANNOT_OPEN -> SyncFailure.CANNOT_OPEN
                    WatchLinkException.Reason.NOT_PAIRED -> SyncFailure.NOT_PAIRED
                },
                e.message,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a link that failed in a way it did not foresee still ends as a message, never as a crash
            return SyncStatus.Failed(SyncFailure.CANNOT_OPEN, e.message)
        }
        return try {
            opened.use { watch ->
                val name = watch.source.deviceName
                val report = WatchSyncService(zone()).sync(
                    watch.source,
                    repo,
                    onProgress = { p: WatchSyncProgress ->
                        _state.update { it.copy(sync = SyncStatus.Running(name, p.done, p.total, p.current)) }
                    },
                )
                // a listener that fails costs the sync nothing
                report.heartProfile?.let { profile -> runCatching { onHeartProfile(profile) } }
                when {
                    report.filesFound == 0 -> SyncStatus.Failed(whenEmpty)
                    // Everything that was tried failed to read: the cable came out or the folder went away, nothing was read.
                    report.filesRead == 0 && report.filesSkipped == 0 && report.errors.isNotEmpty() ->
                        SyncStatus.Failed(SyncFailure.OTHER, report.errors.first())
                    else -> {
                        onDataChanged()
                        SyncStatus.Done(name, report)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncStatus.Failed(SyncFailure.OTHER, e.message)
        }
    }

    // ------------------------------------------------------------------------- live heart rate

    private var scan: AutoCloseable? = null
    private var connection: AutoCloseable? = null
    private var recording = LiveHeartRate()
    private var recordingStart: Instant? = null

    /** Bumped for every connection attempt and when the user stops, so late answers of an old connection are ignored. */
    private var generation = 0
    private val lock = Any()

    /** Only one automatic start per app process; a manual start or a stop must not be undone on the next resume. */
    private var autoStartTried = false

    /**
     * Starts the last sensor (or looks for one) when the app opens, unless the person turned it off. A watch that is
     * off or out of range ends as a normal stopped session; the person can start a scan by hand then.
     */
    fun startAutomatically() {
        if (autoStartTried) return
        autoStartTried = true
        if (!liveOptions.autoStart) return
        if (_state.value.live.phase != LivePhase.IDLE) return
        val remembered = liveMemory.load()
        if (remembered != null) connect(remembered) else startScan(autoConnect = true)
    }

    /** Turns the automatic start on or off; it takes effect at the next start of the app. */
    fun setAutoLive(on: Boolean) {
        liveOptions.autoStart = on
        _state.update { it.copy(autoLive = on) }
    }

    fun startScan(autoConnect: Boolean = false) {
        stopScan()
        _state.update { it.copy(live = LiveUi(phase = LivePhase.SCANNING)) }
        scan = ble.scan(
            onFound = { sensor ->
                var connectNow = false
                _state.update { ui ->
                    val live = ui.live
                    val sensors = if (live.sensors.any { it.address == sensor.address }) live.sensors else live.sensors + sensor
                    if (autoConnect && live.phase == LivePhase.SCANNING) {
                        // Claim the phase here, so a second sensor arriving in the same scan cannot also auto-connect.
                        connectNow = true
                        ui.copy(live = live.copy(phase = LivePhase.CONNECTING, sensors = sensors, sensorName = sensor.name))
                    } else {
                        ui.copy(live = live.copy(sensors = sensors))
                    }
                }
                if (connectNow) connect(sensor)
            },
            onError = { message ->
                stopScan()
                _state.update { it.copy(live = it.live.copy(phase = LivePhase.STOPPED, error = message)) }
            },
        )
    }

    fun stopScan() {
        scan?.close()
        scan = null
        _state.update { ui ->
            if (ui.live.phase == LivePhase.SCANNING) ui.copy(live = ui.live.copy(phase = LivePhase.IDLE)) else ui
        }
    }

    fun connect(sensor: BleSensor) {
        scan?.close()
        scan = null
        liveMemory.save(sensor)
        synchronized(lock) {
            generation++
            connection?.close()
            connection = null
        }
        recording = LiveHeartRate()
        recordingStart = null
        _state.update { it.copy(live = LiveUi(phase = LivePhase.CONNECTING, sensorName = sensor.name)) }
        open(sensor, attempt = 0)
    }

    /** One connection attempt; [attempt] is 0 for the first and counts the retries after a lost connection. */
    private fun open(sensor: BleSensor, attempt: Int) {
        val mine = synchronized(lock) { ++generation }
        val link = ble.connect(
            sensor,
            object : HeartRateListener {
                /** A connection that worked before it dropped starts the count of failed attempts over. */
                private var worked = false

                override fun onConnected() {
                    if (!current(mine)) return
                    worked = true
                    _state.update { it.copy(live = it.live.copy(phase = LivePhase.STREAMING, error = null, reconnectAttempt = 0)) }
                }

                override fun onMeasurement(measurement: HeartRateMeasurement) {
                    if (current(mine)) record(measurement)
                }

                override fun onDisconnected(error: String?) {
                    if (!current(mine)) return
                    val next = if (worked) 1 else attempt + 1
                    // A null error is a connection closed on purpose; anything else is a sensor that went away.
                    if (error != null && next <= maxReconnects) reconnectLater(sensor, next) else stopWith(error)
                }
            },
        )
        synchronized(lock) {
            if (generation == mine) connection = link else link.close()
        }
    }

    private fun current(mine: Int) = synchronized(lock) { generation == mine }

    private fun stopWith(error: String?) {
        _state.update { it.copy(live = it.live.copy(phase = LivePhase.STOPPED, error = error, reconnectAttempt = 0)) }
    }

    private fun reconnectLater(sensor: BleSensor, attempt: Int) {
        val waiting = synchronized(lock) {
            connection?.close() // the lost connection is dead already; let the radio go
            connection = null
            ++generation
        }
        _state.update { it.copy(live = it.live.copy(phase = LivePhase.RECONNECTING, error = null, reconnectAttempt = attempt)) }
        scope.launch {
            reconnectDelay(attempt)
            if (current(waiting)) open(sensor, attempt) // otherwise the user stopped, or started another connection
        }
    }

    @Synchronized
    private fun record(measurement: HeartRateMeasurement) {
        val time = now()
        if (recordingStart == null) recordingStart = time
        recording.add(time, measurement)
        _state.update { ui ->
            ui.copy(
                live = ui.live.copy(
                    bpm = recording.current,
                    min = recording.min,
                    avg = recording.avg,
                    max = recording.max,
                    rmssdMs = recording.rmssdMs()?.roundToInt(),
                    seconds = recordingStart?.let { Duration.between(it, time).seconds } ?: 0,
                    hasData = recording.count > 0,
                ),
            )
        }
    }

    fun stopLive() {
        scan?.close()
        scan = null
        synchronized(lock) {
            generation++ // answers of the connection that is being closed, and any waiting retry, no longer count
            connection?.close()
            connection = null
        }
        _state.update { ui ->
            if (ui.live.phase == LivePhase.IDLE) ui else ui.copy(live = ui.live.copy(phase = LivePhase.STOPPED, reconnectAttempt = 0))
        }
    }

    /** Saves the recording as an activity. False when there is nothing to save or it was saved already. */
    fun saveLive(name: String, sport: Sport): Boolean {
        val live = _state.value.live
        if (live.saved) return false
        val activity = recording.toActivity(name, sport) ?: return false
        repo.upsertActivity(activity)
        _state.update { it.copy(live = it.live.copy(saved = true)) }
        onDataChanged()
        return true
    }

    /** Ends any scan or connection; call when the screen goes away for good. */
    fun close() {
        stopLive()
        stopFindGarmin()
        stopFindMyWatch()
    }
}
