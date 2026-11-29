package nl.tufein.openconnect.ui

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.watch.InMemoryWatchSource
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.OpenedWatch
import nl.tufein.openconnect.watch.WatchInfo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** v1.39.0 (B8) through the real view model: a GPX route or a recorded run goes to the watch as a course. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelRouteTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val watch = InMemoryWatchSource("fenix 8", emptyMap())

    private fun launch(vararg activities: Activity): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        val repo = SqliteRepository(app)
        activities.forEach(repo::upsertActivity)
        val usb = FakeUsb(listOf(WatchInfo("usb-1", "fenix 8"))) { OpenedWatch(watch) { } }
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = usb, ble = FakeBle())
        return AppViewModel(app)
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

    @Test
    fun aPickedGpxRouteGoesToTheWatchOnceAndCanBeSavedAsAFitFile() {
        val vm = launch()
        await("the plan") { vm.plan.value.loaded }
        val file = File(app.cacheDir, "Rondje Bos.gpx").also { it.writeText(gpx(11)) }
        val saved = File(app.cacheDir, "route-out.fit")
        try {
            vm.loadRoute(Uri.fromFile(file))
            await("the route") { vm.plan.value.route != null }
            val route = assertNotNull(vm.plan.value.route)
            assertEquals("Rondje Bos", route.name, "the file name without .gpx, as the GPX has no name")
            assertEquals(11, route.points.size)
            assertEquals(Sport.RUNNING, route.sport)

            vm.setRouteSport(Sport.CYCLING)
            assertEquals(Sport.CYCLING, vm.plan.value.route?.sport)
            assertEquals("OC_ROUTE_Rondje_Bos.fit", vm.routeFileName())

            vm.sendRouteToWatch()
            await("the course on the watch") { "OC_ROUTE_Rondje_Bos.fit" in watch.workouts }
            val bytes = watch.workouts.getValue("OC_ROUTE_Rondje_Bos.fit")
            assertEquals(".FIT", String(bytes, 8, 4, Charsets.US_ASCII))
            vm.sendRouteToWatch() // the second time it is already there: still one file
            Thread.sleep(200)
            assertEquals(1, watch.workouts.size)

            vm.saveRoute(Uri.fromFile(saved))
            await("the saved file") { saved.length() > 0 }
            assertEquals(".FIT", String(saved.readBytes(), 8, 4, Charsets.US_ASCII))

            vm.loadPlan() // a reload of the Plan tab keeps the route
            Thread.sleep(200)
            await("the plan again") { vm.plan.value.loaded }
            assertNotNull(vm.plan.value.route)
            vm.clearRoute()
            assertNull(vm.plan.value.route)
        } finally {
            file.delete()
            saved.delete()
        }
    }

    @Test
    fun aFileThatIsNoRouteLeavesNothingPicked() {
        val vm = launch()
        await("the plan") { vm.plan.value.loaded }
        val file = File(app.cacheDir, "notes.gpx").also { it.writeText("<gpx><trk><trkseg><trkpt lat=\"52\" lon=\"5\"/></trkseg></trk></gpx>") }
        try {
            vm.loadRoute(Uri.fromFile(file))
            Thread.sleep(300)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(vm.plan.value.route, "one point is not a route")
        } finally {
            file.delete()
        }
    }

    @Test
    fun aRecordedRunGoesToTheWatchAsACourseAndOneWithoutGpsDoesNot() {
        val start = Instant.parse("2026-11-28T08:00:00Z")
        val track = (0 until 6).map { TrackPoint(time = start.plusSeconds(it * 30L), lat = 52.0 + it * 0.001, lon = 5.0) }
        val run = Activity("watch:run", "watch", name = "Zondagloop", sport = Sport.RUNNING, startTime = start, durationS = 150.0, distanceM = 550.0, track = track)
        val treadmill = Activity("watch:tm", "watch", name = "Loopband", sport = Sport.RUNNING, startTime = start.plusSeconds(3600), durationS = 600.0, distanceM = 2000.0)
        val vm = launch(run, treadmill)
        await("the plan") { vm.plan.value.loaded }

        vm.sendActivityRouteToWatch("watch:tm")
        Thread.sleep(300)
        assertTrue(watch.workouts.isEmpty(), "no GPS, no course")

        vm.sendActivityRouteToWatch("watch:run")
        await("the run as a course") { "OC_ROUTE_Zondagloop.fit" in watch.workouts }
    }
}
