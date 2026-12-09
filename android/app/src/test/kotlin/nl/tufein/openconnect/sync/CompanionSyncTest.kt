// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.InMemoryWatchSource
import nl.tufein.openconnect.watch.BleBackgroundOutcome
import nl.tufein.openconnect.watch.CompanionAssociation
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeCompanionSync
import nl.tufein.openconnect.watch.FakeGarminBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.InMemoryCompanionAssociationStore
import nl.tufein.openconnect.watch.InMemoryGarminBleOptions
import nl.tufein.openconnect.watch.InMemoryGarminWatchMemory
import nl.tufein.openconnect.watch.NoCompanionSyncTrigger
import nl.tufein.openconnect.watch.OpenedWatch
import nl.tufein.openconnect.watch.SyncStatus
import nl.tufein.openconnect.watch.WatchController
import nl.tufein.openconnect.watch.WatchLinkException
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * v2.4.0 (B3): the watch appears nearby and the app syncs it without being opened. The companion
 * trigger is only a trigger: every appearance goes through the one background sync, guarded by the
 * atomic claim from v2.2.0, and the three-hour WorkManager job stays as the fallback.
 * Plain JUnit, like [nl.tufein.openconnect.watch.GarminBleControllerTest]: no Android framework is
 * involved below the trigger seam, so no Robolectric runner is needed here.
 */
