package nl.tufein.openconnect.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.BestEfforts
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.BreathingCalculator
import nl.tufein.openconnect.core.DayInsights
import nl.tufein.openconnect.core.DayRecords
import nl.tufein.openconnect.core.HealthYearsCalculator
import nl.tufein.openconnect.core.HrvBandCalculator
import nl.tufein.openconnect.core.WaterEntry
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.personalRecords
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.core.reports.ReportPeriod
import nl.tufein.openconnect.core.retro.Initials
import nl.tufein.openconnect.i18n.AppLocale
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

// The same day range [AppViewModel] reads the health years over; file-private there, so repeated here with the
// same value rather than widening that file's declarations (the same choice the Activities view model made).
private val FIRST_DAY = LocalDate.of(1970, 1, 1)

// Days of all-day readings behind the HRV band and the breathing trend; the same value [AppViewModel] used.
private const val HEALTH_HISTORY_DAYS = 60L

/**
 * The Health screen's own view model (A5 step 2d): the health card, the day tab's readings, the weekly/monthly/yearly
 * reports with their hi-score efforts, and the hand-entered body weight, blood pressure and water that used to live
 * in [AppViewModel], moved one-to-one. It reads and writes the same [AppContainer] through the same container
 * [AppViewModel] uses, and holds no init block of its own.
 *
 * Two things stay with [AppViewModel] and arrive here as hooks wired by [AppViewModel] when it creates this view
 * model: [onPublishRace] reworks the plan's race predictions after [loadEfforts] has put the new efforts in the
 * reports, and [onBusyChanged] drives the shared busy flag (which the weekly report uses together with the activity
 * report) in the Home view model. [onTell] shows a message in the same snackbar the rest of the app uses. The hooks
 * are only called from actions, never while this view model is being built, so [AppViewModel]'s init order is
 * untouched.
 *
 * The plan itself does not move in this step: the Health screen never calls a plan action (it shows only the health
 * card; the plan screen lives on the Insights tab), and every plan read and mutation shares one lock in
 * [AppViewModel] with the backup restore and the workout export, none of which belong to this screen. Keeping that
 * single lock where it is keeps the guarantee that a plan load, a create, a delete, a decision, a restore and a
 * workout send can never interleave, with no second lock object. [AppViewModel.refreshAll] stays the orchestrator
 * and calls [loadHealth], [loadDays], [loadReports] and [loadEfforts] here in exactly the same place as before,
 * through its delegates.
 */
class HealthViewModel(
    application: Application,
    private val onPublishRace: () -> Unit = {},
    private val onBusyChanged: (Boolean) -> Unit = {},
    private val onTell: (String) -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container
    private val repo = container.repository

    private val _health = MutableStateFlow(HealthState())
    val health: StateFlow<HealthState> = _health.asStateFlow()

    private val _days = MutableStateFlow(DayState())
    val days: StateFlow<DayState> = _days.asStateFlow()

    private val _reports = MutableStateFlow(ReportsState())
    val reports: StateFlow<ReportsState> = _reports.asStateFlow()

    internal fun loadHealth() = io {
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
    internal fun loadDays() = io {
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

    internal fun loadEfforts() = io {
        // One pass over the runs gives both: the best efforts are the top line of the hi-score table.
        val table = BestEfforts.highScores(repo)
        val initials = Initials.shown(container.settings.initials)
        _reports.update { it.copy(efforts = table.values.map { places -> places.first() }, hiScores = table, initials = initials) }
        onPublishRace()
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

    fun generateWeeklyReport(force: Boolean) = io {
        onBusyChanged(true)
        try {
            val shown = _reports.value
            val report = container.reports.periodReport(shown.period, shown.weekStart, container.ai.provider(), container.ai.language, force)
            _reports.update { it.copy(report = report) }
        } finally {
            onBusyChanged(false)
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
