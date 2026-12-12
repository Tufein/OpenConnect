package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * A5 step 2b: the Activities screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flows as calling the new view model directly, so no screen can
 * observe a different activities state through the old door.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class ActivitiesViewModelFacadeTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val start = Instant.now().truncatedTo(ChronoUnit.DAYS).minus(2, ChronoUnit.DAYS).plusSeconds(7 * 3600)

    @After
    fun close() {
        app.containerOverride = null
        app.deleteDatabase("openconnect.db")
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
    fun theFacadeSharesTheActivitiesFlowsAndEditsThroughThem() {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        val repo = SqliteRepository(app)
        repo.upsertActivity(
            Activity(
                id = "garmin:1", source = "garmin", name = "Morning run", sport = Sport.RUNNING, startTime = start,
                durationS = 1800.0, distanceM = 7200.0, avgHr = 151, deviceName = "fenix 8",
                track = (0 until 20).map { TrackPoint(time = start.plusSeconds(it * 10L), lat = 52.0 + it * 1e-4, lon = 5.0, hr = 140) },
            ),
        )
        app.containerOverride = AppContainer(
            repository = repo,
            settings = SettingsStore(app),
            usb = FakeUsb { error("no watch in this test") },
            ble = FakeBle(),
        )

        val vm = AppViewModel(app)
        assertSame(vm.activitiesViewModel.activities, vm.activities, "the facade exposes the ActivitiesViewModel's own flow")
        assertSame(vm.activitiesViewModel.historyUndo, vm.historyUndo, "the facade exposes the ActivitiesViewModel's own flow")
        assertSame(vm.activitiesViewModel.detail, vm.detail, "the facade exposes the ActivitiesViewModel's own flow")

        vm.openActivity("garmin:1")
        await("the detail in the new view model") { vm.activitiesViewModel.detail.value.activity?.id == "garmin:1" }

        vm.editActivity("garmin:1", "Facade run", Sport.RUNNING, "via the facade")
        await("the edit in the new view model") {
            vm.activitiesViewModel.detail.value.activity?.name == "Facade run" && vm.activitiesViewModel.detail.value.note == "via the facade"
        }
        assertEquals("Facade run", vm.detail.value.activity?.name, "the same change is visible through the facade")
        await("the list in the new view model") { vm.activitiesViewModel.activities.value.items.any { it.name == "Facade run" } }
    }
}
