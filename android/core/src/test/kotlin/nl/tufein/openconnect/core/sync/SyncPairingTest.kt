// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * M2 PR-D1: pairing between two virtual devices — a code made by the existing device plus the slot only
 * its live offer can make, accepted on the new device against the code's public key (never a registry) —
 * plus revocation by epoch rotation. Refusals stay distinct: fingerprint, signature, wrong recipient,
 * missing binding slot and malformed code are different reasons, asserted as such.
 */
class SyncPairingTest {
    private val wk1 = range(0x21, 32)
    private val wk2 = range(0x61, 32)
    private val seedA = range(0x10, 32)
    private val seedB = range(0x50, 32)
    private val seedC = range(0x90, 32)
    private val seedThird = range(0xd0, 32)
    private val edPubA = BcCurveOps.edPublicKey(seedA)
    private val edPubB = BcCurveOps.edPublicKey(seedB)
    private val edPubC = BcCurveOps.edPublicKey(seedC)
    private val edPubThird = BcCurveOps.edPublicKey(seedThird)
    private val xPrivA = range(0x20, 32)
    private val xPrivB = range(0x60, 32)
    private val xPrivC = range(0xa0, 32)
    private val xPubA = BcCurveOps.xPublicKey(xPrivA)
    private val xPubB = BcCurveOps.xPublicKey(xPrivB)
    private val xPubC = BcCurveOps.xPublicKey(xPrivC)
    private val senderA = SyncEnvelope.senderId(edPubA)
    private val senderB = SyncEnvelope.senderId(edPubB)
    private val senderC = SyncEnvelope.senderId(edPubC)
    private val ephPriv = range(0xe0, 32)
    private val nonce16 = range(0x11, 16)
    private val relayBase = "https://relay.example"

    private class QueueRandom(private val chunks: List<ByteArray>) : SecureRandom() {
        private var next = 0
        override fun nextBytes(bytes: ByteArray) {
            val chunk = chunks[next++]
            require(chunk.size == bytes.size) { "chunk of ${chunk.size} for a draw of ${bytes.size}" }
            chunk.copyInto(bytes)
        }
    }

    private class CounterRandom(start: Int) : SecureRandom() {
        private var counter = start
        override fun nextBytes(bytes: ByteArray) {
            counter++
            for (i in bytes.indices) bytes[i] = (counter * 31 + i).toByte()
        }
    }

    private class TestKeys(
        private val seed: ByteArray,
        private val workspaceKeys: Map<UInt, ByteArray>,
        override val currentEpoch: UInt,
        private val peers: Map<String, ByteArray>,
    ) : SyncKeys {
        override val ownSenderId: ByteArray = SyncEnvelope.senderId(BcCurveOps.edPublicKey(seed))
        override val signerSeed: ByteArray = seed.copyOf()

        override fun workspaceKeyFor(epoch: UInt): ByteArray? = workspaceKeys[epoch]?.copyOf()

        override fun senderPubFor(senderId: ByteArray): ByteArray? = peers[SyncHex.encode(senderId)]?.copyOf()
    }

    private fun range(from: Int, size: Int) = ByteArray(size) { (from + it).toByte() }

