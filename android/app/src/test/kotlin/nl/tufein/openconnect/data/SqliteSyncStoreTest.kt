package nl.tufein.openconnect.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.sync.InMemorySyncTransport
import nl.tufein.openconnect.core.sync.RelayEnvelope
import nl.tufein.openconnect.core.sync.SyncEngine
import nl.tufein.openconnect.core.sync.SyncEnvelope
import nl.tufein.openconnect.core.sync.SyncKeys
import nl.tufein.openconnect.core.sync.SyncKeyDerivation
import nl.tufein.openconnect.core.sync.SyncPayload
import nl.tufein.openconnect.core.sync.SyncRecordState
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-C2: the persistent sync store on the real database file. The heart of it is the atomicity proof: a
 * ledger write forced to fail halfway through applying one pulled envelope (after the repository upsert)
 * rolls the repository write, the ledger entry, the applied-message mark, the stamp and the cursor back
 * together, and the next round applies that same envelope cleanly — nothing is lost, nothing is half-applied.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SqliteSyncStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "sync-store-test.db"
    private val opened = ArrayList<SqliteRepository>()

    private val workspaceKey = ByteArray(32) { (0x20 + it).toByte() }
    private val seedA = ByteArray(32) { it.toByte() }
    private val seedB = ByteArray(32) { (0x80 + it).toByte() }
    private val senderA = SyncEnvelope.senderId(SyncKeyDerivation.edPublicKey(seedA))
    private val senderB = SyncEnvelope.senderId(SyncKeyDerivation.edPublicKey(seedB))

    private fun repo(): SqliteRepository {
        context.deleteDatabase(name)
        return SqliteRepository(context, name = name).also { opened += it }
    }

    private fun reopen(): SqliteRepository = SqliteRepository(context, name = name).also { opened += it }

    @Before
    fun clean() {
        context.deleteDatabase(name)
    }

    @After
    fun close() {
        opened.forEach { it.close() }
        opened.clear()
        context.deleteDatabase(name)
    }

    /** A store that can be told to fail its next ledger write, or its next applied-message mark, exactly once. */
    private class FailingStore(repo: SqliteRepository) : SqliteSyncStore(repo) {
        var failNextPutRecord = false
        var failNextMarkApplied = false

        override fun putRecord(record: SyncRecordState) {
            if (failNextPutRecord) {
                failNextPutRecord = false
                throw IllegalStateException("forced ledger failure")
            }
            super.putRecord(record)
        }

        override fun markMessageApplied(messageIdHex: String) {
            if (failNextMarkApplied) {
                failNextMarkApplied = false
                throw IllegalStateException("forced applied-mark failure")
            }
            super.markMessageApplied(messageIdHex)
        }
    }

    private class CounterRandom(start: Int) : SecureRandom() {
        private var counter = start
        override fun nextBytes(bytes: ByteArray) {
            counter++
            for (i in bytes.indices) bytes[i] = (counter * 31 + i).toByte()
        }
    }

    private fun keysFor(seed: ByteArray, peerSeeds: List<ByteArray>): SyncKeys {
        val peers = peerSeeds.associate { peerSeed ->
            val pub = SyncKeyDerivation.edPublicKey(peerSeed)
            SyncBytes.hex(SyncEnvelope.senderId(pub)) to pub
        }
        return object : SyncKeys {
            override val ownSenderId: ByteArray = SyncEnvelope.senderId(SyncKeyDerivation.edPublicKey(seed))
            override val signerSeed: ByteArray = seed.copyOf()
            override val currentEpoch: UInt = 1u

            override fun workspaceKeyFor(epoch: UInt): ByteArray? = if (epoch == 1u) workspaceKey.copyOf() else null

            override fun senderPubFor(senderId: ByteArray): ByteArray? = peers[SyncBytes.hex(senderId)]?.copyOf()
        }
    }

    private fun activity(id: String, name: String = "Run $id") = Activity(
        id = id,
        source = "test",
        name = name,
        sport = Sport.RUNNING,
        startTime = Instant.parse("2026-12-12T07:30:00Z"),
        durationS = 1800.0,
        distanceM = 5000.0,
        avgHr = 150,
        track = listOf(TrackPoint(time = Instant.parse("2026-12-12T07:30:00Z"), lat = 52.09, lon = 5.12, hr = 140)),
    )

    private fun sealedByA(payloadActivity: Activity, stampMs: Long): ByteArray {
        val payload = SyncPayload.encodeActivity(payloadActivity, stampMs, SyncBytes.hex(senderA), Instant.ofEpochMilli(stampMs))
        return SyncEnvelope.seal(payload, workspaceKey, seedA, 1u, CounterRandom(700))
    }

    @Test
    fun `ledger, applied messages, cursor, epoch, stamp and paired senders persist across a reopen`() {
        val repository = repo()
        val store = SqliteSyncStore(repository)
        val record = SyncRecordState(
            kind = "activity", id = "act-1", stampMs = 1234L,
            senderIdHex = SyncBytes.hex(senderA), messageIdHex = SyncBytes.hex(ByteArray(16) { 9 }),
            hashHex = SyncBytes.hex(ByteArray(32) { 7 }), deleted = false,
        )
        store.putRecord(record)
        store.markMessageApplied(record.messageIdHex)
        store.setCursor(41L)
        store.setHighestEpoch(3u)
        store.setLastStamp(999L)
        store.putSenderPub(senderA, SyncKeyDerivation.edPublicKey(seedA))
        store.setWorkspaceId("0123456789abcdef0123456789abcdef")
        repository.close()
        opened.remove(repository)

        val reopened = SqliteSyncStore(reopen())
        assertEquals(record, reopened.record("activity", "act-1"))
        assertEquals(listOf(record), reopened.records())
        assertTrue(reopened.isMessageApplied(record.messageIdHex.uppercase()), "hex case does not matter")
        assertEquals(setOf(record.messageIdHex), reopened.appliedMessages())
        assertEquals(41L, reopened.cursor())
        assertEquals(3u, reopened.highestEpoch())
        assertEquals(999L, reopened.lastStamp())
        assertEquals("0123456789abcdef0123456789abcdef", reopened.workspaceId())
        assertTrue(SyncKeyDerivation.edPublicKey(seedA).contentEquals(reopened.senderPubFor(senderA)!!))

        // Monotonic state never walks backwards, in memory or on disk.
        reopened.setCursor(3L)
        reopened.setHighestEpoch(1u)
        reopened.setLastStamp(1L)
        assertEquals(41L, reopened.cursor())
        assertEquals(3u, reopened.highestEpoch())
        assertEquals(999L, reopened.lastStamp())

        // A tombstone ledger entry reads back with no hash.
        val tombstone = record.copy(id = "act-2", hashHex = null, deleted = true, stampMs = 2000L)
        reopened.putRecord(tombstone)
        assertEquals(tombstone, reopened.record("activity", "act-2"))

        // M2 PR-C3: the ledger is kind-generic (one kind column), so a daily entry — id = its date — and a
        // sleep entry on the same date persist and read back beside the activity/tombstone entries.
        val dailyEntry = record.copy(kind = "daily", id = "2026-12-12", stampMs = 3000L)
        reopened.putRecord(dailyEntry)
        assertEquals(dailyEntry, reopened.record("daily", "2026-12-12"))
        val sleepEntry = record.copy(kind = "sleep", id = "2026-12-12", stampMs = 4000L)
        reopened.putRecord(sleepEntry)
        assertEquals(sleepEntry, reopened.record("sleep", "2026-12-12"))
        assertEquals(4, reopened.records().size)

        // clearAll wipes the sync tables with everything else.
        reopenedRepo().clearAll()
        assertEquals(emptyList(), reopened.records())
        assertTrue(reopened.appliedMessages().isEmpty())
        assertEquals(0L, reopened.cursor())
        assertNull(reopened.record("activity", "act-1"))
        assertNull(reopened.senderPubFor(senderA))
    }

    private fun reopenedRepo(): SqliteRepository = opened.last()

    @Test
    fun `a ledger failure halfway through applying a pulled envelope rolls everything back, and the next round applies it`() {
        val repository = repo()
        val store = FailingStore(repository)
        val transport = InMemorySyncTransport()
        val incoming = activity("act-1", name = "from A")
        val stampMs = 5_000L
        transport.inject(sealedByA(incoming, stampMs))
        val keys = keysFor(seedB, listOf(seedA, seedB))
        store.putSenderPub(senderA, SyncKeyDerivation.edPublicKey(seedA))
        val engine = SyncEngine(repository, store, transport, keys, nowMs = { 9_000L }, random = CounterRandom(900))

        store.failNextPutRecord = true
        assertFailsWith<IllegalStateException> { engine.syncOnce() }
        // The repository upsert happened before the ledger write failed — and is gone again with it.
        assertNull(repository.getActivity("act-1"), "the activity write rolled back with the ledger")
        assertNull(store.record("activity", "act-1"))
        assertTrue(store.appliedMessages().isEmpty(), "no applied-message row survived")
        assertEquals(0L, store.cursor(), "the cursor did not move")
        assertEquals(0L, store.lastStamp(), "the stamp did not move")
        assertEquals(0u, store.highestEpoch(), "the epoch did not move")

        val report = engine.syncOnce()
        assertEquals(1, report.pulled)
        assertEquals(1, report.applied)
        assertEquals("from A", repository.getActivity("act-1")?.name, "the same envelope applies cleanly on the next round")
        assertNotNull(store.record("activity", "act-1"))
        assertEquals(1L, store.cursor())
        assertEquals(stampMs, store.lastStamp())
        assertEquals(1u, store.highestEpoch())
        assertEquals(1, store.appliedMessages().size)

        // And a third round walks nothing new: cursor and dedupe together hold.
        assertEquals(0, engine.syncOnce().pulled)
    }

    @Test
    fun `a failure marking a pushed record applied rolls its ledger entry back too`() {
        val repository = repo()
        val store = FailingStore(repository)
        val transport = InMemorySyncTransport()
        val keys = keysFor(seedB, listOf(seedA, seedB))
        store.putSenderPub(senderA, SyncKeyDerivation.edPublicKey(seedA))
        store.putSenderPub(senderB, SyncKeyDerivation.edPublicKey(seedB))
        repository.upsertActivity(activity("act-9", name = "own run"))
        val engine = SyncEngine(repository, store, transport, keys, nowMs = { 10_000L }, random = CounterRandom(1200))

        store.failNextMarkApplied = true
        assertFailsWith<IllegalStateException> { engine.syncOnce() }
        assertEquals(1, transport.storedCount, "the envelope did reach the relay (the post is outside the transaction)")
        assertNull(store.record("activity", "act-9"), "but its ledger entry rolled back with the failed mark")
        assertTrue(store.appliedMessages().isEmpty())

        // The next round converges: it pulls its own envelope back (applying the same activity), which records
        // the hash, so nothing is pushed twice.
        val again = engine.syncOnce()
        assertEquals(1, again.pulled)
        assertEquals(0, again.pushed)
        assertNotNull(store.record("activity", "act-9"))
        assertEquals("own run", repository.getActivity("act-9")?.name)
    }

    @Test
    fun `dedupe survives closing and reopening the database`() {
        val repository = repo()
        val store = SqliteSyncStore(repository)
        val transport = InMemorySyncTransport()
        val incoming = activity("act-3", name = "persisted")
        transport.inject(sealedByA(incoming, 7_000L))
        val keys = keysFor(seedB, listOf(seedA, seedB))
        store.putSenderPub(senderA, SyncKeyDerivation.edPublicKey(seedA))
        SyncEngine(repository, store, transport, keys, nowMs = { 9_000L }, random = CounterRandom(300)).syncOnce()
        assertEquals("persisted", repository.getActivity("act-3")?.name)
        repository.close()
        opened.remove(repository)

        // A fresh repository and store on the same file: the cursor and the applied set are still there, so the
        // same relay answers nothing new and the activity is not applied twice.
        val reopenedRepo = reopen()
        val reopenedStore = SqliteSyncStore(reopenedRepo)
        assertEquals(1L, reopenedStore.cursor())
        assertEquals(1, reopenedStore.appliedMessages().size)
        val report = SyncEngine(reopenedRepo, reopenedStore, transport, keys, nowMs = { 9_500L }, random = CounterRandom(400)).syncOnce()
        assertEquals(0, report.pulled)
        assertEquals(0, report.applied)
        assertEquals("persisted", reopenedRepo.getActivity("act-3")?.name)
    }

    @Test
    fun `paired senders written in the pre-D1 shape stay readable and carry an X25519 pub when one is stored`() {
        // M2 PR-D1: entries written before D1 have no xpubkey_b64 and must read back with xPub null,
        // losing nothing; storing one survives a reopen and a later plain putSenderPub (bootstrap
        // re-registers every round).
        val repository = repo()
        val store = SqliteSyncStore(repository)
        val edPubA = SyncKeyDerivation.edPublicKey(seedA)
        val xPubA = SyncKeyDerivation.xPublicKey(ByteArray(32) { (0x61 + it).toByte() })

        store.putSenderPub(senderA, edPubA)
        val beforeD1 = store.pairedSenders().single()
        assertContentEquals(senderA, beforeD1.senderId)
        assertContentEquals(edPubA, beforeD1.edPub)
        assertNull(beforeD1.xPub, "a pre-D1 entry has no X25519 pub until a pairing teaches this device one")

        store.putPairedSender(senderA, edPubA, xPubA)
        repository.close()
        opened.remove(repository)

        val reopenedStore = SqliteSyncStore(reopen())
        val stored = reopenedStore.pairedSenders().single()
        assertContentEquals(edPubA, stored.edPub)
        assertContentEquals(xPubA, stored.xPub)
        assertContentEquals(edPubA, reopenedStore.senderPubFor(senderA))

        reopenedStore.putSenderPub(senderA, edPubA)
        assertContentEquals(xPubA, reopenedStore.pairedSenders().single().xPub, "re-registering keeps the stored X25519 pub")

        reopenedStore.removePairedSender(senderA)
        assertTrue(reopenedStore.pairedSenders().isEmpty())
        assertNull(reopenedStore.senderPubFor(senderA))
    }
}
