package nl.tufein.openconnect.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.data.SettingsStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.57.0: the live steps switch is off by default and remembered; what the watch counted is health data, so it is kept in
 * memory only and never reaches the settings file. The Bluetooth side is in the core tests (GarminLiveStepsTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class LiveStepsTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    private fun controller(options: GarminBleOptions) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminOptions = options,
    )

    @Test
    fun theSwitchIsOffByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_live_steps").commit()
        val settings = SettingsStore(app)
        assertFalse(settings.garminBle.liveSteps, "off until the person switches it on")
        settings.garminBle.liveSteps = true
        assertTrue(SettingsStore(app).garminBle.liveSteps)
        settings.garminBle.liveSteps = false
        assertFalse(SettingsStore(app).garminBle.liveSteps)
    }

    @Test
    fun whatTheWatchCountedIsKeptInMemoryAndNeverWritten() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val settings = SettingsStore(app)
        val before = prefs.all.toMap()
        assertNull(settings.garminBle.lastSteps, "nothing counted yet")
        settings.garminBle.lastSteps = LiveSteps(4321, 10_000, 1_700_000_000_000L)
        assertEquals(LiveSteps(4321, 10_000, 1_700_000_000_000L), settings.garminBle.lastSteps)
        assertEquals(before, prefs.all.toMap(), "not a single preference was written")
        assertTrue(prefs.all.values.none { it.toString().contains("4321") }, "the number is nowhere in the settings")
        assertNull(SettingsStore(app).garminBle.lastSteps, "a new start of the app starts without a count")
    }

    @Test
    fun theSwitchAndTheLastCountShowFromTheStart() {
        val options = InMemoryGarminBleOptions(liveSteps = true, lastSteps = LiveSteps(900, 8_000, 1_700_000_000_000L))
        val watch = controller(options)
        assertTrue(watch.state.value.garmin.liveSteps)
        assertEquals(LiveSteps(900, 8_000, 1_700_000_000_000L), watch.state.value.garmin.lastSteps)
        assertFalse(controller(InMemoryGarminBleOptions()).state.value.garmin.liveSteps, "off by default")
    }

    @Test
    fun switchingItOnAndOffMovesTheStateAndForgetsTheCountWhenOff() {
        val options = InMemoryGarminBleOptions()
        val watch = controller(options)
        watch.setGarminLiveSteps(true)
        assertTrue(options.liveSteps)
        assertTrue(watch.state.value.garmin.liveSteps)
        assertNull(watch.state.value.garmin.lastSteps)

        // the link heard the watch: the options hold the count and the card is told to look again
        options.lastSteps = LiveSteps(120, 10_000, 1_700_000_000_000L)
        watch.refreshSteps()
        assertEquals(LiveSteps(120, 10_000, 1_700_000_000_000L), watch.state.value.garmin.lastSteps)
        options.lastSteps = LiveSteps(131, 10_000, 1_700_000_005_000L)
        watch.refreshSteps()
        assertEquals(131, watch.state.value.garmin.lastSteps?.steps)

        watch.setGarminLiveSteps(false)
        assertFalse(options.liveSteps)
        assertFalse(watch.state.value.garmin.liveSteps)
        assertNull(options.lastSteps, "switching it off forgets the count")
        assertNull(watch.state.value.garmin.lastSteps)
    }
}
