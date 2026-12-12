// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-C1: the engine over two virtual workspaces sharing one fake relay. Each device has its own
 * repository, store and keys — distinct sender seeds, so distinct sender ids, from fixed seeds through the
 * [SecureRandom] seam, as `SyncEnvelope` is sealed in tests — but the one shared workspace key both devices
 * open each other's envelopes with. Assertions are on repository end states, never on log text.
 */
class SyncEngineTest {
    private val workspaceKey = ByteArray(32) { (0x20 + it).toByte() }
    private val seedA = ByteArray(32) { it.toByte() }
    private val seedB = ByteArray(32) { (0x80 + it).toByte() }
    private val seedC = ByteArray(32) { (0x40 + it).toByte() }
    private val senderA = SyncEnvelope.senderId(BcCurveOps.edPublicKey(seedA))
    private val senderB = SyncEnvelope.senderId(BcCurveOps.edPublicKey(seedB))

    /** Every draw is the next counter's bytes, so a device's message ids and nonces are distinct and repeatable. */
    private class CounterRandom(start: Int) : SecureRandom() {
        private var counter = start
        override fun nextBytes(bytes: ByteArray) {
            counter++
            for (i in bytes.indices) bytes[i] = (counter * 31 + i).toByte()
        }
    }

    private class TestKeys(
        private val workspaceKey: ByteArray,
        override val signerSeed: ByteArray,
        private val peers: Map<String, ByteArray>,
    ) : SyncKeys {
        override val ownSenderId: ByteArray = SyncEnvelope.senderId(BcCurveOps.edPublicKey(signerSeed))
        override val currentEpoch: UInt = 1u

        override fun workspaceKeyFor(epoch: UInt): ByteArray? = if (epoch == currentEpoch) workspaceKey.copyOf() else null

        override fun senderPubFor(senderId: ByteArray): ByteArray? = peers[SyncHex.encode(senderId)]?.copyOf()
    }

    private class VirtualDevice(
        val repo: InMemoryRepository,
        val store: InMemorySyncStore,
        val keys: TestKeys,
        val engine: SyncEngine,
    ) {
        val senderHex: String get() = SyncHex.encode(keys.ownSenderId)
    }

    private fun device(
        seed: ByteArray,
        transport: SyncTransport,
        peerSeeds: List<ByteArray>,
        clock: () -> Long,
        randomStart: Int,
    ): VirtualDevice {
        val peers = peerSeeds.associate { peerSeed ->
            val pub = BcCurveOps.edPublicKey(peerSeed)
            SyncHex.encode(SyncEnvelope.senderId(pub)) to pub
        }
        val repo = InMemoryRepository()
        val store = InMemorySyncStore()
        peers.forEach { (hex, pub) -> store.putSenderPub(SyncHex.decode(hex, 16, "sender id"), pub) }
        val keys = TestKeys(workspaceKey, seed, peers)
        return VirtualDevice(repo, store, keys, SyncEngine(repo, store, transport, keys, clock, CounterRandom(randomStart)))
    }

    private fun deviceA(transport: SyncTransport, clock: () -> Long) = device(seedA, transport, listOf(seedA, seedB), clock, 100)
    private fun deviceB(transport: SyncTransport, clock: () -> Long) = device(seedB, transport, listOf(seedA, seedB), clock, 500)

    private fun daily(date: String = "2026-12-12", steps: Int = 10000) = DailySummary(
        date = LocalDate.parse(date),
        steps = steps,
        distanceM = 8000.0,
        activeKcal = 400,
        restingHr = 52,
        hrvMs = 60,
    )

    private fun sleep(date: String = "2026-12-12", durationS: Int = 28800) = SleepSummary(
        date = LocalDate.parse(date),
        durationS = durationS,
        deepS = 5400,
        lightS = 16200,
        remS = 5400,
        awakeS = 1800,
        score = 86,
        start = Instant.parse("2026-12-11T23:05:00Z"),
        end = Instant.parse("2026-12-12T07:05:00Z"),
    )

    private fun activity(id: String, name: String = "Run $id", distanceM: Double = 5000.0) = Activity(
        id = id,
        source = "test",
        name = name,
        sport = Sport.RUNNING,
        startTime = Instant.parse("2026-12-12T07:30:00Z"),
        durationS = 1800.0,
        distanceM = distanceM,
        avgHr = 150,
        track = listOf(TrackPoint(time = Instant.parse("2026-12-12T07:30:00Z"), lat = 52.09, lon = 5.12, hr = 140)),
    )

