package nl.tufein.openconnect

import android.app.Application
import android.os.StrictMode
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import nl.tufein.openconnect.ai.AiController
import nl.tufein.openconnect.ai.AiSettings
import nl.tufein.openconnect.ai.CoachController
import nl.tufein.openconnect.core.StatsService
import nl.tufein.openconnect.core.reports.CoachFacts
import nl.tufein.openconnect.core.reports.HttpTransport
import nl.tufein.openconnect.core.reports.ReportService
import nl.tufein.openconnect.core.reports.UrlConnectionTransport
import nl.tufein.openconnect.sync.BackgroundSync
import nl.tufein.openconnect.sync.DeviceSyncCardController
import nl.tufein.openconnect.sync.DeviceSyncController
import nl.tufein.openconnect.sync.DeviceSyncSettings
import nl.tufein.openconnect.sync.WorkManagerDeviceSync
import nl.tufein.openconnect.core.health.HealthConnectGateway
import nl.tufein.openconnect.core.health.NoHealthConnect
import nl.tufein.openconnect.health.AndroidHealthConnectGateway
import nl.tufein.openconnect.health.HealthConnectController
import nl.tufein.openconnect.health.HealthSettings
import nl.tufein.openconnect.notify.AndroidInstalledApps
import nl.tufein.openconnect.notify.AndroidNudgeNotifier
import nl.tufein.openconnect.notify.ForegroundForwarding
import nl.tufein.openconnect.notify.ForwardAccess
import nl.tufein.openconnect.notify.ForwardStore
import nl.tufein.openconnect.notify.ForwardingKeeper
import nl.tufein.openconnect.notify.InstalledApps
import nl.tufein.openconnect.notify.NoForwardingKeeper
import nl.tufein.openconnect.notify.NoInstalledApps
import nl.tufein.openconnect.notify.NotificationForwarder
import nl.tufein.openconnect.notify.NudgeNotifier
import nl.tufein.openconnect.notify.PhoneNotificationListener
import nl.tufein.openconnect.notify.NudgeService
import nl.tufein.openconnect.notify.NudgeSettings
import nl.tufein.openconnect.notify.WorkManagerNudgeSync
import nl.tufein.openconnect.widget.HomeWidget
import nl.tufein.openconnect.core.WidgetSummary
import java.time.LocalDate
import kotlinx.coroutines.launch
import nl.tufein.openconnect.sync.SyncLogKeeper
import nl.tufein.openconnect.sync.WorkManagerBackgroundSync
import nl.tufein.openconnect.sync.WorkManagerBleBackgroundSync
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.core.garmin.GarminHttp
import nl.tufein.openconnect.core.garmin.UrlConnectionGarminHttp
import nl.tufein.openconnect.core.updates.UpdateHttp
import nl.tufein.openconnect.core.updates.UrlConnectionUpdateHttp
import nl.tufein.openconnect.updates.UpdateController
import java.io.File
import nl.tufein.openconnect.garmin.GarminController
import nl.tufein.openconnect.garmin.GarminSettings
import nl.tufein.openconnect.watch.AndroidCompanionSync
import nl.tufein.openconnect.watch.AndroidGarminBleLink
import nl.tufein.openconnect.watch.BleHeartRateLink
import nl.tufein.openconnect.watch.CompanionSync
import nl.tufein.openconnect.watch.FolderLink
import nl.tufein.openconnect.watch.ForegroundLiveRecording
import nl.tufein.openconnect.watch.GarminBleLink
import nl.tufein.openconnect.watch.HeartRateLink
import nl.tufein.openconnect.watch.LiveWatchRegistry
import nl.tufein.openconnect.watch.LiveRecordingKeeper
import nl.tufein.openconnect.watch.NoCompanionSync
import nl.tufein.openconnect.watch.NoGarminBleLink
import nl.tufein.openconnect.watch.NoLiveRecordingKeeper
import nl.tufein.openconnect.watch.SafFolderLink
import nl.tufein.openconnect.watch.UsbWatchLink
import nl.tufein.openconnect.watch.WatchController
import nl.tufein.openconnect.watch.WatchLink
import nl.tufein.openconnect.watch.WatchLinkException
import java.time.Instant

