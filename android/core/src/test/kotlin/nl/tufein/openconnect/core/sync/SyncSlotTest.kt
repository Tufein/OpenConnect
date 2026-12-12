// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * M2 PR-A: the per-device slot of docs/SYNC-PROTOCOL.md. The pairing device's signature is verified before
 * any key agreement, an all-zero agreement (a small-order peer public key) is refused before any unwrap, and
 * a slot made for another device or by an unknown pairing device unwraps nothing. Both goldens below are made
 * by Python with the constants in `tests/unit/test_sync_envelope_vectors.py`; that file rewraps the same
 * bytes and unwraps these goldens.
 */
class SyncSlotTest {
    private val workspaceKey = ByteArray(32) { (0x21 + it).toByte() }
    private val pairingSeed = ByteArray(32) { (0x80 + it).toByte() }
    private val pairingPub = BcCurveOps.edPublicKey(pairingSeed)
    private val recipientEdSeed = ByteArray(32) { (0xa0 + it).toByte() }
    private val recipientEdPub = BcCurveOps.edPublicKey(recipientEdSeed)
    private val recipientXPriv = ByteArray(32) { (0xc0 + it).toByte() }
    private val recipientXPub = BcCurveOps.xPublicKey(recipientXPriv)
    private val epoch = 1u

    /** Hands out the given chunks in order, one per draw, so a wrap can be reproduced byte for byte. */
    private class QueueRandom(private val chunks: List<ByteArray>) : SecureRandom() {
        private var next = 0
        override fun nextBytes(bytes: ByteArray) {
            val chunk = chunks[next++]
            require(chunk.size == bytes.size) { "chunk of ${chunk.size} for a draw of ${bytes.size}" }
            chunk.copyInto(bytes)
        }
    }

    private fun wrap(
        ws: ByteArray = workspaceKey,
        atEpoch: UInt = epoch,
        recipEdPub: ByteArray = recipientEdPub,
        recipXPub: ByteArray = recipientXPub,
        bySeed: ByteArray = pairingSeed,
        ephPriv: ByteArray = range(0xe0, 32),
        wrapNonce: ByteArray = range(0x05, 12),
    ) = SyncSlot.wrap(ws, atEpoch, recipEdPub, recipXPub, bySeed, QueueRandom(listOf(ephPriv, wrapNonce)))

    private fun unwrap(
        slot: ByteArray,
        priv: ByteArray = recipientXPriv,
        pub: ByteArray? = pairingPub,
    ) = SyncSlot.unwrap(slot, priv) { pub }

    private fun refused(slot: ByteArray, reason: SyncSlotException.Reason, priv: ByteArray = recipientXPriv, pub: ByteArray? = pairingPub) {
        val error = assertFailsWith<SyncSlotException> { unwrap(slot, priv, pub) }
        assertEquals(reason, error.reason, error.message)
    }

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun range(from: Int, size: Int) = ByteArray(size) { (from + it).toByte() }

    @Test
    fun `a slot made by the pairing device unwraps on the recipient device`() {
        val slot = wrap()
        assertEquals(232, slot.size)
        val unwrapped = unwrap(slot)
        assertEquals(epoch, unwrapped.epoch)
        assertContentEquals(workspaceKey, unwrapped.workspaceKey)
        assertContentEquals(SyncEnvelope.senderId(pairingPub), unwrapped.senderId)
        assertContentEquals(SyncEnvelope.senderId(recipientEdPub), unwrapped.recipientId)
    }

    @Test
    fun `a device can make a slot for itself`() {
        // The pairing device is the recipient: shifter of both hats, the same wrap and unwrap.
        val slot = wrap(recipEdPub = recipientEdPub, bySeed = recipientEdSeed)
        val unwrapped = unwrap(slot, pub = recipientEdPub)
        assertContentEquals(workspaceKey, unwrapped.workspaceKey)
        assertContentEquals(SyncEnvelope.senderId(recipientEdPub), unwrapped.senderId)
        assertContentEquals(unwrapped.senderId, unwrapped.recipientId, "a self slot names the same device twice")
    }

    @Test
    fun `a damaged signature is refused`() {
        val damaged = wrap().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        refused(damaged, SyncSlotException.Reason.BadSignature)
    }

    @Test
    fun `the wrong recipient private key unwraps nothing`() {
        val wrongPriv = ByteArray(32) { (0x30 + it).toByte() }
        refused(wrap(), SyncSlotException.Reason.UnwrapFailed, priv = wrongPriv)
    }

    @Test
    fun `a small order peer public key is refused on the zero agreement before any unwrap`() {
        // A slot whose ephemeral public key is all zero bytes: the pairing device's signature is valid (this
        // test signs it with the pairing seed), so the refusal is the agreement, not the signature.
        val crafted = wrap().copyOf(168)
        ByteArray(32).copyInto(crafted, 76)
        val slot = crafted + BcCurveOps.edSign(pairingSeed, crafted)
        refused(slot, SyncSlotException.Reason.ZeroAgreement)
        // And wrapping for a small-order recipient public key is refused on the sender side too.
        val error = assertFailsWith<SyncSlotException> { wrap(recipXPub = ByteArray(32)) }
        assertEquals(SyncSlotException.Reason.ZeroAgreement, error.reason, error.message)
    }

    @Test
    fun `a tampered epoch breaks the pairing signature`() {
        val damaged = wrap()
        damaged[8] = (damaged[8].toInt() xor 1).toByte() // the high epoch byte: a huge epoch, still signed for epoch 1
        refused(damaged, SyncSlotException.Reason.BadSignature)
    }