    /** A transport that fails the next post with a network error, or answers duplicate to the next one, once. */
    private class FlakyTransport(private val delegate: InMemorySyncTransport) : SyncTransport {
        var failNextPost = false
        var duplicateNextPost = false
        var attempts = 0
            private set

        override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> = delegate.listEnvelopes(after, limit)

        override fun postEnvelope(bytes: ByteArray): PostResult {
            attempts++
            if (failNextPost) {
                failNextPost = false
                throw IOException("no route to host")
            }
            if (duplicateNextPost) {
                duplicateNextPost = false
                return PostResult(seq = 99L, duplicate = true)
            }
            return delegate.postEnvelope(bytes)
        }
    }

    @Test
    fun `two virtual workspaces converge through put, edit, tombstone and restore`() {
        val transport = InMemorySyncTransport()
        var now = 1000L
        val clock = { now }
        val a = deviceA(transport, clock)
        val b = deviceB(transport, clock)
        val act = activity("act-1", name = "run by A")

        a.repo.upsertActivity(act)
        val sentA = a.engine.syncOnce()
        assertEquals(1, sentA.pushed)
        assertEquals(1, transport.storedCount)

        val pulledB = b.engine.syncOnce()
        assertEquals(1, pulledB.applied)
        val onB = b.repo.getActivity(act.id)
        assertNotNull(onB)
        assertEquals("run by A", onB.name)
        assertEquals(5000.0, onB.distanceM)
        assertEquals(Sport.RUNNING, onB.sport)
        assertEquals(1800.0, onB.durationS)

        now = 2000L
        b.repo.upsertActivity(act.copy(name = "edited by B", distanceM = 6000.0))
        assertEquals(1, b.engine.syncOnce().pushed)

        now = 3000L
        a.engine.syncOnce()
        assertEquals("edited by B", a.repo.getActivity(act.id)?.name)
        assertEquals(b.repo.getActivity(act.id), a.repo.getActivity(act.id), "A and B hold the same activity after the edit")

        now = 4000L
        assertTrue(a.repo.trashActivity(act.id, Instant.ofEpochMilli(now)))
        assertEquals(1, a.engine.syncOnce().pushed, "the trash goes out as a tombstone")
        b.engine.syncOnce()
        assertNull(b.repo.getActivity(act.id))
        assertEquals(listOf(act.id), b.repo.listTrash().map { it.activity.id })

        now = 5000L
        assertTrue(a.repo.restoreActivity(act.id))
        assertEquals(1, a.engine.syncOnce().pushed, "the restore goes out as a put again")
        b.engine.syncOnce()
        assertEquals("edited by B", b.repo.getActivity(act.id)?.name)
        assertTrue(b.repo.listTrash().isEmpty())
        assertEquals(a.repo.getActivity(act.id), b.repo.getActivity(act.id), "the end states are the same activity, active on both")
    }

