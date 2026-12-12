package nl.tufein.openconnect.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.sync.InMemorySyncTransport
import nl.tufein.openconnect.core.sync.PostResult
import nl.tufein.openconnect.core.sync.RelayEnvelope
import nl.tufein.openconnect.core.sync.RelaySlot
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.SyncEnvelope
import nl.tufein.openconnect.core.sync.SyncKeyDerivation
import nl.tufein.openconnect.core.sync.SyncRecoverySlot
import nl.tufein.openconnect.core.sync.SyncSlot
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.core.sync.SyncTransportFailure
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.data.SqliteSyncStore
import nl.tufein.openconnect.data.SyncBytes
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.SecureRandom
import java.time.Instant
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-D1: the controller seams over a fake relay — an existing device pairs a new one in with a code
 * plus slot in one step, a fresh device accepts from the code (signature against the code's key, never
 * the registry), revocation rotates the epoch forward-only, and a fresh install recovers from offline
 * recovery material alone. Each virtual device has its own database file, vault settings and random
 * stream; the relay is shared, like the real one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceSyncControllerPairingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = ArrayList<SqliteRepository>()
    private val dbNames = listOf("d1-pairing-a.db", "d1-pairing-b.db", "d1-pairing-c.db", "d1-pairing-d.db")

    @Before
    fun clean() {
        dbNames.forEach { context.deleteDatabase(it) }
    }

    @After
    fun close() {
        opened.forEach { it.close() }
        opened.clear()
        dbNames.forEach { context.deleteDatabase(it) }
    }

    private class FakeSettings(override var enabled: Boolean = true) : DeviceSyncSettings {
        override var workspaceId: String? = null
        override val canStoreKeys: Boolean = true
        override var signerSeedB64: String? = null
        override var x25519PrivateB64: String? = null
        override var workspaceKeyEpoch1B64: String? = null
        private val laterEpochKeys = HashMap<String, String>()

        // D1 per-epoch vault entries, epoch 1 delegating to the C2 property exactly like the real store.
        override fun workspaceKeyB64ForEpoch(epoch: UInt): String? =
            if (epoch == 1u) workspaceKeyEpoch1B64 else laterEpochKeys[epoch.toString()]

        override fun putWorkspaceKeyB64(epoch: UInt, value: String?) {
            if (epoch == 1u) {
                workspaceKeyEpoch1B64 = value
            } else if (value == null) {
                laterEpochKeys.remove(epoch.toString())
            } else {
                laterEpochKeys[epoch.toString()] = value
            }
        }
    }

    private class CounterRandom(start: Int) : SecureRandom() {
        private var counter = start
        override fun nextBytes(bytes: ByteArray) {
            counter++
            for (i in bytes.indices) bytes[i] = (counter * 31 + i).toByte()
        }
    }

    /** The relay in memory with the real slot contract: per recipient+epoch immutable (409 on other bytes). */
    private class FakeRelayTransport : RelayTransport {
        val envelopes = InMemorySyncTransport()
        val registered = ArrayList<Triple<String, String, UInt>>()
        val slots = ArrayList<ByteArray>()

        override var lastFailure: SyncTransportException? = null
            private set

        override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> = envelopes.listEnvelopes(after, limit)

        override fun postEnvelope(bytes: ByteArray): PostResult = envelopes.postEnvelope(bytes)

        override fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt) {
            registered += Triple(senderIdHex, pubkeyB64, epoch)
        }

        override fun putSlot(slot: ByteArray) {
            val header = SyncSlot.headerOf(slot) ?: throw IllegalArgumentException("Not a sync slot.")
            val clash = slots.firstOrNull { existing ->
                val other = SyncSlot.headerOf(existing)
                other != null && other.epoch == header.epoch && other.recipientId.contentEquals(header.recipientId) &&
                    !existing.contentEquals(slot)
            }
            if (clash != null) {
                val failure = SyncTransportException(SyncTransportFailure.REFUSED, 409, "A different slot already exists for this recipient and epoch.")
                lastFailure = failure
                throw failure
            }
            if (slots.none { it.contentEquals(slot) }) slots += slot.copyOf()
        }

        override fun fetchSlots(epoch: UInt): List<RelaySlot> =
            slots.filter { SyncSlot.headerOf(it)?.epoch == epoch }.map {
                RelaySlot(SyncBytes.hex(it.copyOfRange(12, 28)), epoch, it.copyOf())
            }
    }

    private class Device(
        val repo: SqliteRepository,
        val settings: FakeSettings,
        val controller: DeviceSyncController,
    ) {
        /** This device's public keys from its vault, once a round (or a pairing step) minted them there. */
        fun publicKeys(): Pair<ByteArray, ByteArray> {
            val seed = SyncBytes.unb64(settings.signerSeedB64!!)
            val xPriv = SyncBytes.unb64(settings.x25519PrivateB64!!)
            return SyncKeyDerivation.edPublicKey(seed) to SyncKeyDerivation.xPublicKey(xPriv)
        }

        val senderId: ByteArray get() = SyncEnvelope.senderId(publicKeys().first)
        val senderHex: String get() = SyncBytes.hex(senderId)
        fun workspaceKey(epoch: UInt): ByteArray? = settings.workspaceKeyB64ForEpoch(epoch)?.let { SyncBytes.unb64(it) }
    }

    private fun device(name: String, relay: FakeRelayTransport, randomStart: Int, enabled: Boolean = true): Device {
        val dbName = "d1-pairing-$name.db"
        context.deleteDatabase(dbName)
        val repo = SqliteRepository(context, name = dbName).also { opened += it }
        val settings = FakeSettings(enabled = enabled)
        val controller = DeviceSyncController(
            repo = repo,
            store = SqliteSyncStore(repo),
            settings = settings,
            address = { "https://my-own-server.example" },
            token = { "a-phone-token" },
            transportFactory = { relay },
            onBackgroundWanted = {},
            nowMs = { 20_000L },
            random = CounterRandom(randomStart),
        )
        return Device(repo, settings, controller)
    }

    private fun activity(id: String, name: String) = Activity(
        id = id,
        source = "test",
        name = name,
        sport = Sport.RUNNING,
        startTime = Instant.parse("2026-12-12T07:30:00Z"),
        durationS = 1800.0,
        distanceM = 5000.0,
        track = listOf(TrackPoint(time = Instant.parse("2026-12-12T07:30:00Z"), lat = 52.09, lon = 5.12)),
    )

    /** A genesis device A (synced once), and B and C paired in by A through the controller seams. */
    private fun pairedTrio(relay: FakeRelayTransport): Triple<Device, Device, Device> {
        val a = device("a", relay, randomStart = 100)
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome, "A genesis round")
        val b = device("b", relay, randomStart = 500)
        val c = device("c", relay, randomStart = 900)
        // A first round on a fresh device mints (and vaults) its keys, then honestly refuses: the
        // workspace already lives with A, and no rival genesis key is invented.
        assertEquals(DeviceSyncOutcome.Rejected, b.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Rejected, c.controller.syncInBackground().outcome)
        for (newcomer in listOf(b, c)) {
            val (edPub, xPub) = newcomer.publicKeys()
            val made = a.controller.pairNewDevice(edPub, xPub)
            assertEquals(DeviceSyncOutcome.Ok, made.outcome, "A pairs ${newcomer.senderHex} in: ${made.reason}")
            assertNotNull(made.code)
            val accepted = newcomer.controller.pairFromCode(made.code, workspaceId = a.settings.workspaceId)
            assertEquals(DeviceSyncOutcome.Ok, accepted.outcome, "newcomer accepts: ${accepted.reason}")
            assertEquals(1u, accepted.epoch)
            assertContentEquals(a.workspaceKey(1u)!!, newcomer.workspaceKey(1u)!!, "both sides hold the epoch-1 key")
        }
        return Triple(a, b, c)
    }

    @Test
    fun `pairing through the controllers puts one slot, stores both paired sides, and the devices sync`() {
        val relay = FakeRelayTransport()
        val (a, b, _) = pairedTrio(relay)
        // Genesis self-slot plus one pairing slot per newcomer, nothing more.
        assertEquals(3, relay.slots.size)

        val aEntryForB = a.controller.store.pairedSenders().single { it.senderId.contentEquals(b.senderId) }
        assertContentEquals(b.publicKeys().second, aEntryForB.xPub, "A stored B's X25519 pub from the pairing offer")
        val bEntryForA = b.controller.store.pairedSenders().single { it.senderId.contentEquals(a.senderId) }
        assertContentEquals(a.publicKeys().first, bEntryForA.edPub)
        assertNull(bEntryForA.xPub, "a pairing code teaches B no X25519 pub for A")

        a.repo.upsertActivity(activity("act-1", "made by A"))
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Ok, b.controller.syncInBackground().outcome)
        assertEquals("made by A", b.repo.getActivity("act-1")?.name)

        b.repo.upsertActivity(activity("act-2", "made by B"))
        assertEquals(DeviceSyncOutcome.Ok, b.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)
        assertEquals("made by B", a.repo.getActivity("act-2")?.name)
    }

    @Test
    fun `pairFromCode refuses a damaged code and a code for another device, storing no key`() {
        val relay = FakeRelayTransport()
        val a = device("a", relay, randomStart = 100)
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)
        val b = device("b", relay, randomStart = 500)
        val c = device("c", relay, randomStart = 900)
        assertEquals(DeviceSyncOutcome.Rejected, b.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Rejected, c.controller.syncInBackground().outcome)

        val (bEd, bX) = b.publicKeys()
        val made = a.controller.pairNewDevice(bEd, bX)
        assertEquals(DeviceSyncOutcome.Ok, made.outcome)
        val code = made.code!!

        val damaged = b.controller.pairFromCode(code + "=", workspaceId = a.settings.workspaceId)
        assertEquals(DeviceSyncOutcome.Rejected, damaged.outcome)
        assertTrue(damaged.reason!!.startsWith("BadCode"), damaged.reason)
        assertNull(b.workspaceKey(1u), "a refused code stores no workspace key")

        val wrongDevice = c.controller.pairFromCode(code, workspaceId = a.settings.workspaceId)
        assertEquals(DeviceSyncOutcome.Rejected, wrongDevice.outcome)
        assertTrue(wrongDevice.reason!!.startsWith("WrongRecipient"), wrongDevice.reason)
        assertNull(c.workspaceKey(1u))

        // The honest acceptance still works afterwards: one slot, still unused by the refusals.
        val accepted = b.controller.pairFromCode(code, workspaceId = a.settings.workspaceId)
        assertEquals(DeviceSyncOutcome.Ok, accepted.outcome, accepted.reason)
        assertContentEquals(a.workspaceKey(1u)!!, b.workspaceKey(1u)!!)
    }

    @Test
    fun `revokeDevice rotates forward-only, remaining device discovers epoch 2, revoked device syncs nothing new`() {
        val relay = FakeRelayTransport()
        val (a, b, c) = pairedTrio(relay)

        a.repo.upsertActivity(activity("act-1", "before revocation"))
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Ok, b.controller.syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.Ok, c.controller.syncInBackground().outcome)
        assertEquals("before revocation", b.repo.getActivity("act-1")?.name)

        val recoveryCode = ByteArray(16) { (0x44 + it).toByte() }
        val revoked = a.controller.revokeDevice(b.senderId, recoveryCode)
        assertEquals(DeviceSyncOutcome.Ok, revoked.outcome, revoked.reason)
        assertEquals(2u, revoked.newEpoch)
        assertEquals(2, revoked.slotsPut, "fresh epoch-2 slots for A and C")
        assertTrue(revoked.skipped.isEmpty(), "A knows both remaining X25519 pubs: ${revoked.skipped}")
        assertNotNull(revoked.recoverySlot)
        assertEquals(168, revoked.recoverySlot.size)
        assertTrue(a.controller.store.pairedSenders().none { it.senderId.contentEquals(b.senderId) }, "B dropped from A's paired senders")
        assertContentEquals(a.workspaceKey(1u)!!.take(4).toByteArray(), b.workspaceKey(1u)!!.take(4).toByteArray(), "epoch-1 keys untouched")

        a.repo.upsertActivity(activity("act-2", "sealed at epoch 2"))
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)

        // C discovers its epoch-2 slot on its next ordinary round and syncs the new epoch.
        assertEquals(DeviceSyncOutcome.Ok, c.controller.syncInBackground().outcome)
        assertContentEquals(a.workspaceKey(2u)!!, c.workspaceKey(2u)!!, "C unwrapped its epoch-2 slot")
        assertEquals("sealed at epoch 2", c.repo.getActivity("act-2")?.name)

        // B probes the same epoch, finds no slot for itself, and opens nothing new — while the epoch-1
        // activity it already holds stays exactly as it was. Forward-only, honestly.
        assertEquals(DeviceSyncOutcome.Ok, b.controller.syncInBackground().outcome)
        assertNull(b.workspaceKey(2u), "B never got an epoch-2 key")
        assertNull(b.repo.getActivity("act-2"), "B cannot open the epoch-2 activity")
        assertEquals("before revocation", b.repo.getActivity("act-1")?.name)
    }

    @Test
    fun `recoverFromCode restores the rotated epoch on a fresh install from offline material alone`() {
        val relay = FakeRelayTransport()
        val (a, b, _) = pairedTrio(relay)
        val recoveryCode = ByteArray(16) { (0x55 + it).toByte() }
        val revoked = a.controller.revokeDevice(b.senderId, recoveryCode)
        assertEquals(DeviceSyncOutcome.Ok, revoked.outcome, revoked.reason)
        a.repo.upsertActivity(activity("act-9", "after rotation"))
        assertEquals(DeviceSyncOutcome.Ok, a.controller.syncInBackground().outcome)

        // A fresh install: new database, new device keys, sync still switched off. Only the offline
        // recovery material is in hand; the signer key (A's) was kept with it.
        val d = device("d", relay, randomStart = 1500, enabled = false)
        val (aEd, _) = a.publicKeys()
        val recoverySlot = revoked.recoverySlot!!
        val codeText = SyncRecoverySlot.encodeRecoveryCode(recoveryCode)

        val wrongCode = d.controller.recoverFromCode(
            SyncRecoverySlot.encodeRecoveryCode(ByteArray(16) { (0x66 + it).toByte() }), recoverySlot, aEd,
        )
        assertEquals(DeviceSyncOutcome.Rejected, wrongCode.outcome)
        assertTrue(wrongCode.reason!!.startsWith("UnwrapFailed"), wrongCode.reason)
        assertNull(d.workspaceKey(2u))

        val wrongSigner = d.controller.recoverFromCode(codeText, recoverySlot, b.publicKeys().first)
        assertEquals(DeviceSyncOutcome.Rejected, wrongSigner.outcome)
        assertTrue(wrongSigner.reason!!.startsWith("UnknownSigner"), wrongSigner.reason)
        assertNull(d.workspaceKey(2u))

        val recovered = d.controller.recoverFromCode(codeText, recoverySlot, aEd)
        assertEquals(DeviceSyncOutcome.Ok, recovered.outcome, recovered.reason)
        assertEquals(2u, recovered.epoch)
        assertContentEquals(a.workspaceKey(2u)!!, d.workspaceKey(2u)!!)

        // And the recovered device syncs the new epoch like any remaining device.
        d.settings.enabled = true
        d.settings.workspaceId = a.settings.workspaceId
        assertEquals(DeviceSyncOutcome.Ok, d.controller.syncInBackground().outcome)
        assertEquals("after rotation", d.repo.getActivity("act-9")?.name)
    }
}
