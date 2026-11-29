package nl.tufein.openconnect

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.watch.GarminBleWatch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** v1.47.0 (B11) on Android: the other watches survive a restart, and the battery card follows the current watch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class MultipleWatchesStoredTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:01", "fenix 8", paired = true)
    private val forerunner = GarminBleWatch("AA:BB:CC:DD:EE:02", "Forerunner \"965\" ü", paired = true)

    @Test
    fun theOtherWatchesSurviveARestartAndADamagedListIsNoList() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val settings = SettingsStore(app)
        settings.garminWatch.saveOthers(listOf(fenix, forerunner))
        assertEquals(listOf(fenix, forerunner), SettingsStore(app).garminWatch.others(), "names with quotes and accents come back")
        settings.garminWatch.saveOthers(emptyList())
        assertEquals(emptyList<GarminBleWatch>(), SettingsStore(app).garminWatch.others())

        prefs.edit().putString("garmin_ble_others", "[{\"address\":\"\"},{\"name\":\"no address\"},{\"address\":\"X\"}]").commit()
        assertEquals(listOf(GarminBleWatch("X", "X", paired = true)), settings.garminWatch.others(), "entries without an address drop out")
        prefs.edit().putString("garmin_ble_others", "{not json").commit()
        assertEquals(emptyList<GarminBleWatch>(), settings.garminWatch.others())
        prefs.edit().remove("garmin_ble_others").commit()
    }

    @Test
    fun theBatteryCardFollowsTheCurrentWatch() {
        val settings = SettingsStore(app)
        settings.watchBattery = 80
        settings.watchBatteryAt = 1_000L
        settings.switchWatchBattery(fenix.address, forerunner.address)
        assertEquals(-1, settings.watchBattery, "a watch that never reported shows no charge")
        assertEquals(0L, settings.watchBatteryAt)

        settings.watchBattery = 35
        settings.watchBatteryAt = 2_000L
        settings.switchWatchBattery(forerunner.address, fenix.address)
        assertEquals(80, settings.watchBattery, "the fenix's own reading comes back")
        assertEquals(1_000L, settings.watchBatteryAt)

        settings.switchWatchBattery(fenix.address, forerunner.address)
        assertEquals(35, settings.watchBattery)
        settings.switchWatchBattery(forerunner.address, null)
        assertEquals(-1, settings.watchBattery, "no current watch, no charge")
    }

    @Test
    fun switchingInTheAppMovesTheBatteryAndKeepsTheList() {
        val c = app.container
        c.settings.garminWatch.save(fenix)
        c.settings.garminWatch.saveOthers(listOf(forerunner))
        c.settings.watchBattery = 64
        c.settings.watchBatteryAt = 5_000L
        val watch = nl.tufein.openconnect.watch.WatchController(
            repo = nl.tufein.openconnect.core.InMemoryRepository(),
            usb = nl.tufein.openconnect.watch.FakeUsb { error("no USB") },
            ble = nl.tufein.openconnect.watch.FakeBle(),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            io = kotlinx.coroutines.Dispatchers.Unconfined,
            garminMemory = c.settings.garminWatch,
            onWatchChanged = { from, to -> c.settings.switchWatchBattery(from?.address, to?.address) },
        )
        watch.useGarmin(forerunner)
        assertEquals(forerunner, SettingsStore(app).garminWatch.load())
        assertEquals(listOf(fenix), SettingsStore(app).garminWatch.others())
        assertEquals(-1, c.settings.watchBattery)
        watch.useGarmin(fenix)
        assertEquals(64, c.settings.watchBattery)
        assertEquals(5_000L, c.settings.watchBatteryAt)
        c.settings.garminWatch.save(null)
        c.settings.garminWatch.saveOthers(emptyList())
    }
}
