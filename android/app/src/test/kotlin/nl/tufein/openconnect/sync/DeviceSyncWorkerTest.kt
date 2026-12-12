package nl.tufein.openconnect.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.sync.InMemorySyncTransport
import nl.tufein.openconnect.core.sync.PostResult
import nl.tufein.openconnect.core.sync.RelayEnvelope
import nl.tufein.openconnect.core.sync.RelaySlot
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.core.sync.SyncTransportFailure
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.homeserver.HomeServerSettings
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** M2 PR-C2: the device-sync worker and its periodic job, after the pattern of BackgroundSyncTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class DeviceSyncWorkerTest {
    private lateinit var app: OpenConnectApp

    private class FakeSettings(override var enabled: Boolean = false) : DeviceSyncSettings {
        override var workspaceId: String? = null
        override val canStoreKeys: Boolean = true
        override var signerSeedB64: String? = null
        override var x25519PrivateB64: String? = null
        override var workspaceKeyEpoch1B64: String? = null
    }

    private class FakeRelayTransport : RelayTransport {
        val envelopes = InMemorySyncTransport()
        var registerAttempts = 0
        var listAttempts = 0
        var failRegisterWith: SyncTransportException? = null

        override var lastFailure: SyncTransportException? = null
            private set

        override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> {
            listAttempts++
            return envelopes.listEnvelopes(after, limit)
        }

        override fun postEnvelope(bytes: ByteArray): PostResult = envelopes.postEnvelope(bytes)

        override fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt) {
            registerAttempts++
            failRegisterWith?.let {
                lastFailure = it
                throw it
            }
        }

        override fun putSlot(slot: ByteArray) = Unit

        override fun fetchSlots(epoch: UInt): List<RelaySlot> = emptyList()
    }

    @Before
    fun install() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("device-sync-worker-test.db")
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @After
    fun clearContainer() {
        app.containerOverride = null
    }

    private class FakeHomeServerSettings : HomeServerSettings {
        override val canStoreToken: Boolean = true
        override var address: String? = "https://my-own-server.example"
        override var token: String? = "a-phone-token"
        override var on: Boolean = false
        override var ledger: String? = null
        override var lastOkMs: Long = 0L
    }

    private fun containerWith(settings: FakeSettings, relay: FakeRelayTransport, job: BackgroundSync = BackgroundSync { }): AppContainer =
        AppContainer(
            SqliteRepository(app, name = "device-sync-worker-test.db"),
            SettingsStore(app),
            FakeUsb { error("no watch in this test") },
            FakeBle(),
            homeServerSettings = FakeHomeServerSettings(),
            deviceSyncJob = job,
            deviceSyncSettings = settings,
            deviceSyncTransport = { relay },
        ).also { app.containerOverride = it }

    private fun runWorker(attempt: Int = 0): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder<DeviceSyncWorker>(app as Context).setRunAttemptCount(attempt).build().startWork().get()
    }

    private fun infos(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerDeviceSync.NAME).get()

    @Test
    fun `with the switch off no job is planned by disable and the worker does nothing without network`() {
        val settings = FakeSettings(enabled = false)
        val relay = FakeRelayTransport()
        val container = containerWith(settings, relay)
        container.deviceSync.disable()
        assertTrue(infos().isEmpty(), "no unique work exists while off")

        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertEquals(0, relay.registerAttempts)
        assertEquals(0, relay.listAttempts)
    }

    @Test
    fun `turning it on schedules one periodic device-sync job, turning it off cancels it`() {
        val settings = FakeSettings(enabled = false)
        val relay = FakeRelayTransport()
        val container = containerWith(settings, relay, job = WorkManagerDeviceSync(app))

        container.deviceSync.enable()
        val first = infos().single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)
        assertTrue(first.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.MINUTES.toMillis(15), first.periodicityInfo!!.repeatIntervalMillis)

        container.deviceSync.enable() // again, for example at the next start of the app
        assertEquals(listOf(first.id), infos().map { it.id }, "the existing job is kept, not doubled or reset")

        container.deviceSync.disable()
        assertEquals(WorkInfo.State.CANCELLED, infos().single().state)
        assertEquals(false, settings.enabled)
    }

    @Test
    fun `a 404 relay maps to its outcome through the worker and asks for no retry`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        relay.failRegisterWith = SyncTransportException(SyncTransportFailure.NOT_FOUND, 404, "no token set on that server")
        // The container's init asks the (no-op) job seam for the saved switch; the worker reads the switch again.
        containerWith(settings, relay)

        assertEquals(DeviceSyncOutcome.RelayNotFound, app.container.deviceSync.syncInBackground().outcome)
        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertEquals(0, relay.listAttempts, "bootstrap stopped at the registration refusal")
    }
}
