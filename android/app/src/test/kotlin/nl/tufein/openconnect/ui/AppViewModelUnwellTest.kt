package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.AdviceLevel
import nl.tufein.openconnect.core.AdviceLimit
import nl.tufein.openconnect.core.JournalTag
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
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

/** v1.26.0 (D4) through the real view model: marking days ill or injured changes the plan's verdict and today's advice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelUnwellTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val today = LocalDate.now(ZoneOffset.UTC)
    private val firstMonday = TrainingPlans.mondayOf(today).minusWeeks(1)

    private fun launch(): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        settings.trainingPlan = PlanConfig(PlanGoal.FIVE_K, runsPerWeek = 3, weeks = 12, start = firstMonday.toString(), baselineKm = 15.0).encode()
        app.containerOverride = AppContainer(repository = SqliteRepository(app), settings = settings, usb = FakeUsb { error("no watch in this test") }, ble = FakeBle())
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
    fun markingTodayIllMakesTheAdviceRestAndUnmarkingTakesItBack() {
        val vm = launch()
        await("the home screen") { vm.home.value.loaded }
        vm.toggleJournal(today, JournalTag.ILL)
        await("the rest advice") { vm.home.value.advice?.limitedBy == AdviceLimit.ILLNESS }
        assertEquals(AdviceLevel.REST, vm.home.value.advice?.level)
        vm.toggleJournal(today, JournalTag.ILL)
        await("the advice to go back") { vm.home.value.advice?.limitedBy != AdviceLimit.ILLNESS }
    }

    @Test
    fun threeUnwellDaysExcuseTheMissedWeekAndTheProposalGoes() {
        val vm = launch()
        await("the plan") { vm.plan.value.loaded && vm.plan.value.proposal != null }
        assertEquals(1, vm.plan.value.assessment.behind.size, "week 1 was missed")
        vm.toggleJournal(firstMonday, JournalTag.ILL)
        vm.toggleJournal(firstMonday.plusDays(1), JournalTag.INJURED)
        await("two days are not enough yet") { vm.plan.value.assessment.behind.size == 1 }
        vm.toggleJournal(firstMonday.plusDays(2), JournalTag.ILL)
        await("the week to be excused") { vm.plan.value.assessment.excused.size == 1 && vm.plan.value.assessment.behind.isEmpty() }
        assertNull(vm.plan.value.proposal, "no proposal for a week you were ill")
        assertEquals(3, vm.plan.value.assessment.excused.single().days)

        vm.toggleJournal(firstMonday.plusDays(2), JournalTag.ILL)
        await("the week to count again") { vm.plan.value.assessment.behind.size == 1 && vm.plan.value.assessment.excused.isEmpty() }
        assertNotNull(vm.plan.value.proposal)
    }
}