    private fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun fingerprintOf(pub: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(pub).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** A's offer for B with the ephemeral and nonce fixed, and the slot made from that same live offer. */
    private fun offerAndSlotForB(): Pair<PairingOffer, ByteArray> {
        val offer = SyncPairing.createPairingOffer(seedA, relayBase, xPubB, QueueRandom(listOf(ephPriv, nonce16)))
        val slot = offer.createPairingSlot(wk1, 1u, edPubB, QueueRandom(listOf(range(0x05, 12))))
        return offer to slot
    }

    private fun refusedPairing(reason: SyncPairingException.Reason, block: () -> Unit) {
        val error = assertFailsWith<SyncPairingException> { block() }
        assertEquals(reason, error.reason, error.message)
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

    /** A pairing code built by hand from field values, for tampering one field at a time. */
    private fun handCode(
        version: Int = 1,
        senderPub: ByteArray = edPubA,
        fingerprint: String = fingerprintOf(edPubA),
        nonce: ByteArray = nonce16,
        extraField: Boolean = false,
        omitNonce: Boolean = false,
    ): String {
        val json = buildJsonObject {
            put("v", version)
            put("relayBase", relayBase)
            put("senderEdPub", b64url(senderPub))
            put("fingerprint", fingerprint)
            if (!omitNonce) put("nonce", b64url(nonce))
            put("recipientXPub", b64url(xPubB))
            put("ephemeralXPub", b64url(BcCurveOps.xPublicKey(ephPriv)))
            if (extraField) put("extra", buildJsonArray { add("x") })
        }
        return b64url(json.toString().toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `the pairing code carries the frozen fields and the slot its offer makes unwraps on the new device`() {
        val (offer, slot) = offerAndSlotForB()
        val parsed = SyncPairing.parsePairingCode(offer.code)
        assertEquals(1, parsed.version)
        assertEquals(relayBase, parsed.relayBase)
        assertContentEquals(edPubA, parsed.senderEdPub)
        assertEquals(fingerprintOf(edPubA), parsed.fingerprint)
        assertEquals(64, parsed.fingerprint.length)
        assertContentEquals(nonce16, parsed.nonce)
        assertContentEquals(xPubB, parsed.recipientXPub)
        assertContentEquals(BcCurveOps.xPublicKey(ephPriv), parsed.ephemeralXPub)

        assertEquals(232, slot.size)
        val header = SyncSlot.headerOf(slot)
        assertNotNull(header)
        assertContentEquals(parsed.ephemeralXPub, header.ephemeralXPub, "the slot's ephemeral pub is the code's")

        val accepted = SyncPairing.acceptPairing(offer.code, xPrivB, edPubB, listOf(slot))
        assertEquals(1u, accepted.epoch)
        assertContentEquals(wk1, accepted.workspaceKey)
        assertContentEquals(senderA, accepted.senderId)
        assertContentEquals(edPubA, accepted.senderEdPub)
        assertContentEquals(senderB, accepted.recipientId)
        assertEquals(relayBase, accepted.relayBase)
        offer.wipe()
        val error = assertFailsWith<IllegalStateException> { offer.createPairingSlot(wk1, 1u, edPubB) }
        assertTrue(error.message!!.contains("wiped"), "a wiped offer makes no slot: ${error.message}")
    }

    @Test
    fun `two virtual devices sync through the engine after pairing, one activity each way`() {
        val (offer, slot) = offerAndSlotForB()
        val accepted = SyncPairing.acceptPairing(offer.code, xPrivB, edPubB, listOf(slot))
        offer.wipe()

        val transport = InMemorySyncTransport()
        var now = 1000L
        val peersA = mapOf(SyncHex.encode(senderA) to edPubA, SyncHex.encode(senderB) to edPubB)
        val peersB = mapOf(SyncHex.encode(senderA) to edPubA, SyncHex.encode(senderB) to edPubB)
        val repoA = InMemoryRepository()
        val storeA = InMemorySyncStore()
        storeA.putPairedSender(senderA, edPubA, xPubA)
        storeA.putPairedSender(senderB, edPubB, xPubB)
        val engineA = SyncEngine(repoA, storeA, transport, TestKeys(seedA, mapOf(1u to wk1), 1u, peersA), { now }, CounterRandom(100))

        val repoB = InMemoryRepository()
        val storeB = InMemorySyncStore()
        // Exactly what a pairing acceptance stores: the pairing sender by its code pub, X25519 pub null.
        storeB.putPairedSender(accepted.senderId, accepted.senderEdPub, null)
        storeB.putPairedSender(senderB, edPubB, xPubB)
        assertEquals(null, storeB.senderXPubFor(senderA), "a pairing code teaches no pairing-device X25519 pub")
        val engineB = SyncEngine(repoB, storeB, transport, TestKeys(seedB, mapOf(accepted.epoch to accepted.workspaceKey), 1u, peersB), { now }, CounterRandom(500))

        val act = activity("act-1", "run by A")
        repoA.upsertActivity(act)
        assertEquals(1, engineA.syncOnce().pushed)
        assertEquals(1, engineB.syncOnce().applied)
        assertEquals("run by A", repoB.getActivity("act-1")?.name)

        now = 2000L
        repoB.upsertActivity(act.copy(name = "edited by B"))
        assertEquals(1, engineB.syncOnce().pushed)
        engineA.syncOnce()
        assertEquals("edited by B", repoA.getActivity("act-1")?.name)
    }

    @Test
    fun `a replaced sender public key refuses on the fingerprint, a re-fingerprinted third device on the signature`() {
        val (offer, slot) = offerAndSlotForB()
        // Sender pub swapped, fingerprint still A's: the recomputation catches it at parse time.
        val swapped = handCode(senderPub = edPubThird)
        refusedPairing(SyncPairingException.Reason.FingerprintMismatch) { SyncPairing.parsePairingCode(swapped) }
        refusedPairing(SyncPairingException.Reason.FingerprintMismatch) {
            SyncPairing.acceptPairing(swapped, xPrivB, edPubB, listOf(slot))
        }
        // Sender pub swapped and fingerprint honestly recomputed for the third device: parse passes (the
        // code is self-consistent), but A's slot does not bind to that code — its header names A as sender,
        // the code names the third device — so acceptance refuses before any signature work. Trust roots
        // in the code, so the relay cannot have substituted its own device this way either.
        val thirdCode = handCode(senderPub = edPubThird, fingerprint = fingerprintOf(edPubThird))
        SyncPairing.parsePairingCode(thirdCode)
        refusedPairing(SyncPairingException.Reason.NoSlotForPairing) {
            SyncPairing.acceptPairing(thirdCode, xPrivB, edPubB, listOf(slot))
        }
        offer.wipe()
    }

    @Test
    fun `a slot signed by a third device or with a damaged signature refuses with bad signature`() {
        val (offer, slot) = offerAndSlotForB()
        // A slot the third device wrapped wholesale names the third device as sender in its header, so it
        // does not bind to A's code at all.
        val thirdSlot = SyncSlot.wrapWithEphemeral(
            wk1, 1u, edPubB, xPubB, seedThird, ephPriv, QueueRandom(listOf(range(0x07, 12))),
        )
        refusedPairing(SyncPairingException.Reason.NoSlotForPairing) {
            SyncPairing.acceptPairing(offer.code, xPrivB, edPubB, listOf(thirdSlot))
        }
        // But a slot whose header binds to the code (sender, recipient, ephemeral all A's pairing) yet was
        // signed by the third seed refuses on the signature itself, verified against the code's key.
        val forged = slot.copyOf(168) + BcCurveOps.edSign(seedThird, slot.copyOf(168))
        refusedPairing(SyncPairingException.Reason.BadSignature) {
            SyncPairing.acceptPairing(offer.code, xPrivB, edPubB, listOf(forged))
        }
        val damaged = slot.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        refusedPairing(SyncPairingException.Reason.BadSignature) {
            SyncPairing.acceptPairing(offer.code, xPrivB, edPubB, listOf(damaged))
        }
        offer.wipe()
    }

    @Test
    fun `a pairing for another device refuses wrong recipient and another slot does not bind`() {
        val (offerB, slotB) = offerAndSlotForB()
        refusedPairing(SyncPairingException.Reason.WrongRecipient) {
            SyncPairing.acceptPairing(offerB.code, xPrivC, edPubC, listOf(slotB))
        }
        // C's own pairing slot (different ephemeral, different recipient) handed to B with B's code.
        val offerC = SyncPairing.createPairingOffer(seedA, relayBase, xPubC, CounterRandom(40))
        val slotC = offerC.createPairingSlot(wk1, 1u, edPubC, CounterRandom(41))
        refusedPairing(SyncPairingException.Reason.NoSlotForPairing) {
            SyncPairing.acceptPairing(offerB.code, xPrivB, edPubB, listOf(slotC))
        }
        refusedPairing(SyncPairingException.Reason.NoSlotForPairing) {
            SyncPairing.acceptPairing(offerB.code, xPrivB, edPubB, emptyList())
        }
        offerB.wipe()
        offerC.wipe()
    }

    @Test
    fun `malformed codes refuse distinctly as bad code or bad version`() {
        val (offer, _) = offerAndSlotForB()
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode("not!base64url") }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode(offer.code + "=") }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode("") }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode(handCode(omitNonce = true)) }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode(handCode(extraField = true)) }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode(handCode(senderPub = edPubA.copyOf(31))) }
        refusedPairing(SyncPairingException.Reason.BadCode) { SyncPairing.parsePairingCode(handCode(nonce = nonce16.copyOf(15))) }
        refusedPairing(SyncPairingException.Reason.BadVersion) { SyncPairing.parsePairingCode(handCode(version = 2)) }
        refusedPairing(SyncPairingException.Reason.BadVersion) { SyncPairing.parsePairingCode(handCode(version = 0)) }
        offer.wipe()
    }

    @Test
    fun `revocation rotates to epoch 2 forward-only and the remaining devices sync there`() {
        // A pairs B and C in at epoch 1; A stores both X25519 pubs (its knows them from the offers).
        fun pairIn(recipientSeedEdPub: ByteArray, recipientXPub: ByteArray, recipientXRandom: Int): Pair<ByteArray, ByteArray> {
            val offer = SyncPairing.createPairingOffer(seedA, relayBase, recipientXPub, CounterRandom(recipientXRandom))
            val slot = offer.createPairingSlot(wk1, 1u, recipientSeedEdPub, CounterRandom(recipientXRandom + 1))
            offer.wipe()
            return offer.code.toByteArray(Charsets.UTF_8) to slot
        }
        val (codeB, slotB) = pairIn(edPubB, xPubB, 10)
        val (codeC, slotC) = pairIn(edPubC, xPubC, 20)
        val acceptedB = SyncPairing.acceptPairing(String(codeB, Charsets.UTF_8), xPrivB, edPubB, listOf(slotB))
        val acceptedC = SyncPairing.acceptPairing(String(codeC, Charsets.UTF_8), xPrivC, edPubC, listOf(slotC))
        assertContentEquals(wk1, acceptedB.workspaceKey)
        assertContentEquals(wk1, acceptedC.workspaceKey)

        // An epoch-1 envelope exists before the rotation.
        val epoch1Envelope = SyncEnvelope.seal("before revocation".toByteArray(Charsets.UTF_8), wk1, seedA, 1u, CounterRandom(90))

        // A revokes B: fresh epoch-2 slots for A and C (and a recovery slot). D is a leftover entry whose
        // X25519 pub was never stored: skipped with an explicit reason, not silently dropped.
        val seedD = range(0xb0, 32)
        val senderD = SyncEnvelope.senderId(BcCurveOps.edPublicKey(seedD))
        val recoveryCode = range(0x33, 16)
        val rotation = SyncPairing.rotateEpoch(
            newEpoch = 2u,
            remainingDevices = listOf(
                RemainingDevice(senderA, edPubA, xPubA),
                RemainingDevice(senderC, edPubC, xPubC),
                RemainingDevice(senderD, BcCurveOps.edPublicKey(seedD), null),
            ),
            revokerSeed32 = seedA,
            newWorkspaceKey32 = wk2,
            recoveryCodeBytes16 = recoveryCode,
            random = CounterRandom(700),
        )
        assertEquals(2u, rotation.newEpoch)
        assertContentEquals(wk2, rotation.newWorkspaceKey)
        assertEquals(listOf(senderA.toList(), senderC.toList()), rotation.slots.map { it.recipientId.toList() })
        assertEquals(listOf(senderD.toList()), rotation.skipped.map { it.recipientId.toList() })
        assertTrue(rotation.skipped.single().reason.contains("X25519 public key unknown"), rotation.skipped.single().reason)
        val recoverySlot = rotation.recoverySlot
        assertNotNull(recoverySlot)
        assertEquals(168, recoverySlot.size)
        val recovered = SyncRecoverySlot.unwrapRecovery(recoverySlot, recoveryCode) { id ->
            if (id.contentEquals(senderA)) edPubA.copyOf() else null
        }
        assertContentEquals(wk2, recovered.workspaceKey, "the rotation's recovery slot carries the new epoch key")

        val slotA2 = rotation.slots.single { it.recipientId.contentEquals(senderA) }.slot
        val slotC2 = rotation.slots.single { it.recipientId.contentEquals(senderC) }.slot
        val acceptedA2 = SyncPairing.acceptRotationSlot(slotA2, xPrivA, edPubA) { id ->
            if (id.contentEquals(senderA)) edPubA.copyOf() else null
        }
        assertContentEquals(wk2, acceptedA2.workspaceKey)
        val acceptedC2 = SyncPairing.acceptRotationSlot(slotC2, xPrivC, edPubC) { id ->
            if (id.contentEquals(senderA)) edPubA.copyOf() else null
        }
        assertContentEquals(wk2, acceptedC2.workspaceKey)
        assertEquals(2u, acceptedC2.epoch)

        // B has no epoch-2 slot: C's slot names C as recipient, so B refuses it as wrong-recipient (and a
        // direct unwrap attempt with B's key fails the tag), and an epoch-2 envelope does not open with
        // B's epoch-1-only keys — but the epoch-1 envelope B copied still opens. Forward-only.
        refusedPairing(SyncPairingException.Reason.WrongRecipient) {
            SyncPairing.acceptRotationSlot(slotC2, xPrivB, edPubB) { edPubA.copyOf() }
        }
        val directUnwrap = assertFailsWith<SyncSlotException> {
            SyncSlot.unwrap(slotC2, xPrivB) { edPubA.copyOf() }
        }
        assertEquals(SyncSlotException.Reason.UnwrapFailed, directUnwrap.reason)
        val openedByB = SyncEnvelope.open(
            epoch1Envelope,
            workspaceKeyFor = { epoch -> if (epoch == 1u) wk1.copyOf() else null },
            senderPubFor = { id -> if (id.contentEquals(senderA)) edPubA.copyOf() else null },
            highestEpochSeen = 1u,
        )
        assertEquals("before revocation", String(openedByB.plain, Charsets.UTF_8))
        val epoch2Envelope = SyncEnvelope.seal("after revocation".toByteArray(Charsets.UTF_8), wk2, seedA, 2u, CounterRandom(95))
        val wrongKey = assertFailsWith<SyncEnvelopeException> {
            SyncEnvelope.open(
                epoch2Envelope,
                workspaceKeyFor = { epoch -> if (epoch == 1u) wk1.copyOf() else null },
                senderPubFor = { id -> if (id.contentEquals(senderA)) edPubA.copyOf() else null },
                highestEpochSeen = 1u,
            )
        }
        assertEquals(SyncEnvelopeException.Reason.WrongKey, wrongKey.reason)

        // A and C sync at epoch 2 in both directions.
        val transport = InMemorySyncTransport()
        var now = 5000L
        val keysEpoch2 = mapOf(1u to wk1, 2u to wk2)
        val peers = mapOf(SyncHex.encode(senderA) to edPubA, SyncHex.encode(senderC) to edPubC)
        val repoA = InMemoryRepository()
        val storeA = InMemorySyncStore()
        storeA.putPairedSender(senderA, edPubA, xPubA)
        storeA.putPairedSender(senderC, edPubC, xPubC)
        val engineA = SyncEngine(repoA, storeA, transport, TestKeys(seedA, keysEpoch2, 2u, peers), { now }, CounterRandom(800))
        val repoC = InMemoryRepository()
        val storeC = InMemorySyncStore()
        storeC.putPairedSender(senderA, edPubA, null)
        storeC.putPairedSender(senderC, edPubC, xPubC)
        val engineC = SyncEngine(repoC, storeC, transport, TestKeys(seedC, keysEpoch2, 2u, peers), { now }, CounterRandom(900))

        val act = activity("act-2", "sealed at epoch 2 by A")
        repoA.upsertActivity(act)
        assertEquals(1, engineA.syncOnce().pushed)
        assertEquals(1, engineC.syncOnce().applied)
        assertEquals("sealed at epoch 2 by A", repoC.getActivity("act-2")?.name)

        now = 6000L
        repoC.upsertActivity(act.copy(name = "edited at epoch 2 by C"))
        assertEquals(1, engineC.syncOnce().pushed)
        engineA.syncOnce()
        assertEquals("edited at epoch 2 by C", repoA.getActivity("act-2")?.name)
    }

    @Test
    fun `rotation without a supplied key draws one and each slot unwraps to the result key`() {
        val rotation = SyncPairing.rotateEpoch(
            newEpoch = 3u,
            remainingDevices = listOf(RemainingDevice(senderA, edPubA, xPubA)),
            revokerSeed32 = seedA,
            newWorkspaceKey32 = null,
            recoveryCodeBytes16 = null,
            random = CounterRandom(1200),
        )
        assertEquals(3u, rotation.newEpoch)
        assertEquals(32, rotation.newWorkspaceKey.size)
        assertEquals(null, rotation.recoverySlot)
        assertEquals(1, rotation.slots.size)
        assertTrue(rotation.skipped.isEmpty())
        val accepted = SyncPairing.acceptRotationSlot(rotation.slots.single().slot, xPrivA, edPubA) { edPubA.copyOf() }
        assertContentEquals(rotation.newWorkspaceKey, accepted.workspaceKey)
    }

    @Test
    fun `rotation skips a device whose recipient id does not match its public key`() {
        val rotation = SyncPairing.rotateEpoch(
            newEpoch = 2u,
            remainingDevices = listOf(RemainingDevice(senderC, edPubB, xPubB)),
            revokerSeed32 = seedA,
            newWorkspaceKey32 = wk2,
            random = CounterRandom(1300),
        )
        assertEquals(0, rotation.slots.size)
        assertEquals(1, rotation.skipped.size)
        assertTrue(rotation.skipped.single().reason.contains("does not match"), rotation.skipped.single().reason)
    }
}