    @Test
    fun `two virtual workspaces converge for daily and sleep, edits on B reaching A`() {
        val transport = InMemorySyncTransport()
        var now = 1000L
        val clock = { now }
        val a = deviceA(transport, clock)
        val b = deviceB(transport, clock)
        val day = daily(steps = 1000)
        val night = sleep(durationS = 3600)

        a.repo.upsertDaily(day)
        a.repo.upsertSleep(night)
        val sentA = a.engine.syncOnce()
        assertEquals(2, sentA.pushed, "one daily put and one sleep put")
        assertEquals(2, transport.storedCount)

        val pulledB = b.engine.syncOnce()
        assertEquals(2, pulledB.applied)
        val dayOnB = b.repo.listDaily(day.date, day.date).singleOrNull()
        val nightOnB = b.repo.listSleep(night.date, night.date).singleOrNull()
        assertNotNull(dayOnB)
        assertNotNull(nightOnB)
        assertEquals(1000, dayOnB.steps)
        assertEquals(3600, nightOnB.durationS)
        assertEquals(day, dayOnB, "B holds A's daily record whole")
        assertEquals(night, nightOnB, "B holds A's sleep record whole")

        // Unchanged records are not sent again, whichever kind they are.
        assertEquals(0, b.engine.syncOnce().pushed)

        now = 2000L
        b.repo.upsertDaily(day.copy(steps = 7777, restingHr = 49))
        b.repo.upsertSleep(night.copy(durationS = 7200, score = 91))
        assertEquals(2, b.engine.syncOnce().pushed, "both edits on B go out")

        now = 3000L
        a.engine.syncOnce()
        assertEquals(7777, a.repo.listDaily(day.date, day.date).single().steps, "A sees B's daily edit")
        assertEquals(49, a.repo.listDaily(day.date, day.date).single().restingHr)
        assertEquals(7200, a.repo.listSleep(night.date, night.date).single().durationS, "A sees B's sleep edit")
        assertEquals(91, a.repo.listSleep(night.date, night.date).single().score)
        assertEquals(
            b.repo.listDaily(day.date, day.date),
            a.repo.listDaily(day.date, day.date),
            "the end states are the same daily record on both",
        )
        assertEquals(
            b.repo.listSleep(night.date, night.date),
            a.repo.listSleep(night.date, night.date),
            "the end states are the same sleep record on both",
        )
        // The ledger keys the two kinds apart even though both records share the same date id.
        assertNotNull(a.store.record("daily", day.date.toString()))
        assertNotNull(a.store.record("sleep", night.date.toString()))

        // A fresh device that holds nothing yet pushes nothing for daily/sleep: absence is not a deletion.
        val emptyTransport = InMemorySyncTransport()
        val fresh = deviceB(emptyTransport, clock)
        assertEquals(0, fresh.engine.syncOnce().pushed)

        // And a device whose ledger knows both records but which locally holds neither (records gone)
        // sends no tombstone for them either: daily/sleep have none to send.
        b.repo.clearAll()
        assertEquals(0, b.engine.syncOnce().pushed, "no daily/sleep tombstone is ever pushed")
    }

    @Test
    fun `push sends only new or changed activities, by hash`() {
        val transport = InMemorySyncTransport()
        val device = deviceA(transport) { 1000L }
        device.repo.upsertActivity(activity("act-1"))
        device.repo.upsertActivity(activity("act-2"))
        assertEquals(2, device.engine.syncOnce().pushed)
        assertEquals(2, transport.storedCount)

        val again = device.engine.syncOnce()
        assertEquals(0, again.pushed, "unchanged activities are not sent again")
        assertEquals(2, transport.postAttempts)
        assertEquals(2, transport.storedCount)

        device.repo.upsertActivity(activity("act-1", name = "changed"))
        assertEquals(1, device.engine.syncOnce().pushed, "the changed one is sent, the other is not")
        assertEquals(3, transport.storedCount)
    }

    @Test
    fun `a network failure records no hash and the next tick sends again`() {
        val relay = InMemorySyncTransport()
        val flaky = FlakyTransport(relay)
        val device = deviceA(flaky) { 1000L }
        device.repo.upsertActivity(activity("act-1"))

        flaky.failNextPost = true
        val failed = device.engine.syncOnce()
        assertTrue(failed.pushFailed)
        assertEquals(0, failed.pushed)
        assertNull(device.store.record("activity", "act-1"), "no hash is recorded for a post that did not land")
        assertEquals(0, relay.storedCount)
        assertEquals(1, flaky.attempts)

        val retried = device.engine.syncOnce()
        assertEquals(false, retried.pushFailed)
        assertEquals(1, retried.pushed, "the next tick sends it again")
        assertEquals(2, flaky.attempts)
        assertEquals(1, relay.storedCount, "the relay's dedupe neighbour: one landing, counted once in storage")
        assertNotNull(device.store.record("activity", "act-1")?.hashHex)
    }

    @Test
    fun `a duplicate answer from the relay is a success and marks the ledger`() {
        val relay = InMemorySyncTransport()
        val flaky = FlakyTransport(relay)
        val device = deviceA(flaky) { 1000L }
        device.repo.upsertActivity(activity("act-1"))

        flaky.duplicateNextPost = true
        val report = device.engine.syncOnce()
        assertEquals(1, report.pushed)
        assertEquals(false, report.pushFailed)
        assertNotNull(device.store.record("activity", "act-1")?.hashHex, "duplicate 200 marks the ledger like any success")
        assertEquals(0, device.engine.syncOnce().pushed, "and it is not sent a third time")
    }

