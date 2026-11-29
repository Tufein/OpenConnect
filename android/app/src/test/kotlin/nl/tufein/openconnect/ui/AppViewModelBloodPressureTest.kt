package nl.tufein.openconnect.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.BpCategory
import nl.tufein.openconnect.core.BpProblem
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/** v1.41.0 (D5) through the real view model and database: typing, refusing and removing a blood pressure reading. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelBloodPressureTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private lateinit var repo: SqliteRepository

    private fun launch(): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        repo = SqliteRepository(app)
        app.containerOverride = AppContainer(repository = repo, settings = settings, usb = FakeUsb { error("no watch") }, ble = FakeBle())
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
    fun aTypedReadingIsStoredShownWithItsCategoryAndCanBeRemoved() {
        val vm = launch()
        await("the health tab") { vm.health.value.loaded }
        assertNull(vm.health.value.bloodPressureSummary)

        vm.saveBloodPressure(128, 82, 64)
        await("the reading on the card") { vm.health.value.bloodPressureSummary != null }
        val summary = assertNotNull(vm.health.value.bloodPressureSummary)
        assertEquals(128, summary.latest.systolic)
        assertEquals(64, summary.latest.pulse)
        assertEquals(BpCategory.RAISED, summary.latestCategory)
        assertNull(vm.health.value.bloodPressureProblem)
        val stored = repo.listBloodPressure(Instant.EPOCH, Instant.now()).single()
        assertEquals("hand", stored.source)
        assertEquals(0, stored.time.nano, "stored in whole seconds")

        vm.deleteBloodPressure(stored.time)
        await("the card to be empty again") { vm.health.value.bloodPressureSummary == null }
        assertEquals(emptyList(), repo.listBloodPressure(Instant.EPOCH, Instant.now()))
    }

    @Test
    fun aReadingThatCannotBeRightIsRefusedAndNothingIsStored() {
        val vm = launch()
        await("the health tab") { vm.health.value.loaded }
        vm.saveBloodPressure(82, 128, null)
        await("the refusal") { vm.health.value.bloodPressureProblem == BpProblem.SYSTOLIC_NOT_ABOVE_DIASTOLIC }
        vm.saveBloodPressure(1280, 82, null)
        await("the second refusal") { vm.health.value.bloodPressureProblem == BpProblem.OUT_OF_RANGE }
        assertEquals(emptyList(), repo.listBloodPressure(Instant.EPOCH, Instant.now()))

        vm.saveBloodPressure(118, 76, null)
        await("a good reading clears the refusal") { vm.health.value.bloodPressureSummary != null && vm.health.value.bloodPressureProblem == null }
    }
}