/**
 * Wires the services once per process. The phone's USB, folders, Bluetooth and the network to Garmin are passed in
 * so tests can replace them.
 */
class AppContainer(
    val repository: SqliteRepository,
    val settings: SettingsStore,
    val usb: WatchLink,
    ble: HeartRateLink,
    folder: FolderLink = FolderLink { throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN) },
    garminHttp: GarminHttp = UrlConnectionGarminHttp(),
    garminSettings: GarminSettings = settings.garmin,
    garminNow: () -> Instant = { Instant.now() },
    /** The network to Claude and Gemini. Tests pass a fake. */
    aiTransport: HttpTransport = UrlConnectionTransport(),
    aiSettings: AiSettings = settings,
    /** Starts and stops the periodic Garmin sync job. Tests pass a fake; the app passes WorkManager. */
    backgroundSync: BackgroundSync = BackgroundSync { },
    /** Garmin's own Bluetooth protocol. Tests pass a fake; the app passes [AndroidGarminBleLink]. */
    garminBle: GarminBleLink = NoGarminBleLink,
    /** v1.33.0 (B5): rings when the watch looks for the phone. Tests pass their own; the default never rings. */
    val findPhone: nl.tufein.openconnect.core.findphone.FindPhone = nl.tufein.openconnect.findphone.quietFindPhone(),
    /** Bumped by the Bluetooth link when the watch reports a new charge, so the battery card can re-read it. */
    val batteryChanges: MutableStateFlow<Int> = MutableStateFlow(0),
    /** Bumped by the Bluetooth link when the watch was given weather, so the watch card can show it. */
    val weatherChanges: MutableStateFlow<Int> = MutableStateFlow(0),
    /** Bumped by the Bluetooth link when the watch reported its steps (v1.57.0), so the watch card can show them. */
    val stepsChanges: MutableStateFlow<Int> = MutableStateFlow(0),
    /** v1.58.0: bumped when the watch reports calories, floors, Body Battery or breathing. */
    val statsChanges: MutableStateFlow<Int> = MutableStateFlow(0),
    /** The network to the place search for the weather place (v1.56.0, B14). Tests pass a fake. */
    weatherHttp: nl.tufein.openconnect.core.weather.WeatherHttp = nl.tufein.openconnect.core.weather.UrlConnectionWeatherHttp(),
    /** Starts and stops the experimental background Bluetooth job. Tests pass a fake; the app passes WorkManager. */
    bleBackgroundSync: BackgroundSync = BackgroundSync { },
    /**
     * v2.4.0 (B3): the CompanionDeviceManager that associates the remembered watch and reports when it comes near.
     * Tests pass a fake; without it the background switch keeps only the periodic job.
     */
    companionSync: CompanionSync = NoCompanionSync,
    bleOptions: nl.tufein.openconnect.watch.GarminBleOptions = settings.garminBle,
    /** Shows a nudge. Tests pass a fake; the app posts an Android notification. */
    nudgeNotifier: NudgeNotifier = NudgeNotifier { },
    /** Starts and stops the job that checks for nudges. Tests pass a fake; the app passes WorkManager. */
    private val nudgeSync: BackgroundSync = BackgroundSync { },
    nudgeSettings: NudgeSettings = settings.nudges,
    /** Hands the summary for Tasker and Home Assistant to other apps (v1.30.0). Tests pass a fake; the app broadcasts. */
    automationSender: nl.tufein.openconnect.automation.AutomationSender = nl.tufein.openconnect.automation.AutomationSender { },
    /** The network to the person's own OpenConnect server (v1.31.0). Tests pass a fake. */
    homeServerHttp: nl.tufein.openconnect.core.homeserver.HomeServerHttp = nl.tufein.openconnect.core.homeserver.UrlConnectionHomeServerHttp(),
    homeServerSettings: nl.tufein.openconnect.homeserver.HomeServerSettings = settings.homeServer,
    /** Redraws the home-screen widgets after new data arrived. */
    private val widgetRefresh: ((summary: () -> WidgetSummary) -> Unit)? = null,
    /** The phone's Health Connect. Tests pass a fake; the app passes the real one. */
    healthConnect: HealthConnectGateway = NoHealthConnect,
    healthSettings: HealthSettings = settings.health,
    /** The network to Oura. Tests pass a fake. */
    ouraHttp: nl.tufein.openconnect.core.oura.OuraHttp = nl.tufein.openconnect.core.oura.UrlConnectionOuraHttp(),
    ouraSettings: nl.tufein.openconnect.oura.OuraSettings = settings.oura,
    /** Starts and stops the Oura job. Tests pass a fake; the app passes WorkManager. */
    ouraSync: BackgroundSync = BackgroundSync { },
    /** Starts and stops the Health Connect fill job. Tests pass a fake; the app passes WorkManager. */
    healthSync: BackgroundSync = BackgroundSync { },
    /** Keeps a live heart-rate recording alive with the screen off. Tests pass a fake; the app posts a notification. */
    keeper: LiveRecordingKeeper = NoLiveRecordingKeeper,
    /** What the person chose for notifications on the watch. */
    forwardStore: ForwardStore = settings.forwarding,
    /** Keeps the watch connection alive while notifications are sent. Tests pass a fake; the app shows a notification. */
    forwardKeeper: ForwardingKeeper = NoForwardingKeeper,
    /** Whether Android's notification access is given. Tests pass a fake; the app asks Android. */
    forwardAccess: () -> Boolean = { false },
    /** Whether the Bluetooth permission is given. Tests pass a fake; the app asks Android. */
    forwardBluetooth: () -> Boolean = { false },
    forwardScreenOn: () -> Boolean = { true },
    /** The line the watch shows when the text is hidden (translated by the app). */
    forwardHiddenBody: () -> String = { "New notification" },
    /** Swipes a notification away on the phone when it was dismissed on the watch. */
    forwardDismiss: (key: String) -> Unit = {},
    /** The apps to choose from. Tests pass a fake. */
    val installedApps: InstalledApps = NoInstalledApps,
    /** Where a notification connection and a sync find out about each other; the app shares it with the Bluetooth link. */
    val liveRegistry: LiveWatchRegistry = LiveWatchRegistry(),
    /** The name of this app's package, whose notifications are never sent on. */
    forwardOwnPackage: String = "nl.tufein.openconnect",
    /** v1.59.0: which watch features the watch has taken part in, read from every line of [forwardTrail]. */
    val watchCheck: nl.tufein.openconnect.watch.WatchCheck = nl.tufein.openconnect.watch.WatchCheck(),
    /**
     * What forwarding did, line by line (the "What is happening?" part of the card). The app shares it with the Bluetooth
     * link; a trail passed in should hand its lines to [watchCheck] as this default does.
     */
    val forwardTrail: nl.tufein.openconnect.notify.ForwardTrail = nl.tufein.openconnect.notify.ForwardTrail(onLine = watchCheck::note),
    /** Asks Android to start the notification listener again. Tests pass a fake. */
    forwardRebind: () -> Unit = {},
    /** Whether Android lets the app show notifications. Tests pass a fake; the app asks Android. */
    forwardNotificationsAllowed: () -> Boolean = { true },
    /** Where a verified update APK is kept until Android installs it. The app uses its own cache directory. */
    updateDir: File = File(System.getProperty("java.io.tmpdir"), "openconnect-updates"),
    /** The network to GitHub's releases. Tests pass a fake. */
    updateHttp: UpdateHttp = UrlConnectionUpdateHttp(),
    /** Whether a downloaded APK carries the installed app's signature. Tests pass a fake; the app asks Android. */
    updateSigner: (File) -> Boolean = { true },
    /** Plays the 8-bit tunes of the retro pack. Tests pass a fake; the app passes AudioTrack. */
    val chiptune: nl.tufein.openconnect.ui.ChiptunePlayer = nl.tufein.openconnect.ui.AudioTrackChiptunePlayer(),
    /** Starts and stops the encrypted device-sync job (M2 PR-C2). Tests pass a fake; the app passes WorkManager. */
    deviceSyncJob: BackgroundSync = BackgroundSync { },
    /** The device-sync switch, workspace id and vault keys (M2 PR-C2). Tests pass a fake. */
    deviceSyncSettings: DeviceSyncSettings = settings.sync,
    /**
     * The relay transport factory for device sync (M2 PR-C2). Null builds the real HTTPS transport over the
     * home-server address and token above; tests pass a fake relay.
     */
    deviceSyncTransport: (() -> nl.tufein.openconnect.core.sync.RelayTransport)? = null,
) {
    val stats = StatsService(repository)

    /** When the app is locked. Android's own check (fingerprint, face, screen lock) is in [nl.tufein.openconnect.lock]. */
    val lockGate = nl.tufein.openconnect.core.LockGate(settings.appLock)

    fun setAppLock(on: Boolean) {
        settings.appLock = on
        lockGate.enabled = on
        if (on) lockGate.markUnlocked() // the person has just passed the check to switch it on
    }

    /** The notifications that are due: the app's job calls [NudgeService.check]. */
    val nudges = NudgeService(repository, stats, nudgeSettings, nudgeNotifier)

    private val nudgeState = nudgeSettings

    fun setNudges(on: Boolean) {
        nudgeState.enabled = on
        nudgeSync.set(on)
    }

    /** What the home-screen widget shows for [today]. */
    fun widgetSummary(today: LocalDate): WidgetSummary = WidgetSummary.of(repository, stats, settings.weeklyGoals, today)

    /** The summary for Tasker and Home Assistant (v1.30.0); sent only while the person has it switched on. */
    val automation = nl.tufein.openconnect.automation.AutomationBridge(automationSender) { settings.shareWithAutomation }

    /** Works the summary out and sends it when it changed; nothing is worked out while the switch is off. */
    fun publishAutomation(today: LocalDate = LocalDate.now()): Boolean {
        if (!automation.isOn) return automation.publish(emptyMap())
        val unwell = nl.tufein.openconnect.core.JournalBook.decode(settings.journal).unwellRecently(today)
        return automation.publish(nl.tufein.openconnect.core.AutomationSummary.of(repository, stats, today, unwell))
    }

    /** The person's own server (v1.31.0): the card in Settings and the push after every sync, while switched on. */
    val homeServer = nl.tufein.openconnect.homeserver.HomeServerController(
        repo = repository,
        http = homeServerHttp,
        settings = homeServerSettings,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
    )

    /**
     * M2 PR-C2: the encrypted device-to-device sync, over the same repository and database file (schema 16)
     * and the person's own server as relay. Off by default: it does nothing at all until the switch (not built
     * yet, D2) calls [DeviceSyncController.enable], which plans the periodic job through [deviceSyncJob].
     */
    val deviceSync = DeviceSyncController(
        repo = repository,
        store = nl.tufein.openconnect.data.SqliteSyncStore(repository),
        settings = deviceSyncSettings,
        address = { homeServerSettings.address },
        token = { homeServerSettings.token },
        transportFactory = deviceSyncTransport ?: {
            nl.tufein.openconnect.core.sync.UrlConnectionSyncTransport(
                address = { homeServerSettings.address },
                token = { homeServerSettings.token },
                workspaceId = { deviceSyncSettings.workspaceId },
            )
        },
        onBackgroundWanted = deviceSyncJob::set,
    )

    private val deviceSyncWanted = deviceSyncJob

    /**
     * M2 PR-D2: the card *Sync between apparaten* in Settings. It holds the state the card shows and
     * sends the actions to the controller above; the switch, the pairing routes, the device list and
     * the recovery buttons all go through it. The card itself (a composable) knows nothing about the
     * network or the vault.
     */
    val deviceSyncCard = DeviceSyncCardController(
        controller = deviceSync,
        settings = deviceSyncSettings,
        configured = {
            val address = homeServerSettings.address
            !address.isNullOrBlank() && !homeServerSettings.token.isNullOrBlank()
        },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
    )

    /** What the last syncs did, for the Settings screen. */
    val syncLog = SyncLogKeeper(load = { settings.syncLogText }, save = { settings.syncLogText = it })
    val reports = ReportService(repository, stats)

    /** Emits whenever the watch screen wrote data, so the other screens reload. */
    val dataChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The Health Connect card. */
    val health = HealthConnectController(
        repo = repository,
        gateway = healthConnect,
        settings = healthSettings,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        onDataChanged = { dataChanged.tryEmit(Unit) },
        ledger = settings.healthLedger,
        onSynced = syncLog::record,
        onBackgroundWanted = healthSync::set,
    )

    init {
        // After every sync that wrote something, Health Connect gets the new activities (only when the switch is on).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { dataChanged.collect { health.autoExport() } }
        nudgeSync.set(nudgeState.enabled) // a switch left on keeps its job after an update or reboot
        deviceSyncWanted.set(deviceSyncSettings.enabled) // M2 PR-C2: the device-sync switch likewise
        // Only the real app has widgets; the summary is worked out only when one is on the home screen.
        widgetRefresh?.let { refresh ->
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                dataChanged.collect { runCatching { refresh { widgetSummary(LocalDate.now()) } }.onFailure { } }
            }
        }
        // New data from the watch or a sync: Tasker and Home Assistant hear about it too, when switched on.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { dataChanged.collect { runCatching { publishAutomation() }.onFailure { } } }
        // And the person's own server gets what it has not had yet, when switched on (v1.31.0).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { dataChanged.collect { homeServer.autoPush() } }
    }

    /** The in-app updater: GitHub releases, checksum-verified APK in the cache, then Android's installer. */
    val updates = UpdateController(
        dir = updateDir,
        currentVersion = BuildConfig.VERSION_NAME,
        http = updateHttp,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        sameSigner = updateSigner,
    )

    val watch = WatchController(
        repo = repository,
        usb = usb,
        ble = ble,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        onDataChanged = { dataChanged.tryEmit(Unit) },
        folder = folder,
        garminBle = garminBle,
        garminMemory = settings.garminWatch,
        onSynced = syncLog::record,
        garminOptions = bleOptions,
        onBleBackgroundWanted = bleBackgroundSync::set,
        companion = companionSync,
        keeper = keeper,
        liveMemory = settings.liveSensor,
        liveOptions = settings.liveOptions,
        onWatchChanged = { from, to ->
            // v1.47.0 (B11): the battery card follows the current watch, and the notification link moves to it
            settings.switchWatchBattery(from?.address, to?.address)
            batteryChanges.value++
            forwarding.reconnect()
        },
        // v1.61.0 (B21): the automatic sync writes its lines where the Bluetooth side writes, so the watch check sees them
        log = forwardTrail::add,
        // v1.63.0 (B23): the open connection tells the watch whether it may upload by itself
        onAutoSyncChanged = { on ->
            val link = liveRegistry.current()
            if (link != null && !link.changeAutoUpload(on)) forwardTrail.add("settings: the connection to the watch could not tell it")
        },
        // v1.64.0 (B10): the watch's maximum heart rate and the rest, for the Zones tab; kept only when newer
        onHeartProfile = { profile -> settings.keepWatchHeartProfile(profile) },
        // v1.56.0 (B14): the places that fit a typed name, in the app's language; only that name leaves the phone
        searchPlaces = { query ->
            nl.tufein.openconnect.core.weather.PlaceSearch(weatherHttp).search(query, AppLocale.resolve(settings.appLanguage))
        },
    ).also { controller ->
        // v1.61.0 (B21): the open notification connection hears the watch ask for a sync; the controller decides
        liveRegistry.onSyncWanted = { address, request -> controller.watchAsksSync(address, request) }
    }

    /**
     * v1.62.0 (B22): tells the watch when the phone's clock or time zone changes, and each time the notification connection
     * comes up (it listens to the registry itself). The app hands it Android's broadcasts; its lines go to the same log as
     * the Bluetooth side's.
     */
    val watchClock = nl.tufein.openconnect.watch.WatchClock(
        registry = liveRegistry,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        log = forwardTrail::add,
    )

    /** Sends phone notifications to the watch (the card on the Watch screen). */
    val forwarding = NotificationForwarder(
        store = forwardStore,
        memory = settings.garminWatch,
        link = garminBle,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        ownPackage = forwardOwnPackage,
        accessGranted = forwardAccess,
        screenOn = forwardScreenOn,
        bluetoothAllowed = forwardBluetooth,
        keeper = forwardKeeper,
        hiddenBody = forwardHiddenBody,
        dismissOnPhone = forwardDismiss,
        syncBusy = { liveRegistry.syncBusy },
        trail = forwardTrail,
        rebindListener = forwardRebind,
        notificationsAllowed = forwardNotificationsAllowed,
    )

    val garmin = GarminController(
        settings = garminSettings,
        repo = repository,
        http = garminHttp,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        now = garminNow,
        onDataChanged = { dataChanged.tryEmit(Unit) },
        onBackgroundWanted = backgroundSync::set,
        onSynced = syncLog::record,
        retry = nl.tufein.openconnect.core.RetryPolicy.standard(),
    )

    /** The Oura Ring link. */
    val oura = nl.tufein.openconnect.oura.OuraController(
        settings = ouraSettings,
        repo = repository,
        http = ouraHttp,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        onDataChanged = { dataChanged.tryEmit(Unit) },
        onSynced = syncLog::record,
        // The background job runs only for someone who chose the Oura Ring and logged in.
        onBackgroundWanted = { wanted -> ouraSync.set(wanted && settings.useOura) },
        retry = nl.tufein.openconnect.core.RetryPolicy.standard(),
    )

    private val ouraJob = ouraSync

    /** Starts or stops the Oura background job after the choice of devices changed. */
    fun applySources() {
        ouraJob.set(settings.useOura && oura.state.value.connected)
    }

    /** The keys, models and choice of AI provider (Claude, Gemini, or the offline reports). */
    val ai = AiController(
        settings = aiSettings,
        transport = aiTransport,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
    )

    /** The latest bounded plan digest, replaced after every serialized plan reload. */
    private val currentCoachFacts = java.util.concurrent.atomic.AtomicReference(CoachFacts())

    /** The read-only conversation on the Coach screen. */
    val coach = CoachController(
        ai = ai,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        io = Dispatchers.IO,
        facts = currentCoachFacts::get,
    )

    /** Publishes only week/proposal facts; activities, journal and own workouts never enter the coach digest. */
    fun updateCoachFacts(facts: CoachFacts) {
        currentCoachFacts.set(facts)
    }
}

