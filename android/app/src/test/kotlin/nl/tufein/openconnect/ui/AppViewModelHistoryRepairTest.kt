package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.GearBook
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** v1.29.0 (E3, E6) through the real view model and database: merge, keep apart, cut a forgotten stop, and undo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelHistoryRepairTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val start = Instant.now().truncatedTo(ChronoUnit.DAYS).minus(2, ChronoUnit.DAYS).plusSeconds(7 * 3600)
    private lateinit var repo: SqliteRepository
    private lateinit var settings: SettingsStore

    /** A run due north at 4 m/s for [seconds], then [idle] seconds standing still. */
    private fun track(seconds: Long, idle: Long = 0): List<TrackPoint> =
        (0..(seconds + idle) step 10).map { s ->
            TrackPoint(time = start.plusSeconds(s), lat = 52.0 + minOf(s, seconds) * 4.0 / 111_195.0, lon = 5.0)
        }

    private val watch get() = Activity(
        id = "garmin:1", source = "garmin", name = "Morning run", sport = Sport.RUNNING, startTime = start,
        durationS = 1800.0, distanceM = 7200.0, track = track(1800),
    )
    private val ring get() = Activity(
        id = "manual:1", source = "manual", name = "", sport = Sport.RUNNING, startTime = start.plusSeconds(45),
        durationS = 1750.0, distanceM = 7000.0, avgHr = 152, calories = 480,
    )

    private fun launch(vararg activities: Activity): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        repo = SqliteRepository(app)
        activities.forEach(repo::upsertActivity)
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = FakeUsb { error("no watch in this test") }, ble = FakeBle())
        return AppViewModel(app)
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 45_000_000_000L
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.nanoTime() >= deadline) fail("Timed out waiting for $message")
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun mergingKeepsTheGpsRecordingFillsItInAndUndoBringsBothBack() {
        val vm = launch(watch, ring)
        // As the database gives them back (the track is stored compactly), to compare with after the undo.
        val storedWatch = repo.getActivity("garmin:1")
        val storedRing = repo.getActivity("manual:1")
        await("the report") { vm.activities.value.doubles.size == 1 }
        // A pair chosen by hand for the one that goes moves to the one that stays.
        settings.gear = GearBook(emptyList(), mapOf("manual:1" to "s1")).encode()

        vm.mergeDoubles(vm.activities.value.doubles.single().activities.map { it.id })
        await("the merge") { vm.activities.value.loaded && vm.activities.value.doubles.isEmpty() && vm.historyUndo.value != null }
        assertNull(repo.getActivity("manual:1"))
        val merged = assertNotNull(repo.getActivity("garmin:1"))
        assertEquals("Morning run", merged.name)
        assertEquals(7200.0, merged.distanceM)
        assertEquals(152, merged.avgHr)
        assertEquals(480, merged.calories)
        assertEquals(watch.track.size, merged.track.size, "the track is kept")
        assertEquals(mapOf("garmin:1" to "s1"), GearBook.decode(settings.gear).overrides)

        vm.undoHistoryEdit()
        await("the undo") { vm.historyUndo.value == null && vm.activities.value.doubles.size == 1 }
        assertEquals(storedRing, repo.getActivity("manual:1"))
        assertEquals(storedWatch, repo.getActivity("garmin:1"))
        assertEquals(mapOf("manual:1" to "s1"), GearBook.decode(settings.gear).overrides)
    }

    @Test
    fun keptApartStaysApartAfterARestart() {
        val vm = launch(watch, ring)
        await("the report") { vm.activities.value.doubles.size == 1 }
        vm.keepDoublesApart(vm.activities.value.doubles.single().key)
        await("the group to go") { vm.activities.value.doubles.isEmpty() }
        assertEquals(2, repo.listActivities(limit = 10).size, "nothing was removed")
        // The same settings, a new view model: still kept apart.
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = FakeUsb { error("no watch") }, ble = FakeBle())
        val again = AppViewModel(app)
        await("the list") { again.activities.value.loaded }
        assertTrue(again.activities.value.doubles.isEmpty())
    }

    @Test
    fun aForgottenStopIsOfferedCutAndUndone() {
        val long = watch.copy(durationS = 1800.0 + 1500.0, calories = 660, track = track(1800, idle = 1500))
        val vm = launch(long)
        val stored = repo.getActivity(long.id)
        vm.openActivity(long.id)
        await("the forgotten stop") { vm.detail.value.loaded && vm.detail.value.idleTail != null }
        assertEquals(1500, vm.detail.value.idleTail!!.seconds)

        vm.cutForgottenStop(long.id)
        await("the cut") { vm.detail.value.activity?.durationS == 1800.0 }
        assertNull(vm.detail.value.idleTail, "nothing left to cut")
        assertEquals(360, repo.getActivity(long.id)!!.calories)
        assertEquals(HistoryEdit.TRIMMED, vm.historyUndo.value?.edit)

        vm.undoHistoryEdit()
        await("the undo") { vm.detail.value.activity?.durationS == 3300.0 }
        assertEquals(stored, repo.getActivity(long.id))
    }

    @Test
    fun deleteAllDataAlsoForgetsTheUndo() {
        val vm = launch(watch, ring)
        await("the report") { vm.activities.value.doubles.size == 1 }
        vm.mergeDoubles(listOf("garmin:1", "manual:1"))
        await("the merge") { vm.historyUndo.value != null }
        vm.clearAll()
        await("the undo to go") { vm.historyUndo.value == null && vm.activities.value.items.isEmpty() }
        vm.undoHistoryEdit()
        await("nothing to come back") { vm.activities.value.loaded }
        assertTrue(repo.listActivities(limit = 10).isEmpty())
    }
}
