package nl.tufein.openconnect.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.DanielsPaces
import nl.tufein.openconnect.core.Gear
import nl.tufein.openconnect.core.GearBook
import nl.tufein.openconnect.core.HeartZones
import nl.tufein.openconnect.core.Heatmap
import nl.tufein.openconnect.core.JournalBook
import nl.tufein.openconnect.core.JournalInsights
import nl.tufein.openconnect.core.LookBackCalculator
import nl.tufein.openconnect.core.PaceZones
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.Streaks
import nl.tufein.openconnect.core.ThresholdCalculator
import nl.tufein.openconnect.core.Vo2Max
import nl.tufein.openconnect.core.YearOverviewCalculator
import nl.tufein.openconnect.core.YearScoreCalculator
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.i18n.AppLocale
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset

/** How many of the latest long runs have their tracks read to look for the hardest 20 minutes (v1.20.0). */
private const val THRESHOLD_RUNS = 40

/**
 * The Insights screen's own view model (A5 step 2e): the heart-rate zones, the month calendar, the shoes, the
 * journal effects, the hi-score of a year, the year overview, the look back and the heatmap that used to live in
 * [AppViewModel], moved one-to-one. It reads and writes the same [AppContainer] through the same container
 * [AppViewModel] uses, and holds no init block of its own.
 *
 * Two things stay with [AppViewModel] because other screens need them, and arrive here as hooks wired by
 * [AppViewModel] when it creates this view model: [onReopenCurrentActivity] reopens the activity that is on screen
 * after a zones or shoes change, and [onTell] shows a message in the same snackbar the rest of the app uses. The
 * hooks are only called from actions, never while this view model is being built, so [AppViewModel]'s init order
 * is untouched.
 *
 * Marking a journal day itself does not move: [toggleJournal][HomeViewModel.toggleJournal] stays in the Home view
 * model, and its journal hook now lands here as [loadJournal] (wired by [AppViewModel], and only called from that
 * marking action).
 *
 * The plan does not move in this step: the plan screen lives on the Insights tab, but every plan read and mutation
 * shares one lock in [AppViewModel] with the backup restore and the workout export, none of which belong to this
 * screen. Keeping that single lock where it is keeps the guarantee that a plan load, a create, a delete, a
 * decision, a restore and a workout send can never interleave, with no second lock object. The Day and Week
 * sub-screens of the Insights tab likewise stay with the Health view model (its days and reports, and
 * setInitials/shiftWeek/setReportPeriod/generateWeeklyReport); they are reached through [AppViewModel]'s facade
 * and the health view model, not here. [AppViewModel.refreshAll] stays the orchestrator and calls [loadZones],
 * [loadGear], [loadCalendar], [loadJournal], [loadScore], [loadYear] and (when it was loaded) [loadLookBack]
 * here in exactly the same place as before, through its delegates, and [resetMap] at the exact place where the
 * stale heatmap used to be cleared.
 */
class InsightsViewModel(
    application: Application,
    private val onReopenCurrentActivity: () -> Unit = {},
    private val onTell: (String) -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container
    private val repo = container.repository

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
        onReopenCurrentActivity()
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

    /** Clears the heatmap as stale; [AppViewModel.refreshAll] calls this at the place where it used to clear it itself. */
    internal fun resetMap() {
        _map.value = MapState() // stale: the Map tab works it out again when it is open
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
        onReopenCurrentActivity()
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

    private companion object {
        /** The heatmap reads this many of the newest activities, with at most this many positions each. */
        const val MAP_ACTIVITIES = 300
        const val MAP_POINTS = 500
    }
}