class OpenConnectApp : Application() {
    /** Tests set this before the first screen starts to put fake USB and Bluetooth in the app. */
    var containerOverride: AppContainer? = null

    /** Tests put a fake fingerprint check here; the real one needs a phone with a screen lock. */
    var unlockerOverride: ((androidx.activity.ComponentActivity) -> nl.tufein.openconnect.lock.Unlocker)? = null

    private val containerLazy = lazy {
        containerOverride ?: SettingsStore(this).let { settingsStore ->
            val registry = LiveWatchRegistry()
            val apps = AndroidInstalledApps(this)
            val watchCheck = nl.tufein.openconnect.watch.WatchCheck()
            val trail = nl.tufein.openconnect.notify.ForwardTrail(onLine = watchCheck::note)
            val batteryChanges = MutableStateFlow(0)
            val weatherChanges = MutableStateFlow(0)
            val stepsChanges = MutableStateFlow(0)
            val statsChanges = MutableStateFlow(0)
            // one service for every connection, so a watch that asks several ways and often costs one request per ten minutes
            val weatherService = nl.tufein.openconnect.core.weather.WeatherService(
                nl.tufein.openconnect.core.weather.OpenMeteo(nl.tufein.openconnect.core.weather.UrlConnectionWeatherHttp()),
            )
            val findPhone = nl.tufein.openconnect.core.findphone.FindPhone(
                alarm = nl.tufein.openconnect.findphone.AndroidPhoneAlarm(this),
                enabled = { settingsStore.garminBle.findPhone },
                timer = nl.tufein.openconnect.findphone.MainThreadTimer(),
                log = trail::add,
            )
            val garminBle = AndroidGarminBleLink(
                this,
                archiveAfterRead = { settingsStore.garminBle.archiveAfterRead },
                registry = registry,
                diagnostics = trail::add,
                notificationOptions = {
                    nl.tufein.openconnect.core.watch.ble.NotificationOptions(
                        dismissLabel = getString(R.string.forward_dismiss),
                        appName = { pkg -> apps.labelOf(pkg).takeIf { it != pkg } },
                    )
                },
                onBattery = { level ->
                    settingsStore.watchBattery = level
                    settingsStore.watchBatteryAt = System.currentTimeMillis()
                    batteryChanges.value++
                },
                onFindPhone = { start ->
                    if (start) findPhone.watchAsks() else findPhone.stop(nl.tufein.openconnect.core.findphone.FindPhoneStop.WATCH)
                },
                calendar = { from, to ->
                    if (settingsStore.garminBle.calendar) nl.tufein.openconnect.watch.AndroidCalendarReader.read(this, from, to) else emptyList()
                },
                music = { if (settingsStore.garminBle.music) nl.tufein.openconnect.watch.AndroidPhoneMusic(this) else null },
                weather = {
                    if (settingsStore.garminBle.weather) nl.tufein.openconnect.core.watch.ble.PhoneWeather { lat, lon -> weatherService.get(lat, lon) } else null
                },
                weatherWords = { nl.tufein.openconnect.core.weather.WeatherWords.forLanguage(AppLocale.resolve(settingsStore.appLanguage)) },
                weatherPlace = { settingsStore.garminBle.weatherPlace },
                liveSteps = { settingsStore.garminBle.liveSteps },
                onSteps = { steps, goal ->
                    // memory only: the settings never hear how many steps the person took
                    if (settingsStore.garminBle.liveSteps) {
                        settingsStore.garminBle.lastSteps = nl.tufein.openconnect.watch.LiveSteps(steps, goal, System.currentTimeMillis())
                        stepsChanges.value++
                    }
                },
                liveStats = { settingsStore.garminBle.liveStats },
                autoUpload = { settingsStore.garminBle.autoSync },
                onStat = { reading ->
                    // memory only, like the steps; the switch is checked again so a reading from an old connection is dropped
                    val options = settingsStore.garminBle
                    if (options.liveStats) {
                        synchronized(options) { options.lastStats = options.lastStats.with(reading, System.currentTimeMillis()) }
                        statsChanges.value++
                    }
                },
                onWeather = { given ->
                    settingsStore.garminBle.lastWeather = nl.tufein.openconnect.watch.LastWeather(
                        Math.round(given.now.tempC).toInt(), given.now.sky?.key, System.currentTimeMillis(),
                    )
                    weatherChanges.value++
                },
            )
            AppContainer(
            SqliteRepository(this),
            settingsStore,
            UsbWatchLink(this),
            nl.tufein.openconnect.watch.CombinedHeartRateLink(
                BleHeartRateLink(this),
                nl.tufein.openconnect.watch.GarminHeartRateLink(garminBle),
            ),
            folder = SafFolderLink(this),
            backgroundSync = WorkManagerBackgroundSync(this),
            garminBle = garminBle,
            findPhone = findPhone,
            batteryChanges = batteryChanges,
            weatherChanges = weatherChanges,
            stepsChanges = stepsChanges,
            statsChanges = statsChanges,
            bleBackgroundSync = WorkManagerBleBackgroundSync(this),
            companionSync = if (android.os.Build.VERSION.SDK_INT >= 31) AndroidCompanionSync(this) else NoCompanionSync,
            nudgeNotifier = AndroidNudgeNotifier(this),
            nudgeSync = WorkManagerNudgeSync(this),
            healthConnect = AndroidHealthConnectGateway(this),
            widgetRefresh = { summary -> HomeWidget.refresh(this, summary) },
            automationSender = nl.tufein.openconnect.automation.AndroidAutomationSender(this),
            ouraSync = nl.tufein.openconnect.sync.WorkManagerOuraSync(this),
            healthSync = nl.tufein.openconnect.sync.WorkManagerHealthSync(this),
            deviceSyncJob = WorkManagerDeviceSync(this),
            keeper = ForegroundLiveRecording(this),
            forwardKeeper = ForegroundForwarding(this, trail::add),
            forwardAccess = { ForwardAccess.hasNotificationAccess(this) },
            forwardBluetooth = { ForwardAccess.bluetoothAllowed(this) },
            forwardScreenOn = { ForwardAccess.screenOn(this) },
            forwardHiddenBody = { AppLocale.wrap(this, SettingsStore(this).appLanguage).getString(R.string.forward_hidden_body) },
            forwardDismiss = PhoneNotificationListener::cancel,
            installedApps = apps,
            liveRegistry = registry,
            forwardOwnPackage = packageName,
            forwardTrail = trail,
            watchCheck = watchCheck,
            forwardRebind = { PhoneNotificationListener.rebind(this) },
            forwardNotificationsAllowed = { ForwardAccess.notificationsAllowed(this) },
            updateDir = File(cacheDir, "updates"),
            updateSigner = { apk -> nl.tufein.openconnect.updates.ApkSigners.sameAsInstalled(this, apk) },
        ) }
    }

