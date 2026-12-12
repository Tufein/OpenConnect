package nl.tufein.openconnect.ui

import android.content.Context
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
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A5 step 2f: the Watch screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flows as calling the new view model directly, so no screen can
 * observe a different watch state through the old door. The Garmin *account* flow deliberately stays in
 * [AppViewModel] (its key/days/automatic-sync actions were not moved), so it keeps pointing at the container's
 * own flow directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class WatchViewModelFacadeTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    @After
    fun close() {
        app.containerOverride = null
        app.deleteDatabase("openconnect.db")
    }

    @Test
    fun theFacadeSharesTheWatchFlowsAndActsThroughThem() {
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
        assertSame(vm.watchViewModel.watch, vm.watch, "the facade exposes the WatchViewModel's own flow")
        assertSame(vm.watchViewModel.watchCheck, vm.watchCheck, "the facade exposes the WatchViewModel's own flow")
        assertSame(vm.container.garmin.state, vm.garmin, "the Garmin account flow stays with the facade")

        // The cheapest real action on the moved state: the archive-after-read switch only writes a setting and
        // updates the watch flow, so it needs no Bluetooth, watch or setup. Through the facade it must land in
        // the new view model's flow, and the other way round too.
        assertFalse(vm.watchViewModel.watch.value.garmin.archiveAfterRead)
        vm.setGarminArchive(true)
        assertTrue(vm.watchViewModel.watch.value.garmin.archiveAfterRead, "the facade action lands in the new view model")
        assertTrue(vm.watch.value.garmin.archiveAfterRead, "the same change is visible through the facade")

        vm.watchViewModel.setGarminArchive(false)
        assertFalse(vm.watch.value.garmin.archiveAfterRead, "a direct action is visible through the facade too")
        assertEquals(false, settings.garminBle.archiveAfterRead, "the switch is stored, as before")
    }
}
