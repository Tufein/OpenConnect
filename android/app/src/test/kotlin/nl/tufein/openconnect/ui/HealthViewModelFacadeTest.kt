package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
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
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A5 step 2d: the Health screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flows as calling the new view model directly, so no screen can
 * observe a different health state through the old door.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class HealthViewModelFacadeTest {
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
    fun theFacadeSharesTheHealthFlowsAndActsThroughThem() {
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
        assertSame(vm.healthViewModel.health, vm.health, "the facade exposes the HealthViewModel's own flow")
        assertSame(vm.healthViewModel.days, vm.days, "the facade exposes the HealthViewModel's own flow")
        assertSame(vm.healthViewModel.reports, vm.reports, "the facade exposes the HealthViewModel's own flow")

        // The cheapest real action on the moved state: the three letters on the hi-score table. It is
        // synchronous, needs no stored data, and writes through the same settings the table reads back.
        vm.setInitials("xy")
        assertEquals("XYA", vm.healthViewModel.reports.value.initials, "the facade action lands in the new view model")
        assertEquals("XYA", vm.reports.value.initials, "the same change is visible through the facade")
        assertEquals("XY", settings.initials, "the chosen letters are stored")

        await("the health screen in the new view model") { vm.healthViewModel.health.value.loaded }
        assertTrue(vm.health.value.loaded, "the same load is visible through the facade")
    }
}
