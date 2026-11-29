package nl.tufein.openconnect.ui

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.watch.ble.GarminFileType
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeGarminBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.UploadReport
import nl.tufein.openconnect.watch.WatchUpload
import nl.tufein.openconnect.watch.WatchUploadException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * v1.54.0 (B15) through the real view model: a picked GPX route or a recorded run goes to the remembered Garmin watch over
 * Bluetooth as a course file, the percentage shows while it goes, and every way it can end is a sentence for the person.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelBluetoothSendTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)
    private val heard = CopyOnWriteArrayList<String>()

    private fun launch(garmin: FakeGarminBle, remembered: GarminBleWatch? = fenix, vararg activities: Activity): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        remembered?.let { settings.garminWatch.save(it) }
        val repo = SqliteRepository(app)
        activities.forEach(repo::upsertActivity)
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = FakeUsb { error("no USB") }, ble = FakeBle(), garminBle = garmin)
        val vm = AppViewModel(app)
        CoroutineScope(Dispatchers.Default).launch { vm.messages.collect { heard += it } }
        return vm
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

    private fun gpx(points: Int) = buildString {
        append("<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"test\"><trk><trkseg>")
        repeat(points) { append("<trkpt lat=\"${52.0 + it * 0.001}\" lon=\"5.0\"><ele>4</ele></trkpt>") }
        append("</trkseg></trk></gpx>")
    }

    /** Picks a GPX route into the plan and returns the view model once the route is in. */
    private fun withRoute(garmin: FakeGarminBle, remembered: GarminBleWatch? = fenix): AppViewModel {
        val vm = launch(garmin, remembered)
        await("the plan") { vm.plan.value.loaded }
        val file = File(app.cacheDir, "Rondje Bos.gpx").also { it.writeText(gpx(11)) }
        try {
            vm.loadRoute(Uri.fromFile(file))
            await("the route") { vm.plan.value.route != null }
        } finally {
            file.delete()
        }
        return vm
    }

    @Test
    fun aPickedRouteGoesToTheRememberedWatchAsACourseFileWithProgress() {
        val received = CopyOnWriteArrayList<WatchUpload>()
        val sawPercent = CopyOnWriteArrayList<Int?>()
        lateinit var vm: AppViewModel
        val garmin = FakeGarminBle(upload = { _, files, progress ->
            received += files
            sawPercent += vm.plan.value.routeSending // the percentage is already 0 when the link is asked
            progress(50)
            sawPercent += vm.plan.value.routeSending
            progress(100)
            UploadReport(files.map { it.name }, emptyList())
        })
        vm = withRoute(garmin)

        vm.sendRouteOverBluetooth()
        await("the course to be sent") { received.isNotEmpty() }
        await("the sentence") { heard.isNotEmpty() }

        val file = received.single()
        assertEquals(GarminFileType.COURSES, file.type, "a route is a course, not a workout")
        assertEquals("OC_ROUTE_Rondje_Bos.fit", file.name)
        assertEquals(".FIT", String(file.bytes, 8, 4, Charsets.US_ASCII), "it is a FIT file")
        assertEquals(listOf(fenix), garmin.uploadOpened.toList(), "the remembered watch is the one that gets it")
        assertEquals(heard.last(), vm.text(R.string.course_sent, "Rondje Bos"))
        await("the percentage to go away") { vm.plan.value.routeSending == null }
        assertEquals(0, sawPercent.first(), "the buttons can show 0% as soon as the send starts")
    }

    @Test
    fun aWatchThatAlreadyHasTheCourseSaysSo() {
        val garmin = FakeGarminBle(upload = { _, files, _ -> UploadReport(emptyList(), files.map { it.name }) })
        val vm = withRoute(garmin)
        vm.sendRouteOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.course_already), heard.last())
    }

    @Test
    fun withoutARememberedWatchThePersonIsToldToConnectOneFirst() {
        val garmin = FakeGarminBle(upload = { _, _, _ -> error("must not be called") })
        val vm = withRoute(garmin, remembered = null)
        vm.sendRouteOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.bt_send_no_watch), heard.last())
        assertTrue(garmin.uploadOpened.isEmpty())
        assertNull(vm.plan.value.routeSending)
    }

    /** The watch says no for [why]: the person reads [sentence], and the buttons are free again. One reason per test: the app keeps one container per test. */
    private fun theWatchSaysNo(why: WatchUploadException.Why, sentence: Int) {
        val garmin = FakeGarminBle(upload = { _, _, _ -> throw WatchUploadException(why, UploadReport.NOTHING, "no") })
        val vm = withRoute(garmin)
        vm.sendRouteOverBluetooth()
        await("the sentence for $why") { heard.isNotEmpty() }
        assertEquals(vm.text(sentence), heard.last(), "for $why")
        await("the percentage to go away") { vm.plan.value.routeSending == null }
    }

    @Test
    fun noRoomOnTheWatchIsItsOwnSentence() = theWatchSaysNo(WatchUploadException.Why.NO_SPACE, R.string.bt_send_no_space)

    @Test
    fun aWatchThatDoesNotTakeTheFileIsItsOwnSentence() = theWatchSaysNo(WatchUploadException.Why.NOT_SUPPORTED, R.string.bt_send_not_supported)

    @Test
    fun aBusyWatchIsItsOwnSentence() = theWatchSaysNo(WatchUploadException.Why.NOT_READY, R.string.bt_send_not_ready)

    @Test
    fun aRefusalIsItsOwnSentence() = theWatchSaysNo(WatchUploadException.Why.REFUSED, R.string.bt_send_refused)

    @Test
    fun aLinkThatBreaksOnTheWayIsItsOwnSentence() = theWatchSaysNo(WatchUploadException.Why.LOST, R.string.bt_send_lost)

    @Test
    fun theFiveSentencesReadDifferently() {
        val ids = listOf(R.string.bt_send_no_space, R.string.bt_send_not_supported, R.string.bt_send_not_ready, R.string.bt_send_refused, R.string.bt_send_lost, R.string.bt_send_cannot, R.string.bt_send_busy, R.string.bt_send_no_watch)
        val sentences = ids.map { app.getString(it) }
        assertEquals(sentences.size, sentences.toSet().size, "each way it can end reads differently")
    }

    @Test
    fun aLinkThatCannotBeMadeSaysSo() {
        val garmin = FakeGarminBle() // no upload hook: the link cannot be made
        val vm = withRoute(garmin)
        vm.sendRouteOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.bt_send_cannot), heard.last())
        assertNull(vm.plan.value.routeSending, "a failed send must not leave the buttons waiting")
    }

    @Test
    fun aRecordedRunGoesOverBluetoothAndOneWithoutGpsDoesNot() {
        val start = Instant.parse("2026-11-28T08:00:00Z")
        val track = (0 until 6).map { TrackPoint(time = start.plusSeconds(it * 30L), lat = 52.0 + it * 0.001, lon = 5.0) }
        val run = Activity("watch:run", "watch", name = "Zondagloop", sport = Sport.RUNNING, startTime = start, durationS = 150.0, distanceM = 550.0, track = track)
        val treadmill = Activity("watch:tm", "watch", name = "Loopband", sport = Sport.RUNNING, startTime = start.plusSeconds(3600), durationS = 600.0, distanceM = 2000.0)
        val received = CopyOnWriteArrayList<WatchUpload>()
        val garmin = FakeGarminBle(upload = { _, files, _ ->
            received += files
            UploadReport(files.map { it.name }, emptyList())
        })
        val vm = launch(garmin, fenix, run, treadmill)
        await("the plan") { vm.plan.value.loaded }

        vm.sendActivityRouteOverBluetooth("watch:tm")
        await("the sentence about no GPS") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.course_no_track), heard.last())
        assertTrue(received.isEmpty(), "no GPS, no course")

        vm.sendActivityRouteOverBluetooth("watch:run")
        await("the run as a course") { received.isNotEmpty() }
        assertEquals("OC_ROUTE_Zondagloop.fit", received.single().name)
        assertEquals(GarminFileType.COURSES, received.single().type)
    }
}
