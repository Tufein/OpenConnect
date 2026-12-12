// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * M2 PR-A: the OCSYNC envelope of docs/SYNC-PROTOCOL.md, mirrored on the OCENC reject cases of
 * `BackupCryptoTest` plus the sync refusals: a tampered byte anywhere is refused before anything is
 * decrypted, the signature is checked before the message key is unwrapped, and a rolled-back epoch or an
 * unknown sender says so distinctively. The golden below is made by Python with the constants in
 * `tests/unit/test_sync_envelope_vectors.py`; that file reseals the same bytes and opens this golden.
 */
class SyncEnvelopeTest {
    private val workspaceKey = ByteArray(32) { (0x20 + it).toByte() }
    private val otherWorkspaceKey = ByteArray(32) { (0xa0 + it).toByte() }
    private val signerSeed = ByteArray(32) { it.toByte() }
    private val otherSeed = ByteArray(32) { (0x80 + it).toByte() }
    private val signerPub = BcCurveOps.edPublicKey(signerSeed)
    private val signerId = SyncEnvelope.senderId(signerPub)
    private val plain = "hello cercis sync envelope".toByteArray()

    /** Every random draw is the same byte, so a seal with this source is repeatable (the BackupCrypto pattern). */
    private val fillRandom = object : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            bytes.fill(7)
        }
    }

    /** Hands out the given chunks in order, one per draw, so a seal can be reproduced byte for byte. */
    private class QueueRandom(private val chunks: List<ByteArray>) : SecureRandom() {
        private var next = 0
        override fun nextBytes(bytes: ByteArray) {
            val chunk = chunks[next++]
            require(chunk.size == bytes.size) { "chunk of ${chunk.size} for a draw of ${bytes.size}" }
            chunk.copyInto(bytes)
        }
    }

    private fun seal(
        data: ByteArray = plain,
        seed: ByteArray = signerSeed,
        epoch: UInt = 1u,
        random: SecureRandom = fillRandom,
        messageId: ByteArray? = null,
    ) = SyncEnvelope.seal(data, workspaceKey, seed, epoch, random, messageId)

    private fun open(
        bytes: ByteArray,
        key: ByteArray? = workspaceKey,
        pub: ByteArray? = signerPub,
        highest: UInt = 0u,
    ) = SyncEnvelope.open(bytes, { key }, { pub }, highest)

    private fun refused(bytes: ByteArray, reason: SyncEnvelopeException.Reason, highest: UInt = 0u, pub: ByteArray? = signerPub) {
        val error = assertFailsWith<SyncEnvelopeException> { open(bytes, pub = pub, highest = highest) }
        assertEquals(reason, error.reason, error.message)
    }

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun range(from: Int, size: Int) = ByteArray(size) { (from + it).toByte() }

    @Test
    fun `the overhead is 198 bytes and an empty payload opens empty`() {
        assertEquals(plain.size + SyncEnvelope.OVERHEAD, seal().size)
        val empty = seal(ByteArray(0))
        assertEquals(SyncEnvelope.OVERHEAD, empty.size)
        assertContentEquals(ByteArray(0), open(empty).plain)
    }

    @Test
    fun `what is sealed comes back, fixed and random`() {
        val opened = open(seal())
        assertContentEquals(plain, opened.plain)
        assertEquals(1u, opened.epoch)
        assertContentEquals(signerId, opened.senderId)
        assertContentEquals(plain, open(SyncEnvelope.seal(plain, workspaceKey, signerSeed, 1u)).plain, "with the default random source")
        assertFalse(String(seal(), Charsets.ISO_8859_1).contains("hello cercis"), "the payload is not readable in the envelope")
    }

    @Test
    fun `every envelope gets its own message id and nonces, and both open`() {
        val a = SyncEnvelope.seal(plain, workspaceKey, signerSeed, 1u)
        val b = SyncEnvelope.seal(plain, workspaceKey, signerSeed, 1u)
        assertNotEquals(a.toList(), b.toList())
        // message_id at 12, payload nonce at 44, wrap nonce at 58: fresh per envelope.
        for ((at, size) in listOf(12 to 16, 44 to 12, 58 to 12)) {
            assertNotEquals(a.copyOfRange(at, at + size).toList(), b.copyOfRange(at, at + size).toList(), "bytes $at..${at + size}")
        }
        assertContentEquals(plain, open(a).plain)
        assertContentEquals(plain, open(b).plain)
    }

    @Test
    fun `the same fixed random source seals the same envelope twice`() {
        assertContentEquals(seal(), seal(), "with a fixed source the envelope is fixed")
    }

    @Test
    fun `a damaged header never opens`() {
        val sealed = seal()
        fun damaged(at: Int, value: Int? = null): ByteArray {
            val copy = sealed.copyOf()
            copy[at] = if (value != null) value.toByte() else (copy[at].toInt() xor 1).toByte()
            return copy
        }
        // One bit per region of the header, and the version/suite/header-length fields at their wrong values.
        // The sender lookup answers the signer's key throughout, so these fail on the signature the header breaks.
        refused(damaged(0), SyncEnvelopeException.Reason.BadMagic)
        refused(damaged(6, 0), SyncEnvelopeException.Reason.BadVersion)
        refused(damaged(6, 2), SyncEnvelopeException.Reason.BadVersion)
        refused(damaged(7, 0), SyncEnvelopeException.Reason.BadSuite)
        refused(damaged(7, 2), SyncEnvelopeException.Reason.BadSuite)
        refused(damaged(57), SyncEnvelopeException.Reason.Truncated, )
        refused(damaged(8), SyncEnvelopeException.Reason.BadSignature) // epoch byte: a bigger epoch, so not a rollback
        refused(damaged(28), SyncEnvelopeException.Reason.BadSignature) // sender_id
        refused(damaged(44), SyncEnvelopeException.Reason.BadSignature) // payload nonce
        refused(damaged(58), SyncEnvelopeException.Reason.BadSignature) // wrap nonce
    }

    @Test
    fun `a damaged ciphertext, tag or signature is refused on the signature, before any decryption`() {
        val sealed = seal()
        // Ciphertext starts at 118 and its tag ends right before the 64-byte signature; flipping any of them
        // breaks the signature over everything before it, which is checked first, so this is BadSignature
        // and never a guess at decrypting.
        for (at in listOf(118, sealed.size - 65, sealed.size - 1)) {
            val damaged = sealed.copyOf()
            damaged[at] = (damaged[at].toInt() xor 1).toByte()
            refused(damaged, SyncEnvelopeException.Reason.BadSignature)
        }
    }

    @Test
    fun `an envelope signed by another device does not verify against this signer`() {
        val byOther = seal(seed = otherSeed)
        refused(byOther, SyncEnvelopeException.Reason.BadSignature)
        // It does open against its own signer's key, so the refusal above is the signature, not the seal.
        assertContentEquals(plain, open(byOther, pub = BcCurveOps.edPublicKey(otherSeed)).plain)
    }

    @Test
    fun `an unknown sender is refused distinctively before the signature is even asked for`() {
        val error = assertFailsWith<SyncEnvelopeException> { open(seal(), pub = null) }
        assertEquals(SyncEnvelopeException.Reason.UnknownSender, error.reason, error.message)
    }

    @Test
    fun `a rolled back epoch is refused and the same epoch is fine`() {
        val sealed = seal(epoch = 1u)
        refused(sealed, SyncEnvelopeException.Reason.RollbackEpoch, highest = 2u)
        assertContentEquals(plain, open(sealed, highest = 1u).plain, "an equal epoch is not a rollback")
        assertFailsWith<IllegalArgumentException> { seal(epoch = 0u) }
    }

    @Test
    fun `the wrong workspace key unwraps nothing and says so`() {
        val error = assertFailsWith<SyncEnvelopeException> { open(seal(), key = otherWorkspaceKey) }
        assertEquals(SyncEnvelopeException.Reason.UnwrapFailed, error.reason, error.message)
        val noKey = assertFailsWith<SyncEnvelopeException> { open(seal(), key = null) }
        assertEquals(SyncEnvelopeException.Reason.WrongKey, noKey.reason, noKey.message)
    }

    @Test
    fun `a cut short envelope is refused`() {
        assertEquals(
            SyncEnvelopeException.Reason.Truncated,
            assertFailsWith<SyncEnvelopeException> { open(seal(ByteArray(0)).copyOf(197)) }.reason,
        )
        assertEquals(
            SyncEnvelopeException.Reason.Truncated,
            assertFailsWith<SyncEnvelopeException> { open(ByteArray(0)) }.reason,
        )
        // Cut in the middle of the ciphertext the signature window shifts, so this refuses as a bad signature.
        val cut = seal().copyOf(seal().size - 3)
        assertFailsWith<SyncEnvelopeException> { open(cut) }
        // Not an envelope at all.
        assertEquals(
            SyncEnvelopeException.Reason.BadMagic,
            assertFailsWith<SyncEnvelopeException> { open(ByteArray(300)) }.reason,
        )
    }

    @Test
    fun `a file made by another implementation still opens`() {
        // Made with Python (cryptography: Ed25519, X25519-free AES-256-GCM) from the layout in
        // docs/SYNC-PROTOCOL.md, with the constants in tests/unit/test_sync_envelope_vectors.py:
        // workspace key 20..3f, signer seed 00..1f, epoch 1, message id 40..4f, message key 70..8f,
        // payload nonce 50..5b, wrap nonce 60..6b (drawn in that order), payload "hello cercis sync envelope".
        val golden = hex(
            "4f4353594e43010100000001404142434445464748494a4b4c4d4e4f56475aa75463474c0285df5dbf2bcab75" +
                "05152535455565758595a5b003a606162636465666768696a6b92e5dfd887a50d22813d1dc769370d06f2861981c588de4e832e33e3035c3db25816b1b36494ac1901ad50c70cd5db2b9326be3b2a21d50e27795e12909fc0cc3140f3c3619e2384a7e9139ccf54c900c9b58fea97ea6291fd28147fb219d52c32f7048ba581f63814a8ae1a81e6cf78e0d9d42510528bf35b56d90bb976b7eed6ed899cbefdd7f69d84847f8aca2cf3e81f6559daf43208f60a",
        )
        val opened = open(golden)
        assertContentEquals(plain, opened.plain)
        assertEquals(1u, opened.epoch)
        assertContentEquals(range(0x40, 16), opened.messageId)
        assertContentEquals(hex("56475aa75463474c0285df5dbf2bcab7"), opened.senderId, "sender_id in the golden")
        // Resealing with the same fixed draws gives the same bytes back: the agreement runs both ways.
        val resealed = SyncEnvelope.seal(
            plain, workspaceKey, signerSeed, 1u,
            random = QueueRandom(listOf(range(0x70, 32), range(0x50, 12), range(0x60, 12))),
            messageId = range(0x40, 16),
        )
        assertContentEquals(golden, resealed, "resealed with Python's fixed inputs")
    }

    @Test
    fun `sealing needs full size keys and a sixteen byte message id`() {
        assertFailsWith<IllegalArgumentException> { SyncEnvelope.seal(plain, ByteArray(31), signerSeed, 1u) }
        assertFailsWith<IllegalArgumentException> { SyncEnvelope.seal(plain, workspaceKey, ByteArray(31), 1u) }
        assertFailsWith<IllegalArgumentException> { SyncEnvelope.seal(plain, workspaceKey, signerSeed, 1u, fillRandom, ByteArray(15)) }
    }
}