    @Test
    fun `a purged trash still sends its tombstone`() {
        val transport = InMemorySyncTransport()
        var now = 1000L
        val clock = { now }
        val a = deviceA(transport, clock)
        val b = deviceB(transport, clock)
        a.repo.upsertActivity(activity("act-1"))
        a.engine.syncOnce()
        b.engine.syncOnce()
        assertNotNull(b.repo.getActivity("act-1"))

        now = 2000L
        assertTrue(a.repo.trashActivity("act-1", Instant.ofEpochMilli(now)))
        assertEquals(listOf("act-1"), a.repo.purgeTrash(null), "purged for good before any sync tick")
        assertEquals(1, a.engine.syncOnce().pushed, "the ledger still owes the world a tombstone")
        b.engine.syncOnce()
        assertNull(b.repo.getActivity("act-1"))
        assertEquals(listOf("act-1"), b.repo.listTrash().map { it.activity.id })
    }

    @Test
    fun `a poisoned envelope between two valid ones is refused, counted, and walked past`() {
        val transport = InMemorySyncTransport()
        var now = 1000L
        val clock = { now }
        val a = deviceA(transport, clock)
        val b = deviceB(transport, clock)

        a.repo.upsertActivity(activity("act-1"))
        a.engine.syncOnce()

        // A sealed envelope for a third activity with one flipped ciphertext byte: the signature must refuse it.
        val poisonPayload = SyncPayload.encodeActivity(
            activity("act-poison"), 1500L, SyncHex.encode(senderA), Instant.ofEpochMilli(1500L),
        )
        val good = SyncEnvelope.seal(poisonPayload, workspaceKey, seedA, 1u, CounterRandom(900), ByteArray(16) { (0xe0 + it).toByte() })
        val poison = good.copyOf()
        poison[118] = (poison[118].toInt() xor 1).toByte()
        transport.inject(poison)

        now = 2000L
        a.repo.upsertActivity(activity("act-2"))
        a.engine.syncOnce()

        val report = b.engine.syncOnce()
        assertEquals(1, report.refused, "the poison is counted, not crashed on")
        assertEquals(2, report.applied, "both valid neighbours are applied")
        assertEquals(3L, b.store.cursor(), "the cursor walked past the poison")
        assertNotNull(b.repo.getActivity("act-1"))
        assertNotNull(b.repo.getActivity("act-2"))
        assertNull(b.repo.getActivity("act-poison"))
        assertTrue(b.repo.listTrash().none { it.activity.id == "act-poison" })
    }

    @Test
    fun `a poisoned envelope in a mixed stream is walked past, daily and sleep included`() {
        val transport = InMemorySyncTransport()
        var now = 1000L
        val clock = { now }
        val a = deviceA(transport, clock)
        val b = deviceB(transport, clock)

        a.repo.upsertDaily(daily(steps = 1111))
        a.engine.syncOnce()

        // A sealed sleep envelope with one flipped ciphertext byte, between the valid neighbours.
        val poisonPayload = SyncPayload.encodeSleep(
            sleep(durationS = 9999), 1500L, SyncHex.encode(senderA), Instant.ofEpochMilli(1500L),
        )
        val good = SyncEnvelope.seal(poisonPayload, workspaceKey, seedA, 1u, CounterRandom(910), ByteArray(16) { (0xd0 + it).toByte() })
        val poison = good.copyOf()
        poison[118] = (poison[118].toInt() xor 1).toByte()
        transport.inject(poison)

        now = 2000L
        a.repo.upsertSleep(sleep(durationS = 2222))
        a.repo.upsertActivity(activity("act-mixed"))
        a.engine.syncOnce()

        val report = b.engine.syncOnce()
        assertEquals(1, report.refused, "the poison is counted, not crashed on")
        assertEquals(3, report.applied, "the daily, sleep and activity neighbours are all applied")
        assertEquals(4L, b.store.cursor(), "the cursor walked past the poison in the mixed stream")
        assertEquals(1111, b.repo.listDaily(LocalDate.parse("2026-12-12"), LocalDate.parse("2026-12-12")).single().steps)
        assertEquals(2222, b.repo.listSleep(LocalDate.parse("2026-12-12"), LocalDate.parse("2026-12-12")).single().durationS)
        assertNotNull(b.repo.getActivity("act-mixed"))
        // The poisoned sleep record (9999) is nowhere: the valid 2222 stands for that date.
        assertTrue(b.repo.listSleep(LocalDate.MIN, LocalDate.of(2200, 1, 1)).none { it.durationS == 9999 })
    }

