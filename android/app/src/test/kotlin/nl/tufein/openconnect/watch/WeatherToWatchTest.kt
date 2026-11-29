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
 * v1.51.0 on Android: the weather switch is off by default and remembered, and the last weather the watch was given (the
 * temperature, the sky and the time, never a place) is kept in the settings and shown on the watch card. The screen is
 * in [nl.tufein.openconnect.WatchCalendarSwitchScreenTest]; the Bluetooth side is in the core tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WeatherToWatchTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    private fun controller(options: GarminBleOptions) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminOptions = options,
    )

    @Test
    fun theSwitchIsOffByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_weather").commit()
        val settings = SettingsStore(app)
        assertFalse(settings.garminBle.weather, "off until the person switches it on")
        settings.garminBle.weather = true
        assertTrue(SettingsStore(app).garminBle.weather)
        settings.garminBle.weather = false

        val options = InMemoryGarminBleOptions()
        val watch = controller(options)
        assertFalse(watch.state.value.garmin.weather)
        watch.setGarminWeather(true)
        assertTrue(options.weather)
        assertTrue(watch.state.value.garmin.weather)
    }

    @Test
    fun theLastWeatherSentIsKeptWithoutAPlaceAndShownOnTheCard() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().remove("ble_weather_at").remove("ble_weather_temp").remove("ble_weather_sky").commit()
        val settings = SettingsStore(app)
        assertNull(settings.garminBle.lastWeather, "nothing sent yet")

        settings.garminBle.lastWeather = LastWeather(tempC = -2, skyKey = "fog", atMillis = 1_700_000_000_000L)
        assertEquals(LastWeather(-2, "fog", 1_700_000_000_000L), SettingsStore(app).garminBle.lastWeather)
        settings.garminBle.lastWeather = LastWeather(tempC = 11, skyKey = null, atMillis = 1_700_000_100_000L)
        assertEquals(LastWeather(11, null, 1_700_000_100_000L), SettingsStore(app).garminBle.lastWeather, "a missing sky stays missing")
        // only these three numbers and words are written: nothing that says where the person was
        val written = prefs.all.filterKeys { it.startsWith("ble_weather") }
        assertEquals(setOf("ble_weather_at", "ble_weather_temp", "ble_weather_sky"), written.keys.minus("ble_weather"))
        settings.garminBle.lastWeather = null
        assertNull(SettingsStore(app).garminBle.lastWeather)

        val options = InMemoryGarminBleOptions(lastWeather = LastWeather(5, "rain", 1_700_000_000_000L))
        val watch = controller(options)
        assertEquals(LastWeather(5, "rain", 1_700_000_000_000L), watch.state.value.garmin.lastWeather, "shown from the start")
        options.lastWeather = LastWeather(6, "clear", 1_700_000_900_000L)
        watch.refreshWeather()
        assertEquals(LastWeather(6, "clear", 1_700_000_900_000L), watch.state.value.garmin.lastWeather)
    }
}
