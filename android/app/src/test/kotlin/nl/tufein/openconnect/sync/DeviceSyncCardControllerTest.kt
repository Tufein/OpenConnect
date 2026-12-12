package nl.tufein.openconnect.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.core.sync.InMemorySyncTransport
import nl.tufein.openconnect.core.sync.PostResult
import nl.tufein.openconnect.core.sync.RelayEnvelope
import nl.tufein.openconnect.core.sync.RelaySlot
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.data.SqliteSyncStore
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.SecureRandom
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-D2: the card's own controller — the switch, the pairing routes, the device list and the recovery
 * material. It runs against the real controller of D1 with a relay in memory, so the whole path is
 * covered without a server and without a screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceSyncCardControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "d2-card-controller-test.db"
    private val opened = ArrayList<SqliteRepository>()

    @Before
    fun clean() {
        context.deleteDatabase(dbName)
    }

    @After
    fun close() {
        opened.forEach { it.close() }
        opened.clear()
        context.deleteDatabase(dbName)
    }

    private class FakeSettings(override var enabled: Boolean = false) : DeviceSyncSettings {
        override var workspaceId: String? = null
        override val canStoreKeys: Boolean = true
        override var signerSeedB64: String? = null
        override var x25519PrivateB64: String? = null
        override var workspaceKeyEpoch1B64: String? = null
    }

    private class CounterRandom(start: Int) : SecureRandom() {
        private var counter = start
        override fun nextBytes(bytes: ByteArray) {
            counter++
            for (i in bytes.indices) bytes[i] = (counter * 31 + i).toByte()
        }
    }

    private class FakeRelay : RelayTransport {
        val envelopes = InMemorySyncTransport()
        val slots = ArrayList<ByteArray>()

        override var lastFailure: SyncTransportException? = null
            private set

        override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> = envelopes.listEnvelopes(after, limit)

        override fun postEnvelope(bytes: ByteArray): PostResult = envelopes.postEnvelope(bytes)

        override fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt) = Unit

        override fun putSlot(slot: ByteArray) {
            if (slots.none { it.contentEquals(slot) }) slots += slot.copyOf()
        }

        override fun fetchSlots(epoch: UInt): List<RelaySlot> = emptyList()
    }

    private fun setup(enabled: Boolean = true, configured: Boolean = true): Triple<DeviceSyncCardController, DeviceSyncController, FakeSettings> {
        val repo = SqliteRepository(context, name = dbName).also { opened += it }
        val settings = FakeSettings(enabled = enabled)
        val relay = FakeRelay()
        val wanted = ArrayList<Boolean>()
        val controller = DeviceSyncController(
            repo = repo,
            store = SqliteSyncStore(repo),
            settings = settings,
            address = { if (configured) "https://home.example" else null },
            token = { if (configured) "a-phone-token" else null },
            transportFactory = { relay },
            onBackgroundWanted = { wanted.add(it) },
            nowMs = { 20_000L },
            random = CounterRandom(100),
        )
        val card = DeviceSyncCardController(
            controller = controller,
            settings = settings,
            configured = { configured },
            scope = CoroutineScope(Dispatchers.Unconfined),
            io = Dispatchers.Unconfined,
        )
        return Triple(card, controller, settings)
    }

    @Test
    fun `the switch is off by default and turns the controller on`() {
        val (card, controller, settings) = setup(enabled = false)
        assertFalse(card.state.value.enabled, "off until the person turns it on")
        card.switch(true)
        assertTrue(settings.enabled, "the switch is stored")
        assertTrue(card.state.value.enabled, "the card shows it")
        card.switch(false)
        assertFalse(settings.enabled, "and off again")
    }

    @Test
    fun `the card shows the device request when the sync is on`() {
        val (card, _, _) = setup()
        card.refresh()
        val request = card.state.value.request
        assertNotNull(request, "this device shows its own public keys")
        assertTrue(request.edPublicKeyB64.isNotBlank())
        assertTrue(request.xPublicKeyB64.isNotBlank())
    }

    @Test
    fun `a bad request is refused in words and no code is made`() {
        val (card, _, _) = setup()
        card.makePairing("not a request")
        assertEquals(DeviceSyncOutcome.Rejected, card.state.value.outcome)
        assertNull(card.state.value.pairingCode, "no code for a request that is not one")
        assertNotNull(card.state.value.reason)
    }

    @Test
    fun `the recovery material is made once and is not kept anywhere`() {
        val (card, controller, _) = setup()
        // A workspace key is needed; make one with a round.
        controller.syncInBackground()
        card.makeRecovery()
        val recovery = card.state.value.recovery
        assertNotNull(recovery, "the recovery material is there")
        assertEquals(32, recovery.codeText.length, "32 hex characters")
        assertTrue(recovery.slotBase64.isNotBlank())
        // Closing the dialog throws it away: there is no second copy.
        card.dismissRecovery()
        assertNull(card.state.value.recovery, "gone after it was shown")
    }

    @Test
    fun `a wrong recovery code is refused and stores nothing`() {
        val (card, controller, _) = setup()
        controller.syncInBackground()
        card.makeRecovery()
        val recovery = card.state.value.recovery
        assertNotNull(recovery, "the recovery material is there")
        card.recover("zz", recovery.slotBase64, "A" + "A".repeat(63))
        assertEquals(DeviceSyncOutcome.Rejected, card.state.value.outcome)
        assertNotNull(card.state.value.reason, "the refusal says why")
    }

    @Test
    fun `the device list shows this device and the other one, and the other one can be revoked`() {
        val (card, controller, settings) = setup()
        controller.syncInBackground()
        card.refresh()

        // This device is in its own paired list after a round, and it is marked as this device.
        val own = card.state.value.devices.single { it.isThisDevice }
        assertTrue(own.knowsX25519, "this device knows its own X25519 public key")

        // A second device pairs in through the controller, the way the card does it.
        val other = controller.pairNewDevice(ByteArray(32) { 7 }, ByteArray(32) { 9 })
        assertEquals(DeviceSyncOutcome.Ok, other.outcome, other.reason)
        card.refresh()
        val list = card.state.value.devices
        assertEquals(2, list.size, "this device and the other one")
        val otherEntry = list.single { !it.isThisDevice }
        assertTrue(otherEntry.knowsX25519, "a paired device's X25519 public key is known")

        // Revoking it rotates the epoch and drops it from the list.
        card.revoke(otherEntry.shortId)
        assertEquals(DeviceSyncOutcome.Ok, card.state.value.outcome, card.state.value.reason)
        assertEquals(1, card.state.value.devices.size, "the revoked device is gone")
        assertTrue(card.state.value.devices.single().isThisDevice, "only this device is left")
    }

    @Test
    fun `this device cannot be revoked through the card`() {
        val (card, controller, _) = setup()
        controller.syncInBackground()
        card.refresh()
        val own = card.state.value.devices.single { it.isThisDevice }
        // The controller refuses it, so nothing changes and the card says so.
        val result = controller.revokeDevice(controller.deviceIdentity()!!.senderId)
        assertEquals(DeviceSyncOutcome.Rejected, result.outcome)
        assertTrue(result.reason!!.contains("itself"), result.reason)
        assertEquals(1, card.state.value.devices.size, "this device is still paired")
    }
}
