package nl.tufein.openconnect.watch

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.data.SettingsStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.42.0 (B4) on Android: the switch is off by default and remembered, and the reader gives only what the watch gets
 * (and nothing without the permission). No Compose rule here: [nl.tufein.openconnect.WatchCalendarSwitchScreenTest] has the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class CalendarToWatchTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val zone = ZoneId.of("Europe/Brussels")

    /** A calendar with three occurrences: a meeting, an all-day holiday and a declined one the query leaves out. */
    class FakeCalendar : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            lastUri = uri
            lastSelection = selection
            lastProjection = projection?.toList()
            val c = MatrixCursor(projection)
            // title, place, begin, end, all day
            c.addRow(arrayOf<Any?>("Dentist", "Main St 1", Instant.parse("2026-11-29T14:00:00Z").toEpochMilli(), Instant.parse("2026-11-29T14:30:00Z").toEpochMilli(), 0))
            // all day on 30 November, stored from midnight UTC as Android does
            c.addRow(arrayOf<Any?>("Holiday", null, Instant.parse("2026-11-30T00:00:00Z").toEpochMilli(), Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(), 1))
            // three days away: outside the asked range
            c.addRow(arrayOf<Any?>("Later", "", Instant.parse("2026-12-02T08:00:00Z").toEpochMilli(), Instant.parse("2026-12-02T09:00:00Z").toEpochMilli(), 0))
            c.addRow(arrayOf<Any?>(" ", null, Instant.parse("2026-11-29T16:00:00Z").toEpochMilli(), Instant.parse("2026-11-29T17:00:00Z").toEpochMilli(), 0))
            return c
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

        companion object {
            var lastUri: Uri? = null
            var lastSelection: String? = null
            var lastProjection: List<String>? = null
        }
    }

    @Test
    fun theSwitchIsOffByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_calendar").commit()
        val settings = SettingsStore(app)
        assertFalse(settings.garminBle.calendar, "off until the person switches it on")
        settings.garminBle.calendar = true
        assertTrue(SettingsStore(app).garminBle.calendar)
        settings.garminBle.calendar = false

        val options = InMemoryGarminBleOptions()
        val watch = WatchController(
            repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
            scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { zone },
            garminOptions = options,
        )
        assertFalse(watch.state.value.garmin.calendar)
        watch.setGarminCalendar(true)
        assertTrue(options.calendar)
        assertTrue(watch.state.value.garmin.calendar)
    }

    @Test
    fun theReaderGivesOnlyTitlePlaceAndTimesAndNothingWithoutPermission() {
        Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)
        val from = Instant.parse("2026-11-28T23:00:00Z")
        val to = Instant.parse("2026-11-30T23:00:00Z")

        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        assertEquals(emptyList(), AndroidCalendarReader.read(app, from, to, zone))

        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        val items = AndroidCalendarReader.read(app, from, to, zone)
        assertEquals(listOf("Dentist", "Holiday", "(no title)"), items.map { it.title })
        assertEquals("Main St 1", items[0].location)
        // the holiday moves to the local day: 30 November 00:00 in Brussels
        assertEquals(Instant.parse("2026-11-29T23:00:00Z"), items[1].start)
        assertEquals(Instant.parse("2026-11-30T23:00:00Z"), items[1].end)
        assertTrue(items[1].allDay)
        assertEquals(null, items[1].location)

        // only five columns are read, declined ones and hidden calendars are left out
        assertEquals(
            listOf(
                CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
            ),
            FakeCalendar.lastProjection,
        )
        val selection = FakeCalendar.lastSelection.orEmpty()
        assertTrue(
            "visible = 1" in selection &&
                "selfAttendeeStatus IS NULL" in selection &&
                "selfAttendeeStatus != 2" in selection,
            selection,
        )
        assertTrue(FakeCalendar.lastUri.toString().startsWith(CalendarContract.Instances.CONTENT_URI.toString()))
    }
}
