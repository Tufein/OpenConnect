package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.JournalTag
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
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A5 step 2e: the Insights screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flows as calling the new view model directly, so no screen can
 * observe a different insights state through the old door.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class InsightsViewModelFacadeTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()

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
    fun theFacadeSharesTheInsightsFlowsAndActsThroughThem() {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app)
        app.containerOverride = AppContainer(
            repository = SqliteRepository(app),
            settings = settings,
            usb = FakeUsb { error("no watch in this test") },
            ble = FakeBle(),
        )

        val vm = AppViewModel(app)
        assertSame(vm.insightsViewModel.zones, vm.zones, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.calendar, vm.calendar, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.gear, vm.gear, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.journal, vm.journal, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.score, vm.score, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.year, vm.year, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.lookBack, vm.lookBack, "the facade exposes the InsightsViewModel's own flow")
        assertSame(vm.insightsViewModel.map, vm.map, "the facade exposes the InsightsViewModel's own flow")

        await("the journal in the new view model") { vm.insightsViewModel.journal.value.loaded }
        assertEquals(0, vm.journal.value.loggedDays, "the same load is visible through the facade")

        // The cheapest real action on the moved state: marking a journal day through the facade. The mark itself
        // stays in the Home view model; its hook must reload the journal in the new view model, which is the only
        // way the logged-day count can move here (nothing else reloads it for a tag that does not pause training).
        vm.toggleJournal(LocalDate.now(), JournalTag.ALCOHOL)
        await("the marked day in the new view model") { vm.insightsViewModel.journal.value.loggedDays == 1 }
        assertEquals(1, vm.journal.value.loggedDays, "the same change is visible through the facade")

        await("the zones in the new view model") { vm.insightsViewModel.zones.value.loaded }
        assertTrue(vm.zones.value.loaded, "the zones load is visible through the facade")
    }
}