    @Test
    fun `a cut short slot and wrong magic version or suite are refused`() {
        refused(wrap().copyOf(231), SyncSlotException.Reason.Truncated)
        refused(ByteArray(0), SyncSlotException.Reason.Truncated)
        fun damaged(at: Int, value: Int? = null): ByteArray {
            val copy = wrap()
            copy[at] = if (value != null) value.toByte() else (copy[at].toInt() xor 1).toByte()
            return copy
        }
        refused(damaged(0), SyncSlotException.Reason.BadMagic)
        refused(damaged(6, 0), SyncSlotException.Reason.BadVersion)
        refused(damaged(6, 2), SyncSlotException.Reason.BadVersion)
        refused(damaged(7, 0), SyncSlotException.Reason.BadSuite)
        refused(damaged(7, 2), SyncSlotException.Reason.BadSuite)
        refused(damaged(11, 0), SyncSlotException.Reason.BadEpoch) // the low epoch byte to zero: epoch 0 does not exist
    }

    @Test
    fun `an unknown pairing sender is refused before any key agreement`() {
        val error = assertFailsWith<SyncSlotException> { unwrap(wrap(), pub = null) }
        assertEquals(SyncSlotException.Reason.UnknownSender, error.reason, error.message)
        // Even a slot whose agreement would be zero: the sender check comes first.
        val crafted = wrap().copyOf(168)
        ByteArray(32).copyInto(crafted, 76)
        val slot = crafted + BcCurveOps.edSign(pairingSeed, crafted)
        refused(slot, SyncSlotException.Reason.UnknownSender, pub = null)
    }

    @Test
    fun `the sender lookup is asked for the pairing sender id in the slot`() {
        var asked: ByteArray? = null
        SyncSlot.unwrap(wrap(), recipientXPriv) { id ->
            asked = id
            pairingPub
        }
        assertContentEquals(hex("519cae93e93ad011d785355894405ed8"), asked, "SHA-256(pairing public key)[0:16]")
    }

    @Test
    fun `a slot made by another implementation still unwraps`() {
        // Made with Python (cryptography: X25519, Ed25519, AES-256-GCM, HKDF-SHA256) from the layout in
        // docs/SYNC-PROTOCOL.md, with the constants in tests/unit/test_sync_envelope_vectors.py:
        // workspace key 21..40, epoch 1, pairing seed 80..9f, recipient Ed seed a0..bf, recipient X scalar c0..df,
        // ephemeral scalar e0..ff, wrap nonce 05..10.
        val peerGolden = hex(
            "4f43534c4f54010100000001a18112b0b7b4225ff30527e0f7cf7a1e519cae93e93ad011d785355894405ed8" +
                "dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d44736845d54e87de09d6bb114aa7042c50a4a015bd9901d1a0026f5956533a1519" +
                "05060708090a0b0c0d0e0f1076da0060c07612bb5b347d787e0fdf21df1fb7fb368a8421f15e54275d285073e0fb61c0ce925c0cf9f27669c766285ea1fd17ed2915eab3fcffffdfd6016b6e19a49f814a29679b60999adecda4cba21e618e0fcf3859b1f2fe04334d926d1b9355e9d77beff960d7fcaaa1a76c6d07",
        )
        val peer = unwrap(peerGolden)
        assertContentEquals(workspaceKey, peer.workspaceKey)
        assertEquals(epoch, peer.epoch)
        assertContentEquals(hex("519cae93e93ad011d785355894405ed8"), peer.senderId)
        assertContentEquals(hex("a18112b0b7b4225ff30527e0f7cf7a1e"), peer.recipientId)
        assertContentEquals(peerGolden, wrap(), "rewrapped with Python's fixed inputs")

        // The self slot: the recipient device (Ed seed a0..bf) paired itself in, ephemeral scalar 30..4f, wrap nonce 50..5b.
        val selfGolden = hex(
            "4f43534c4f54010100000001a18112b0b7b4225ff30527e0f7cf7a1ea18112b0b7b4225ff30527e0f7cf7a1e" +
                "dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d4434e42d4af5ef94a07a3a84201b889d4cd1a743cb27b11b6a10438a8feb8e5847505152535455565758595a5b" +
                "ef131e12ec5e8ba23f15df9f3652fff26af128e4c0f39a0efe28d638e05addcfd3847f40e8586b8b83c791ddeeebe9eba832fc1c5bf471c056033d18e8c0fffdfa29d964cfef63136863bce47484980e60e2adbe9b11a6c7b231dd3fb627874504e5404dc562a00a34a9f62997cf4105",
        )
        val self = unwrap(selfGolden, pub = recipientEdPub)
        assertContentEquals(workspaceKey, self.workspaceKey)
        assertContentEquals(
            selfGolden,
            wrap(bySeed = recipientEdSeed, ephPriv = range(0x30, 32), wrapNonce = range(0x50, 12)),
            "rewrapped self slot with Python's fixed inputs",
        )
    }

    @Test
    fun `wrapping needs full size keys and a genesis epoch of at least one`() {
        assertFailsWith<IllegalArgumentException> { wrap(atEpoch = 0u) }
        assertFailsWith<IllegalArgumentException> { wrap(ws = ByteArray(31)) }
        assertFailsWith<IllegalArgumentException> { wrap(recipEdPub = ByteArray(31)) }
        assertFailsWith<IllegalArgumentException> { wrap(recipXPub = ByteArray(31)) }
        assertFailsWith<IllegalArgumentException> { wrap(bySeed = ByteArray(31)) }
    }
}
