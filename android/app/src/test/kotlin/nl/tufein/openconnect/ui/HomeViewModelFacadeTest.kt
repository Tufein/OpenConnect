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
 * A5 step 2c: the Home screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flows as calling the new view model directly, so no screen can
 * observe a different home state through the old door.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class HomeViewModelFacadeTest {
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
    fun theFacadeSharesTheHomeFlowsAndRefreshesThroughThem() {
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
        assertSame(vm.homeViewModel.home, vm.home, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.trophies, vm.trophies, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.overview, vm.overview, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.now, vm.now, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.busy, vm.busy, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.battery, vm.battery, "the facade exposes the HomeViewModel's own flow")
        assertSame(vm.homeViewModel.jingles, vm.jingles, "the facade exposes the HomeViewModel's own flow")

        settings.watchBattery = 73
        settings.watchBatteryAt = 1_700_000_000_000L
        vm.refreshBattery()
        assertEquals(73, vm.homeViewModel.battery.value.watch.level, "the facade action re-reads the stored charge")
        assertEquals(73, vm.battery.value.watch.level, "the same change is visible through the facade")

        await("the home screen in the new view model") { vm.homeViewModel.home.value.loaded }
        assertTrue(vm.home.value.loaded, "the same load is visible through the facade")
    }
}
