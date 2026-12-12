package nl.tufein.openconnect.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.core.AchievementsCalculator
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.DemoDataset
import nl.tufein.openconnect.core.LookBackCalculator
import nl.tufein.openconnect.core.WaterEntry
import nl.tufein.openconnect.core.Backup
import nl.tufein.openconnect.core.BestEfforts
import nl.tufein.openconnect.core.OwnWorkout
import nl.tufein.openconnect.core.fitFile
import nl.tufein.openconnect.core.PlanAdaptation
import nl.tufein.openconnect.core.PlanAssessment
import nl.tufein.openconnect.core.PlanCalendar
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanDecision
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.PlanProgress
import nl.tufein.openconnect.core.PlanProposal
import nl.tufein.openconnect.core.RaceDay
import nl.tufein.openconnect.core.RaceGoal
import nl.tufein.openconnect.core.RaceState
import nl.tufein.openconnect.core.Races
import nl.tufein.openconnect.core.TrainingPlan
import nl.tufein.openconnect.core.TrainingPaces
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.core.WorkoutBook
import nl.tufein.openconnect.core.Workouts
import nl.tufein.openconnect.core.BackupCrypto
import nl.tufein.openconnect.core.BackupException
import nl.tufein.openconnect.core.WrongBackupPasswordException
import nl.tufein.openconnect.core.ExportAll
import nl.tufein.openconnect.core.Csv
import nl.tufein.openconnect.core.DataOverview
import nl.tufein.openconnect.core.SyncLog
import nl.tufein.openconnect.core.retro.Chiptune
import nl.tufein.openconnect.core.retro.Initials
import nl.tufein.openconnect.core.retro.LevelUp
import nl.tufein.openconnect.core.retro.Milestones
import nl.tufein.openconnect.core.SyncLogEntry
import nl.tufein.openconnect.core.ArchiveImport
import nl.tufein.openconnect.health.HealthUi
import nl.tufein.openconnect.core.DayInsights
import nl.tufein.openconnect.core.DayRecords
import nl.tufein.openconnect.core.DemoData
import nl.tufein.openconnect.core.ReadinessCalculator
import nl.tufein.openconnect.core.TrainingLoadCalculator
import nl.tufein.openconnect.core.BreathingCalculator
import nl.tufein.openconnect.core.DanielsPaces
import nl.tufein.openconnect.core.HealthYearsCalculator
import nl.tufein.openconnect.core.HrvBandCalculator
import nl.tufein.openconnect.core.PaceZones
import nl.tufein.openconnect.core.ThresholdCalculator
import nl.tufein.openconnect.core.TrainingStatusCalculator
import nl.tufein.openconnect.core.Gear
import nl.tufein.openconnect.core.ManualActivity
import nl.tufein.openconnect.core.Streaks
import nl.tufein.openconnect.core.GearBook
import nl.tufein.openconnect.core.HeartZones
import nl.tufein.openconnect.core.EarlyWarning
import nl.tufein.openconnect.core.FormCalculator
import nl.tufein.openconnect.core.Heatmap
import nl.tufein.openconnect.core.JournalBook
import nl.tufein.openconnect.core.JournalInsights
import nl.tufein.openconnect.core.JournalTag
import nl.tufein.openconnect.core.MonotonyCalculator
import nl.tufein.openconnect.core.OnThisDayCalculator
import nl.tufein.openconnect.core.RampRateCalculator
import nl.tufein.openconnect.core.RestingHrTrendCalculator
import nl.tufein.openconnect.core.StepGoalWeekCalculator
import nl.tufein.openconnect.core.SleepConsistencyCalculator
import nl.tufein.openconnect.core.Recovery
import nl.tufein.openconnect.core.SleepNeedCalculator
import nl.tufein.openconnect.core.SeasonPlan
import nl.tufein.openconnect.core.SeasonPlanner
import nl.tufein.openconnect.core.YearScoreCalculator
import nl.tufein.openconnect.core.YearOverviewCalculator
import nl.tufein.openconnect.core.TodayAdviceCalculator
import nl.tufein.openconnect.core.RaceDistance
import nl.tufein.openconnect.core.RaceShapeCalculator
import nl.tufein.openconnect.core.Vo2Max
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.personalRecords
import nl.tufein.openconnect.core.reports.AiVendor
import nl.tufein.openconnect.core.reports.coachFacts
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.core.reports.ReportPeriod
import nl.tufein.openconnect.core.weekStart
import nl.tufein.openconnect.ai.AiUi
import nl.tufein.openconnect.ai.CoachUi
import nl.tufein.openconnect.garmin.GarminUi
import nl.tufein.openconnect.watch.BleSensor
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.WatchInfo
import nl.tufein.openconnect.watch.WatchUi
import nl.tufein.openconnect.watch.hasBluetoothPermissions
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private const val MAX_IMPORT_BYTES = 25 * 1024 * 1024
private const val BACKUP_MAX_BYTES = 200 * 1024 * 1024

/** How many of the latest long runs have their tracks read to look for the hardest 20 minutes (v1.20.0). */
private const val THRESHOLD_RUNS = 40

/** Days of all-day readings behind the HRV band (14 shown plus 28 for the band) and the breathing trend (7 plus 28), with room to spare (v1.21.0). */
private const val HEALTH_HISTORY_DAYS = 60L

private val FIRST_DAY = LocalDate.of(1970, 1, 1)
private val LAST_DAY = LocalDate.of(2100, 12, 31)

const val WATCH_ROUTE = "watch"
const val WATCH_APPS_ROUTE = "watch-apps"
const val GARMIN_ROUTE = "garmin"
const val OURA_ROUTE = "oura"

