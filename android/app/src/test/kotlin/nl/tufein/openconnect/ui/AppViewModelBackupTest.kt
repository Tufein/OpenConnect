package nl.tufein.openconnect.ui

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.BackupCrypto
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * v1.25.0 (H4) through the real view model and database: a protected backup is a file with no readable content, a
 * restore of it waits for the password and touches nothing until it is right, and the password is not kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class AppViewModelBackupTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val files = mutableListOf<File>()
    private val password = "a long enough secret"

    @After
    fun cleanUp() = files.forEach { it.delete() }

    private fun file(name: String) = File(app.cacheDir, name).also { it.delete(); files += it }

    private fun launch(): AppViewModel {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        app.containerOverride = AppContainer(
            repository = SqliteRepository(app),
            settings = settings,
            usb = FakeUsb { error("no watch in this test") },
            ble = FakeBle(),
        )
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

    private fun activities() = app.container.repository.countActivities()

    private fun addRun() = app.container.repository.upsertActivity(
        Activity(id = "run-1", name = "Morning run", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-20T08:00:00Z"), durationS = 1800.0, distanceM = 5000.0),
    )

    @Test
    fun aProtectedBackupHasNoReadableContentAndIsRestoredOnlyWithItsPassword() {
        val vm = launch()
        addRun()
        val target = file("protected-test.ocbak")
        vm.holdBackupPassword(password)
        vm.backupProtected(Uri.fromFile(target))
        await("the protected file") { target.exists() && target.length() > 0 }
        val bytes = target.readBytes()
        assertTrue(BackupCrypto.isEncrypted(bytes), "it is an envelope")
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Morning run"))

        vm.clearAll()
        await("the data to be gone") { activities() == 0 }
        vm.restore(Uri.fromFile(target))
        await("the question") { vm.restoreAsk.value.open }
        assertEquals(0, activities(), "nothing is restored before the password")

        vm.restoreWithPassword("not the password at all")
        await("the refusal") { vm.restoreAsk.value.wrong }
        assertTrue(vm.restoreAsk.value.open, "the question stays open for another try")
        assertEquals(0, activities(), "a wrong password changes nothing")

        vm.restoreWithPassword(password)
        await("the data to be back") { activities() == 1 && !vm.restoreAsk.value.open }
        assertFalse(vm.restoreAsk.value.wrong)
    }

    @Test
    fun cancellingTheQuestionLeavesEverythingAsItWas() {
        val vm = launch()
        addRun()
        val target = file("protected-cancel.ocbak")
        vm.holdBackupPassword(password)
        vm.backupProtected(Uri.fromFile(target))
        await("the protected file") { target.exists() && target.length() > 0 }
        vm.clearAll()
        await("the data to be gone") { activities() == 0 }

        vm.restore(Uri.fromFile(target))
        await("the question") { vm.restoreAsk.value.open }
        vm.cancelRestore()
        assertFalse(vm.restoreAsk.value.open)
        vm.restoreWithPassword(password) // nothing waits any more
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, activities())
    }

    @Test
    fun theHeldPasswordIsUsedOnceAndThenForgotten() {
        val vm = launch()
        addRun()
        val first = file("protected-once-1.ocbak")
        val second = file("protected-once-2.ocbak")
        vm.holdBackupPassword(password)
        vm.backupProtected(Uri.fromFile(first))
        await("the first file") { first.exists() && first.length() > 0 }
        vm.backupProtected(Uri.fromFile(second))
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(second.exists(), "no password is held any more, so nothing is written")
    }

    @Test
    fun aClosedPickerForgetsThePassword() {
        val vm = launch()
        addRun()
        val target = file("protected-closed.ocbak")
        vm.holdBackupPassword(password)
        vm.forgetBackupPassword()
        vm.backupProtected(Uri.fromFile(target))
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(target.exists())
    }

    @Test
    fun anOrdinaryBackupStillRestoresWithoutAQuestion() {
        val vm = launch()
        addRun()
        val target = file("ordinary-test.ocbak")
        vm.backup(Uri.fromFile(target))
        await("the file") { target.exists() && target.length() > 0 }
        assertFalse(BackupCrypto.isEncrypted(target.readBytes()))
        vm.clearAll()
        await("the data to be gone") { activities() == 0 }
        vm.restore(Uri.fromFile(target))
        await("the data to be back") { activities() == 1 }
        assertFalse(vm.restoreAsk.value.open)
    }
}
