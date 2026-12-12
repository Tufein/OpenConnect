// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * M2 PR-D1: the recovery slot of docs/SYNC-PROTOCOL.md *Recovery slot v1* — a second wrap of one epoch's
 * workspace key under a 16-byte recovery code, signed by the device that made it. The signature is checked
 * before any HKDF unwrap, an unknown signer is refused before that, and a wrong code or a tampered slot
 * unwraps nothing. The lost-every-device case is a fresh holder of only the slot, the code and the
 * signer's known public key.
 */
class SyncRecoverySlotTest {
    private val workspaceKey = ByteArray(32) { (0x41 + it).toByte() }
    private val signerSeed = ByteArray(32) { (0x80 + it).toByte() }
    private val signerPub = BcCurveOps.edPublicKey(signerSeed)
    private val signerId = SyncEnvelope.senderId(signerPub)
    private val thirdPub = BcCurveOps.edPublicKey(ByteArray(32) { (0x20 + it).toByte() })
    private val codeBytes = ByteArray(16) { (0x30 + it).toByte() }
    private val epoch = 2u

    private class QueueRandom(private val chunks: List<ByteArray>) : SecureRandom() {
        private var next = 0
        override fun nextBytes(bytes: ByteArray) {
            val chunk = chunks[next++]
            require(chunk.size == bytes.size) { "chunk of ${chunk.size} for a draw of ${bytes.size}" }
            chunk.copyInto(bytes)
        }
    }

    private fun wrap(
        wk: ByteArray = workspaceKey,
        atEpoch: UInt = epoch,
        code: ByteArray = codeBytes,
        salt: ByteArray = ByteArray(16) { (0x51 + it).toByte() },
        nonce: ByteArray = ByteArray(12) { (0x09 + it).toByte() },
    ) = SyncRecoverySlot.wrapRecovery(wk, atEpoch, code, signerSeed, QueueRandom(listOf(salt, nonce)))

    private fun refused(slot: ByteArray, reason: SyncRecoverySlotException.Reason, code: ByteArray = codeBytes, pub: ByteArray? = signerPub) {
        val error = assertFailsWith<SyncRecoverySlotException> {
            SyncRecoverySlot.unwrapRecovery(slot, code) { pub }
        }
        assertEquals(reason, error.reason, error.message)
    }

    @Test
    fun `a recovery slot unwraps with the code when the signer is known`() {
        val slot = wrap()
        assertEquals(168, slot.size)
        assertEquals("OCREC1", String(slot.copyOfRange(0, 6), Charsets.US_ASCII))
        val unwrapped = SyncRecoverySlot.unwrapRecovery(slot, codeBytes) { id ->
            if (id.contentEquals(signerId)) signerPub.copyOf() else null
        }
        assertEquals(epoch, unwrapped.epoch)
        assertContentEquals(workspaceKey, unwrapped.workspaceKey)
        assertContentEquals(signerId, unwrapped.signerId)
    }

    @Test
    fun `a fresh holder with no devices left recovers the key from slot, code and the known signer key alone`() {
        // No paired store, no shared secrets: only the offline recovery material and the signer public
        // key kept with it. The lookup answers solely that supplied key.
        val unwrapped = SyncRecoverySlot.unwrapRecovery(wrap(), codeBytes) { importerPub ->
            if (importerPub.contentEquals(signerId)) signerPub.copyOf() else null
        }
        assertContentEquals(workspaceKey, unwrapped.workspaceKey)
    }

    @Test
    fun `a wrong recovery code unwraps nothing`() {
        refused(wrap(), SyncRecoverySlotException.Reason.UnwrapFailed, code = ByteArray(16) { (0x77 + it).toByte() })
    }

