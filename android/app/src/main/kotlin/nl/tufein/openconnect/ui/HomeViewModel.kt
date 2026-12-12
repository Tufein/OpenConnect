package nl.tufein.openconnect.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.AchievementsCalculator
import nl.tufein.openconnect.core.DataOverview
import nl.tufein.openconnect.core.EarlyWarning
import nl.tufein.openconnect.core.FormCalculator
import nl.tufein.openconnect.core.HeartZones
import nl.tufein.openconnect.core.JournalBook
import nl.tufein.openconnect.core.JournalTag
import nl.tufein.openconnect.core.MonotonyCalculator
import nl.tufein.openconnect.core.OnThisDayCalculator
import nl.tufein.openconnect.core.RampRateCalculator
import nl.tufein.openconnect.core.ReadinessCalculator
import nl.tufein.openconnect.core.Recovery
import nl.tufein.openconnect.core.RestingHrTrendCalculator
import nl.tufein.openconnect.core.SleepConsistencyCalculator
import nl.tufein.openconnect.core.SleepNeedCalculator
import nl.tufein.openconnect.core.StepGoalWeekCalculator
import nl.tufein.openconnect.core.TodayAdviceCalculator
import nl.tufein.openconnect.core.TrainingLoadCalculator
import nl.tufein.openconnect.core.TrainingStatusCalculator
import nl.tufein.openconnect.core.Vo2Max
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.core.retro.Chiptune
import nl.tufein.openconnect.core.retro.LevelUp
import nl.tufein.openconnect.core.retro.Milestones
import nl.tufein.openconnect.i18n.AppLocale
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The Home screen's own view model (A5 step 2c): the front page state, the trophies, the battery card, the clock
 * the screens measure against and the shared busy flag that used to live in [AppViewModel], moved one-to-one. It
 * reads and writes the same [AppContainer] through the same container [AppViewModel] uses, and holds no init block
 * of its own.
 *
 * Four things stay with [AppViewModel] because other screens need them, and arrive here as hooks wired by
 * [AppViewModel] when it creates this view model: [onTell] shows a message in the same snackbar the rest of the
 * app uses, [onLoadJournal] reworks the Journal tab after a journal mark, and [onTrainingPaused] reworks the plan
 * after an ill or injured mark. The clock ([touchNow]), the sync tune ([emitSyncJingle]), the overview
 * ([loadOverview]) and the busy flag ([setBusy]) are driven from [AppViewModel] actions and collectors through
 * those small entry points; the actual collectors and the ticker stay there. The hooks are only called from
 * actions, never while this view model is being built, so [AppViewModel]'s init order is untouched.
 *
 * [refreshAll], the orchestrator that calls every screen, stays in [AppViewModel]: it calls [loadHome] and
 * [loadTrophies] here in exactly the same place as before, through its delegates.
 *
 * The lock that guards the trophy count moves with it, declared first here, before anything can run: it was used
 * only by [loadTrophies], and [AppViewModel] is built around this view model, so it exists before its init block
 * starts the first count.
 */
class HomeViewModel(
    application: Application,
    private val onTell: (String) -> Unit = {},
    private val onLoadJournal: () -> Unit = {},
    private val onTrainingPaused: () -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container
    private val repo = container.repository

    // Guards the before-and-after of the trophy count (level-up messages). Declared first here, before anything
    // can run: AppViewModel's init starts the first count on a background thread, and this view model is built
    // before that init block runs, so the lock is there when the count needs it.
    private val trophyLock = Any()

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    private val _trophies = MutableStateFlow(TrophiesState())
    val trophies: StateFlow<TrophiesState> = _trophies.asStateFlow()

    private val _overview = MutableStateFlow<DataOverview?>(null)

    /** Where the data came from, counted per source. */
    val overview: StateFlow<DataOverview?> = _overview.asStateFlow()

    private val _jingles = MutableSharedFlow<Chiptune.Tune>(extraBufferCapacity = 4)

    /**
     * A tune each time a sync brings something new while the sounds are on. Nothing is kept for later: MainActivity
     * listens only while the app is on screen, so a background sync never plays a tune into an empty room, and a tune
     * missed then does not play when the app comes back.
     */
    val jingles: SharedFlow<Chiptune.Tune> = _jingles.asSharedFlow()

    private val _now = MutableStateFlow(Instant.now())

    /** The time the screens measure "5 min ago" against. It moves when the app opens and when a sync changes. */
    val now: StateFlow<Instant> = _now.asStateFlow()

    private val _busy = MutableStateFlow(false)

    /** True while a report is being written. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** The charge of the watch and the ring for the card on the front page and on the Watch screen. */
    val battery = MutableStateFlow(BatteriesUi())

    /** Reads the stored charge again (after a watch sync, an Oura sync, or opening the screen). */
    fun refreshBattery() {
        battery.value = container.settings.batteries()
    }

    /** Moves the clock the screens measure against to now; [AppViewModel] calls this from its collectors and ticker. */
    internal fun touchNow() {
        _now.value = Instant.now()
    }

    /** Sets the shared busy flag; the activity report (Activities) and the weekly report drive it. */
    internal fun setBusy(on: Boolean) {
        _busy.value = on
    }

    /** Plays the sync tune; [AppViewModel]'s sync-log collector calls this when a sync brought something new. */
    internal fun emitSyncJingle() {
        _jingles.tryEmit(Chiptune.SYNC)
    }

    /** Re-reads where the data came from, counted per source; [AppViewModel.refreshAll] calls this in its place. */
    internal fun loadOverview() = io { _overview.value = DataOverview.of(repo) }

    fun loadHome() = io {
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

    /** Mark or unmark [tag] on [date]. The home screen shows the change at once; the Journal tab follows. */
    fun toggleJournal(date: LocalDate, tag: JournalTag) {
        val settings = container.settings
        val next = JournalBook.decode(settings.journal).toggle(date, tag)
        settings.journal = next.encode()
        _home.value = _home.value.copy(journal = next)
        onLoadJournal()
        // Ill or injured changes the plan's verdict and today's advice, so those are worked out again.
        if (tag.pausesTraining) {
            onTrainingPaused()
            loadHome()
        }
    }

    internal fun text(id: Int, vararg args: Any) =
        AppLocale.wrap(getApplication(), container.settings.appLanguage).getString(id, *args)

    private fun tell(message: String) = onTell(message)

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
}
