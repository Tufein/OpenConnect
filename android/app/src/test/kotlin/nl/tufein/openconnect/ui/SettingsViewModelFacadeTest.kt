package nl.tufein.openconnect.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.WeeklyGoals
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
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A5 step 2a: the Settings screen has its own view model, and [AppViewModel] is a thin facade over it. One core
 * action through the facade must land in the same flow and the same stored setting as calling the new view model
 * directly, so no screen can observe a different settings state through the old door.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class SettingsViewModelFacadeTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    @After
    fun close() {
        app.containerOverride = null
        app.deleteDatabase("openconnect.db")
    }

    @Test
    fun theFacadeSharesTheSettingsFlowAndStoresThroughIt() {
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
        assertSame(vm.settingsViewModel.theme, vm.theme, "the facade exposes the SettingsViewModel's own flow")
        assertSame(vm.settingsViewModel.goals, vm.goals, "the facade exposes the SettingsViewModel's own flow")

        vm.setTheme("dark")
        assertEquals("dark", settings.themeMode, "the facade action stores the setting")
        assertEquals("dark", vm.settingsViewModel.theme.value, "the same change is visible in the SettingsViewModel")

        val goals = WeeklyGoals(200, 50, 5)
        vm.setGoals(goals)
        assertEquals(goals, settings.weeklyGoals, "the facade action stores the goals")
        assertEquals(goals, vm.goals.value, "the facade flow shows the goals")
        assertTrue(vm.settingsViewModel.goals.value == goals)
    }
}
