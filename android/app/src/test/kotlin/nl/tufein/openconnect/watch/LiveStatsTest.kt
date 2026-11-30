package nl.tufein.openconnect.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.ble.GarminLiveStats
import nl.tufein.openconnect.core.watch.ble.LiveStats
import nl.tufein.openconnect.core.watch.ble.Seen
import nl.tufein.openconnect.data.SettingsStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.58.0: the *More live values* switch (calories, floors, Body Battery, breathing) is off by default and remembered; what
 * the watch reported is health data, so it is kept in memory only and never reaches the settings file. The Bluetooth side
 * is in the core tests (GarminLiveStatsTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class LiveStatsTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    private fun controller(options: GarminBleOptions) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminOptions = options,
    )

    private val some = LiveStats()
        .with(GarminLiveStats.Calories(2345, 678), 1_700_000_000_000L)
        .with(GarminLiveStats.Floors(12, 9, 10), 1_700_000_001_000L)
        .with(GarminLiveStats.BodyBattery(63), 1_700_000_002_000L)
        .with(GarminLiveStats.Breathing(14), 1_700_000_003_000L)

    @Test
    fun theSwitchIsOffByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_live_stats").commit()
        val settings = SettingsStore(app)
        assertFalse(settings.garminBle.liveStats, "off until the person switches it on")
        settings.garminBle.liveStats = true
        assertTrue(SettingsStore(app).garminBle.liveStats)
        settings.garminBle.liveStats = false
        assertFalse(SettingsStore(app).garminBle.liveStats)
    }

    @Test
    fun theSwitchIsApartFromTheStepsSwitch() {
        val settings = SettingsStore(app)
        settings.garminBle.liveSteps = false
        settings.garminBle.liveStats = true
        assertFalse(SettingsStore(app).garminBle.liveSteps, "steps stay off when only the other values are switched on")
        settings.garminBle.liveStats = false
        settings.garminBle.liveSteps = true
        assertFalse(SettingsStore(app).garminBle.liveStats, "and the other way round")
        settings.garminBle.liveSteps = false
    }

    @Test
    fun whatTheWatchReportedIsKeptInMemoryAndNeverWritten() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val settings = SettingsStore(app)
        val before = prefs.all.toMap()
        assertTrue(settings.garminBle.lastStats.isEmpty, "nothing reported yet")
        settings.garminBle.lastStats = some
        assertEquals(some, settings.garminBle.lastStats)
        assertEquals(before, prefs.all.toMap(), "not a single preference was written")
        assertTrue(
            prefs.all.values.none { v -> listOf("2345", "678", "1700000000000").any { v.toString().contains(it) } },
            "the numbers are nowhere in the settings",
        )
        assertTrue(SettingsStore(app).garminBle.lastStats.isEmpty, "a new start of the app starts with nothing")
    }

    @Test
    fun theSwitchAndTheLastValuesShowFromTheStart() {
        val options = InMemoryGarminBleOptions(liveStats = true, lastStats = some)
        val watch = controller(options)
        assertTrue(watch.state.value.garmin.liveStats)
        assertEquals(some, watch.state.value.garmin.lastStats)
        assertFalse(controller(InMemoryGarminBleOptions()).state.value.garmin.liveStats, "off by default")
        assertTrue(controller(InMemoryGarminBleOptions()).state.value.garmin.lastStats.isEmpty)
    }

    @Test
    fun switchingItOnAndOffMovesTheStateAndForgetsTheValuesWhenOff() {
        val options = InMemoryGarminBleOptions()
        val watch = controller(options)
        watch.setGarminLiveStats(true)
        assertTrue(options.liveStats)
        assertTrue(watch.state.value.garmin.liveStats)
        assertTrue(watch.state.value.garmin.lastStats.isEmpty)

        // the link heard the watch: the options hold the values and the card is told to look again
        options.lastStats = options.lastStats.with(GarminLiveStats.BodyBattery(80), 1_700_000_000_000L)
        watch.refreshStats()
        assertEquals(Seen(80, 1_700_000_000_000L), watch.state.value.garmin.lastStats.bodyBattery)
        options.lastStats = options.lastStats.with(GarminLiveStats.BodyBattery(79), 1_700_000_060_000L)
        watch.refreshStats()
        assertEquals(Seen(79, 1_700_000_060_000L), watch.state.value.garmin.lastStats.bodyBattery)

        watch.setGarminLiveStats(false)
        assertFalse(options.liveStats)
        assertFalse(watch.state.value.garmin.liveStats)
        assertTrue(options.lastStats.isEmpty, "switching it off forgets the values")
        assertTrue(watch.state.value.garmin.lastStats.isEmpty)
    }

    @Test
    fun switchingTheOtherValuesOnLeavesTheStepsAlone() {
        val options = InMemoryGarminBleOptions(liveSteps = true, lastSteps = LiveSteps(900, 8_000, 1_700_000_000_000L))
        val watch = controller(options)
        watch.setGarminLiveStats(true)
        watch.setGarminLiveStats(false)
        assertTrue(options.liveSteps, "the steps switch is not touched")
        assertEquals(LiveSteps(900, 8_000, 1_700_000_000_000L), options.lastSteps, "and neither is the step count")
    }
}
