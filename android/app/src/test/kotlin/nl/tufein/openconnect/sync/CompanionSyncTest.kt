package nl.tufein.openconnect.sync

import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.CompanionState
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeCompanionSync
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.GarminCompanionService
import nl.tufein.openconnect.watch.InMemoryGarminBleOptions
import nl.tufein.openconnect.watch.OpenedWatch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * v2.4.0 (B3): the background switch asks Android's CompanionDeviceManager to associate the remembered watch, and a
 * presence event schedules exactly one run of the existing Bluetooth worker. The association itself is faked here: a real
 * system window and a real presence callback cannot run in Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class CompanionSyncTest {
    private lateinit var app: OpenConnectApp

    private val remembered = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)
    private val other = GarminBleWatch("11:22:33:44:55:66", "Forerunner 965", paired = true)

    @Before
    fun install() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("openconnect.db")
        SettingsStore(app).garminWatch.save(null)
        SettingsStore(app).garminBle.background = false
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    private fun container(
        companion: FakeCompanionSync,
        watch: GarminBleWatch? = remembered,
        others: List<GarminBleWatch> = emptyList(),
        background: Boolean = false,
    ): Pair<AppContainer, InMemoryGarminBleOptions> {
        val store = SettingsStore(app)
        store.garminWatch.save(watch)
        store.garminWatch.saveOthers(others)
        val options = InMemoryGarminBleOptions(background = background)
        app.containerOverride = AppContainer(
            SqliteRepository(app),
            store,
            FakeUsb { OpenedWatch(nl.tufein.openconnect.core.watch.InMemoryWatchSource("W", emptyMap())) { } },
            FakeBle(),
            companionSync = companion,
            bleOptions = options,
        )
        return app.container to options
    }

    // ------------------------------------------------------------------------------- the switch

    @Test
    fun `turning the background sync on with a remembered watch asks Android to associate it`() {
        val companion = FakeCompanionSync()
        val (container, options) = container(companion)

        container.watch.setGarminBackground(true)

        assertTrue(options.background)
        assertEquals(true to remembered.address, companion.last)
    }

    @Test
    fun `turning it on without a remembered watch asks nothing`() {
        val companion = FakeCompanionSync()
        val (container, options) = container(companion, watch = null)

        container.watch.setGarminBackground(true)

        assertTrue(options.background, "the periodic job is still what the switch turns on")
        assertTrue(companion.sets.none { it.second != null }, "there is nothing to associate yet")
    }

    @Test
    fun `a start with the switch already on only resumes and does not ask again`() {
        val companion = FakeCompanionSync()
        container(companion, background = true)

        assertEquals(listOf<String?>(remembered.address), companion.resumed)
        assertTrue(companion.sets.isEmpty(), "no system window at every start")
    }

    @Test
    fun `turning it off disassociates the remembered watch`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion)
        container.watch.setGarminBackground(true)

        container.watch.setGarminBackground(false)

        assertEquals(false to remembered.address, companion.last)
    }

    @Test
    fun `forgetting the watch disassociates it`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion)
        container.watch.setGarminBackground(true)

        container.watch.forgetGarmin()

        assertTrue(remembered.address in companion.forgotten)
    }

    @Test
    fun `replacing the watch drops the old association and asks for the new one`() {
        val companion = FakeCompanionSync()
        val (container, options) = container(companion, others = listOf(other))
        options.background = true

        container.watch.useGarmin(other)

        assertTrue(remembered.address in companion.forgotten, "the watch it replaced is let go")
        assertEquals(true to other.address, companion.last)
    }

    // ---------------------------------------------------------------------------- the presence

    private fun presenceInfos() =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerBleBackgroundSync.PRESENCE_NAME).get()

    private fun periodicInfos() =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerBleBackgroundSync.NAME).get()

    @Test
    fun `presence of the remembered watch schedules exactly one run and a second event does not stack`() {
        SettingsStore(app).garminBle.background = true
        SettingsStore(app).garminWatch.save(remembered)

        companionWatchNear(app, remembered.address)
        companionWatchNear(app, remembered.address)
        companionWatchNear(app, other.address) // not the associated watch
        companionWatchNear(app, null)

        val work = presenceInfos().single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertTrue(work.constraints.requiresBatteryNotLow(), "the same battery constraint as the periodic Bluetooth job")
        assertEquals(NetworkType.NOT_REQUIRED, work.constraints.requiredNetworkType, "Bluetooth needs no network")
    }

    @Test
    fun `presence does nothing while the background switch is off`() {
        SettingsStore(app).garminBle.background = false
        SettingsStore(app).garminWatch.save(remembered)

        companionWatchNear(app, remembered.address)

        assertTrue(presenceInfos().isEmpty())
    }

    @Test
    fun `the companion service hands an appeared address to the scheduler`() {
        SettingsStore(app).garminBle.background = true
        SettingsStore(app).garminWatch.save(remembered)
        val service = Robolectric.buildService(GarminCompanionService::class.java).create().get()

        @Suppress("DEPRECATION")
        service.onDeviceAppeared(remembered.address)

        assertEquals(WorkInfo.State.ENQUEUED, presenceInfos().single().state)
    }

    @Test
    fun `the manifest declares the presence service and only the normal permission it needs`() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()

        assertTrue("android.companion.CompanionDeviceService" in manifest, "Android binds the service by this action")
        assertTrue("BIND_COMPANION_DEVICE_SERVICE" in manifest, "only the system may bind it")
        assertTrue(
            "android.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE" in manifest,
            "Android requires this normal permission for presence callbacks",
        )
        assertTrue(
            "android.software.companion_device_setup" in manifest,
            "the optional feature declaration lets the app install on phones without it",
        )
    }

    @Test
    fun `the periodic job stays scheduled next to the presence run and both stop with the switch`() {
        SettingsStore(app).garminBle.background = true
        SettingsStore(app).garminWatch.save(remembered)
        val sync = WorkManagerBleBackgroundSync(app)
        sync.set(true)

        companionWatchNear(app, remembered.address)

        val periodic = periodicInfos().single()
        assertEquals(WorkInfo.State.ENQUEUED, periodic.state)
        assertNotNull(periodic.periodicityInfo)
        assertEquals(TimeUnit.HOURS.toMillis(WorkManagerBleBackgroundSync.INTERVAL_HOURS), periodic.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(1, presenceInfos().size)

        sync.set(false)
        assertTrue(periodicInfos().all { it.state == WorkInfo.State.CANCELLED }, "the fallback stops with the switch")
        assertTrue(presenceInfos().all { it.state == WorkInfo.State.CANCELLED }, "and so does a queued presence run")
    }

    // ----------------------------------------------------------------- v2.4.1: the standing is shown

    /** The controller hears the fake on its own scope, so a state change needs a moment to land in the UI state. */
    private fun awaitCompanionState(container: AppContainer, expected: CompanionState) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (container.watch.state.value.garmin.companionState != expected && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        assertEquals(expected, container.watch.state.value.garmin.companionState)
    }

    @Test
    fun `turning the switch on shows pairing until Android answers that it is linked`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion)

        container.watch.setGarminBackground(true)
        awaitCompanionState(container, CompanionState.Pairing)

        companion.standing(CompanionState.Associated)
        awaitCompanionState(container, CompanionState.Associated)
    }

    @Test
    fun `an association failure reaches the state with the system's own words`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion)
        container.watch.setGarminBackground(true)

        companion.fail("the user turned this down")

        awaitCompanionState(container, CompanionState.Failed("the user turned this down"))
    }

    @Test
    fun `link again asks Android to associate the remembered watch again`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion, background = true)
        companion.fail("no answer")

        container.watch.rePairCompanion()

        assertEquals(listOf<String?>(remembered.address), companion.reassociated.toList())
        awaitCompanionState(container, CompanionState.Pairing)
    }

    @Test
    fun `link again without a remembered watch asks nothing`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion, watch = null)

        container.watch.rePairCompanion()

        assertTrue(companion.reassociated.isEmpty(), "there is nothing to link yet")
    }

    @Test
    fun `turning the switch off clears a failure back to not associated`() {
        val companion = FakeCompanionSync()
        val (container, _) = container(companion)
        container.watch.setGarminBackground(true)
        companion.fail("no answer")
        awaitCompanionState(container, CompanionState.Failed("no answer"))

        container.watch.setGarminBackground(false)

        awaitCompanionState(container, CompanionState.NotAssociated)
    }
}
