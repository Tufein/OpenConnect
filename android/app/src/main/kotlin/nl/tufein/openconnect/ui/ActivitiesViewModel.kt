package nl.tufein.openconnect.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityAroundCalculator
import nl.tufein.openconnect.core.ActivityEdit
import nl.tufein.openconnect.core.ActivityMerge
import nl.tufein.openconnect.core.ActivityNotes
import nl.tufein.openconnect.core.BandSource
import nl.tufein.openconnect.core.BandWorkout
import nl.tufein.openconnect.core.BandWorkouts
import nl.tufein.openconnect.core.BestEfforts
import nl.tufein.openconnect.core.DanielsPaces
import nl.tufein.openconnect.core.Duplicates
import nl.tufein.openconnect.core.ForgottenStop
import nl.tufein.openconnect.core.Gear
import nl.tufein.openconnect.core.GearBook
import nl.tufein.openconnect.core.HeartZones
import nl.tufein.openconnect.core.IntervalDetector
import nl.tufein.openconnect.core.PaceZones
import nl.tufein.openconnect.core.RingWorkouts
import nl.tufein.openconnect.core.RouteHistory
import nl.tufein.openconnect.core.RouteMatcher
import nl.tufein.openconnect.core.RunningFormCalculator
import nl.tufein.openconnect.core.SplitComparer
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.Trash
import nl.tufein.openconnect.core.Vo2Max
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.formats.Formats
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.i18n.AppLocale
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

// The same day range [AppViewModel] reads activities over; file-private there, so repeated here with the same values
// rather than widening that file's declarations.
private val FIRST_DAY = LocalDate.of(1970, 1, 1)
private val LAST_DAY = LocalDate.of(2100, 12, 31)

/**
 * The Activities screen's own view model (A5 step 2b): the activities list, the activity detail, the history repair
 * (merge, cut, undo), editing, the trash and the activity report and export that used to live in [AppViewModel],
 * moved one-to-one. It reads and writes the same [AppContainer] through the same container [AppViewModel] uses,
 * and holds no init block of its own.
 *
 * Three things stay with [AppViewModel] because other screens need them, and arrive here as hooks wired by
 * [AppViewModel] when it creates this view model: [onRefreshAll] reworks every screen after an activities change,
 * [onBusyChanged] drives the shared busy flag the weekly report also uses, and [onTell] shows a message in the
 * same snackbar the rest of the app uses. The hooks are only called from actions, never while this view model is
 * being built, so [AppViewModel]'s init order is untouched.
 *
 * The two locks that guarded this state move with it, declared first here, before anything can run: [notesLock]
 * was used only by the moved methods (merge, undo and [changeNotes]), and [activitiesLoad] only by
 * [loadActivities], so no code outside this class synchronises on either; moving them keeps the same single
 * lock objects and the same monitor synchronisation, and [AppViewModel] is built around this view model, so
 * both exist before its init block starts the first load.
 */
class ActivitiesViewModel(
    application: Application,
    private val onRefreshAll: () -> Unit = {},
    private val onBusyChanged: (Boolean) -> Unit = {},
    private val onTell: (String) -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container
    private val repo = container.repository

    /**
     * v1.46.0: each list load takes the next number and only the newest one publishes. Two loads run side by side on IO
     * threads (an edit's refresh still busy when a delete starts its own); the older one could read the list before the
     * delete and the trash after it, finish last, and leave the activity in both until the next refresh.
     */
    private val activitiesLoad = java.util.concurrent.atomic.AtomicLong(0)

    /** v1.34.0: guards the activity notes; two edits in quick succession run on two IO threads and must not lose a note. */
    private val notesLock = Any()

    private val _activities = MutableStateFlow(ActivitiesState())
    val activities: StateFlow<ActivitiesState> = _activities.asStateFlow()

    /** The last merge or cut (v1.29.0), until it is undone, the next one is made or the app closes. */
    private val _historyUndo = MutableStateFlow<HistoryUndo?>(null)
    val historyUndo: StateFlow<HistoryUndo?> = _historyUndo.asStateFlow()

    private val _detail = MutableStateFlow(DetailState())
    val detail: StateFlow<DetailState> = _detail.asStateFlow()

    private var currentActivityId: String? = null

    /** Reopens the activity that is on screen, as [AppViewModel.refreshAll], the zones and the shoes do after a change. */
    internal fun reopenCurrentActivity() {
        currentActivityId?.let { openActivity(it) }
    }

    /** The *Delete all data* reset: an undo after it would bring activities back, so the undo, the open activity and its detail go with the rest. */
    internal fun resetAfterClearAll() {
        _historyUndo.value = null
        currentActivityId = null
        _detail.value = DetailState()
    }

    /** A restored backup replaces the history, so a merge or cut from before it can no longer be undone. */
    internal fun forgetHistoryUndo() {
        _historyUndo.value = null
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
        onRefreshAll()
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
        onRefreshAll()
    }

    /** Puts the activities (and shoes) back exactly as they were before the last merge or cut. */
    fun undoHistoryEdit() = io {
        val undo = _historyUndo.value ?: return@io
        _historyUndo.value = null
        undo.before.forEach(repo::upsertActivity)
        if (container.settings.gear != undo.gearBefore) container.settings.gear = undo.gearBefore
        undo.notesBefore?.let { before -> synchronized(notesLock) { if (container.settings.activityNotes != before) container.settings.activityNotes = before } }
        onRefreshAll()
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
        onRefreshAll()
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

    fun exportActivity(id: String, format: String, target: Uri) = io {
        val activity = repo.getActivity(id) ?: return@io
        val exported = Formats.export(activity, format)
        val out = getApplication<Application>().contentResolver.openOutputStream(target) ?: throw IOException("unwritable")
        out.use { it.write(exported.bytes) }
        tell(text(R.string.exported_as, exported.filename))
    }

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
        onRefreshAll()
    }

    /** v1.35.0 (E4): puts a deleted activity back as it was, track, name, sport and note. */
    fun restoreFromTrash(id: String) = io {
        if (repo.restoreActivity(id)) tell(text(R.string.trash_restored))
        onRefreshAll()
    }

    /** v1.35.0 (E4): removes everything in the trash for good, with the notes written on it. */
    fun emptyTrash() = io {
        forgetNotes(repo.purgeTrash(null))
        onRefreshAll()
    }

    private fun forgetNotes(ids: List<String>) {
        if (ids.isNotEmpty()) changeNotes { notes -> ids.fold(notes) { acc, id -> acc.without(id) } }
    }

    fun generateActivityReport(force: Boolean) {
        val id = currentActivityId ?: return
        io {
            onBusyChanged(true)
            try {
                val report = container.reports.activityReport(id, container.ai.provider(), container.ai.language, force)
                _detail.value = _detail.value.copy(report = report)
            } finally {
                onBusyChanged(false)
            }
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

    private companion object {
        /** The most other activities whose track is read to look for the same route. */
        const val ROUTE_CANDIDATES = 60
    }
}