    @Test
    fun `a tampered slot refuses on the signature before any unwrap`() {
        val damagedSignature = wrap().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        refused(damagedSignature, SyncRecoverySlotException.Reason.BadSignature)
        // A tampered salt is inside the signed header, so it is the signature that refuses, not the HKDF.
        val damagedSalt = wrap().also { it[28] = (it[28].toInt() xor 1).toByte() }
        refused(damagedSalt, SyncRecoverySlotException.Reason.BadSignature)
        // And a tampered wrapped key likewise never reaches the unwrap.
        val damagedWrapped = wrap().also { it[60] = (it[60].toInt() xor 1).toByte() }
        refused(damagedWrapped, SyncRecoverySlotException.Reason.BadSignature)
    }

    @Test
    fun `an unknown signer is refused before the signature, a wrong known key on the signature`() {
        refused(wrap(), SyncRecoverySlotException.Reason.UnknownSigner, pub = null)
        // Even with a wrong code, the unknown-signer refusal comes first.
        refused(wrap(), SyncRecoverySlotException.Reason.UnknownSigner, code = ByteArray(16), pub = null)
        refused(wrap(), SyncRecoverySlotException.Reason.BadSignature, pub = thirdPub)
    }

    @Test
    fun `a truncated slot and wrong magic version suite or epoch are refused`() {
        refused(wrap().copyOf(167), SyncRecoverySlotException.Reason.Truncated)
        refused(ByteArray(0), SyncRecoverySlotException.Reason.Truncated)
        fun damaged(at: Int, value: Int? = null): ByteArray =
            wrap().also { it[at] = if (value != null) value.toByte() else (it[at].toInt() xor 1).toByte() }
        refused(damaged(0), SyncRecoverySlotException.Reason.BadMagic)
        refused(damaged(6, 0), SyncRecoverySlotException.Reason.BadVersion)
        refused(damaged(6, 2), SyncRecoverySlotException.Reason.BadVersion)
        refused(damaged(7, 0), SyncRecoverySlotException.Reason.BadSuite)
        refused(damaged(7, 2), SyncRecoverySlotException.Reason.BadSuite)
        val epochZero = wrap().also { ByteArray(4).copyInto(it, 8) }
        refused(epochZero, SyncRecoverySlotException.Reason.BadEpoch)
    }

    @Test
    fun `the recovery code encodes as 32 lowercase hex and decodes strictly`() {
        val generated = SyncRecoverySlot.generateRecoveryCode(QueueRandom(listOf(codeBytes)))
        assertContentEquals(codeBytes, generated)
        val text = SyncRecoverySlot.encodeRecoveryCode(generated)
        assertEquals("303132333435363738393a3b3c3d3e3f", text)
        assertContentEquals(codeBytes, SyncRecoverySlot.decodeRecoveryCode(text))
        // Grouping separators and case are human-only: the same bytes come back.
        assertContentEquals(codeBytes, SyncRecoverySlot.decodeRecoveryCode(" 3031-3233-3435-3637-3839-3a3b-3c3d-3e3f "))
        assertContentEquals(codeBytes, SyncRecoverySlot.decodeRecoveryCode(text.uppercase()))

        fun badCode(candidate: String) {
            val error = assertFailsWith<SyncRecoverySlotException> { SyncRecoverySlot.decodeRecoveryCode(candidate) }
            assertEquals(SyncRecoverySlotException.Reason.BadRecoveryCode, error.reason, error.message)
        }
        badCode("")
        badCode(text.dropLast(2))
        badCode(text + "00")
        badCode("z" + text.drop(1))
        badCode("not a recovery code at all")
    }

    @Test
    fun `wrapping needs full size keys and a genesis epoch of at least one`() {
        assertFailsWith<IllegalArgumentException> { wrap(atEpoch = 0u) }
        assertFailsWith<IllegalArgumentException> { wrap(wk = ByteArray(31)) }
        assertFailsWith<IllegalArgumentException> { wrap(code = ByteArray(15)) }
        assertFailsWith<IllegalArgumentException> { SyncRecoverySlot.encodeRecoveryCode(ByteArray(15)) }
    }
}
