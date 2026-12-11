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
import nl.tufein.openconnect.core.ActivityAroundCalculator
import nl.tufein.openconnect.core.BandSource
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.DemoDataset
import nl.tufein.openconnect.core.LookBackCalculator
import nl.tufein.openconnect.core.WaterEntry
import nl.tufein.openconnect.core.BandWorkout
import nl.tufein.openconnect.core.BandWorkouts
import nl.tufein.openconnect.core.RingWorkouts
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
import nl.tufein.openconnect.core.ActivityMerge
import nl.tufein.openconnect.core.Duplicates
import nl.tufein.openconnect.core.ForgottenStop
import nl.tufein.openconnect.core.ActivityEdit
import nl.tufein.openconnect.core.ActivityNotes
import nl.tufein.openconnect.core.Trash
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
import nl.tufein.openconnect.core.IntervalDetector
import nl.tufein.openconnect.core.MonotonyCalculator
import nl.tufein.openconnect.core.RunningFormCalculator
import nl.tufein.openconnect.core.SplitComparer
import nl.tufein.openconnect.core.OnThisDayCalculator
import nl.tufein.openconnect.core.RampRateCalculator
import nl.tufein.openconnect.core.RestingHrTrendCalculator
import nl.tufein.openconnect.core.StepGoalWeekCalculator
import nl.tufein.openconnect.core.SleepConsistencyCalculator
import nl.tufein.openconnect.core.Recovery
import nl.tufein.openconnect.core.SleepNeedCalculator
import nl.tufein.openconnect.core.RouteHistory
import nl.tufein.openconnect.core.SeasonPlan
import nl.tufein.openconnect.core.SeasonPlanner
import nl.tufein.openconnect.core.YearScoreCalculator
import nl.tufein.openconnect.core.YearOverviewCalculator
import nl.tufein.openconnect.core.RouteMatcher
import nl.tufein.openconnect.core.TodayAdviceCalculator
import nl.tufein.openconnect.core.RaceDistance
import nl.tufein.openconnect.core.RaceShapeCalculator
import nl.tufein.openconnect.core.Vo2Max
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.formats.Formats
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

    val settings get() = container.settings

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    private val _activities = MutableStateFlow(ActivitiesState())
    val activities: StateFlow<ActivitiesState> = _activities.asStateFlow()

    /** The last merge or cut (v1.29.0), until it is undone, the next one is made or the app closes. */
    private val _historyUndo = MutableStateFlow<HistoryUndo?>(null)
    val historyUndo: StateFlow<HistoryUndo?> = _historyUndo.asStateFlow()

    private val _detail = MutableStateFlow(DetailState())
    val detail: StateFlow<DetailState> = _detail.asStateFlow()

    private val _import = MutableStateFlow(ImportUi())

    /** What the file import is doing, and what the last one did (v1.3.0). */
    val importState: StateFlow<ImportUi> = _import.asStateFlow()
    private val importCancelled = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * v1.46.0: each list load takes the next number and only the newest one publishes. Two loads run side by side on IO
     * threads (an edit's refresh still busy when a delete starts its own); the older one could read the list before the
     * delete and the trash after it, finish last, and leave the activity in both until the next refresh.
     */
    private val activitiesLoad = java.util.concurrent.atomic.AtomicLong(0)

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

    /** v1.34.0: guards the activity notes; two edits in quick succession run on two IO threads and must not lose a note. */
    private val notesLock = Any()

    // One automatic live start per process ([autoStartLive]). Above init for the same reason: init calls autoStartLive, and
    // an initialiser further down would set this back to false afterwards (the watch controller has its own guard too).
    private var autoLiveTried = false
    val trophies: StateFlow<TrophiesState> = _trophies.asStateFlow()

    /** What the last syncs did, newest first. */
    val syncLog: StateFlow<List<SyncLogEntry>> = container.syncLog.entries

    private val _overview = MutableStateFlow<DataOverview?>(null)

    /** Where the data came from, counted per source. */
    val overview: StateFlow<DataOverview?> = _overview.asStateFlow()

    private val _goals = MutableStateFlow(container.settings.weeklyGoals)

    /** The weekly goals, as set in Settings. */
    val goals: StateFlow<WeeklyGoals> = _goals.asStateFlow()

    private val _theme = MutableStateFlow(container.settings.themeMode)

    /** "system", "dark" or "light". */
    val theme: StateFlow<String> = _theme.asStateFlow()

    private val _appLanguage = MutableStateFlow(container.settings.appLanguage)

    /** The language of the app's own texts: "system" (follow the phone) or "en", "nl", "de" or "fr". */
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    private val _sources = MutableStateFlow(sourcesNow())

    /** Which devices the person uses, as chosen at the first start or later in Settings. */
    val sources: StateFlow<SourcesUi> = _sources.asStateFlow()

    private fun sourcesNow() = container.settings.let { SourcesUi(it.onboarded, it.useGarmin, it.useOura) }

    /** Saves the choice of devices (from the first start or Settings); the first-start questions are then done. */
    fun setSources(garmin: Boolean, oura: Boolean) {
        val settings = container.settings
        settings.useGarmin = garmin
        settings.useOura = oura
        settings.onboarded = true
        _sources.value = sourcesNow()
        container.applySources()
        autoStartLive()
        loadDays()
        if (oura) container.oura.syncIfDue(OPEN_GAP)
    }

    private fun lookNow() = Look(
        Palette.of(container.settings.palette).key,
        Letters.of(container.settings.letters).key,
        Style.of(container.settings.style).key,
        container.settings.signals,
        RingWeight.of(container.settings.rings).key,
        container.settings.hero,
        container.settings.scanlines,
        container.settings.retroSounds,
        container.settings.levelUps,
    )

    private val _look = MutableStateFlow(lookNow())

    /** The colour theme. */
    val look: StateFlow<Look> = _look.asStateFlow()

    private fun homePrefsNow() = HomePrefs(
        HomeMetric.of(container.settings.homeMetric).key,
        container.settings.homeBattery,
        container.settings.homeJournal,
        container.settings.homeLast7,
        container.settings.homeLive,
        container.settings.homeOnThisDay,
    )

    private val _homePrefs = MutableStateFlow(homePrefsNow())

    /** The card under the battery and the optional cards on the front page. */
    val homePrefs: StateFlow<HomePrefs> = _homePrefs.asStateFlow()

    /** The card under the battery: any [HomeMetric] key; an unknown key falls back to calories. */
    fun setHomeMetric(metric: String) {
        container.settings.homeMetric = HomeMetric.of(metric).key
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeBattery(show: Boolean) {
        container.settings.homeBattery = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeOnThisDay(show: Boolean) {
        container.settings.homeOnThisDay = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeJournal(show: Boolean) {
        container.settings.homeJournal = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeLast7(show: Boolean) {
        container.settings.homeLast7 = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeLive(show: Boolean) {
        container.settings.homeLive = show
        _homePrefs.value = homePrefsNow()
    }

    fun setLook(palette: String) {
        container.settings.palette = Palette.of(palette).key
        _look.value = lookNow()
        redrawWidget()
    }

    fun setLetters(letters: String) {
        container.settings.letters = Letters.of(letters).key
        _look.value = lookNow()
        redrawWidget()
    }

    fun setStyle(style: String) {
        container.settings.style = Style.of(style).key
        _look.value = lookNow()
        redrawWidget()
    }

    /** "soft" keeps the signals in the theme's family, "clear" gives each its own strong colour. */
    fun setSignals(signals: String) {
        container.settings.signals = if (signals == "clear") "clear" else "soft"
        _look.value = lookNow()
    }

    /** "thin" (the default) or "bold"; the orbs on the front page and the ring tab follow it. */
    fun setRings(rings: String) {
        container.settings.rings = RingWeight.of(rings).key
        _look.value = lookNow()
    }

    /** Scanlines over the Retro style, on or off. */
    fun setScanlines(on: Boolean) {
        container.settings.scanlines = on
        _look.value = lookNow()
    }

    /** 8-bit tunes after a sync that brought something new, on or off. */
    fun setRetroSounds(on: Boolean) {
        container.settings.retroSounds = on
        _look.value = lookNow()
    }

    /** Level-up messages (and their tunes, with the sounds on) after new data, on or off. */
    fun setLevelUps(on: Boolean) {
        container.settings.levelUps = on
        _look.value = lookNow()
    }

    /** Plays the sync tune once, so the switch can be heard before it is trusted. */
    fun playTune() = container.chiptune.play(Chiptune.SYNC)

    private val _jingles = MutableSharedFlow<Chiptune.Tune>(extraBufferCapacity = 4)

    /**
     * A tune each time a sync brings something new while the sounds are on. Nothing is kept for later: MainActivity
     * listens only while the app is on screen, so a background sync never plays a tune into an empty room, and a tune
     * missed then does not play when the app comes back.
     */
    val jingles: SharedFlow<Chiptune.Tune> = _jingles.asSharedFlow()

    /** "auto" follows the hour; "dawn", "day", "dusk" and "night" hold one light. */
    fun setHero(hero: String) {
        container.settings.hero = hero
        _look.value = lookNow()
    }

    /** The widget has no Compose theme; repaint it with the new palette, style or letters as soon as one is picked. */
    private fun redrawWidget() {
        nl.tufein.openconnect.widget.HomeWidget.refresh(getApplication()) { container.widgetSummary(LocalDate.now()) }
    }

    private val _appIcon = MutableStateFlow(AppIcons.current(application))

    /** The icon on the launcher, one of [AppIcon]. */
    val appIcon: StateFlow<AppIcon> = _appIcon.asStateFlow()

    fun setAppIcon(icon: AppIcon) {
        AppIcons.select(getApplication(), icon)
        _appIcon.value = AppIcons.current(getApplication())
    }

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

    private var currentActivityId: String? = null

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

        /** The most other activities whose track is read to look for the same route. */
        const val ROUTE_CANDIDATES = 60
    }

    // ------------------------------------------------------------------------------------ AI

    fun setGoals(goals: WeeklyGoals) {
        container.settings.weeklyGoals = goals
        _goals.value = container.settings.weeklyGoals
        loadHome()
    }

    fun setTheme(mode: String) {
        container.settings.themeMode = mode
        _theme.value = container.settings.themeMode
        redrawWidget()
    }

    /**
     * Switches the app's own language. AppCompat hands it to Android's per-app locale (and reproduces the Activity on
     * older versions), the choice is stored for the next start, and the widget is repainted now so the home screen
     * does not keep the old language until the next sync.
     */
    fun setAppLanguage(choice: String) {
        container.settings.appLanguage = choice
        _appLanguage.value = container.settings.appLanguage
        AppLocale.apply(_appLanguage.value)
        redrawWidget()
    }

    // ---------------------------------------------------------------------------------- watch

    val healthConnect: StateFlow<HealthUi> = container.health.state

    private val _automation = MutableStateFlow(container.settings.shareWithAutomation)

    /** Whether the summary for Tasker and Home Assistant is broadcast (v1.30.0). */
    val automation: StateFlow<Boolean> = _automation.asStateFlow()

    /** The card *Your own server* (v1.31.0). */
    val homeServer: StateFlow<nl.tufein.openconnect.homeserver.HomeServerUi> = container.homeServer.state

    fun homeServerAction(action: nl.tufein.openconnect.homeserver.HomeServerAction) = container.homeServer.act(action)

    fun setShareWithAutomation(on: Boolean) = io {
        container.settings.shareWithAutomation = on
        _automation.value = on
        container.automation.reset()
        if (on) container.publishAutomation()
    }

    private val _nudges = MutableStateFlow(container.settings.nudges.enabled)
    val nudges: StateFlow<Boolean> = _nudges.asStateFlow()

    fun setNudges(on: Boolean) {
        container.setNudges(on)
        _nudges.value = on
    }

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
        loadActivities(_activities.value.sport)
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
        currentActivityId?.let { openActivity(it) }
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

    fun loadActivities(sport: Sport?) = io {
        val load = activitiesLoad.incrementAndGet()
        // v1.35.0: what has been in the trash for 30 days goes for good, with its note
        forgetNotes(repo.purgeTrash(Trash.dueBefore(Instant.now())))
        val recorded = repo.listActivities(limit = 10_000)
        // For someone who chose the Oura Ring, what the ring recorded and no watch or file did is listed too (v0.43.0).
        // These rows are made here from the ring's stored days and are not written to the activities table, so totals,
        // training load, records and trophies keep counting only what a watch or a file recorded.
        val ring = if (container.settings.useOura) RingWorkouts.extra(repo.listOuraDays(FIRST_DAY, LAST_DAY), recorded) else emptyList()
        val all = if (ring.isEmpty()) recorded else (recorded + ring).sortedByDescending { it.startTime }
        val trash = repo.listTrash()
        val state = ActivitiesState(
            loaded = true,
            sport = sport,
            sports = all.map { it.sport }.distinct().sortedBy { it.ordinal },
            items = if (sport == null) all else all.filter { it.sport == sport },
            // Only what is stored: the ring's rows above are already left out when a recording starts near them.
            doubles = Duplicates.find(recorded, kept = Duplicates.decodeKept(container.settings.keptDoubles)),
            trash = trash,
        )
        // a newer load started meanwhile: it read after this one and publishes what is true now. The check and the
        // publish happen together, so an older load can never overwrite a newer one.
        synchronized(activitiesLoad) { if (load == activitiesLoad.get()) _activities.value = state }
    }

    /**
     * v1.29.0 (E3): the activities of a duplicate group become one ([ActivityMerge]). They are read again with their
     * tracks (the list has none), the one that stays is written and the others are deleted. A pair of shoes chosen by
     * hand for one that went moves to the one that stays. Everything as it was is kept for [undoHistoryEdit].
     */
    fun mergeDoubles(ids: List<String>) = io {
        val full = ids.distinct().mapNotNull { repo.getActivity(it) }
        if (full.size < 2) return@io
        val merged = ActivityMerge.merge(full)
        val gearBefore = container.settings.gear
        var book = GearBook.decode(gearBefore)
        for (gone in merged.removed) book = Gear.moveChoice(book, gone, merged.activity.id)
        val notesBefore = synchronized(notesLock) { container.settings.activityNotes }
        try {
            repo.upsertActivity(merged.activity)
            merged.removed.forEach(repo::deleteActivity)
            if (book != GearBook.decode(gearBefore)) container.settings.gear = book.encode()
            changeNotes { notes -> merged.removed.fold(notes) { acc, gone -> acc.move(gone, merged.activity.id) } }
            if (currentActivityId in merged.removed) currentActivityId = merged.activity.id
        } finally {
            // v1.62.0: offered once the merge is written (or stopped half way), never before: a *Delete all data* tapped
            // after the undo appeared could otherwise be overtaken by the merge's own writes and get an activity back
            _historyUndo.value = HistoryUndo(HistoryEdit.MERGED, full, gearBefore, merged.activity.id, notesBefore)
        }
        refreshAll()
    }

    /** v1.29.0 (E6): these activities are not the same training; the report stops showing them together. */
    fun keepDoublesApart(key: String) = io {
        val settings = container.settings
        settings.keptDoubles = Duplicates.encodeKept(Duplicates.decodeKept(settings.keptDoubles) + key)
        loadActivities(_activities.value.sport)
    }

    /** v1.29.0 (E3): cuts off the forgotten stop at the end of [id], as [ForgottenStop] found it. Can be undone. */
    fun cutForgottenStop(id: String) = io {
        val activity = repo.getActivity(id) ?: return@io
        val tail = ForgottenStop.find(activity) ?: return@io
        val trimmed = ForgottenStop.trim(activity, tail.cutAt)
        if (trimmed == activity) return@io
        val gearBefore = container.settings.gear
        try {
            repo.upsertActivity(trimmed)
        } finally {
            // v1.62.0: offered once the cut is written, as with a merge
            _historyUndo.value = HistoryUndo(HistoryEdit.TRIMMED, listOf(activity), gearBefore, id)
        }
        refreshAll()
    }

    /** Puts the activities (and shoes) back exactly as they were before the last merge or cut. */
    fun undoHistoryEdit() = io {
        val undo = _historyUndo.value ?: return@io
        _historyUndo.value = null
        undo.before.forEach(repo::upsertActivity)
        if (container.settings.gear != undo.gearBefore) container.settings.gear = undo.gearBefore
        undo.notesBefore?.let { before -> synchronized(notesLock) { if (container.settings.activityNotes != before) container.settings.activityNotes = before } }
        refreshAll()
    }

    /**
     * v1.34.0 (E5): the name, sport and note of [id] changed afterwards ([ActivityEdit]). A blank name changes nothing:
     * an activity keeps a name. The source and the numbers stay; a blank note removes the note.
     */
    fun editActivity(id: String, name: String, sport: Sport, note: String) = io {
        val activity = repo.getActivity(id) ?: return@io
        val edited = ActivityEdit.apply(activity, name, sport) ?: return@io
        if (edited != activity) repo.upsertActivity(edited)
        changeNotes { it.with(id, note) }
        refreshAll()
    }

    /** Reads the notes, applies [change] and writes them back only when something changed, under [notesLock]. */
    private fun changeNotes(change: (ActivityNotes) -> ActivityNotes) = synchronized(notesLock) {
        val notes = ActivityNotes.decode(container.settings.activityNotes)
        val updated = change(notes)
        if (updated != notes) container.settings.activityNotes = updated.encode()
    }

    fun openActivity(id: String) {
        currentActivityId = id
        io {
            val useWatch = container.settings.useGarmin
            val useRing = container.settings.useOura
            // A row of the Oura Ring is not in the activities table: it is made again from the ring's stored days.
            val band = BandSource.ofRow(id)
            val bandWorkout: BandWorkout? = when {
                band == BandSource.OURA && useRing -> BandWorkouts.find(id, band, repo.listOuraDays(FIRST_DAY, LAST_DAY).flatMap { it.workouts })
                else -> null
            }
            val fromRing = bandWorkout != null
            val activity = bandWorkout?.let { BandWorkouts.toActivity(it, band!!) } ?: repo.getActivity(id)
            val all = repo.listActivities(limit = 10_000)
            val maxHr = HeartZones.maxHr(container.settings.maxHr, all).bpm
            val thresholdPace = Vo2Max.summary(all, maxHr, LocalDate.now(ZoneOffset.UTC))?.let { DanielsPaces.thresholdPace(it.current) }
            val book = GearBook.decode(container.settings.gear)
            val route = activity?.let { routeFor(it) }
            _detail.value = DetailState(
                loaded = true,
                activity = activity,
                note = activity?.takeIf { !fromRing }?.let { ActivityNotes.decode(container.settings.activityNotes).of(it.id) },
                fromRing = fromRing,
                around = activity?.let { ActivityAroundCalculator.load(repo, it, ZoneId.systemDefault(), useWatch, useRing) }?.takeIf { !it.isEmpty },
                shoe = activity?.takeIf { !fromRing }?.let { Gear.shoeFor(book, it) },
                shoeChoices = activity?.takeIf { !fromRing }?.let { Gear.choices(book, it) }.orEmpty(),
                shoeByHand = activity != null && activity.id in book.overrides,
                zones = activity?.let { HeartZones.activityZones(it, maxHr) },
                zonesMaxHr = maxHr,
                paceZones = thresholdPace?.let { pace -> activity?.let { PaceZones.timeInZones(it, pace) } },
                paceThreshold = thresholdPace,
                laps = activity?.let { BestEfforts.laps(it.track) }.orEmpty(),
                efforts = activity?.takeIf { it.sport == Sport.RUNNING }?.let { BestEfforts.efforts(it.track) }.orEmpty(),
                form = activity?.let { RunningFormCalculator.compute(it) },
                intervals = activity?.takeIf { it.sport == Sport.RUNNING }?.let { IntervalDetector.detect(it.track) },
                splitsBest = route?.let { r -> activity.let { a -> SplitComparer.best(a, r)?.let { SplitComparer.compare(a, it) } } },
                splitsPrevious = route?.let { r -> activity.let { a -> SplitComparer.previous(a, r.others)?.let { SplitComparer.compare(a, it) } } },
                report = container.reports.cached("activity", id),
                route = route,
                idleTail = activity?.takeIf { !fromRing }?.let { ForgottenStop.find(it) },
            )
        }
    }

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
        currentActivityId?.let { openActivity(it) }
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

    /** The other runs on the same route as [activity], read with their tracks only when their distance is close enough. */
    private fun routeFor(activity: Activity): RouteHistory? {
        if (activity.distanceM <= 0 || !activity.hasGps) return null
        val candidates = repo.listActivities(sport = activity.sport, limit = 10_000).asSequence()
            .filter { it.id != activity.id && it.distanceM > 0 }
            .filter { kotlin.math.abs(it.distanceM - activity.distanceM) / maxOf(it.distanceM, activity.distanceM) <= RouteMatcher.DISTANCE_TOLERANCE }
            .take(ROUTE_CANDIDATES)
            .mapNotNull { repo.getActivity(it.id) }
            .toList()
        return RouteMatcher.history(activity, candidates)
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
        currentActivityId?.let { openActivity(it) }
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

    private val _lock = MutableStateFlow(LockUi(container.lockGate.enabled, container.lockGate.locked))

    /** Whether the app is locked; the activity shows the lock screen while [LockUi.locked]. */
    val lock: StateFlow<LockUi> = _lock.asStateFlow()

    private fun publishLock() {
        _lock.value = LockUi(container.lockGate.enabled, container.lockGate.locked)
    }

    fun lockLeft() = container.lockGate.left()

    fun lockReturned() {
        container.lockGate.returned()
        publishLock()
    }

    fun unlocked() {
        container.lockGate.markUnlocked()
        publishLock()
    }

    fun setAppLock(on: Boolean) {
        container.setAppLock(on)
        publishLock()
    }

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
        _goals.value = container.settings.weeklyGoals
        // An undo after *Delete all data* would bring activities back: it goes with the rest.
        _historyUndo.value = null
        currentActivityId = null
        _detail.value = DetailState()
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

    fun exportActivity(id: String, format: String, target: Uri) = io {
        val activity = repo.getActivity(id) ?: return@io
        val exported = Formats.export(activity, format)
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(exported.bytes) }
        tell(text(R.string.exported_as, exported.filename))
    }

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
                    _goals.value = container.settings.weeklyGoals
                    loadPlanLocked(rotateActionToken = true, resetActionState = true)
                }
            }
            tell(text(R.string.backup_restored, report.activities, report.days + report.nights))
            _historyUndo.value = null // the history is the backup's now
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

    fun clearSyncLog() = container.syncLog.clear()

    fun csvFileName(kind: String): String = "openconnect-" + (if (kind == CSV_ACTIVITIES) "activities" else "daily") + "-" + LocalDate.now() + ".csv"

    /** The file name proposed in the save dialog; the activity is the one currently on screen. */
    fun exportFileName(id: String, format: String): String {
        val activity = _detail.value.activity?.takeIf { it.id == id }
        return if (activity != null) Formats.filename(activity, format) else "activity.$format"
    }

    /**
     * v1.35.0 (E4): the person's delete moves the activity to the trash for [Trash.KEEP] (30 days); its note stays, so
     * [restoreFromTrash] brings everything back. Merges still remove for good: they have their own way back.
     */
    fun deleteActivity(id: String) = io {
        if (_historyUndo.value?.resultId == id) _historyUndo.value = null
        if (repo.trashActivity(id, Instant.now())) tell(text(R.string.trash_moved))
        currentActivityId = null
        refreshAll()
    }

    /** v1.35.0 (E4): puts a deleted activity back as it was, track, name, sport and note. */
    fun restoreFromTrash(id: String) = io {
        if (repo.restoreActivity(id)) tell(text(R.string.trash_restored))
        refreshAll()
    }

    /** v1.35.0 (E4): removes everything in the trash for good, with the notes written on it. */
    fun emptyTrash() = io {
        forgetNotes(repo.purgeTrash(null))
        refreshAll()
    }

    private fun forgetNotes(ids: List<String>) {
        if (ids.isNotEmpty()) changeNotes { notes -> ids.fold(notes) { acc, id -> acc.without(id) } }
    }

    fun generateActivityReport(force: Boolean) {
        val id = currentActivityId ?: return
        io {
            _busy.value = true
            try {
                val report = container.reports.activityReport(id, container.ai.provider(), container.ai.language, force)
                _detail.value = _detail.value.copy(report = report)
            } finally {
                _busy.value = false
            }
        }
    }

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
