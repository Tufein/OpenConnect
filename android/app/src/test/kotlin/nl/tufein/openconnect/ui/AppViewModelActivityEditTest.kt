package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityNotes
import nl.tufein.openconnect.core.Backup
import nl.tufein.openconnect.core.Sport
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

/** v1.34.0 (E5) through the real view model and database: change the name, sport and note afterwards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelActivityEditTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val start = Instant.now().truncatedTo(ChronoUnit.DAYS).minus(2, ChronoUnit.DAYS).plusSeconds(7 * 3600)
    private lateinit var repo: SqliteRepository
    private lateinit var settings: SettingsStore

    private val watch get() = Activity(
        id = "garmin:1", source = "garmin", name = "Running", sport = Sport.RUNNING, startTime = start,
        durationS = 1800.0, distanceM = 7200.0, avgHr = 151, deviceName = "fenix 8",
    )
    private val twin get() = Activity(
        id = "manual:1", source = "manual", name = "Run with Sam", sport = Sport.RUNNING, startTime = start.plusSeconds(40),
        durationS = 1750.0, distanceM = 7000.0,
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
    fun theNameSportAndNoteChangeAndTheSourceAndNumbersStay() {
        val vm = launch(watch)
        vm.openActivity("garmin:1")
        await("the activity") { vm.detail.value.activity != null }
        assertNull(vm.detail.value.note)

        vm.editActivity("garmin:1", "  Trail  with   Sam ", Sport.HIKING, "  Muddy after the rain. ")
        await("the edit") { vm.detail.value.activity?.name == "Trail with Sam" }
        val edited = assertNotNull(repo.getActivity("garmin:1"))
        assertEquals(Sport.HIKING, edited.sport)
        assertEquals("garmin", edited.source, "the source stays")
        assertEquals("fenix 8", edited.deviceName)
        assertEquals(7200.0, edited.distanceM)
        assertEquals(151, edited.avgHr)
        assertEquals(start, edited.startTime)
        assertEquals("Muddy after the rain.", vm.detail.value.note)
        assertEquals("Muddy after the rain.", ActivityNotes.decode(settings.activityNotes).of("garmin:1"))
        // The list shows the new name too.
        await("the list") { vm.activities.value.items.any { it.name == "Trail with Sam" && it.sport == Sport.HIKING } }
    }

    @Test
    fun aBlankNameChangesNothingAndABlankNoteRemovesTheNote() {
        val vm = launch(watch)
        vm.editActivity("garmin:1", "Easy run", Sport.RUNNING, "Legs heavy")
        await("the first edit") { ActivityNotes.decode(settings.activityNotes).of("garmin:1") == "Legs heavy" }

        vm.editActivity("garmin:1", "   ", Sport.CYCLING, "")
        vm.editActivity("garmin:1", "Easy run", Sport.RUNNING, "   ")
        await("the note removed") { ActivityNotes.decode(settings.activityNotes).notes.isEmpty() }
        val stored = assertNotNull(repo.getActivity("garmin:1"))
        assertEquals("Easy run", stored.name, "a blank name is refused, so the cycling edit never happened")
        assertEquals(Sport.RUNNING, stored.sport)
    }

    @Test
    fun aNoteStaysWithADeletedActivityInTheTrashAndGoesWhenTheTrashIsEmptied() {
        // v1.35.0: a delete goes to the trash, so the note waits there for a restore; emptying the trash removes it.
        val vm = launch(watch, twin.copy(startTime = start.plusSeconds(86_400)))
        vm.editActivity("garmin:1", "Running", Sport.RUNNING, "first")
        vm.editActivity("manual:1", "Run with Sam", Sport.RUNNING, "second")
        await("two notes") { ActivityNotes.decode(settings.activityNotes).notes.size == 2 }
        vm.deleteActivity("garmin:1")
        await("the delete") { repo.getActivity("garmin:1") == null && vm.activities.value.trash.isNotEmpty() }
        assertEquals("first", ActivityNotes.decode(settings.activityNotes).of("garmin:1"), "kept for a restore")
        vm.emptyTrash()
        await("the trash emptied") { ActivityNotes.decode(settings.activityNotes).notes.size == 1 }
        assertEquals("second", ActivityNotes.decode(settings.activityNotes).of("manual:1"))
    }

    @Test
    fun aMergeMovesTheNoteOntoTheActivityThatStaysAndUndoPutsItBack() {
        val vm = launch(watch, twin)
        vm.editActivity("manual:1", "Run with Sam", Sport.RUNNING, "Sam set the pace")
        await("the note") { ActivityNotes.decode(settings.activityNotes).of("manual:1") != null }
        await("the report") { vm.activities.value.doubles.size == 1 }

        vm.mergeDoubles(listOf("garmin:1", "manual:1"))
        // the merge deletes the twin first and moves its note right after: wait for both, not only the delete
        await("the merge") {
            vm.historyUndo.value != null && repo.getActivity("manual:1") == null &&
                ActivityNotes.decode(settings.activityNotes).of("garmin:1") != null
        }
        val notes = ActivityNotes.decode(settings.activityNotes)
        assertNull(notes.of("manual:1"))
        assertEquals("Sam set the pace", notes.of("garmin:1"))

        vm.undoHistoryEdit()
        await("the undo") { repo.getActivity("manual:1") != null && ActivityNotes.decode(settings.activityNotes).of("manual:1") != null }
        assertNull(ActivityNotes.decode(settings.activityNotes).of("garmin:1"))
    }

    @Test
    fun notesTravelInTheBackup() {
        launch(watch)
        settings.activityNotes = ActivityNotes().with("garmin:1", "PR on the dyke").encode()
        val file = Backup.write(repo, userData = settings.userData())
        settings.clearUserData()
        assertTrue(settings.activityNotes.isEmpty(), "clearing everything clears the notes")
        val report = Backup.restore(file, repo, current = settings.userData())
        assertEquals("PR on the dyke", ActivityNotes.decode(report.userData.activityNotes).of("garmin:1"))
        settings.applyUserData(report.userData)
        assertEquals("PR on the dyke", ActivityNotes.decode(settings.activityNotes).of("garmin:1"))
    }
}
