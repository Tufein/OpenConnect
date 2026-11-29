package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.OwnWorkout
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.core.fitFile
import nl.tufein.openconnect.core.Workouts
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * v1.55.0 (B16) through the real view model: the planned runs of the next seven days and the work-outs made in the app go to the
 * remembered Garmin watch over Bluetooth as workout files, with a percentage while they go and a sentence for every ending.
 * One scenario per test: the app keeps one container per test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelWorkoutsBluetoothTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)
    private val heard = CopyOnWriteArrayList<String>()
    private val today = LocalDate.now(ZoneOffset.UTC)
    private val config = PlanConfig(
        goal = PlanGoal.FIVE_K, runsPerWeek = 3, weeks = 12,
        start = TrainingPlans.mondayOf(today).minusWeeks(1).toString(), baselineKm = 15.0,
    )

    private fun launch(garmin: FakeGarminBle, remembered: GarminBleWatch? = fenix, withPlan: Boolean = true): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        remembered?.let { settings.garminWatch.save(it) }
        if (withPlan) settings.trainingPlan = config.encode()
        app.containerOverride = AppContainer(
            repository = SqliteRepository(app), settings = settings, usb = FakeUsb { error("no USB") }, ble = FakeBle(), garminBle = garmin,
        )
        val vm = AppViewModel(app)
        CoroutineScope(Dispatchers.Default).launch { vm.messages.collect { heard += it } }
        await("the plan") { vm.plan.value.loaded }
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

    private val plannedNames get() = Workouts.upcoming(TrainingPlans.build(config), today).map { Workouts.fileName(it) }

    @Test
    fun theNextSevenDaysGoToTheRememberedWatchAsWorkoutFilesWithProgress() {
        val received = CopyOnWriteArrayList<WatchUpload>()
        val sawPercent = CopyOnWriteArrayList<Int?>()
        lateinit var vm: AppViewModel
        val garmin = FakeGarminBle(upload = { _, files, progress ->
            received += files
            sawPercent += vm.plan.value.workoutsSending
            progress(60)
            progress(100)
            UploadReport(files.map { it.name }, emptyList())
        })
        vm = launch(garmin)
        assertTrue(plannedNames.isNotEmpty(), "the test plan has runs in the next seven days")

        vm.sendPlanOverBluetooth()
        await("the workouts to be sent") { received.isNotEmpty() }
        await("the sentence") { heard.isNotEmpty() }

        assertEquals(plannedNames.toSet(), received.map { it.name }.toSet(), "the same files the USB button sends")
        assertTrue(received.all { it.type == GarminFileType.WORKOUTS }, "a training is a workout file, not a course")
        for (file in received) assertEquals(".FIT", String(file.bytes, 8, 4, Charsets.US_ASCII), file.name)
        assertEquals(listOf(fenix), garmin.uploadOpened.toList(), "one connection for the whole batch, to the remembered watch")
        assertEquals(vm.text(R.string.workouts_done, plannedNames.size, 0), heard.last())
        assertEquals(0, sawPercent.first(), "the card can show 0% as soon as the send starts")
        await("the percentage to go away") { vm.plan.value.workoutsSending == null }
    }

    @Test
    fun aWorkoutMadeInTheAppGoesAlongWithThePlan() {
        val received = CopyOnWriteArrayList<WatchUpload>()
        val garmin = FakeGarminBle(upload = { _, files, _ ->
            received += files
            UploadReport(files.map { it.name }, emptyList())
        })
        val vm = launch(garmin)
        val own = OwnWorkout("w1", "Mijn heuvels")
        vm.saveOwnWorkout(own)
        await("the workout to be saved") { vm.plan.value.ownWorkouts.any { it.id == "w1" } }

        vm.sendPlanOverBluetooth()
        await("the files to be sent") { received.isNotEmpty() }

        assertEquals(plannedNames.size + 1, received.size, "the planned runs and the one made in the app")
        assertTrue(own.fitFile(Instant.now()).name in received.map { it.name }, "its file is among them")
    }

    @Test
    fun aWatchThatHasThemAlreadySaysSo() {
        val garmin = FakeGarminBle(upload = { _, files, _ -> UploadReport(emptyList(), files.map { it.name }) })
        val vm = launch(garmin)
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.workouts_done, 0, plannedNames.size), heard.last())
    }

    @Test
    fun withoutAPlanOrWorkoutsNothingIsSentAndThePersonIsTold() {
        val garmin = FakeGarminBle(upload = { _, _, _ -> error("must not be called") })
        val vm = launch(garmin, withPlan = false)
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.workouts_none), heard.last())
        assertTrue(garmin.uploadOpened.isEmpty())
        assertNull(vm.plan.value.workoutsSending)
    }

    @Test
    fun withoutARememberedWatchThePersonIsToldToConnectOneFirst() {
        val garmin = FakeGarminBle(upload = { _, _, _ -> error("must not be called") })
        val vm = launch(garmin, remembered = null)
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.bt_send_no_watch), heard.last())
        assertTrue(garmin.uploadOpened.isEmpty())
    }

    @Test
    fun aBatchThatStopsHalfWaySaysWhyAndHowManyArrived() {
        val garmin = FakeGarminBle(upload = { _, _, _ ->
            throw WatchUploadException(WatchUploadException.Why.NO_SPACE, UploadReport(listOf("a", "b"), listOf("c")), "no room")
        })
        val vm = launch(garmin)
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals("${vm.text(R.string.bt_send_no_space)} ${vm.text(R.string.bt_send_partial, 3)}", heard.last(), "the reason, then how many got there first")
        await("the percentage to go away") { vm.plan.value.workoutsSending == null }
    }

    @Test
    fun aRefusalBeforeAnythingArrivedHasNoCountAfterIt() {
        val garmin = FakeGarminBle(upload = { _, _, _ -> throw WatchUploadException(WatchUploadException.Why.NOT_SUPPORTED, UploadReport.NOTHING, "no") })
        val vm = launch(garmin)
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.bt_send_not_supported), heard.last())
    }

    @Test
    fun aLinkThatCannotBeMadeSaysSoAndFreesTheButtons() {
        val vm = launch(FakeGarminBle()) // no upload hook: the link cannot be made
        vm.sendPlanOverBluetooth()
        await("the sentence") { heard.isNotEmpty() }
        assertEquals(vm.text(R.string.bt_send_cannot), heard.last())
        assertNull(vm.plan.value.workoutsSending)
    }
}
