package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.RaceDistance
import nl.tufein.openconnect.core.RaceGoal
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/** v1.37.0 (C9) through the real view model: the race week, the result, and the taper the plan keeps free. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelRaceDayTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val today = LocalDate.now(ZoneOffset.UTC)
    private val firstMonday = TrainingPlans.mondayOf(today).minusWeeks(1)

    private fun launch(goal: RaceGoal?, plan: Boolean = false, vararg runs: Activity): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        if (plan) settings.trainingPlan = PlanConfig(PlanGoal.FIVE_K, runsPerWeek = 3, weeks = 12, start = firstMonday.toString(), baselineKm = 15.0).encode()
        settings.raceGoal = goal?.encode().orEmpty()
        val repo = SqliteRepository(app)
        runs.forEach(repo::upsertActivity)
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = FakeUsb { error("no watch in this test") }, ble = FakeBle())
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

    @Test
    fun threeDaysBeforeTheRaceThePlanTabHasTheRaceWeekWithItsPaceBand() {
        val vm = launch(RaceGoal(today.plusDays(3), RaceDistance.K10, 50 * 60))
        await("the plan") { vm.plan.value.loaded }
        val week = assertNotNull(vm.plan.value.raceWeek)
        assertEquals(3, week.daysToGo)
        assertEquals(10, week.band.size)
        assertNull(vm.plan.value.raceResult)

        vm.raceAction(RaceAction.ShiftDate(1))
        await("the race week to go when the race moves a week out") { vm.plan.value.raceWeek == null }
    }

    @Test
    fun theDayAfterTheRaceTheRunOnRaceDayIsComparedWithTheTarget() {
        val raceDay = today.minusDays(1)
        val race = Activity(
            id = "watch:race", source = "watch", name = "10K", sport = Sport.RUNNING,
            startTime = raceDay.atTime(9, 0).toInstant(ZoneOffset.UTC), durationS = 49 * 60 + 30.0, distanceM = 10_080.0,
        )
        val vm = launch(RaceGoal(raceDay, RaceDistance.K10, 50 * 60), plan = false, race)
        await("the result") { vm.plan.value.raceResult != null }
        val result = assertNotNull(vm.plan.value.raceResult)
        assertEquals("watch:race", result.run?.id)
        assertEquals(-30, result.diffSeconds)
        assertNull(vm.plan.value.raceWeek)
    }

    @Test
    fun catchingUpSkipsTheTaperOfTheRaceGoalAndComesBackWhenTheGoalGoes() {
        // Week 1 of the plan was missed; without a race goal the missed tempo work would move to week 6.
        val raceOnSundayOfWeek6 = firstMonday.plusWeeks(5).plusDays(6)
        val vm = launch(RaceGoal(raceOnSundayOfWeek6, RaceDistance.K10, 50 * 60), plan = true)
        await("the proposal") { vm.plan.value.loaded && vm.plan.value.proposal != null }
        assertEquals(10, vm.plan.value.proposal?.target?.number, "week 6 is the taper and week 7 the week after the race")

        vm.raceAction(RaceAction.Clear)
        await("the proposal without a race goal") { vm.plan.value.proposal?.target?.number == 6 }
    }
}