    @Test
    fun `the same messages in permuted, duplicated and replayed order converge per record`() {
        val sealRandom = CounterRandom(4000)
        fun senderHex(seed: ByteArray) = SyncHex.encode(SyncEnvelope.senderId(BcCurveOps.edPublicKey(seed)))
        fun put(id: String, name: String, stamp: Long, seed: ByteArray, messageByte: Int): ByteArray {
            val payload = SyncPayload.encodeActivity(activity(id, name), stamp, senderHex(seed), Instant.ofEpochMilli(stamp))
            return SyncEnvelope.seal(payload, workspaceKey, seed, 1u, sealRandom, ByteArray(16) { (messageByte + it).toByte() })
        }
        fun tombstone(id: String, stamp: Long, seed: ByteArray, messageByte: Int): ByteArray {
            val payload = SyncPayload.encodeTombstone(id, stamp, senderHex(seed), Instant.ofEpochMilli(stamp))
            return SyncEnvelope.seal(payload, workspaceKey, seed, 1u, sealRandom, ByteArray(16) { (messageByte + it).toByte() })
        }
        fun putDaily(date: String, steps: Int, stamp: Long, seed: ByteArray, messageByte: Int): ByteArray {
            val payload = SyncPayload.encodeDaily(daily(date, steps), stamp, senderHex(seed), Instant.ofEpochMilli(stamp))
            return SyncEnvelope.seal(payload, workspaceKey, seed, 1u, sealRandom, ByteArray(16) { (messageByte + it).toByte() })
        }
        fun putSleep(date: String, durationS: Int, stamp: Long, seed: ByteArray, messageByte: Int): ByteArray {
            val payload = SyncPayload.encodeSleep(sleep(date, durationS), stamp, senderHex(seed), Instant.ofEpochMilli(stamp))
            return SyncEnvelope.seal(payload, workspaceKey, seed, 1u, sealRandom, ByteArray(16) { (messageByte + it).toByte() })
        }

        // act-1: a newer put wins over an older put and an older tombstone arriving in any order.
        // act-2: a newer tombstone wins over an older put. act-3: a newer put revives over an older tombstone.
        // act-4: equal stamps — the greater sender id wins. act-5: equal stamp and sender — the greater message id wins.
        // daily/sleep (M2 PR-C3): the same rules per kind, keyed by date — a newer daily/sleep put wins, and the
        // equal-stamp tiebreaks (greater sender for daily, greater message for sleep) decide per kind too.
        val messages = listOf(
            put("act-1", "old", 1000L, seedA, 0x11),
            put("act-1", "new", 2000L, seedB, 0x22),
            tombstone("act-1", 1500L, seedA, 0x33),
            put("act-2", "gone soon", 1000L, seedA, 0x44),
            tombstone("act-2", 3000L, seedB, 0x55),
            tombstone("act-3", 1000L, seedB, 0x66),
            put("act-3", "revived", 2000L, seedA, 0x77),
            put("act-4", "from A", 5000L, seedA, 0x88),
            put("act-4", "from B", 5000L, seedB, 0x99),
            put("act-5", "low message", 6000L, seedA, 0x10),
            put("act-5", "high message", 6000L, seedA, 0x20),
            putDaily("2026-12-10", 1000, 1000L, seedA, 0x31),
            putDaily("2026-12-10", 2000, 2000L, seedB, 0x32),
            putSleep("2026-12-10", 1000, 1000L, seedA, 0x41),
            putSleep("2026-12-10", 8000, 3000L, seedB, 0x42),
            putDaily("2026-12-12", 1111, 5000L, seedA, 0x51),
            putDaily("2026-12-12", 2222, 5000L, seedB, 0x52),
            putSleep("2026-12-12", 1111, 6000L, seedA, 0x61),
            putSleep("2026-12-12", 2222, 6000L, seedA, 0x71),
        )
        val act4Winner = if (SyncHex.compareUnsigned(senderA, senderB) > 0) "from A" else "from B"
        val dailyTieWinnerSteps = if (SyncHex.compareUnsigned(senderA, senderB) > 0) 1111 else 2222
        val expected = mapOf(
            "act-1" to "present:new",
            "act-2" to "deleted",
            "act-3" to "present:revived",
            "act-4" to "present:$act4Winner",
            "act-5" to "present:high message",
            "daily:2026-12-10" to "present:2000",
            "sleep:2026-12-10" to "present:8000",
            "daily:2026-12-12" to "present:$dailyTieWinnerSteps",
            "sleep:2026-12-12" to "present:2222",
        )
        val ids = listOf("act-1", "act-2", "act-3", "act-4", "act-5")

        fun endState(repo: InMemoryRepository): Map<String, String> =
            ids.associateWith { id ->
                repo.getActivity(id)?.let { "present:${it.name}" } ?: "deleted"
            } + listOf("2026-12-10", "2026-12-12").flatMap { date ->
                val day = LocalDate.parse(date)
                listOf(
                    "daily:$date" to (repo.listDaily(day, day).singleOrNull()?.let { "present:${it.steps}" } ?: "deleted"),
                    "sleep:$date" to (repo.listSleep(day, day).singleOrNull()?.let { "present:${it.durationS}" } ?: "deleted"),
                )
            }

        val permutations = listOf(
            messages,
            messages.reversed(),
            messages.shuffled(Random(42)),
            messages.drop(4) + messages.take(4),
        )
        val endStates = mutableListOf<Map<String, String>>()
        for ((index, permutation) in permutations.withIndex()) {
            val transport = InMemorySyncTransport()
            permutation.forEach { transport.postEnvelope(it) }
            // A duplicate post (the relay answers the original sequence) and two replays under new sequences.
            assertTrue(transport.postEnvelope(permutation.first()).duplicate)
            transport.inject(permutation.first())
            transport.inject(permutation.last())

            val receiver = device(seedC, transport, listOf(seedA, seedB, seedC), { 0L }, 700 + index)
            val report = receiver.engine.syncOnce()
            assertEquals(0, report.refused, "permutation $index refuses nothing")
            assertEquals(0, report.pushed, "permutation $index pushes nothing back: the winners' hashes match")
            endStates += endState(receiver.repo)
            assertEquals(expected, endStates.last(), "permutation $index ends where the conflict rule says")
        }
        assertTrue(endStates.all { it == endStates.first() }, "every order ends at the same end state")
    }

