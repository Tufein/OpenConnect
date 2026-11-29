package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityNotes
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
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** v1.35.0 (E4) through the real view model and database: delete to the trash, put back, empty, and 30 days. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelTrashTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val start = Instant.now().truncatedTo(ChronoUnit.DAYS).minus(2, ChronoUnit.DAYS).plusSeconds(7 * 3600)
    private lateinit var repo: SqliteRepository
    private lateinit var settings: SettingsStore

    private val run get() = Activity(
        id = "garmin:1", source = "garmin", name = "Morning run", sport = Sport.RUNNING, startTime = start,
        durationS = 1800.0, distanceM = 7200.0, avgHr = 151, deviceName = "fenix 8",
        track = (0 until 20).map { TrackPoint(time = start.plusSeconds(it * 10L), lat = 52.0 + it * 1e-4, lon = 5.0, hr = 140) },
    )
    private val ride get() = Activity(
        id = "watch:2", source = "watch", name = "Ride", sport = Sport.CYCLING, startTime = start.plusSeconds(86_400),
        durationS = 3600.0, distanceM = 30_000.0,
    )

    private fun launch(vararg activities: Activity, before: (SqliteRepository) -> Unit = {}): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        repo = SqliteRepository(app)
        activities.forEach(repo::upsertActivity)
        before(repo)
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
    fun deletingMovesToTheTrashAndPuttingBackRestoresTrackAndNote() {
        val vm = launch(run, ride)
        vm.editActivity("garmin:1", "Morning run", Sport.RUNNING, "Legs heavy")
        await("the note") { ActivityNotes.decode(settings.activityNotes).of("garmin:1") != null }
        val before = assertNotNull(repo.getActivity("garmin:1"))

        vm.deleteActivity("garmin:1")
        await("the trash") { vm.activities.value.trash.map { it.activity.id } == listOf("garmin:1") }
        assertTrue(vm.activities.value.items.none { it.id == "garmin:1" }, "gone from the list")
        assertNull(repo.getActivity("garmin:1"))

        vm.restoreFromTrash("garmin:1")
        await("put back") { vm.activities.value.trash.isEmpty() && vm.activities.value.items.any { it.id == "garmin:1" } }
        assertEquals(before, repo.getActivity("garmin:1"), "track and all")
        vm.openActivity("garmin:1")
        await("the detail") { vm.detail.value.activity?.id == "garmin:1" }
        assertEquals("Legs heavy", vm.detail.value.note)
    }

    @Test
    fun emptyingTheTrashRemovesForGoodAndLeavesTheRest() {
        val vm = launch(run, ride)
        vm.deleteActivity("garmin:1")
        await("the trash") { vm.activities.value.trash.size == 1 }
        vm.emptyTrash()
        await("emptied") { vm.activities.value.trash.isEmpty() && repo.listTrash().isEmpty() }
        assertNull(repo.getActivity("garmin:1"))
        assertNotNull(repo.getActivity("watch:2"))
    }

    @Test
    fun whatWasDeletedThirtyDaysAgoIsGoneForGoodAtTheNextLook() {
        val vm = launch(run, ride) { db ->
            db.trashActivity("garmin:1", Instant.now().minus(Duration.ofDays(31)))
            db.trashActivity("watch:2", Instant.now().minus(Duration.ofDays(29)))
            // The notes are in place before the view model exists: its first load (started in init) already purges, and
            // notes written after that load has run would never be looked at again, which made this test wobble on CI.
            settings.activityNotes = ActivityNotes().with("garmin:1", "old").with("watch:2", "recent").encode()
        }
        vm.refreshAll()
        await("the purge") { vm.activities.value.loaded && vm.activities.value.trash.map { it.activity.id } == listOf("watch:2") }
        assertTrue(repo.listTrash().none { it.activity.id == "garmin:1" })
        await("the old note") { ActivityNotes.decode(settings.activityNotes).of("garmin:1") == null }
        assertEquals("recent", ActivityNotes.decode(settings.activityNotes).of("watch:2"))
    }

    @Test
    fun clearingAllDataEmptiesTheTrash() {
        val vm = launch(run)
        vm.deleteActivity("garmin:1")
        await("the trash") { vm.activities.value.trash.size == 1 }
        repo.clearAll()
        assertTrue(repo.listTrash().isEmpty())
    }
}
