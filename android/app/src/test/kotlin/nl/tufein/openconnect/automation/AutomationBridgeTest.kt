package nl.tufein.openconnect.automation

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.AutomationSummary
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.ui.AppViewModel
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** v1.30.0 (K3): the broadcast for Tasker and Home Assistant, the switch, and that it only goes out on a change. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AutomationBridgeTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    @Test
    fun theSenderBroadcastsTheActionWithTypedExtras() {
        shadowOf(app).clearBroadcastIntents()
        AndroidAutomationSender(app).send(linkedMapOf("version" to 1, "week_km" to 21.46, "advice" to "easy"))
        val intent = shadowOf(app).broadcastIntents.single { it.action == AutomationSummary.ACTION }
        assertEquals(1, intent.getIntExtra("version", -1))
        assertEquals(21.46, intent.getDoubleExtra("week_km", -1.0))
        assertEquals("easy", intent.getStringExtra("advice"))
        assertEquals(null, intent.component, "a broadcast to whoever listens, not to one app")
    }

    @Test
    fun offSendsNothingAndOnSendsOnlyAChange() {
        val sent = mutableListOf<Map<String, Any>>()
        var on = false
        val bridge = AutomationBridge({ sent += it }) { on }
        assertFalse(bridge.publish(mapOf("steps" to 1)))
        on = true
        assertTrue(bridge.publish(mapOf("steps" to 1)))
        assertFalse(bridge.publish(mapOf("steps" to 1)), "unchanged")
        assertTrue(bridge.publish(mapOf("steps" to 2)))
        bridge.reset()
        assertTrue(bridge.publish(mapOf("steps" to 2)), "after a reset the same summary goes out again")
        on = false
        assertFalse(bridge.publish(mapOf("steps" to 3)))
        on = true
        assertTrue(bridge.publish(mapOf("steps" to 2)), "switching off forgets what was sent")
        assertEquals(listOf(1, 2, 2, 2), sent.map { it["steps"] })
    }

    @Test
    fun theViewModelSendsNothingUntilSwitchedOnAndThenTheStoredNumbers() {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        val repo = SqliteRepository(app)
        repo.upsertDaily(DailySummary(LocalDate.now(), steps = 4321, restingHr = 55))
        val sent = java.util.Collections.synchronizedList(mutableListOf<Map<String, Any>>())
        app.containerOverride = AppContainer(
            repository = repo, settings = settings, usb = FakeUsb { error("no watch") }, ble = FakeBle(),
            automationSender = { sent += it },
        )
        val vm = AppViewModel(app)
        await("home") { vm.home.value.loaded }
        assertFalse(settings.shareWithAutomation, "off unless switched on")
        assertTrue(sent.isEmpty())

        vm.setShareWithAutomation(true)
        await("the summary") { sent.isNotEmpty() }
        assertEquals(4321, sent.last()["steps"])
        assertEquals(55, sent.last()["resting_hr"])
        assertTrue(settings.shareWithAutomation)

        vm.setShareWithAutomation(false)
        await("the switch") { !vm.automation.value }
        val count = sent.size
        repo.upsertDaily(DailySummary(LocalDate.now(), steps = 9999))
        vm.refreshAll()
        await("home again") { vm.home.value.overview?.today?.steps == 9999 }
        assertEquals(count, sent.size, "nothing after switching off")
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
}
