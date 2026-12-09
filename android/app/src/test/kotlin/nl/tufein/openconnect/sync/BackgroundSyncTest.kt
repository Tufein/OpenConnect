package nl.tufein.openconnect.sync

import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.garmin.FakeGarminHttp
import nl.tufein.openconnect.garmin.FakeGarminSettings
import nl.tufein.openconnect.watch.BleBackgroundOutcome
import nl.tufein.openconnect.watch.CompanionAssociation
import nl.tufein.openconnect.watch.FakeCompanionSync
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeGarminBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.InMemoryGarminBleOptions
import nl.tufein.openconnect.watch.NoCompanionSyncTrigger
import nl.tufein.openconnect.watch.OpenedWatch
import nl.tufein.openconnect.watch.SyncStatus
import nl.tufein.openconnect.watch.WatchLinkException
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Android side of syncing in the background: the job that is scheduled and the worker it runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class BackgroundSyncTest {
    private val now = Instant.parse("2026-11-12T10:00:00Z")
    private val http = FakeGarminHttp().also { it.answerLikeGarmin(now) }
    private val settings = FakeGarminSettings(key = "GCDC_0123456789abcdef.fedcba9876543210.AbCdEf/12+34==", autoSync = true)
    private val wanted = ArrayList<Boolean>()
    private lateinit var app: OpenConnectApp

    /** The watch the background job remembers; its address is all the worker needs to connect. */
    private val remembered = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)

    @Before
    fun install() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("openconnect.db")
        SettingsStore(app).garminWatch.save(null)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    private fun containerWith(h: nl.tufein.openconnect.core.garmin.GarminHttp = http) {
        app.containerOverride = AppContainer(
            SqliteRepository(app),
            SettingsStore(app),
            FakeUsb { OpenedWatch(nl.tufein.openconnect.core.watch.InMemoryWatchSource("W", emptyMap())) { } },
            FakeBle(),
            garminHttp = h,
            garminSettings = settings,
            garminNow = { now },
            backgroundSync = { wanted.add(it) },
        )
    }

    private fun work(attempt: Int = 0): ListenableWorker =
        TestListenableWorkerBuilder<GarminSyncWorker>(app as Context).setRunAttemptCount(attempt).build()

    private fun run(attempt: Int = 0) = runBlocking { work(attempt).startWork().get() }

    // ------------------------------------------------------------------------------- the worker

    @Test
    fun `the worker syncs and stores what Garmin has`() {
        containerWith()
        assertEquals(ListenableWorker.Result.success(), run())
        val day = app.container.repository.listDaily(LocalDate.parse("2026-11-10"), LocalDate.parse("2026-11-10")).single()
        assertEquals(8421, day.steps)
        assertEquals(now.toEpochMilli(), settings.lastSyncMs)
    }

    @Test
    fun `the worker does nothing, successfully, when auto-sync is off or just ran`() {
        settings.autoSync = false
        containerWith()
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(http.calls.isEmpty())

        settings.autoSync = true
        settings.lastSyncMs = now.minusSeconds(60).toEpochMilli()
        containerWith()
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun `without a connection the worker asks to be tried again, but not for ever`() {
        containerWith(FakeGarminHttp.networkDown())
        assertEquals(ListenableWorker.Result.retry(), run(attempt = 0))
        assertEquals(ListenableWorker.Result.retry(), run(attempt = 2))
        // The next scheduled run is a better time to try than a fourth backoff.
        assertEquals(ListenableWorker.Result.success(), run(attempt = 3))
    }

    @Test
    fun `a refused key makes the worker give up`() {
        http.status("POST", "/personal-api-key/token", 401)
        containerWith()
        assertEquals(ListenableWorker.Result.failure(), run())
        assertEquals(false, wanted.last(), "and the job is cancelled until a new key is saved")
    }

    // ------------------------------------------------------------------ the Bluetooth worker

    private fun grantBluetooth() = shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)

    /**
     * Wires the app for the Bluetooth worker. Only the remembered watch exists, so a scan cannot be how the worker finds it.
     * The returned switches can be changed after the container was built, because the controller keeps that same object.
     */
    private fun bleContainerWith(ble: FakeGarminBle, background: Boolean = true): InMemoryGarminBleOptions {
        val store = SettingsStore(app)
        store.garminWatch.save(remembered)
        val options = InMemoryGarminBleOptions(background = background)
        app.containerOverride = AppContainer(
            SqliteRepository(app),
            store,
            FakeUsb { error("no USB in this test") },
            FakeBle(),
            garminBle = ble,
            bleOptions = options,
        )
        return options
    }

    private fun runBle(attempt: Int = 0) = runBlocking {
        TestListenableWorkerBuilder<GarminBleSyncWorker>(app as Context).setRunAttemptCount(attempt).build().startWork().get()
    }

    private fun watchFiles() = nl.tufein.openconnect.core.watch.InMemoryWatchSource("fenix 8", emptyMap())

    @Test
    fun `the bluetooth worker syncs the remembered watch and never searches`() {
        grantBluetooth()
        var closed = 0
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { closed++ } }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.success(), runBle())
        assertEquals(listOf(remembered), ble.opened, "the remembered address, and nothing else, was opened")
        assertFalse(ble.searching, "the background job never scans")
        assertEquals(1, closed)
        assertFalse(app.container.watch.state.value.sync is SyncStatus.Running, "the card does not stay on Running")
    }

    @Test
    @Config(sdk = [30])
    fun `the worker connects to the remembered watch without a scan or location permission`() {
        // API 28-30 requires location for a scan; opening a bonded address does not, so none is asked or needed here.
        var closed = 0
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { closed++ } }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.success(), runBle())
        assertEquals(listOf(remembered), ble.opened)
        assertFalse(ble.searching)
        assertEquals(1, closed)
    }

    @Test
    fun `the worker does nothing, successfully, without the switch or a remembered watch`() {
        grantBluetooth()
        val ble = FakeGarminBle { _, _ -> error("must not open") }
        val options = bleContainerWith(ble)
        SettingsStore(app).garminWatch.save(null)
        assertEquals(ListenableWorker.Result.success(), runBle(), "no watch remembered")
        SettingsStore(app).garminWatch.save(remembered)
        options.background = false
        assertEquals(ListenableWorker.Result.success(), runBle(), "the switch is off")
        assertTrue(ble.opened.isEmpty())
    }

    @Test
    fun `without the bluetooth permission the worker does nothing`() {
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val ble = FakeGarminBle { _, _ -> error("must not open") }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.success(), runBle())
        assertTrue(ble.opened.isEmpty())
    }

    @Test
    fun `a watch out of range asks to be tried again`() {
        grantBluetooth()
        val ble = FakeGarminBle { _, _ -> throw WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "not in range") }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.retry(), runBle(attempt = 0))
    }

    @Test
    fun `after the backoff an out-of-range watch waits for the next scheduled run`() {
        grantBluetooth()
        val ble = FakeGarminBle { _, _ -> throw WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "not in range") }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.success(), runBle(attempt = 2))
    }

    @Test
    fun `a background run inside the automatic-sync cooldown does not connect again`() {
        grantBluetooth()
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { } }
        bleContainerWith(ble)
        assertEquals(ListenableWorker.Result.success(), runBle())
        assertEquals(ListenableWorker.Result.success(), runBle(), "the second run waits like the watch's own automatic sync")
        assertEquals(1, ble.opened.size)
    }

    // ------------------------------------------------- the companion trigger (v2.4.0, B3)

    /**
     * Wires the app for the companion trigger as well as the Bluetooth worker: the same remembered
     * watch, the same switches, and a fake CompanionDeviceManager the test can associate with.
     */
    private fun bleContainerWithCompanion(ble: FakeGarminBle, background: Boolean = true): FakeCompanionSync {
        val trigger = FakeCompanionSync()
        val store = SettingsStore(app)
        store.garminWatch.save(remembered)
        val options = InMemoryGarminBleOptions(background = background)
        app.containerOverride = AppContainer(
            SqliteRepository(app),
            store,
            FakeUsb { error("no USB in this test") },
            FakeBle(),
            garminBle = ble,
            bleOptions = options,
            companionTrigger = trigger,
            companionStore = store.companionAssociation,
        )
        return trigger
    }

    @Test
    fun `companion appeared and the worker in the same window sync once`() {
        grantBluetooth()
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { } }
        bleContainerWithCompanion(ble)
        assertTrue(app.container.watch.companionAssociated(remembered.address, "7"))
        assertEquals(BleBackgroundOutcome.SYNCED, runBlocking { app.container.watch.companionDeviceAppeared(remembered.address) })
        assertEquals(ListenableWorker.Result.success(), runBle(), "the worker waits out the cooldown instead of syncing again")
        assertEquals(1, ble.opened.size, "one sync, not one per trigger")
    }

    @Test
    fun `turning the bluetooth background on with an association keeps the periodic job`() {
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { } }
        val trigger = bleContainerWithCompanion(ble)
        assertTrue(app.container.watch.companionAssociated(remembered.address, "7"))
        val sync = WorkManagerBleBackgroundSync(app)
        sync.set(true)
        assertTrue(bleInfos().any { it.state == WorkInfo.State.ENQUEUED }, "the fallback job stays scheduled while the companion trigger is active")

        // disassociating leaves the job running: the three-hour check is the fallback, not the companion trigger
        app.container.watch.disassociateCompanion()
        assertFalse(trigger.observing)
        assertTrue(bleInfos().any { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test
    fun `turning the bluetooth background on without an association still schedules the periodic job`() {
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { } }
        bleContainerWithCompanion(ble)
        assertEquals(CompanionAssociation.None, app.container.watch.state.value.garmin.companion)
        val sync = WorkManagerBleBackgroundSync(app)
        sync.set(true)
        assertTrue(bleInfos().any { it.state == WorkInfo.State.ENQUEUED }, "no association, no companion trigger — the job is the only background sync")
    }

    @Test
    @Config(sdk = [30])
    fun `on API 28-30 the companion trigger is a no-op and the bluetooth worker still runs`() {
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchFiles()) { } }
        val store = SettingsStore(app)
        store.garminWatch.save(remembered)
        app.containerOverride = AppContainer(
            SqliteRepository(app),
            store,
            FakeUsb { error("no USB in this test") },
            FakeBle(),
            garminBle = ble,
            bleOptions = InMemoryGarminBleOptions(background = true),
            companionTrigger = NoCompanionSyncTrigger,
            companionStore = store.companionAssociation,
        )
        assertFalse(app.container.watch.companionAssociated(remembered.address, "7"))
        assertEquals(ListenableWorker.Result.success(), runBle(), "the WorkManager job is the behaviour below API 33")
        assertEquals(listOf(remembered), ble.opened)
    }

    // ------------------------------------------------------------------------------ the schedule

    private fun infos() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerBackgroundSync.NAME).get()

    private fun bleInfos() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerBleBackgroundSync.NAME).get()

    @Test
    fun `turning it on schedules one periodic job that needs a connection, turning it off cancels it`() {
        val sync = WorkManagerBackgroundSync(app)
        sync.set(true)
        val first = infos().single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)
        assertTrue(first.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.MINUTES.toMillis(15), first.periodicityInfo!!.repeatIntervalMillis)

        sync.set(true) // again, for example at the next start of the app
        assertEquals(listOf(first.id), infos().map { it.id }, "the existing job is kept, not doubled or reset")

        sync.set(false)
        assertEquals(WorkInfo.State.CANCELLED, infos().single().state)

        sync.set(true)
        assertTrue(infos().any { it.state == WorkInfo.State.ENQUEUED })
        assertEquals(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build(), infos().last().constraints)
    }

    @Test
    fun `the controller asks the phone for the job through the container`() {
        containerWith()
        app.container // creating the container starts the controller
        assertEquals(listOf(true), wanted, "there is a key and auto-sync is on")
    }

    @Test
    fun `turning the bluetooth background on schedules one periodic job and turning it off cancels it`() {
        val sync = WorkManagerBleBackgroundSync(app)
        sync.set(true)
        val first = bleInfos().single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)
        assertEquals(NetworkType.NOT_REQUIRED, first.constraints.requiredNetworkType, "Bluetooth needs no network")
        assertTrue(first.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(WorkManagerBleBackgroundSync.INTERVAL_HOURS), first.periodicityInfo!!.repeatIntervalMillis)

        sync.set(true) // again, for example at the next start of the app
        assertEquals(listOf(first.id), bleInfos().map { it.id }, "the existing job is kept, not doubled or reset")

        sync.set(false)
        assertEquals(WorkInfo.State.CANCELLED, bleInfos().single().state)

        sync.set(true)
        assertTrue(bleInfos().any { it.state == WorkInfo.State.ENQUEUED })
    }
}