class CompanionSyncTest {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)
    private val other = GarminBleWatch("11:22:33:44:55:66", "Forerunner 965", paired = true)
    private val repo = InMemoryRepository()
    private val trigger = FakeCompanionSync()
    private val store = InMemoryCompanionAssociationStore()

    private fun bytes(path: String): ByteArray =
        checkNotNull(CompanionSyncTest::class.java.getResourceAsStream(path)) { "missing $path" }.readBytes()

    private fun watchSource() = InMemoryWatchSource(
        "fenix 8",
        mapOf("Monitor/MONITOR_1.fit" to bytes("/watch/monitoring.fit"), "Sleep/SLEEP_2.fit" to bytes("/watch/sleep.fit")),
    )

    private fun controller(
        ble: FakeGarminBle,
        memory: InMemoryGarminWatchMemory = InMemoryGarminWatchMemory(fenix),
        options: InMemoryGarminBleOptions = InMemoryGarminBleOptions(background = true),
    ) = WatchController(
        repo = repo,
        usb = FakeUsb { error("no USB here") },
        ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined),
        io = Dispatchers.Unconfined,
        zone = { ZoneId.of("Europe/Amsterdam") },
        garminBle = ble,
        garminMemory = memory,
        garminOptions = options,
        companionTrigger = trigger,
        companionStore = store,
    )

    private fun appeared(c: WatchController, address: String) = runBlocking { c.companionDeviceAppeared(address) }

    private fun associate(c: WatchController, address: String = fenix.address, id: String = "7") =
        c.companionAssociated(address, id)

    @Test
    fun `association with the remembered address starts observing; a different address is refused`() {
        val c = controller(FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} })
        assertTrue(associate(c))
        assertEquals(CompanionAssociation.Associated(fenix.address, "7"), c.state.value.garmin.companion)
        assertTrue(trigger.observing, "the system is watching for the watch to appear")
        assertEquals(listOf(fenix.address), trigger.observed)

        assertFalse(associate(c, other.address, "8"), "a watch that is not the remembered one is refused")
        assertEquals(CompanionAssociation.Associated(fenix.address, "7"), c.state.value.garmin.companion, "the refusal does not replace the association")
        assertEquals(fenix, c.state.value.garmin.remembered, "and it does not replace the remembered watch")
        assertEquals(listOf("8"), trigger.disassociated, "only the wrong association is removed from Android")
        assertTrue(trigger.observing, "watching for the remembered watch goes on")
    }

    @Test
    fun `device appeared runs one background sync through the claim, and only the remembered watch`() {
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} }
        val c = controller(ble)
        assertTrue(associate(c))
        assertEquals(BleBackgroundOutcome.SYNCED, appeared(c, fenix.address))
        assertEquals(listOf(fenix), ble.opened, "the remembered address, and nothing else, was opened")
        assertFalse(ble.searching, "an appearance never scans")

        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, other.address), "another watch appearing does nothing")
        assertEquals(1, ble.opened.size)
    }

    @Test
    fun `device appeared while a sync is running does not start a second sync`() {
        val gate = CompletableDeferred<Unit>()
        var opened = 0
        val ble = FakeGarminBle { _, _ ->
            opened++
            gate.await()
            OpenedWatch(watchSource()) {}
        }
        val c = controller(ble)
        assertTrue(associate(c))
        c.syncGarmin(fenix)
        assertIs<SyncStatus.Running>(c.state.value.sync)
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address))
        assertEquals(1, opened, "the appearance did not reach the link")
        gate.complete(Unit)
        assertIs<SyncStatus.Done>(c.state.value.sync)
    }

    @Test
    fun `device appeared inside the automatic-sync cooldown does not connect again`() {
        val ble = FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} }
        val c = controller(ble)
        assertTrue(associate(c))
        assertEquals(BleBackgroundOutcome.SYNCED, appeared(c, fenix.address))
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address), "the second appearance waits like the watch's own automatic sync")
        assertEquals(1, ble.opened.size)
    }

    @Test
    fun `device disappeared does not start a sync`() {
        val ble = FakeGarminBle { _, _ -> error("must not open") }
        val c = controller(ble)
        assertTrue(associate(c))
        c.companionDeviceDisappeared(fenix.address)
        assertTrue(ble.opened.isEmpty())
    }

    @Test
    fun `without the background switch or without a remembered watch, appeared does nothing`() {
        val ble = FakeGarminBle { _, _ -> error("must not open") }
        val off = InMemoryGarminBleOptions(background = false)
        val c = controller(ble, options = off)
        assertTrue(associate(c), "the association itself is kept; it only starts watching when the switch is on")
        assertFalse(trigger.observing)
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address), "the switch is off")
        assertTrue(ble.opened.isEmpty())

        val noWatch = controller(ble, memory = InMemoryGarminWatchMemory(null))
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(noWatch, fenix.address), "no watch remembered")
        assertTrue(ble.opened.isEmpty())
    }

    @Test
    fun `without an association, observing is off`() {
        val c = controller(FakeGarminBle { _, _ -> error("must not open") })
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion)
        assertFalse(trigger.observing)
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address))
    }

    @Test
    fun `on API 28-30 the companion trigger is a no-op`() {
        // The seam for a phone without companion-device setup: nothing is stored, nothing is watched.
        val c = WatchController(
            repo = repo,
            usb = FakeUsb { error("no USB here") },
            ble = FakeBle(),
            scope = CoroutineScope(Dispatchers.Unconfined),
            io = Dispatchers.Unconfined,
            zone = { ZoneId.of("Europe/Amsterdam") },
            garminBle = FakeGarminBle { _, _ -> error("must not open") },
            garminMemory = InMemoryGarminWatchMemory(fenix),
            garminOptions = InMemoryGarminBleOptions(background = true),
            companionTrigger = NoCompanionSyncTrigger,
            companionStore = InMemoryCompanionAssociationStore(),
        )
        assertFalse(c.companionAssociated(fenix.address, "7"))
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion)
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address))
    }

    @Test
    fun `disassociate stops observing and clears the association`() {
        val c = controller(FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} })
        assertTrue(associate(c))
        assertTrue(trigger.observing)
        c.disassociateCompanion()
        assertFalse(trigger.observing)
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion)
        assertEquals(CompanionAssociation.None, store.load())
        assertEquals(listOf("7"), trigger.disassociated)
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address), "an appearance after disassociating does nothing")
    }

    @Test
    fun `a sync that fails with NOT_FOUND from the companion trigger is not re-fired by the trigger`() {
        val ble = FakeGarminBle { _, _ -> throw WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "not in range") }
        val c = controller(ble)
        assertTrue(associate(c))
        assertEquals(BleBackgroundOutcome.RETRY, appeared(c, fenix.address))
        assertEquals(1, ble.opened.size, "the trigger fires once; the next appearance or the WorkManager job picks it up")
    }

    @Test
    fun `association created for the wrong watch does not replace the remembered watch`() {
        val c = controller(FakeGarminBle { _, _ -> error("must not open") })
        assertFalse(associate(c, other.address, "9"))
        assertEquals(CompanionAssociation.WrongAddress(other.address), c.state.value.garmin.companion)
        assertEquals(fenix, c.state.value.garmin.remembered)
        assertEquals(listOf("9"), trigger.disassociated, "the wrong association is removed from Android")
        assertFalse(trigger.observing)
    }

    @Test
    fun `turning the background switch off disassociates, turning it on again resumes watching`() {
        val c = controller(FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} })
        assertTrue(associate(c))
        assertTrue(trigger.observing)
        c.setGarminBackground(false)
        assertFalse(trigger.observing)
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion, "switching the background off removes the pairing")
        assertEquals(BleBackgroundOutcome.SKIPPED, appeared(c, fenix.address))

        // a fresh association after switching back on is watched again
        c.setGarminBackground(true)
        assertTrue(associate(c))
        assertTrue(trigger.observing)
    }

    @Test
    fun `forgetting the watch disassociates, and switching watches does too`() {
        val memory = InMemoryGarminWatchMemory(fenix, listOf(other))
        val c = controller(FakeGarminBle { _, _ -> OpenedWatch(watchSource()) {} }, memory = memory)
        assertTrue(associate(c))
        c.useGarmin(other)
        assertFalse(trigger.observing, "the old watch's pairing does not follow the switch")
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion)

        assertTrue(associate(c, other.address, "10"))
        c.forgetGarmin()
        assertFalse(trigger.observing)
        assertEquals(CompanionAssociation.None, c.state.value.garmin.companion)
        assertEquals(listOf("7", "10"), trigger.disassociated, "the old watch's pairing went with the switch, the new one's with forgetting")
    }
}