    @Test
    fun `two empty workspaces stay empty and in step`() {
        val transport = InMemorySyncTransport()
        val a = deviceA(transport) { 1000L }
        val b = deviceB(transport) { 1000L }
        val reportA = a.engine.syncOnce()
        val reportB = b.engine.syncOnce()
        assertEquals(0, reportA.pulled + reportA.pushed)
        assertEquals(0, reportB.pulled + reportB.pushed)
        assertEquals(0, transport.storedCount)
        for (repo in listOf(a.repo, b.repo)) {
            assertTrue(repo.listActivities(limit = Int.MAX_VALUE).isEmpty())
            assertTrue(repo.listTrash().isEmpty())
        }
        assertEquals(a.store.cursor(), b.store.cursor())
    }

    @Test
    fun `sealing needs the shared workspace key the other device actually has`() {
        // The setup guard for the story above: a device with a different workspace key opens nothing,
        // refused by the envelope, never applied.
        val transport = InMemorySyncTransport()
        val a = deviceA(transport) { 1000L }
        val foreignKey = ByteArray(32) { (0xa0 + it).toByte() }
        val peers = listOf(seedA, seedB).associate { seed ->
            val pub = BcCurveOps.edPublicKey(seed)
            SyncHex.encode(SyncEnvelope.senderId(pub)) to pub
        }
        val repo = InMemoryRepository()
        val store = InMemorySyncStore()
        val keys = TestKeys(foreignKey, seedB, peers)
        val foreign = SyncEngine(repo, store, transport, keys, { 1000L }, CounterRandom(1))

        a.repo.upsertActivity(activity("act-1"))
        a.engine.syncOnce()
        val report = foreign.syncOnce()
        assertEquals(1, report.refused)
        assertEquals(0, report.applied)
        assertNull(repo.getActivity("act-1"))
    }
}
