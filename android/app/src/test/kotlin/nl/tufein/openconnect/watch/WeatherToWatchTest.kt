package nl.tufein.openconnect.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.data.SettingsStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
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

    private fun controller(options: GarminBleOptions, search: (String) -> List<WeatherPlace> = { emptyList() }) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminOptions = options,
        searchPlaces = search,
    )

    private val utrecht = WeatherPlace("Utrecht", "Utrecht, Nederland", 52.09, 5.12)
    private val utah = WeatherPlace("Utrecht", "Utah, Verenigde Staten", 40.76, -111.89)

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

    // ---------------------------------------------------------------------------- v1.56.0 (B14): the place for the weather

    @Test
    fun theChosenPlaceIsKeptAsANameAndAPlaceRoundedToAKilometre() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().remove("weather_place_name").remove("weather_place_detail").remove("weather_place_lat100").remove("weather_place_lon100").commit()
        val settings = SettingsStore(app)
        assertNull(settings.garminBle.weatherPlace, "nothing is chosen until the person chooses")

        settings.garminBle.weatherPlace = WeatherPlace("Zürich", "Zürich, Zwitserland", 47.3769, 8.5417)
        assertEquals(WeatherPlace("Zürich", "Zürich, Zwitserland", 47.38, 8.54), SettingsStore(app).garminBle.weatherPlace)
        settings.garminBle.weatherPlace = WeatherPlace("Lima", "Peru", -12.0464, -77.0428)
        assertEquals(WeatherPlace("Lima", "Peru", -12.05, -77.04), SettingsStore(app).garminBle.weatherPlace, "south and west round the same way")
        // a name and a position, nothing else: no typed search text is written anywhere
        val written = prefs.all.keys.filter { it.startsWith("weather_place") }.toSet()
        assertEquals(setOf("weather_place_name", "weather_place_detail", "weather_place_lat100", "weather_place_lon100"), written)

        settings.garminBle.weatherPlace = WeatherPlace("Null island", "", 0.0, 0.0)
        assertNull(SettingsStore(app).garminBle.weatherPlace, "a place that is no place is not kept")
        settings.garminBle.weatherPlace = utrecht
        settings.garminBle.weatherPlace = null
        assertNull(SettingsStore(app).garminBle.weatherPlace)
        assertTrue(prefs.all.keys.none { it.startsWith("weather_place") }, "forgetting leaves nothing behind")
    }

    @Test
    fun halfAStoredPlaceIsNoPlace() {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().remove("weather_place_lat100").remove("weather_place_lon100").putString("weather_place_name", "Utrecht").commit()
        assertNull(SettingsStore(app).garminBle.weatherPlace, "a name without a position cannot be answered with")
        prefs.edit().putInt("weather_place_lat100", 5209).putInt("weather_place_lon100", 512).putString("weather_place_name", "  ").commit()
        assertNull(SettingsStore(app).garminBle.weatherPlace, "a position without a name is not shown or used")
    }

    @Test
    fun searchingShowsTheAnswersChoosingKeepsOneAndForgettingDropsIt() {
        val asked = mutableListOf<String>()
        val options = InMemoryGarminBleOptions()
        val watch = controller(options) { query -> asked += query; listOf(utrecht, utah) }
        assertNull(watch.state.value.garmin.weatherPlace)
        assertEquals(PlaceSearchUi.Idle, watch.state.value.garmin.placeSearch)

        watch.searchWeatherPlace("  Utrecht ")
        assertEquals(listOf("Utrecht"), asked, "the name goes out trimmed, and only the name")
        assertEquals(PlaceSearchUi.Found(listOf(utrecht, utah)), watch.state.value.garmin.placeSearch)
        assertNull(options.weatherPlace, "searching chooses nothing")

        watch.chooseWeatherPlace(utah)
        assertEquals(utah, options.weatherPlace)
        assertEquals(utah, watch.state.value.garmin.weatherPlace)
        assertEquals(PlaceSearchUi.Idle, watch.state.value.garmin.placeSearch, "the list closes after a choice")

        watch.forgetWeatherPlace()
        assertNull(options.weatherPlace)
        assertNull(watch.state.value.garmin.weatherPlace)
    }

    @Test
    fun aChosenPlaceIsShownFromTheStartAndRoundedAgainWhenChosen() {
        val options = InMemoryGarminBleOptions(weatherPlace = utrecht)
        val watch = controller(options)
        assertEquals(utrecht, watch.state.value.garmin.weatherPlace, "shown from the start")

        watch.chooseWeatherPlace(WeatherPlace("Delft", "Zuid-Holland, Nederland", 52.01166, 4.35711))
        assertEquals(WeatherPlace("Delft", "Zuid-Holland, Nederland", 52.01, 4.36), options.weatherPlace, "never more exact than a kilometre")
        watch.chooseWeatherPlace(WeatherPlace("Nowhere", "", 0.0, 0.0))
        assertEquals(WeatherPlace("Delft", "Zuid-Holland, Nederland", 52.01, 4.36), options.weatherPlace, "a place that is no place changes nothing")
        watch.chooseWeatherPlace(WeatherPlace("Off the map", "", 95.0, 4.0))
        assertEquals(52.01, options.weatherPlace?.latitude)
    }

    @Test
    fun aNameThatIsTooShortIsNotSearched() {
        val asked = mutableListOf<String>()
        val watch = controller(InMemoryGarminBleOptions()) { query -> asked += query; listOf(utrecht) }
        watch.searchWeatherPlace("")
        watch.searchWeatherPlace(" a ")
        assertEquals(emptyList(), asked, "nothing left the phone")
        assertEquals(PlaceSearchUi.Idle, watch.state.value.garmin.placeSearch)
    }

    @Test
    fun aSearchThatFindsNothingOrFailsEndsInWordsNotInACrash() {
        val watch = controller(InMemoryGarminBleOptions()) { query ->
            when (query) {
                "nothing" -> emptyList()
                "offline" -> throw IOException("no network")
                else -> error("boom")
            }
        }
        watch.searchWeatherPlace("nothing")
        assertEquals(PlaceSearchUi.Found(emptyList()), watch.state.value.garmin.placeSearch)
        watch.searchWeatherPlace("offline")
        assertEquals(PlaceSearchUi.Failed, watch.state.value.garmin.placeSearch)
        watch.searchWeatherPlace("surprise")
        assertEquals(PlaceSearchUi.Failed, watch.state.value.garmin.placeSearch, "any other failure ends the same way")
    }

    @Test
    fun atMostFiveAnswersAreShown() {
        val many = (1..9).map { WeatherPlace("P$it", "", 40.0 + it, it.toDouble()) }
        val watch = controller(InMemoryGarminBleOptions()) { many }
        watch.searchWeatherPlace("Pa")
        assertEquals(many.take(5), (watch.state.value.garmin.placeSearch as PlaceSearchUi.Found).places)
    }
}