    val container: AppContainer by containerLazy

    /**
     * Android 13 and newer keep a language for this app alone (Settings > Apps > OpenConnect > Language). That choice
     * is the one to keep: it is stored and applied, so the widget, notifications and the next start agree with it.
     * Without one, the language stored in Settings is applied. Only a small [SettingsStore] is read here on purpose:
     * touching [container] this early would build the database, the Bluetooth link and every controller before the
     * first screen even exists.
     */
    override fun onCreate() {
        super.onCreate()
        StrictModeSetup.install()
        reconcileAppLanguage()
        listenForClockChanges()
    }

    /**
     * v1.62.0 (B22): Android says when the phone's clock is set or its time zone changes; the watch hears it through the
     * open notification connection. Without a container there is no such connection, so nothing is built for it.
     */
    private fun listenForClockChanges() {
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                if (!containerLazy.isInitialized()) return
                container.watchClock.phoneClockChanged(zone = intent.action == android.content.Intent.ACTION_TIMEZONE_CHANGED)
            }
        }
        try {
            androidx.core.content.ContextCompat.registerReceiver(this, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: RuntimeException) {
            // a phone that will not register it keeps the old behaviour: the watch asks for the time when it connects
        }
    }

    private var languageReconciled = false

    private fun reconcileAppLanguage() {
        if (languageReconciled) return
        languageReconciled = true
        // A13, the one deliberate exception: this must run before the first screen, and it reads the stored language
        // once. Android itself loads SharedPreferences on its own background thread and only makes the calling thread
        // wait for that load, raising an explicit disk-read violation for the wait; creating the preferences folder
        // on a fresh install is the matching write. Allowing disk access for just this call keeps the behaviour
        // (same reads, same writes, applied on the spot) without reporting a stall Android has already taken off
        // the main thread. The language write itself is apply(), which Android queues off the main thread.
        val previousRead = if (BuildConfig.DEBUG) StrictMode.allowThreadDiskReads() else null
        val previousWrite = if (BuildConfig.DEBUG) StrictMode.allowThreadDiskWrites() else null
        try {
            try {
                val settings = SettingsStore(this)
                val installed = AppCompatDelegate.getApplicationLocales()
                // A per-app locale such as "de-AT" counts as German. One we have no texts for is left to the stored choice.
                val chosen = if (installed.isEmpty) null else AppLocale.supportedPrefix(installed.toLanguageTags())
                if (chosen != null) {
                    settings.appLanguage = chosen
                    AppLocale.apply(chosen)
                } else {
                    AppLocale.apply(settings.appLanguage)
                }
            } catch (_: Throwable) {
                // A language that cannot be applied must never keep the app from starting.
            }
        } finally {
            if (previousWrite != null) StrictMode.setThreadPolicy(previousWrite)
            if (previousRead != null) StrictMode.setThreadPolicy(previousRead)
        }
    }
}