/** Holds screen state and does all disk and network work off the main thread. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container
    private val repo = container.repository

    /**
     * The Settings screen's own view model (A5 step 2a); this class keeps thin delegates to it below, so the other
     * screens and the tests keep calling this view model exactly as before. Declared right after the container, whose
     * settings it reads; the hooks it is given are only called from actions, never while it is built, so the init
     * order further down (the locks above the init block) is untouched.
     */
    internal val settingsViewModel = SettingsViewModel(
        application,
        onGoalsChanged = { loadHome() },
        onSourcesChanged = { oura ->
            autoStartLive()
            loadDays()
            if (oura) container.oura.syncIfDue(OPEN_GAP)
        },
        onTell = { tell(it) },
    )

    /**
     * The Activities screen's own view model (A5 step 2b); this class keeps thin delegates to it below, so the other
     * screens and the tests keep calling this view model exactly as before. Declared right after the settings view
     * model, whose container it shares; the hooks it is given are only called from actions, never while it is built,
     * so the init order further down is untouched. The busy flag stays here because the weekly report uses it too.
     */
    internal val activitiesViewModel = ActivitiesViewModel(
        application,
        onRefreshAll = { refreshAll() },
        onBusyChanged = { on -> _busy.value = on },
        onTell = { tell(it) },
    )

    val settings get() = container.settings

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    val activities: StateFlow<ActivitiesState> get() = activitiesViewModel.activities

    /** The last merge or cut (v1.29.0), until it is undone, the next one is made or the app closes. */
    val historyUndo: StateFlow<HistoryUndo?> get() = activitiesViewModel.historyUndo

    val detail: StateFlow<DetailState> get() = activitiesViewModel.detail

    private val _import = MutableStateFlow(ImportUi())

    /** What the file import is doing, and what the last one did (v1.3.0). */
    val importState: StateFlow<ImportUi> = _import.asStateFlow()
    private val importCancelled = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _health = MutableStateFlow(HealthState())
    val health: StateFlow<HealthState> = _health.asStateFlow()

    private val _days = MutableStateFlow(DayState())
    val days: StateFlow<DayState> = _days.asStateFlow()

    private val _reports = MutableStateFlow(ReportsState())
    val reports: StateFlow<ReportsState> = _reports.asStateFlow()

    private val _trophies = MutableStateFlow(TrophiesState())

    // Guards the before-and-after of the trophy count (level-up messages). It must be declared above init: init starts the
    // first count on a background thread, and a property declared further down is still null at that moment.
    private val trophyLock = Any()

    // One automatic live start per process ([autoStartLive]). Above init for the same reason: init calls autoStartLive, and
    // an initialiser further down would set this back to false afterwards (the watch controller has its own guard too).
    private var autoLiveTried = false
    val trophies: StateFlow<TrophiesState> = _trophies.asStateFlow()

    /** What the last syncs did, newest first. */
    val syncLog: StateFlow<List<SyncLogEntry>> get() = settingsViewModel.syncLog

    private val _overview = MutableStateFlow<DataOverview?>(null)

    /** Where the data came from, counted per source. */
    val overview: StateFlow<DataOverview?> = _overview.asStateFlow()

    /** The weekly goals, as set in Settings. */
    val goals: StateFlow<WeeklyGoals> get() = settingsViewModel.goals

    /** "system", "dark" or "light". */
    val theme: StateFlow<String> get() = settingsViewModel.theme

    /** The language of the app's own texts: "system" (follow the phone) or "en", "nl", "de" or "fr". */
    val appLanguage: StateFlow<String> get() = settingsViewModel.appLanguage

    /** Which devices the person uses, as chosen at the first start or later in Settings. */
    val sources: StateFlow<SourcesUi> get() = settingsViewModel.sources

    /** Saves the choice of devices (from the first start or Settings); the first-start questions are then done. */
    fun setSources(garmin: Boolean, oura: Boolean) = settingsViewModel.setSources(garmin, oura)

    /** The colour theme. */
    val look: StateFlow<Look> get() = settingsViewModel.look

    /** The card under the battery and the optional cards on the front page. */
    val homePrefs: StateFlow<HomePrefs> get() = settingsViewModel.homePrefs

    /** The card under the battery: any [HomeMetric] key; an unknown key falls back to calories. */
    fun setHomeMetric(metric: String) = settingsViewModel.setHomeMetric(metric)

    fun setHomeBattery(show: Boolean) = settingsViewModel.setHomeBattery(show)

    fun setHomeOnThisDay(show: Boolean) = settingsViewModel.setHomeOnThisDay(show)

    fun setHomeJournal(show: Boolean) = settingsViewModel.setHomeJournal(show)

    fun setHomeLast7(show: Boolean) = settingsViewModel.setHomeLast7(show)

    fun setHomeLive(show: Boolean) = settingsViewModel.setHomeLive(show)

    fun setLook(palette: String) = settingsViewModel.setLook(palette)

    fun setLetters(letters: String) = settingsViewModel.setLetters(letters)

    fun setStyle(style: String) = settingsViewModel.setStyle(style)

    /** "soft" keeps the signals in the theme's family, "clear" gives each its own strong colour. */
    fun setSignals(signals: String) = settingsViewModel.setSignals(signals)

    /** "thin" (the default) or "bold"; the orbs on the front page and the ring tab follow it. */
    fun setRings(rings: String) = settingsViewModel.setRings(rings)

    /** Scanlines over the Retro style, on or off. */
    fun setScanlines(on: Boolean) = settingsViewModel.setScanlines(on)

    /** 8-bit tunes after a sync that brought something new, on or off. */
    fun setRetroSounds(on: Boolean) = settingsViewModel.setRetroSounds(on)

    /** Level-up messages (and their tunes, with the sounds on) after new data, on or off. */
    fun setLevelUps(on: Boolean) = settingsViewModel.setLevelUps(on)

    /** Plays the sync tune once, so the switch can be heard before it is trusted. */
    fun playTune() = settingsViewModel.playTune()

    private val _jingles = MutableSharedFlow<Chiptune.Tune>(extraBufferCapacity = 4)

    /**
     * A tune each time a sync brings something new while the sounds are on. Nothing is kept for later: MainActivity
     * listens only while the app is on screen, so a background sync never plays a tune into an empty room, and a tune
     * missed then does not play when the app comes back.
     */
    val jingles: SharedFlow<Chiptune.Tune> = _jingles.asSharedFlow()

    /** "auto" follows the hour; "dawn", "day", "dusk" and "night" hold one light. */
    fun setHero(hero: String) = settingsViewModel.setHero(hero)

    /** The icon on the launcher, one of [AppIcon]. */
    val appIcon: StateFlow<AppIcon> get() = settingsViewModel.appIcon

    fun setAppIcon(icon: AppIcon) = settingsViewModel.setAppIcon(icon)

    private val _now = MutableStateFlow(Instant.now())

    /** The time the screens measure "5 min ago" against. It moves when the app opens and when a sync changes. */
    val now: StateFlow<Instant> = _now.asStateFlow()

    private val _busy = MutableStateFlow(false)

    /** True while a report is being written. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** The watch screen's state and actions live in [AppContainer.watch], which outlives the activity. */
    val watch: StateFlow<WatchUi> get() = container.watch.state

    /** The charge of the watch and the ring for the card on the Watch screen, re-read with [refreshBattery]. */
    val battery = MutableStateFlow(BatteriesUi())

    /** Reads the stored charge again (after a watch sync, an Oura sync, or opening the screen). */
    fun refreshBattery() {
        battery.value = container.settings.batteries()
    }

    /** The Garmin account screen's state and actions live in [AppContainer.garmin], which outlives the activity. */
    val garmin: StateFlow<GarminUi> get() = container.garmin.state

    /** The AI providers (Claude, Gemini) and the coach live in the container, which outlives the activity. */
    val ai: StateFlow<AiUi> get() = container.ai.state

    val coach: StateFlow<CoachUi> get() = container.coach.state

    private val _navigation = Channel<String>(Channel.BUFFERED)

    /** Routes the UI should open, for example when a watch is plugged in. */
    val navigation = _navigation.receiveAsFlow()

    internal fun text(id: Int, vararg args: Any) =
        AppLocale.wrap(getApplication(), container.settings.appLanguage).getString(id, *args)

    internal fun tell(message: String) {
        // A message can be produced on an IO worker; resuming the snackbar collector there would touch the view tree
        // from the wrong thread (visible under Robolectric). Hand every message to the main thread first.
        viewModelScope.launch(Dispatchers.Main.immediate) { _messages.send(message) }
    }

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: ReportError) {
                tell(e.message ?: text(R.string.error_generic))
            } catch (e: FormatError) {
                tell(e.message ?: text(R.string.error_generic))
            } catch (e: IOException) {
                tell(text(R.string.error_io))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                tell(e.message ?: text(R.string.error_generic))
            }
        }
    }

    // These four are filled by refreshAll(), which the init block below starts on another thread, so they have to
    // exist before it (a property declared after an init block is still null while that block runs).
    private val _zones = MutableStateFlow(ZonesState())

    /** Heart-rate zones: the maximum, the zone table and the last four weeks. */
    val zones: StateFlow<ZonesState> = _zones.asStateFlow()

    private val _calendar = MutableStateFlow(CalendarState())

    /** The month calendar and the streaks. */
    val calendar: StateFlow<CalendarState> = _calendar.asStateFlow()

    private val _gear = MutableStateFlow(GearState())

    /** The shoes and what each pair has done. */
    val gear: StateFlow<GearState> = _gear.asStateFlow()

    private val _journal = MutableStateFlow(JournalState())

    /** What the journal says about the nights after the marked days. */
    val journal: StateFlow<JournalState> = _journal.asStateFlow()

    private val _score = MutableStateFlow(ScoreState())

    /** The hi-score card of one year. */
    val score: StateFlow<ScoreState> = _score.asStateFlow()

    private val _year = MutableStateFlow(YearState())

    /** The year in twelve months: steps, sleep, resting heart rate and trainings. */
    val year: StateFlow<YearState> = _year.asStateFlow()

    private val _lookBack = MutableStateFlow(LookBackState())

    /** Looking back over every year: this year against last, the month grid, the years and the records broken (v1.13.12). */
    val lookBack: StateFlow<LookBackState> = _lookBack.asStateFlow()

    private val _map = MutableStateFlow(MapState())

    /** The heatmap of all routes. Worked out when the Map tab is opened, and again after the data changes. */
    val map: StateFlow<MapState> = _map.asStateFlow()

    /** Every plan read/recompute/mutation runs inside this lock and re-reads persisted settings after acquiring it. */
    private val planMutex = Mutex()
    private var planActionToken: String? = null
    private var planActionProposalId: String? = null

    private val _plan = MutableStateFlow(PlanState())

    /** The training plan, adherence and the one current adaptation proposal. */
    val plan: StateFlow<PlanState> = _plan.asStateFlow()

    init {
        container.health.refresh()
        refreshAll()
        viewModelScope.launch { container.dataChanged.collect { refreshAll() } }
        // The retro pack: a sync that brought something new plays a tune, if the sounds are on. The log only ever grows
        // at the front, so what is new is everything before the entry that was on top last time (conflated updates
        // included); a cleared log has nothing new.
        viewModelScope.launch {
            var top = container.syncLog.entries.value.firstOrNull()
            container.syncLog.entries.collect { log ->
                val fresh = when (val last = top) {
                    null -> log
                    else -> log.indexOfFirst { it === last }.let { if (it < 0) emptyList() else log.take(it) }
                }
                top = log.firstOrNull()
                if (container.settings.retroSounds && fresh.any { it.ok && it.added > 0 }) _jingles.tryEmit(Chiptune.SYNC)
            }
        }
        // A sync starting or ending moves the clock "last synced" is measured against.
        viewModelScope.launch { container.garmin.state.collect { _now.value = Instant.now() } }
        // A key added or removed changes whether the coach can answer.
        viewModelScope.launch { container.ai.state.collect { container.coach.refresh() } }
        // The watch may answer its battery question after the sync has already finished; re-read it then too.
        viewModelScope.launch { container.batteryChanges.collect { refreshBattery() } }
        // The watch was given weather (v1.51.0): the Watch card shows what and when.
        viewModelScope.launch { container.weatherChanges.collect { container.watch.refreshWeather() } }
        // The watch reported its steps (v1.57.0): the Watch card shows how many.
        viewModelScope.launch { container.stepsChanges.collect { container.watch.refreshSteps() } }
        // The watch reported calories, floors, Body Battery or breathing (v1.58.0).
        viewModelScope.launch { container.statsChanges.collect { container.watch.refreshStats() } }
        autoStartLive()
        container.garmin.autoSyncIfDue()
    }

    /**
     * The app opened: continue the live heart rate without a tap when a sensor was remembered, or look for one. It is
     * deliberately one attempt per process; a person who stops the recording is not overruled on the next resume.
     */
    private fun autoStartLive() {
        if (autoLiveTried) return
        val settings = container.settings
        if (!settings.onboarded || !settings.useGarmin || !settings.liveOptions.autoStart) return
        if (!hasBluetoothPermissions(getApplication())) return
        autoLiveTried = true
        container.watch.startAutomatically()
    }

    /**
     * The app came to the front: sync every connected account (unless that happened in the last minute) and keep
     * doing so every ten minutes while it stays open, like Garmin Connect does.
     */
    fun onResume() {
        _now.value = Instant.now()
        autoStartLive()
        syncAccounts(OPEN_GAP)
        ticker?.cancel()
        // Off the main thread: a ten-minute wait has no business in the UI's queue.
        ticker = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                kotlinx.coroutines.delay(TICK.toMillis())
                _now.value = Instant.now()
                syncAccounts(TICK.minusSeconds(30))
            }
        }
    }

    /** The app went to the background: the background jobs take over. */
    fun onPause() {
        ticker?.cancel()
        ticker = null
    }

    private var ticker: kotlinx.coroutines.Job? = null

    /** Only the devices the person chose: someone without a ring never talks to Oura, and the same for Garmin. */
    private fun syncAccounts(gap: java.time.Duration) {
        if (container.settings.useGarmin) container.garmin.autoSyncIfDue(gap)
        if (container.settings.useOura) container.oura.syncIfDue(gap)
        // Health Connect is on the phone itself; the switch inside the controller decides whether it is filled.
        container.health.autoImportIfDue(gap)
    }

    /** Opening the Oura tab catches up when the last sync is due, without a tap on Sync now. */
    fun syncOuraIfDue() {
        if (container.settings.useOura) container.oura.syncIfDue(OPEN_GAP)
    }

    private companion object {
        val OPEN_GAP: java.time.Duration = java.time.Duration.ofMinutes(1)
        val TICK: java.time.Duration = java.time.Duration.ofMinutes(10)

        /** The heatmap reads this many of the newest activities, with at most this many positions each. */
        const val MAP_ACTIVITIES = 300
        const val MAP_POINTS = 500

    }

    // ------------------------------------------------------------------------------------ AI

    fun setGoals(goals: WeeklyGoals) = settingsViewModel.setGoals(goals)

    fun setTheme(mode: String) = settingsViewModel.setTheme(mode)

    /**
     * Switches the app's own language. AppCompat hands it to Android's per-app locale (and reproduces the Activity on
     * older versions), the choice is stored for the next start, and the widget is repainted now so the home screen
     * does not keep the old language until the next sync.
     */
    fun setAppLanguage(choice: String) = settingsViewModel.setAppLanguage(choice)

    // ---------------------------------------------------------------------------------- watch

    val healthConnect: StateFlow<HealthUi> = container.health.state

    /** Whether the summary for Tasker and Home Assistant is broadcast (v1.30.0). */
    val automation: StateFlow<Boolean> get() = settingsViewModel.automation

    /** The card *Your own server* (v1.31.0). */
    val homeServer: StateFlow<nl.tufein.openconnect.homeserver.HomeServerUi> = container.homeServer.state

    fun homeServerAction(action: nl.tufein.openconnect.homeserver.HomeServerAction) = container.homeServer.act(action)

    fun setShareWithAutomation(on: Boolean) = settingsViewModel.setShareWithAutomation(on)

    val nudges: StateFlow<Boolean> get() = settingsViewModel.nudges

    fun setNudges(on: Boolean) = settingsViewModel.setNudges(on)

    // ------------------------------------------------------------------ notifications on the watch

    private val _forwardApps = MutableStateFlow<List<nl.tufein.openconnect.notify.InstalledApp>?>(null)

    /** The apps to choose from; null until [loadForwardApps] has asked Android (it can take a moment). */
    val forwardApps: StateFlow<List<nl.tufein.openconnect.notify.InstalledApp>?> = _forwardApps.asStateFlow()

    fun loadForwardApps() = io { _forwardApps.value = container.installedApps.list() }

    fun saveLive(name: String) {
        if (container.watch.saveLive(name, Sport.OTHER)) tell(text(R.string.watch_live_saved))
    }

    /** Saves a recording from the card on the front page under the same name the Watch screen uses. */
    fun saveLiveRecording() = saveLive(text(R.string.watch_live_name))

    /** A watch was plugged in: show the watch screen. */
    fun onWatchAttached() {
        container.watch.refreshUsb()
        viewModelScope.launch(Dispatchers.Main.immediate) { _navigation.send(WATCH_ROUTE) }
    }

    // ---------------------------------------------------------------------------------- garmin

    // ----------------------------------------------------------------------------------- Oura

    // ------------------------------------------------------------------------------- loading

    fun refreshAll() {
        _map.value = MapState() // stale: the Map tab works it out again when it is open
        io { _overview.value = DataOverview.of(repo) }
        loadHome()
        loadActivities(activitiesViewModel.activities.value.sport)
        loadHealth()
        loadDays()
        loadReports(_reports.value.weekStart)
        loadEfforts()
        loadPlan()
        loadZones()
        loadGear()
        loadCalendar()
        loadJournal()
        loadScore(_score.value.selected)
        loadYear(_year.value.selected)
        if (_lookBack.value.loaded) loadLookBack()
        loadTrophies()
        container.oura.refreshDays()
        activitiesViewModel.reopenCurrentActivity()
    }

    private fun loadHome() = io {
        val overview = container.stats.overview()
        val goals = container.settings.weeklyGoals
        val today = overview.today
        val sleep = today?.let { repo.listSleep(it.date.minusDays(1), it.date).lastOrNull() }
        val readiness = today?.let {
            ReadinessCalculator.compute(it, sleep, repo.listDaily(it.date.minusDays(ReadinessCalculator.BASELINE_DAYS.toLong()), it.date.minusDays(1)))
        }
        val activities = repo.listActivities(limit = 10_000)
        val todayUtc = LocalDate.now(ZoneOffset.UTC)
        val form = FormCalculator.compute(activities, todayUtc)
        val load = TrainingLoadCalculator.compute(activities, todayUtc)
        val todayLocal = LocalDate.now()
        val warning = EarlyWarning.compute(
            repo.listDaily(todayLocal.minusDays((EarlyWarning.BASELINE_DAYS + EarlyWarning.RECENT_DAYS + 3).toLong()), todayLocal),
            todayLocal,
        )
        val sleepNeed = SleepNeedCalculator.compute(
            repo.listSleep(todayLocal.minusDays((SleepNeedCalculator.WINDOW - 1).toLong()), todayLocal),
            Recovery.dayLoad(activities, todayUtc),
            todayLocal,
        )
        _home.value = HomeState(
            loaded = true,
            overview = overview,
            hasData = repo.countActivities() > 0 || today != null,
            readiness = readiness,
            sleep = sleep,
            level = AchievementsCalculator.compute(repo, ZoneId.systemDefault()).player,
            goals = goals,
            goalProgress = goals.progress(overview.thisWeek),
            load = load,
            form = form,
            advice = TodayAdviceCalculator.compute(readiness, form?.status, unwell = JournalBook.decode(container.settings.journal).unwellRecently(todayLocal)),
            journal = JournalBook.decode(container.settings.journal),
            warning = warning,
            monotony = MonotonyCalculator.compute(activities, todayUtc),
            ramp = RampRateCalculator.compute(activities, todayUtc),
            sleepNeed = sleepNeed,
            onThisDay = OnThisDayCalculator.compute(activities, todayLocal, ZoneId.systemDefault()),
            trainingStatus = TrainingStatusCalculator.compute(load, Vo2Max.summary(activities, HeartZones.maxHr(container.settings.maxHr, activities).bpm, todayUtc)),
            restingHrTrend = RestingHrTrendCalculator.compute(
                repo.listDaily(todayLocal.minusDays((RestingHrTrendCalculator.RECENT_DAYS + RestingHrTrendCalculator.NORMAL_DAYS - 1).toLong()), todayLocal),
                todayLocal,
            ),
            stepGoalWeek = StepGoalWeekCalculator.compute(
                repo.listDaily(todayLocal.minusDays((StepGoalWeekCalculator.DAYS - 1).toLong()), todayLocal),
                todayLocal,
            ),
            sleepConsistency = SleepConsistencyCalculator.compute(
                repo.listSleep(todayLocal.minusDays((SleepConsistencyCalculator.WINDOW - 1).toLong()), todayLocal),
                todayLocal,
                // v1.46.0 (D3): with the phone's zone the nights that know their times also give the regularity
                ZoneId.systemDefault(),
            ),
        )
        // v1.30.0: Home was worked out again, so Tasker and Home Assistant may have something new (only when on).
        runCatching { container.publishAutomation(todayLocal) }.onFailure { }
    }

    fun loadTrophies() = io {
        val change = synchronized(trophyLock) {
            val after = AchievementsCalculator.compute(repo, ZoneId.systemDefault())
            val today = LocalDate.now(ZoneOffset.UTC)
            // Days in the records and in the weekly goals are UTC days, like the rest of the figures built on them.
            val now = Milestones.of(after, repo.listActivities(limit = 100_000), container.stats.weeklySummary(today), container.settings.weeklyGoals, today)
            val before = lastMilestones
            lastMilestones = now
            _trophies.value = TrophiesState(loaded = true, achievements = after)
            LevelUp.next(before, now)
        }
        if (change != null && container.settings.levelUps) celebrate(change)
    }

    /** The last numbers a level-up was compared with; only in memory, so the first look after opening the app is quiet. */
    private var lastMilestones: Milestones? = null

    /** The retro pack's level-up: a message everyone can read (TalkBack too) and, with the sounds on, its own tune. */
    private fun celebrate(change: LevelUp) {
        tell(
            when (change) {
                is LevelUp.Trophies ->
                    if (change.keys.size == 1) text(R.string.levelup_trophy, text(trophyTitle(change.keys.first())))
                    else text(R.string.levelup_trophies, change.keys.size)
                is LevelUp.Level -> text(R.string.levelup_level, change.level)
                is LevelUp.Records -> {
                    val first = change.events.first()
                    if (change.events.size == 1) {
                        val locale = AppLocale.wrap(getApplication(), container.settings.appLanguage).resources.configuration.locales[0]
                        text(R.string.levelup_record, text(sportLabel(first.sport)), text(recordNameRes(first.kind)), recordValues(first, locale).first)
                    } else {
                        text(R.string.levelup_records, change.events.size, text(sportLabel(first.sport)))
                    }
                }
                is LevelUp.GoalsReached ->
                    if (change.kinds.size == 1) text(goalReachedRes(change.kinds.first()))
                    else text(R.string.levelup_goals, change.kinds.size)
            },
        )
        if (container.settings.retroSounds) _jingles.tryEmit(change.tune)
    }

    fun loadActivities(sport: Sport?) = activitiesViewModel.loadActivities(sport)

    fun mergeDoubles(ids: List<String>) = activitiesViewModel.mergeDoubles(ids)

    fun keepDoublesApart(key: String) = activitiesViewModel.keepDoublesApart(key)

    fun cutForgottenStop(id: String) = activitiesViewModel.cutForgottenStop(id)

    fun undoHistoryEdit() = activitiesViewModel.undoHistoryEdit()

    fun editActivity(id: String, name: String, sport: Sport, note: String) =
        activitiesViewModel.editActivity(id, name, sport, note)

    fun openActivity(id: String) = activitiesViewModel.openActivity(id)

    private fun loadHealth() = io {
        val today = LocalDate.now(ZoneOffset.UTC)
        val start = today.minusDays(29)
        // The band and the trends need more than the 30 days the charts show; the years need every day there is.
        val recent = repo.listDaily(today.minusDays(HEALTH_HISTORY_DAYS), today)
        val years = HealthYearsCalculator.compute(repo.listDaily(FIRST_DAY, today), repo.listSleep(FIRST_DAY, today))
        val now = Instant.now()
        val pressures = repo.listBloodPressure(now.minus(java.time.Duration.ofDays(nl.tufein.openconnect.core.BloodPressure.DAYS)), now)
        _health.value = HealthState(
            loaded = true,
            years = years,
            yearChange = HealthYearsCalculator.change(years),
            hrvBand = HrvBandCalculator.compute(recent, today),
            breathing = BreathingCalculator.compute(recent, today),
            trend = container.stats.trendSeries(start, today),
            sleeps = repo.listSleep(start, today),
            dailies = repo.listDaily(start, today),
            readiness = container.stats.readinessSeries(start, today),
            sleepScores = container.stats.sleepScoreSeries(start, today),
            body = repo.listBody(start, today),
            water = repo.listWater(start, today),
            bloodPressure = pressures.asReversed(),
            bloodPressureSummary = nl.tufein.openconnect.core.BloodPressure.summary(pressures, now),
            bloodPressureProblem = _health.value.bloodPressureProblem,
        )
    }

    /** Reads the days of the watch and of the ring, whichever are in use, for the Day tab of Insights. */
    private fun loadDays() = io {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.minusDays(DayInsights.HISTORY_DAYS.toLong())
        val useOura = container.settings.useOura
        // Someone who chose no device still has days from files and imports: those are read as the watch's.
        val useGarmin = container.settings.useGarmin || !useOura
        _days.value = DayState(
            loaded = true,
            today = today,
            garmin = if (useGarmin) {
                DayRecords.garmin(
                    start, today,
                    dailies = repo.listDaily(start, today),
                    sleeps = repo.listSleep(start, today),
                    readiness = container.stats.readinessSeries(start, today),
                    activities = repo.listActivities(start = start.atStartOfDay(zone).toInstant(), end = today.plusDays(1).atStartOfDay(zone).toInstant(), limit = 10_000),
                    zone = zone,
                )
            } else {
                null
            },
            oura = if (useOura) DayRecords.oura(start, today, repo.listOuraDays(start, today)) else null,
            whoop = null,
            hume = null,
        )
    }

    fun loadReports(day: LocalDate, period: ReportPeriod = _reports.value.period) = io {
        val start = period.start(day)
        val summary = container.stats.summary(start, period.end(start))
        val report = container.reports.cached(period.kind, start.toString())
        val records = personalRecords(repo)
        _reports.update { it.copy(loaded = true, weekStart = start, period = period, summary = summary, report = report, records = records) }
    }

    /** Moves to the previous (-1) or next (1) week, month or year, whichever is on screen. */
    fun shiftWeek(by: Long) = loadReports(_reports.value.period.shift(_reports.value.weekStart, by))

    /** Switches between week, month and year, starting at the current one. */
    fun setReportPeriod(period: ReportPeriod) = loadReports(LocalDate.now(ZoneOffset.UTC), period)

    fun loadZones() = io {
        val today = LocalDate.now(ZoneOffset.UTC)
        val all = repo.listActivities(limit = 10_000)
        val from = today.minusDays((HeartZones.WEEKS * 7 - 1).toLong()).atStartOfDay().toInstant(ZoneOffset.UTC)
        // Listings leave the tracks out, and the zones are counted from the samples, so fetch the recent ones in full.
        val recent = all.filter { !it.startTime.isBefore(from) }.mapNotNull { repo.getActivity(it.id) }
        val overview = HeartZones.overview(all, recent, container.settings.maxHr, today)
        // The threshold looks for the hardest 20 minutes of the last 90 days, so it needs the tracks of those runs too; the most recent ones are enough.
        val longFrom = today.minusDays((ThresholdCalculator.DAYS - 1).toLong()).atStartOfDay().toInstant(ZoneOffset.UTC)
        val recentById = recent.associateBy { it.id }
        val candidates = all.filter { it.sport == Sport.RUNNING && it.durationS >= ThresholdCalculator.WINDOW_S && !it.startTime.isBefore(longFrom) }
            .sortedByDescending { it.startTime }.take(THRESHOLD_RUNS)
            .mapNotNull { recentById[it.id] ?: repo.getActivity(it.id) }
        val vo2 = Vo2Max.summary(all, overview.maxHr.bpm, today)
        val thresholdPace = vo2?.let { DanielsPaces.thresholdPace(it.current) }
        _zones.value = ZonesState(
            loaded = true,
            overview = overview,
            threshold = ThresholdCalculator.estimate(candidates, overview.maxHr.bpm, today),
            vo2max = vo2?.current,
            thresholdPace = thresholdPace,
            paceRanges = thresholdPace?.let { PaceZones.ranges(it) }.orEmpty(),
            paces = vo2?.let { DanielsPaces.paces(it.current) }.orEmpty(),
            paceWeeks = thresholdPace?.let { PaceZones.weeks(recent, it, today) }.orEmpty(),
            watch = container.settings.watchHeartProfile,
        )
    }

    /** A change to the maximum heart rate: move it by some beats, go back to the highest measured, or take the watch's. */
    fun zonesAction(action: ZonesAction) {
        val current = _zones.value.overview.maxHr
        when (action) {
            is ZonesAction.ShiftMax -> {
                val base = if (current.bpm > 0) current.bpm else HeartZones.DEFAULT_MAX_HR
                container.settings.maxHr = (base + action.bpm).coerceIn(HeartZones.MIN_MAX_HR, HeartZones.MAX_MAX_HR)
            }
            ZonesAction.UseMeasured -> container.settings.maxHr = 0
            // v1.64.0 (B10): the person takes over the maximum the watch uses; it becomes their own setting
            is ZonesAction.UseWatch -> container.settings.maxHr = action.bpm.coerceIn(HeartZones.MIN_MAX_HR, HeartZones.MAX_MAX_HR)
        }
        loadZones()
        activitiesViewModel.reopenCurrentActivity()
    }

    /** The month the person paged to; null means the current one. */
    private var calendarMonth: java.time.YearMonth? = null

    fun loadCalendar() = io {
        val today = LocalDate.now(ZoneOffset.UTC)
        val all = repo.listActivities(limit = 10_000)
        val thisMonth = java.time.YearMonth.from(today)
        val first = minOf(Streaks.firstMonth(all) ?: thisMonth, thisMonth)
        val month = (calendarMonth ?: thisMonth).coerceIn(first, thisMonth)
        _calendar.value = CalendarState(
            loaded = true,
            view = Streaks.month(all, month),
            streaks = Streaks.compute(all, today),
            canGoPrevious = month > first,
            canGoNext = month < thisMonth,
        )
    }

    /** Pages the calendar by [months] (negative goes back). It stops at the first month with an activity and at this one. */
    fun shiftCalendar(months: Int) {
        calendarMonth = (calendarMonth ?: java.time.YearMonth.now(ZoneOffset.UTC)).plusMonths(months.toLong())
        loadCalendar()
    }

    /** Reads the tracks of the newest 300 activities with a distance one at a time and thins each to at most 500 positions. */
    fun loadMap() = io {
        val tracks = repo.listActivities(limit = 10_000).asSequence()
            .filter { it.distanceM > 0 }
            .take(MAP_ACTIVITIES)
            .mapNotNull { repo.getActivity(it.id)?.track }
            .map { track ->
                val positioned = track.filter { it.hasPosition }
                val stride = (positioned.size / MAP_POINTS).coerceAtLeast(1)
                positioned.filterIndexed { i, _ -> i % stride == 0 || i == positioned.lastIndex }
            }
            .toList()
        _map.value = MapState(loaded = true, grid = Heatmap.build(tracks))
    }

    /** The card of [year], or of the newest year with data when [year] is null or has none. */
    fun loadScore(year: Int? = null) = io {
        val activities = repo.listActivities(limit = 100_000)
        val dailies = repo.listDaily(LocalDate.of(2000, 1, 1), LocalDate.now().plusDays(1))
        val years = YearScoreCalculator.years(activities, dailies)
        val selected = year?.takeIf { it in years } ?: years.firstOrNull()
        _score.value = ScoreState(
            loaded = true,
            years = years,
            selected = selected,
            score = selected?.let { YearScoreCalculator.compute(activities, dailies, it) },
        )
    }

    /** The twelve months of [year], or of the newest year with data when [year] is null or has none. */
    fun loadYear(year: Int? = null) = io {
        val activities = repo.listActivities(limit = 100_000)
        val dailies = repo.listDaily(LocalDate.of(2000, 1, 1), LocalDate.now().plusDays(1))
        val sleeps = repo.listSleep(LocalDate.of(2000, 1, 1), LocalDate.now().plusDays(1))
        val years = YearOverviewCalculator.years(dailies, sleeps, activities)
        val selected = year?.takeIf { it in years } ?: years.firstOrNull()
        _year.value = YearState(
            loaded = true,
            years = years,
            selected = selected,
            overview = selected?.let { YearOverviewCalculator.compute(dailies, sleeps, activities, it) },
        )
    }

    /**
     * Everything for the Look back tab, worked out from the stored activities (they carry no track, so this stays light
     * even with ten years of history). With no argument it keeps the sport that was picked, or the default one.
     */
    fun loadLookBack(
        sport: Sport? = _lookBack.value.report?.sport,
        chosen: Boolean = _lookBack.value.report?.chosen ?: false,
    ) = io {
        val activities = repo.listActivities(limit = 100_000)
        // Days in the look-back figures are UTC days, so "today" is the UTC day too.
        val report = LookBackCalculator.report(activities, LocalDate.now(ZoneOffset.UTC), sport, chosen)
        _lookBack.value = LookBackState(loaded = true, report = report)
    }

    /** A tap on a sport chip; null is "All sports". */
    fun chooseLookBackSport(sport: Sport?) = loadLookBack(sport, chosen = true)

    fun loadJournal() = io {
        val book = JournalBook.decode(container.settings.journal)
        val first = book.days.keys.minOrNull()
        val effects = if (first == null) {
            emptyList()
        } else {
            val end = LocalDate.now().plusDays(1)
            JournalInsights.effects(book, repo.listDaily(first, end), repo.listSleep(first, end))
        }
        _journal.value = JournalState(loaded = true, loggedDays = book.days.size, effects = effects)
    }

    /** Mark or unmark [tag] on [date]. The home screen shows the change at once; the Journal tab follows. */
    fun toggleJournal(date: LocalDate, tag: JournalTag) {
        val settings = container.settings
        val next = JournalBook.decode(settings.journal).toggle(date, tag)
        settings.journal = next.encode()
        _home.value = _home.value.copy(journal = next)
        loadJournal()
        // Ill or injured changes the plan's verdict and today's advice, so those are worked out again.
        if (tag.pausesTraining) {
            loadPlan()
            loadHome()
        }
    }

    fun loadGear() = io {
        val book = GearBook.decode(container.settings.gear)
        _gear.value = GearState(loaded = true, usage = Gear.usage(book, repo.listActivities(limit = 10_000)))
    }

    /** A change to the shoes: add, retire, bring back, move the limit, remove, or put an activity on a pair. */
    fun gearAction(action: GearAction) {
        val settings = container.settings
        val book = GearBook.decode(settings.gear)
        val today = LocalDate.now(ZoneOffset.UTC)
        val next = when (action) {
            is GearAction.Add -> Gear.add(book, action.name, action.sport, today, action.countEarlier, java.time.Instant.now())
            is GearAction.Retire -> Gear.retire(book, action.id, today)
            is GearAction.Resume -> Gear.resume(book, action.id)
            is GearAction.MoveLimit -> Gear.moveLimit(book, action.id, action.km)
            is GearAction.Remove -> Gear.remove(book, action.id)
            is GearAction.Assign -> Gear.assign(book, action.activityId, action.shoeId)
        }
        settings.gear = next.encode()
        loadGear()
        activitiesViewModel.reopenCurrentActivity()
    }

    private data class PlanSnapshot(
        val plan: TrainingPlan?,
        val progress: PlanProgress?,
        val assessment: PlanAssessment,
        val proposal: PlanProposal?,
        val runs: List<Activity>,
    )

    /** Called only with [planMutex] held, so the config, decisions and runs belong to the same current reload. */
    private fun planSnapshot(config: PlanConfig?, today: LocalDate): PlanSnapshot {
        val plan = config?.let(TrainingPlans::build)
        val runs = repo.listActivities(sport = Sport.RUNNING, limit = 10_000)
        val progress = plan?.let {
            val from = it.start.atStartOfDay().toInstant(ZoneOffset.UTC)
            val to = it.weeks.last().end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)
            TrainingPlans.progress(it, runs.filter { run -> run.startTime >= from && run.startTime < to }, today)
        }
        // Weeks missed while ill or injured (marked in the journal) are excused, so they bring no proposal (v1.26.0).
        val assessment = if (plan != null && progress != null) {
            PlanAdaptation.assess(plan, progress.weeks, JournalBook.decode(container.settings.journal))
        } else {
            PlanAssessment(emptyList())
        }
        // Catching up never lands in the taper before the race goal or the week after it (v1.37.0).
        val protect = RaceDay.protectedDays(RaceGoal.decode(container.settings.raceGoal))
        val proposal = if (plan != null) {
            PlanAdaptation.propose(plan, assessment, PlanAdaptation.effectiveDecisions(plan, plan.config.decisions), today, protect)
        } else {
            null
        }
        return PlanSnapshot(plan, progress, assessment, proposal, runs)
    }

    /**
     * UI tokens identify the displayed proposal, not a persisted core id. The same proposal keeps its token across
     * ordinary reloads; every proposal transition and create/delete/restore rotates it.
     */
    private fun actionTokenFor(proposalId: String?, forceRotate: Boolean): String {
        if (forceRotate || planActionToken == null || planActionProposalId != proposalId) {
            planActionToken = java.util.UUID.randomUUID().toString()
        }
        planActionProposalId = proposalId
        return checkNotNull(planActionToken)
    }

    /** Decision snapshots read the already-published token; they never rotate it. */
    private fun currentActionToken(): String? = planActionToken

    fun loadPlan() = io {
        planMutex.withLock { loadPlanLocked() }
    }

    /** The caller holds [planMutex]; this always decodes the latest persisted config rather than a captured state. */
    private fun loadPlanLocked(rotateActionToken: Boolean = false, resetActionState: Boolean = false) {
        val today = LocalDate.now(ZoneOffset.UTC)
        val snapshot = planSnapshot(PlanConfig.decode(container.settings.trainingPlan), today)
        val proposalActionId = actionTokenFor(snapshot.proposal?.proposalId, rotateActionToken)
        val baseline = TrainingPlans.baselineKm(repo, today)
        val maxHr = HeartZones.maxHr(container.settings.maxHr, repo.listActivities(limit = 10_000)).bpm
        val previous = _plan.value
        val state = PlanState(
            loaded = true,
            plan = snapshot.plan,
            progress = snapshot.progress,
            assessment = snapshot.assessment,
            proposal = snapshot.proposal,
            proposalActionId = proposalActionId,
            actionBusy = if (resetActionState) false else previous.actionBusy,
            actionFailed = if (resetActionState) false else previous.actionFailed,
            baselineKm = baseline,
            today = today,
            race = raceState(today),
            shapes = RaceDistance.entries.mapNotNull { RaceShapeCalculator.compute(snapshot.runs, it, today) },
            vo2 = Vo2Max.summary(snapshot.runs, maxHr, today),
            season = seasonFor(today),
            raceWeek = RaceDay.week(RaceGoal.decode(container.settings.raceGoal), today),
            raceResult = RaceDay.result(RaceGoal.decode(container.settings.raceGoal), snapshot.runs, today),
            route = previous.route,
            ownWorkouts = WorkoutBook.decode(container.settings.workouts).workouts,
        )
        _plan.value = state
        container.updateCoachFacts(coachFacts(state.progress, state.proposal))
    }

    private fun seasonFor(today: LocalDate): SeasonPlan? =
        RaceGoal.decode(container.settings.raceGoal)?.let { SeasonPlanner.plan(it, today) }

    private fun raceState(today: LocalDate): RaceState =
        Races.state(_reports.value.efforts, RaceGoal.decode(container.settings.raceGoal), today)

    /** Works out the race predictions and outlook again, after the efforts or the goal changed. */
    private fun publishRace() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val goal = RaceGoal.decode(container.settings.raceGoal)
        _plan.update {
            it.copy(
                race = raceState(today),
                season = seasonFor(today),
                raceWeek = RaceDay.week(goal, today),
                // The result needs the runs: the reload below brings it for a changed goal.
                raceResult = it.raceResult?.takeIf { result -> result.goal == goal },
            )
        }
    }

    /** A change to the race goal: start one, move its date by weeks, move its target by seconds, or remove it. */
    fun raceAction(action: RaceAction) {
        val today = LocalDate.now(ZoneOffset.UTC)
        val current = RaceGoal.decode(container.settings.raceGoal)
        val next = when (action) {
            is RaceAction.Start -> RaceGoal.starter(action.distance, today, _plan.value.race.predictions)
            is RaceAction.ShiftDate -> current?.copy(date = current.date.plusWeeks(action.weeks))
            is RaceAction.ShiftTarget -> current?.copy(
                targetSeconds = (current.targetSeconds + action.seconds).coerceIn(RaceGoal.MIN_SECONDS, RaceGoal.MAX_SECONDS),
            )
            RaceAction.Clear -> null
        }
        container.settings.raceGoal = next?.encode().orEmpty()
        publishRace()
        // The taper the plan keeps free and the race result follow the goal (v1.37.0).
        loadPlan()
    }

    /** Builds a plan that starts next Monday from what you run now. */
    fun createPlan(goal: PlanGoal, runsPerWeek: Int, weeks: Int) = io {
        planMutex.withLock {
            val today = LocalDate.now(ZoneOffset.UTC)
            val config = PlanConfig(goal, runsPerWeek, weeks, TrainingPlans.nextMonday(today).toString(), TrainingPlans.baselineKm(repo, today))
            container.settings.trainingPlan = config.coerced().encode()
            loadPlanLocked(rotateActionToken = true, resetActionState = true)
        }
    }

    fun deletePlan() = io {
        planMutex.withLock {
            container.settings.trainingPlan = ""
            loadPlanLocked(rotateActionToken = true, resetActionState = true)
        }
    }

    /** Accepts exactly the proposal identified by the current UI action token. */
    fun applyPlanChange(actionId: String) = decidePlanChange(actionId, accepted = true)

    /** Resolves exactly the proposal identified by the current UI action token without changing the schedule. */
    fun dismissPlanChange(actionId: String) = decidePlanChange(actionId, accepted = false)

    private fun decidePlanChange(actionId: String, accepted: Boolean) {
        if (_plan.value.actionBusy) return
        val expectedProposalId = _plan.value.proposal?.proposalId
        _plan.update { it.copy(actionBusy = true, actionFailed = false) }
        io {
            var failed = false
            planMutex.withLock {
                try {
                    val today = LocalDate.now(ZoneOffset.UTC)
                    val snapshot = planSnapshot(PlanConfig.decode(container.settings.trainingPlan), today)
                    val plan = snapshot.plan
                    val proposal = snapshot.proposal
                    if (actionId.isBlank() || plan == null || actionId != currentActionToken()) {
                        failed = true
                        return@withLock
                    }
                    val effective = PlanAdaptation.effectiveDecisions(plan, plan.config.decisions)
                    if (expectedProposalId != null && effective.any { it.proposalId == expectedProposalId }) return@withLock
                    if (proposal == null || expectedProposalId != proposal.proposalId) {
                        failed = true
                        return@withLock
                    }
                    val decision = PlanDecision(
                        policyVersion = PlanAdaptation.POLICY_VERSION,
                        proposalId = proposal.proposalId,
                        accepted = accepted,
                        sourceWeek = proposal.source.week.number,
                        targetWeek = proposal.target.number,
                        sessionTypes = ArrayList(proposal.sessionTypes),
                    )
                    val next = effective + decision
                    val applied = PlanAdaptation.apply(plan, next)
                    container.settings.trainingPlan = applied.config.copy(decisions = next).coerced().encode()
                    loadPlanLocked()
                } catch (e: Exception) {
                    failed = true
                    throw e
                } finally {
                    _plan.update { it.copy(actionBusy = false, actionFailed = failed) }
                }
            }
        }
    }

    /** Whether the app is locked; the activity shows the lock screen while [LockUi.locked]. */
    val lock: StateFlow<LockUi> get() = settingsViewModel.lock

    fun lockLeft() = settingsViewModel.lockLeft()

    fun lockReturned() = settingsViewModel.lockReturned()

    fun unlocked() = settingsViewModel.unlocked()

    fun setAppLock(on: Boolean) = settingsViewModel.setAppLock(on)

    private fun loadEfforts() = io {
        // One pass over the runs gives both: the best efforts are the top line of the hi-score table.
        val table = BestEfforts.highScores(repo)
        val initials = Initials.shown(container.settings.initials)
        _reports.update { it.copy(efforts = table.values.map { places -> places.first() }, hiScores = table, initials = initials) }
        publishRace()
    }

    /** The three letters on the hi-score table; anything but A to Z is dropped. */
    fun setInitials(text: String) {
        container.settings.initials = Initials.clean(text)
        _reports.update { it.copy(initials = Initials.shown(container.settings.initials)) }
    }

    // ------------------------------------------------------------------------------- actions

    /** The weight the person typed on Health; storing it reloads the screens (the card and the trend). */
    fun saveBody(kg: Double, fatPct: Double?) = io {
        repo.upsertBody(BodyEntry(LocalDate.now(), Math.round(kg * 1000).toInt(), fatPct))
        container.dataChanged.tryEmit(Unit)
    }

    /**
     * v1.41.0 (D5): a blood pressure reading typed on Health, stored at this moment (whole seconds). A reading that cannot
     * be right (a typo, the two numbers swapped) is refused and the card says why; nothing is stored then.
     */
    fun saveBloodPressure(systolic: Int, diastolic: Int, pulse: Int?) = io {
        val problem = nl.tufein.openconnect.core.BloodPressure.check(systolic, diastolic, pulse)
        _health.update { it.copy(bloodPressureProblem = problem) }
        if (problem != null) return@io
        val now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        repo.upsertBloodPressure(nl.tufein.openconnect.core.BloodPressureReading(now, systolic, diastolic, pulse))
        container.dataChanged.tryEmit(Unit)
    }

    fun deleteBloodPressure(time: Instant) = io {
        repo.deleteBloodPressure(time)
        container.dataChanged.tryEmit(Unit)
    }

    /** Adds to today's water total (v1.1.0); the card reads it back from the database, so taps add up. */
    fun addWater(millilitres: Int) = io {
        val today = LocalDate.now()
        val already = repo.listWater(today, today).firstOrNull()?.millilitres ?: 0
        repo.upsertWater(WaterEntry(today, (already + millilitres).coerceAtLeast(0)))
        container.dataChanged.tryEmit(Unit)
    }

    /** v1.3.0: a workout the person typed in. It is stored like any other activity, with its own source. */
    fun addManualActivity(manual: ManualActivity) = io {
        val now = Instant.now()
        repo.upsertActivity(manual.toActivity(ZoneId.systemDefault(), ManualActivity.id(now)))
        container.dataChanged.tryEmit(Unit)
    }

    fun loadDemo() = io { storeDemo(DemoData.generate(LocalDate.now(ZoneOffset.UTC))) }

    /** Three years of demo days (about 550 activities), for Look back, which compares years; the normal demo is 45 days. */
    fun loadDemoYears() = io { storeDemo(DemoData.generate(LocalDate.now(ZoneOffset.UTC), days = 3 * 365)) }

    private fun storeDemo(data: DemoDataset) {
        repo.inTransaction {
            DemoData.store(repo, data)
            // Ring days too, for someone who chose the Oura Ring; they stay apart from the watch's demo days.
            if (container.settings.useOura) nl.tufein.openconnect.core.oura.OuraDemo.days(LocalDate.now()).forEach(repo::upsertOuraDay)
        }
        tell(text(R.string.demo_loaded, data.activities.size))
        refreshAll()
    }

    fun clearAll() = io {
        repo.clearAll()
        container.settings.clearUserData()
        container.syncLog.clear()
        container.coach.clear()
        settingsViewModel.refreshGoals()
        // An undo after *Delete all data* would bring activities back: it goes with the rest.
        activitiesViewModel.resetAfterClearAll()
        tell(text(R.string.data_cleared))
        refreshAll()
    }

    /** Stops a running import after the file it is on. What came in so far stays. */
    fun cancelImport() = importCancelled.set(true)

    /**
     * Imports what the person picked or shared: FIT, GPX and TCX files, gzip files and whole ZIP archives (the exports
     * of Garmin Connect and Strava, also a ZIP inside a ZIP), see [ArchiveImport]. It runs in the background with a
     * progress line and a report in Settings, and one line in the sync log.
     */
    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_import.value.running) {
            tell(text(R.string.import_busy))
            return
        }
        importCancelled.set(false)
        _import.value = ImportUi(running = true)
        io {
            val resolver = getApplication<Application>().contentResolver
            var total: ArchiveImport.Report? = null
            try {
                for (uri in uris) {
                    if (importCancelled.get()) break
                    val name = displayName(uri)
                    val done = total
                    val report = try {
                        val stream = resolver.openInputStream(uri) ?: throw IOException("unreadable")
                        stream.use {
                            ArchiveImport.import(
                                it, name, repo,
                                transaction = { block -> repo.inTransaction(block) },
                                shouldStop = importCancelled::get,
                                onProgress = { p ->
                                    _import.value = ImportUi(
                                        running = true,
                                        entries = (done?.entries ?: 0) + p.entries,
                                        imported = (done?.imported ?: 0) + p.imported,
                                        alreadyThere = (done?.alreadyThere ?: 0) + p.alreadyThere,
                                    )
                                },
                            )
                        }
                    } catch (e: IOException) {
                        ArchiveImport.Report(0, 0, 0, 0, listOf(ArchiveImport.Failure(name, text(R.string.import_unreadable))), 1, null, null, false, null)
                    }
                    total = if (total == null) report else total + report
                    if (report.stopped != null) break
                }
            } finally {
                _import.value = ImportUi(report = total)
            }
            val report = total ?: return@io
            val failedOnly = report.imported == 0 && report.failureCount > 0
            container.syncLog.record(
                SyncLogEntry(
                    Instant.now(), SyncLog.SOURCE_ARCHIVE, ok = !failedOnly, added = report.imported,
                    detail = report.failures.firstOrNull()?.let { "${it.name}: ${it.reason}" }.orEmpty(),
                ),
            )
            tell(text(R.string.import_summary, report.imported, report.alreadyThere, report.skipped, report.failureCount))
            if (report.imported > 0) refreshAll()
        }
    }

    /** The name the file has in the file manager; the last part of the address is only a fallback ("msf:1234"). */
    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            getApplication<Application>().contentResolver
                .query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment.orEmpty()
    }

    fun exportActivity(id: String, format: String, target: Uri) = activitiesViewModel.exportActivity(id, format, target)

    /** Writes every day of health data ("daily") or every activity ("activities") to the chosen file as CSV. */
    fun exportCsv(kind: String, target: Uri) = io {
        val csv = if (kind == CSV_ACTIVITIES) {
            Csv.activities(repo.listActivities(limit = 100_000))
        } else {
            Csv.dailies(repo.listDaily(FIRST_DAY, LAST_DAY), repo.listSleep(FIRST_DAY, LAST_DAY))
        }
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
        tell(text(R.string.exported_as, csvFileName(kind)))
    }

    /** Writes the training plan to the chosen file as an iCalendar file, one all-day event per session (v1.23.0). */
    fun exportPlanCalendar(target: Uri) = io {
        val plan = this.plan.value.plan ?: return@io
        val words = planCalendarWords(AppLocale.wrap(getApplication(), container.settings.appLanguage), plan.config.goal)
        val ics = PlanCalendar.toIcs(plan, words, java.time.Instant.now())
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(ics.toByteArray(Charsets.UTF_8)) }
        tell(text(R.string.exported_as, planCalendarFileName()))
    }

    /** The file name proposed for the plan's calendar file. */
    fun planCalendarFileName(): String = "cercis-plan-" + (this.plan.value.plan?.start ?: LocalDate.now()) + ".ics"

    /** Writes one compressed file with everything the app holds (no keys) to the chosen place. */
    fun backup(target: Uri) = io {
        val bytes = Backup.write(repo, userData = container.settings.userData())
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(bytes) }
        tell(text(R.string.backup_saved, backupFileName()))
    }

    /** Everything the app holds (no keys) as plain, documented JSON (docs/OPEN-FORMAT.md), one record per line (v1.23.0). */
    fun exportJson(target: Uri) = io {
        val json = Backup.writeJson(repo, userData = container.settings.userData())
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        tell(text(R.string.exported_as, jsonFileName()))
    }

    fun jsonFileName(): String = "openconnect-data-" + LocalDate.now() + ".json"

    /** One ZIP with CSV, FIT, GPX and the backup file (no keys), written to the chosen place. */
    fun exportAll(target: Uri) = io {
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { ExportAll.write(repo, container.settings.userData(), java.time.Instant.now(), it) }
        tell(text(R.string.export_all_saved, exportAllFileName()))
    }

    fun exportAllFileName(): String = "openconnect-export-" + LocalDate.now() + ".zip"

    /** The password for the protected backup that the file picker is about to ask a place for; only in memory, and only until the file is written or the picker is closed. */
    private var backupPassword: String? = null

    fun holdBackupPassword(password: String) {
        backupPassword = password
    }

    fun forgetBackupPassword() {
        backupPassword = null
    }

    /** The same backup as [backup], sealed with the password that was held (v1.25.0): AES-256-GCM, written in docs/OPEN-FORMAT.md. */
    fun backupProtected(target: Uri) = io {
        val password = backupPassword ?: return@io
        backupPassword = null
        val sealed = BackupCrypto.encrypt(Backup.write(repo, userData = container.settings.userData()), password)
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(sealed) }
        tell(text(R.string.backup_saved_protected, backupFileName()))
    }

    private var pendingRestore: ByteArray? = null
    private val _restoreAsk = MutableStateFlow(RestoreAsk())

    /** Set while a backup that was picked for restoring waits for its password. */
    val restoreAsk: StateFlow<RestoreAsk> = _restoreAsk.asStateFlow()

    /**
     * Reads a backup file and merges it in. A file that is not a backup, or is damaged, changes nothing. A file with a
     * password waits for it ([restoreAsk], [restoreWithPassword]) and is not touched until then.
     */
    fun restore(source: Uri) = io {
        val bytes = getApplication<Application>().contentResolver.openInputStream(source)?.use { readLimited(it, BACKUP_MAX_BYTES) } ?: throw IOException("unreadable")
        if (BackupCrypto.isEncrypted(bytes)) {
            pendingRestore = bytes
            _restoreAsk.value = RestoreAsk(open = true)
        } else {
            restoreBytes(bytes)
        }
    }

    /** The password for the backup that waits. A wrong one keeps the question open; a damaged file ends it. */
    fun restoreWithPassword(password: String) = io {
        val bytes = pendingRestore ?: return@io
        _restoreAsk.value = RestoreAsk(open = true, busy = true)
        val plain = try {
            BackupCrypto.decrypt(bytes, password)
        } catch (e: WrongBackupPasswordException) {
            _restoreAsk.value = RestoreAsk(open = true, wrong = true)
            return@io
        } catch (e: BackupException) {
            cancelRestore()
            tell(text(R.string.backup_refused, e.message ?: ""))
            return@io
        }
        cancelRestore()
        restoreBytes(plain)
    }

    fun cancelRestore() {
        pendingRestore = null
        _restoreAsk.value = RestoreAsk()
    }

    private suspend fun restoreBytes(bytes: ByteArray) {
        try {
            val report = planMutex.withLock {
                // Merge against the settings that are current after acquiring the plan lock, then publish the restored
                // plan and rotate its UI token before any queued proposal callback can run.
                Backup.restore(bytes, repo, container.settings.userData()).also { restored ->
                    container.settings.applyUserData(restored.userData)
                    settingsViewModel.refreshGoals()
                    loadPlanLocked(rotateActionToken = true, resetActionState = true)
                }
            }
            tell(text(R.string.backup_restored, report.activities, report.days + report.nights))
            activitiesViewModel.forgetHistoryUndo() // the history is the backup's now
            refreshAll()
        } catch (e: BackupException) {
            tell(text(R.string.backup_refused, e.message ?: ""))
        }
    }

    /**
     * Copies the workouts of the next seven days of the training plan, and the work-outs made in the app, to a Garmin on
     * the USB cable, into GARMIN/NewFiles. Tempo and interval steps get a pace window from the predicted 10 km pace when
     * there is one.
     */
    fun sendPlanToWatch() = io {
        val files = workoutFilesToSend()
        val message = if (files.isEmpty()) {
            text(R.string.workouts_none)
        } else {
            try {
                val watch = container.usb.attached().firstOrNull()
                    ?: throw nl.tufein.openconnect.core.watch.WatchWriteException(nl.tufein.openconnect.core.watch.WatchWriteException.Kind.NO_USB_WATCH)
                val result = container.usb.open(watch).use { Workouts.send(it.source, files) }
                text(R.string.workouts_done, result.sent.size, result.alreadyThere.size)
            } catch (e: nl.tufein.openconnect.core.watch.WatchWriteException) {
                text(if (e.kind == nl.tufein.openconnect.core.watch.WatchWriteException.Kind.NO_USB_WATCH) R.string.watch_no_usb else R.string.watch_cannot_write)
            } catch (e: nl.tufein.openconnect.watch.WatchLinkException) {
                text(R.string.watch_cannot_write)
            }
        }
        tell(message)
    }

    /**
     * v1.55.0 (B16): the same work-outs as [sendPlanToWatch], to the remembered Garmin watch over Bluetooth instead of the USB
     * cable. The percentage of all the bytes the watch has confirmed goes into [PlanState.workoutsSending]; every way it can end is
     * a sentence for the person, and a batch that stops half way says how many had arrived.
     */
    fun sendPlanOverBluetooth() = io {
        val files = workoutFilesToSend()
        if (files.isEmpty()) {
            tell(text(R.string.workouts_none))
            return@io
        }
        val uploads = files.map { nl.tufein.openconnect.watch.WatchUpload(it.name, nl.tufein.openconnect.core.watch.ble.GarminFileType.WORKOUTS, it.bytes) }
        _plan.update { it.copy(workoutsSending = 0) }
        val outcome = try {
            container.watch.sendFiles(uploads) { percent -> _plan.update { it.copy(workoutsSending = percent) } }
        } finally {
            _plan.update { it.copy(workoutsSending = null) }
        }
        tell(uploadSentence(outcome) { report -> text(R.string.workouts_done, report.sent.size, report.alreadyThere.size) })
    }

    /**
     * The FIT files the "send work-outs" buttons put on the watch: each planned run of the next 7 days (with pace windows when a 10 km
     * prediction exists) and the work-outs made in the app. Empty when there are none. Export re-reads persisted settings under the
     * same lock; a loaded PlanState may be one decision behind.
     */
    private suspend fun workoutFilesToSend(): List<nl.tufein.openconnect.core.WorkoutFile> {
        val today = LocalDate.now(ZoneOffset.UTC)
        val (sessions, ownWorkouts) = planMutex.withLock {
            val plan = PlanConfig.decode(container.settings.trainingPlan)?.let(TrainingPlans::build)
            val planned = plan?.let { Workouts.upcoming(it, today) }.orEmpty()
            val own = WorkoutBook.decode(container.settings.workouts).workouts
            planned to own
        }
        if (sessions.isEmpty() && ownWorkouts.isEmpty()) return emptyList()
        val created = java.time.Instant.now()
        return Workouts.files(sessions, TrainingPaces.from(_plan.value.race.predictions), created) + ownWorkouts.map { it.fitFile(created) }
    }

    // ------------------------------------------------------------------------------- routes (v1.39.0, B8)

    /** Reads a GPX route (times not needed) picked on the Plan tab; it waits there to go to the watch or into a file. */
    fun loadRoute(uri: Uri) = io {
        val name = displayName(uri).substringBeforeLast('.').ifBlank { "Route" }
        try {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { readLimited(it) }
                ?: throw IOException("unreadable")
            val course = nl.tufein.openconnect.core.Courses.fromGpx(bytes, name)
            _plan.update { it.copy(route = course) }
        } catch (e: nl.tufein.openconnect.core.formats.FormatError) {
            tell(text(R.string.course_unreadable, e.message ?: ""))
        } catch (e: IOException) {
            tell(text(R.string.course_unreadable, e.message ?: ""))
        }
    }

    fun setRouteSport(sport: Sport) = _plan.update { state -> state.copy(route = state.route?.copy(sport = sport)) }

    fun clearRoute() = _plan.update { it.copy(route = null) }

    fun routeFileName(): String = _plan.value.route?.let { nl.tufein.openconnect.core.Courses.fileName(it) } ?: "route.fit"

    fun saveRoute(target: Uri) = io {
        val course = _plan.value.route ?: return@io
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(nl.tufein.openconnect.core.Courses.toFit(course, Instant.now())) }
        tell(text(R.string.exported_as, nl.tufein.openconnect.core.Courses.fileName(course)))
    }

    fun sendRouteToWatch() = io {
        _plan.value.route?.let { tell(courseToWatch(it)) }
    }

    /** v1.54.0 (B15): the picked route to the remembered watch over Bluetooth, without a cable. */
    fun sendRouteOverBluetooth() = io {
        _plan.value.route?.let { tell(courseOverBluetooth(it)) }
    }

    /** v1.54.0 (B15): the track of a stored activity to the remembered watch over Bluetooth. */
    fun sendActivityRouteOverBluetooth(id: String) = io {
        val course = repo.getActivity(id)?.let(nl.tufein.openconnect.core.Courses::fromActivity)
        tell(if (course == null) text(R.string.course_no_track) else courseOverBluetooth(course))
    }

    /**
     * Sends [course] as a course file to the watch the app remembers, with the percentage going into [PlanState.routeSending] so
     * the buttons can show it. Every way it can end becomes a sentence for the person; nothing is thrown.
     */
    private suspend fun courseOverBluetooth(course: nl.tufein.openconnect.core.Course): String {
        val file = nl.tufein.openconnect.core.Courses.file(course, Instant.now())
        val upload = nl.tufein.openconnect.watch.WatchUpload(file.name, nl.tufein.openconnect.core.watch.ble.GarminFileType.COURSES, file.bytes)
        _plan.update { it.copy(routeSending = 0) }
        val outcome = try {
            container.watch.sendFiles(listOf(upload)) { percent -> _plan.update { it.copy(routeSending = percent) } }
        } finally {
            _plan.update { it.copy(routeSending = null) }
        }
        return uploadSentence(outcome) { report -> if (report.sent.isNotEmpty()) text(R.string.course_sent, course.name) else text(R.string.course_already) }
    }

    /**
     * What the person reads when a Bluetooth send ended as [outcome]: [done] words a success, every other ending has its own sentence.
     * A refusal after some files had gone over (several work-outs go one after the other) adds how many arrived.
     */
    private fun uploadSentence(outcome: nl.tufein.openconnect.watch.SendOutcome, done: (nl.tufein.openconnect.watch.UploadReport) -> String): String =
        when (outcome) {
            is nl.tufein.openconnect.watch.SendOutcome.Done -> done(outcome.report)
            nl.tufein.openconnect.watch.SendOutcome.NoWatch -> text(R.string.bt_send_no_watch)
            nl.tufein.openconnect.watch.SendOutcome.Busy -> text(R.string.bt_send_busy)
            nl.tufein.openconnect.watch.SendOutcome.CannotConnect -> text(R.string.bt_send_cannot)
            is nl.tufein.openconnect.watch.SendOutcome.Failed -> {
                val reason = text(
                    when (outcome.why) {
                        nl.tufein.openconnect.watch.WatchUploadException.Why.NO_SPACE -> R.string.bt_send_no_space
                        nl.tufein.openconnect.watch.WatchUploadException.Why.NOT_SUPPORTED -> R.string.bt_send_not_supported
                        nl.tufein.openconnect.watch.WatchUploadException.Why.NOT_READY -> R.string.bt_send_not_ready
                        nl.tufein.openconnect.watch.WatchUploadException.Why.REFUSED -> R.string.bt_send_refused
                        nl.tufein.openconnect.watch.WatchUploadException.Why.LOST -> R.string.bt_send_lost
                    },
                )
                val arrived = outcome.report.sent.size + outcome.report.alreadyThere.size
                if (arrived == 0) reason else "$reason ${text(R.string.bt_send_partial, arrived)}"
            }
        }

    /** The track of a stored activity as a course on the watch. */
    fun sendActivityRouteToWatch(id: String) = io {
        val course = repo.getActivity(id)?.let(nl.tufein.openconnect.core.Courses::fromActivity)
        tell(if (course == null) text(R.string.course_no_track) else courseToWatch(course))
    }

    /** Into GARMIN/NewFiles over USB, like the workouts; the watch adds it to its courses. */
    private suspend fun courseToWatch(course: nl.tufein.openconnect.core.Course): String = try {
        val file = nl.tufein.openconnect.core.Courses.file(course, Instant.now())
        val watch = container.usb.attached().firstOrNull()
            ?: throw nl.tufein.openconnect.core.watch.WatchWriteException(nl.tufein.openconnect.core.watch.WatchWriteException.Kind.NO_USB_WATCH)
        val result = container.usb.open(watch).use { Workouts.send(it.source, listOf(file)) }
        if (result.sent.isNotEmpty()) text(R.string.course_sent, course.name) else text(R.string.course_already)
    } catch (e: nl.tufein.openconnect.core.watch.WatchWriteException) {
        text(if (e.kind == nl.tufein.openconnect.core.watch.WatchWriteException.Kind.NO_USB_WATCH) R.string.watch_no_usb else R.string.watch_cannot_write)
    } catch (e: nl.tufein.openconnect.watch.WatchLinkException) {
        text(R.string.watch_cannot_write)
    }

    /** Adds a work-out made in the app to the ones that go to the watch with [sendPlanToWatch]; it replaces one with the same id. */
    fun saveOwnWorkout(workout: OwnWorkout) = io {
        val book = WorkoutBook.decode(container.settings.workouts).plus(workout)
        container.settings.workouts = book.encode()
        loadPlan()
    }

    /** Removes a work-out made in the app; one that was already sent to the watch stays there. */
    fun deleteOwnWorkout(id: String) = io {
        container.settings.workouts = WorkoutBook.decode(container.settings.workouts).without(id).encode()
        loadPlan()
    }

    fun backupFileName(): String = "openconnect-backup-" + LocalDate.now() + ".ocbak"

    fun clearSyncLog() = settingsViewModel.clearSyncLog()

    fun csvFileName(kind: String): String = "openconnect-" + (if (kind == CSV_ACTIVITIES) "activities" else "daily") + "-" + LocalDate.now() + ".csv"

    /** The file name proposed in the save dialog; the activity is the one currently on screen. */
    fun exportFileName(id: String, format: String): String = activitiesViewModel.exportFileName(id, format)

    fun deleteActivity(id: String) = activitiesViewModel.deleteActivity(id)

    fun restoreFromTrash(id: String) = activitiesViewModel.restoreFromTrash(id)

    fun emptyTrash() = activitiesViewModel.emptyTrash()

    fun generateActivityReport(force: Boolean) = activitiesViewModel.generateActivityReport(force)

    fun generateWeeklyReport(force: Boolean) = io {
        _busy.value = true
        try {
            val shown = _reports.value
            val report = container.reports.periodReport(shown.period, shown.weekStart, container.ai.provider(), container.ai.language, force)
            _reports.update { it.copy(report = report) }
        } finally {
            _busy.value = false
        }
    }

    private fun readLimited(input: InputStream, limit: Int = MAX_IMPORT_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw FormatError(text(R.string.error_too_large))
        }
        return out.toByteArray()
    }
}
