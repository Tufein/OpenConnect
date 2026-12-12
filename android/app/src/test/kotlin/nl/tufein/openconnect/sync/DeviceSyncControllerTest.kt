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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-C2: the device-sync controller over a fake relay — switch-off means literally nothing happens,
 * genesis bootstrap registers the sender and puts one self-slot, a lost vault workspace key is recovered by
 * unwrapping that slot again, and a workspace that already lives elsewhere is refused rather than split.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceSyncControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "device-sync-controller-test.db"
    private val opened = ArrayList<SqliteRepository>()

    private fun repo(): SqliteRepository {
        context.deleteDatabase(dbName)
        return SqliteRepository(context, name = dbName).also { opened += it }
    }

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

    /** The relay in memory: envelopes delegate to core's fake, slots and registrations are recorded verbatim. */
    private class FakeRelayTransport : RelayTransport {
        val envelopes = InMemorySyncTransport()
        val registered = ArrayList<Triple<String, String, UInt>>()
        val slots = ArrayList<ByteArray>()
        var slotPuts = 0
        var fetchSlotsCalls = 0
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
            registered += Triple(senderIdHex, pubkeyB64, epoch)
        }

        override fun putSlot(slot: ByteArray) {
            slotPuts++
            if (slots.none { it.contentEquals(slot) }) slots += slot.copyOf()
        }

        override fun fetchSlots(epoch: UInt): List<RelaySlot> {
            fetchSlotsCalls++
            return slots.map { RelaySlot(SyncBytes.hex(it.copyOfRange(12, 28)), epoch, it.copyOf()) }
        }

        fun totalCalls(): Int = registerAttempts + listAttempts + slotPuts + fetchSlotsCalls + envelopes.postAttempts
    }

    private var factoryCalls = 0

    private fun controller(
        repository: SqliteRepository,
        settings: FakeSettings,
        relay: FakeRelayTransport,
        address: String? = "https://my-own-server.example",
        token: String? = "a-phone-token",
        wanted: MutableList<Boolean> = ArrayList(),
    ): DeviceSyncController = DeviceSyncController(
        repo = repository,
        store = SqliteSyncStore(repository),
        settings = settings,
        address = { address },
        token = { token },
        transportFactory = {
            factoryCalls++
            relay
        },
        onBackgroundWanted = { wanted.add(it) },
        nowMs = { 20_000L },
        random = CounterRandom(100),
    )

    private fun activity(id: String = "act-1") = Activity(
        id = id,
        source = "test",
        name = "Run",
        sport = Sport.RUNNING,
        startTime = Instant.parse("2026-12-12T07:30:00Z"),
        durationS = 1800.0,
        distanceM = 5000.0,
        track = listOf(TrackPoint(time = Instant.parse("2026-12-12T07:30:00Z"), lat = 52.09, lon = 5.12)),
    )

    @Test
    fun `switched off means no transport, no keys and no network`() {
        val settings = FakeSettings(enabled = false)
        val relay = FakeRelayTransport()
        val device = controller(repo(), settings, relay)

        assertEquals(DeviceSyncOutcome.Disabled, device.syncInBackground().outcome)
        assertEquals(0, factoryCalls, "the transport was never even built")
        assertEquals(0, relay.totalCalls())
        assertNull(settings.signerSeedB64, "no keys are generated while off")
        assertNull(settings.workspaceId)
    }

    @Test
    fun `on but without a usable address or token is not configured, and never touches the relay`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        val repository = repo()

        assertEquals(DeviceSyncOutcome.NotConfigured, controller(repository, settings, relay, address = null).syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.NotConfigured, controller(repository, settings, relay, address = "http://plain.example").syncInBackground().outcome)
        assertEquals(DeviceSyncOutcome.NotConfigured, controller(repository, settings, relay, token = " ").syncInBackground().outcome)
        assertEquals(0, factoryCalls)
        assertEquals(0, relay.totalCalls())
    }

    @Test
    fun `genesis bootstrap registers this sender, puts one self slot, and pushes`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        val repository = repo()
        repository.upsertActivity(activity())
        val device = controller(repository, settings, relay)

        val result = device.syncInBackground()
        assertEquals(DeviceSyncOutcome.Ok, result.outcome)
        assertEquals(1, result.pushed)

        val seed = SyncBytes.unb64(settings.signerSeedB64!!)
        val ownPub = SyncKeyDerivation.edPublicKey(seed)
        val ownSenderHex = SyncBytes.hex(SyncEnvelope.senderId(ownPub))
        assertEquals(listOf(Triple(ownSenderHex, SyncBytes.b64(ownPub), 1u)), relay.registered)
        assertEquals(1, relay.slotPuts)
        assertEquals(1, relay.fetchSlotsCalls)

        val workspaceKey = SyncBytes.unb64(settings.workspaceKeyEpoch1B64!!)
        val unwrapped = SyncSlot.unwrap(relay.slots.single(), SyncBytes.unb64(settings.x25519PrivateB64!!)) { senderId ->
            if (senderId.contentEquals(SyncEnvelope.senderId(ownPub))) ownPub.copyOf() else null
        }
        assertTrue(workspaceKey.contentEquals(unwrapped.workspaceKey), "the vault key is the key the self slot carries")
        assertTrue(unwrapped.recipientId.contentEquals(SyncEnvelope.senderId(ownPub)))
        assertTrue(unwrapped.senderId.contentEquals(SyncEnvelope.senderId(ownPub)), "genesis: pairing sender is this device itself")

        assertNotNull(settings.workspaceId?.takeIf { it.matches(Regex("[0-9a-f]{32}")) }, "a 16-byte hex workspace id was generated")
        assertEquals(settings.workspaceId, device.store.workspaceId(), "and mirrored into the sync state")
        assertEquals(ownPub.toList(), device.store.senderPubFor(SyncEnvelope.senderId(ownPub))!!.toList(), "own pubkey is paired locally")

        // Second round: the envelope comes back as a duplicate, nothing new is pushed, and the slot is not fetched again.
        val second = device.syncInBackground()
        assertEquals(DeviceSyncOutcome.Ok, second.outcome)
        assertEquals(1, second.pulled)
        assertEquals(0, second.pushed)
        assertEquals(1, relay.slotPuts, "no second genesis slot")
        assertEquals(1, relay.fetchSlotsCalls, "the vault workspace key short-circuits the slot fetch")
    }

    @Test
    fun `a missing vault workspace key is recovered by unwrapping the existing self slot, not by minting a new one`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        val repository = repo()
        val device = controller(repository, settings, relay)
        assertEquals(DeviceSyncOutcome.Ok, device.syncInBackground().outcome)
        val originalKey = settings.workspaceKeyEpoch1B64

        settings.workspaceKeyEpoch1B64 = null
        assertEquals(DeviceSyncOutcome.Ok, device.syncInBackground().outcome)
        assertEquals(originalKey, settings.workspaceKeyEpoch1B64, "the same workspace key came back from the slot")
        assertEquals(1, relay.slotPuts, "no new slot was put")
        assertEquals(2, relay.fetchSlotsCalls)
    }

    @Test
    fun `slots exist but none is for this device means the workspace lives elsewhere, and pairing is not faked`() {
        val first = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        assertEquals(DeviceSyncOutcome.Ok, controller(repo(), first, relay).syncInBackground().outcome)
        val workspace = first.workspaceId

        val second = FakeSettings(enabled = true)
        second.workspaceId = workspace
        val result = controller(repo(), second, relay).syncInBackground()
        assertEquals(DeviceSyncOutcome.Rejected, result.outcome)
        assertEquals(1, relay.slotPuts, "no rival genesis slot was put")
        assertNull(second.workspaceKeyEpoch1B64, "and no workspace key was invented locally")
    }

    @Test
    fun `a self slot signed by another device does not unwrap as a genesis slot`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        val device = controller(repo(), settings, relay)
        assertEquals(DeviceSyncOutcome.Ok, device.syncInBackground().outcome)
        val ownPub = SyncKeyDerivation.edPublicKey(SyncBytes.unb64(settings.signerSeedB64!!))
        val ownXPub = SyncKeyDerivation.xPublicKey(SyncBytes.unb64(settings.x25519PrivateB64!!))

        relay.slots.clear()
        val otherSeed = ByteArray(32) { (0x40 + it).toByte() }
        relay.slots += SyncSlot.wrap(ByteArray(32) { 3 }, 1u, ownPub, ownXPub, otherSeed, CounterRandom(50))
        settings.workspaceKeyEpoch1B64 = null

        assertEquals(DeviceSyncOutcome.Rejected, device.syncInBackground().outcome)
        assertNull(settings.workspaceKeyEpoch1B64)
    }

    @Test
    fun `a 404 from the relay is its own outcome, not a crash and not a network shrug`() {
        val settings = FakeSettings(enabled = true)
        val relay = FakeRelayTransport()
        relay.failRegisterWith = SyncTransportException(SyncTransportFailure.NOT_FOUND, 404, "no token set on that server")
        assertEquals(DeviceSyncOutcome.RelayNotFound, controller(repo(), settings, relay).syncInBackground().outcome)
    }

    @Test
    fun `enable and disable persist the switch and ask for the job through the one seam`() {
        val settings = FakeSettings(enabled = false)
        val wanted = ArrayList<Boolean>()
        val device = controller(repo(), settings, FakeRelayTransport(), wanted = wanted)

        device.enable()
        assertTrue(settings.enabled)
        device.disable()
        assertEquals(false, settings.enabled)
        assertEquals(listOf(true, false), wanted)
    }
}
