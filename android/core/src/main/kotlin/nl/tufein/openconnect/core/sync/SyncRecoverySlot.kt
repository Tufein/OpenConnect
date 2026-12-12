// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom

/** A recovery slot (or recovery code) was refused, and [reason] says why. Nothing was unwrapped. */
class SyncRecoverySlotException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** Not the fixed 168-byte recovery slot size. */
        Truncated,

        /** The first six bytes are not `OCREC1`. */
        BadMagic,

        /** Version is not 1 (unknown or made by a newer version). */
        BadVersion,

        /** Suite is not 1, so the algorithm combination is not AES-256-GCM + HKDF-SHA256 + Ed25519. */
        BadSuite,

        /** Epoch zero: genesis is epoch 1, and a recovery slot never carries epoch 0. */
        BadEpoch,

        /** The signer id names no known signer device, so no signature check is possible. */
        UnknownSigner,

        /** The signer device's Ed25519 signature over bytes 0..104 does not verify. */
        BadSignature,

        /** The derived wrap key does not unwrap the workspace key (wrong recovery code, or a damaged slot). */
        UnwrapFailed,

        /** The recovery code text is not 16 bytes in its frozen hex form (see [SyncRecoverySlot.decodeRecoveryCode]). */
        BadRecoveryCode,
    }
}

/**
 * The recovery wrap of one epoch's workspace key (M2 PR-D1, suite 1 in docs/SYNC-PROTOCOL.md):
 *
 * ```
 * "OCREC1" | version 1 | suite 1 | key_epoch (4, big-endian) | signer_id (16) | salt (16)
 * | wrap_nonce (12) | wrapped_workspace_key (48, AD = bytes 0..56) | signature (64, over bytes 0..104, by the signer device)
 * ```
 *
 * The signer is the device that makes the recovery slot, sealing with its Ed25519 seed; `signer_id` is
 * `SHA-256(signer Ed25519 public key)[0:16]`. The wrap key is HKDF-SHA256 with the slot's salt bytes as
 * salt, the 16-byte recovery code as input key material, and `OCSYNC1-recovery-wrap-v1 || BE32(epoch)`
 * as info. Receiving verifies the signature first, against a signer public key the receiver already knows
 * (a paired or own key, or one supplied out of band with the recovery material; an unknown signer is
 * refused before the signature is asked for), and only then unwraps. The recovery code and this slot
 * never travel to the relay; there is no operator reset.
 */
object SyncRecoverySlot {
    const val MAGIC = "OCREC1"
    const val VERSION = 1
    const val SUITE = 1

    /** The whole recovery slot, always exactly this size. */
    const val SLOT_SIZE = 168

    /** Where the wrapped workspace key starts, and the associated data for wrapping it is everything before it. */
    const val WRAPPED_AT = 56

    /** Where the signer device's signature starts; it covers everything before it. */
    const val SIGNATURE_AT = 104

    /** The HKDF info prefix that binds a recovery wrap to this protocol, suite and purpose. */
    const val HKDF_INFO_PREFIX = "OCSYNC1-recovery-wrap-v1"

    /** A recovery code is 16 bytes: at least 128 bits of entropy. */
    const val CODE_SIZE = 16

    private const val MAGIC_AT = 0
    private const val VERSION_AT = 6
    private const val SUITE_AT = 7
    private const val EPOCH_AT = 8
    private const val SIGNER_ID_AT = 12
    private const val SIGNER_ID_SIZE = 16
    private const val SALT_AT = 28
    private const val SALT_SIZE = 16
    private const val WRAP_NONCE_AT = 44
    private const val WRAP_NONCE_SIZE = 12
    private const val WRAPPED_SIZE = 48
    private const val SIGNATURE_SIZE = 64
    private const val KEY_SIZE = 32

    /** What a successful [unwrapRecovery] gives back: the workspace key and the header fields that name its slot. */
    data class Unwrapped(val epoch: UInt, val workspaceKey: ByteArray, val signerId: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is Unwrapped && epoch == other.epoch && workspaceKey.contentEquals(other.workspaceKey) &&
                signerId.contentEquals(other.signerId)

        override fun hashCode(): Int {
            var result = epoch.hashCode()
            result = 31 * result + workspaceKey.contentHashCode()
            result = 31 * result + signerId.contentHashCode()
            return result
        }
    }

    /** A fresh recovery code: 16 random bytes from [random]. Shown to the owner once (D2), never sent anywhere. */
    fun generateRecoveryCode(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(CODE_SIZE).also(random::nextBytes)

    /** The human form of a recovery code: 32 lowercase hex characters, no separators (the frozen encoding). */
    fun encodeRecoveryCode(codeBytes16: ByteArray): String {
        require(codeBytes16.size == CODE_SIZE) { "A recovery code is $CODE_SIZE bytes." }
        return SyncHex.encode(codeBytes16)
    }

    /**
     * Decodes the human form: surrounding whitespace is trimmed, `-` and space separators are removed
     * (grouping is for humans only), upper- and lower-case both read, and exactly 32 hex characters must
     * remain — anything else is a [SyncRecoverySlotException.Reason.BadRecoveryCode] refusal.
     */
    fun decodeRecoveryCode(text: String): ByteArray {
        val compact = text.trim().replace("-", "").replace(" ", "").lowercase()
        if (compact.length != CODE_SIZE * 2 || compact.any { it !in "0123456789abcdef" }) {
            throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.BadRecoveryCode,
                "This recovery code is not $CODE_SIZE bytes written as ${CODE_SIZE * 2} hex characters.",
            )
        }
        return ByteArray(CODE_SIZE) { i ->
            ((compact[2 * i].digitToInt(16) shl 4) or compact[2 * i + 1].digitToInt(16)).toByte()
        }
    }

    /**
     * Wraps [workspaceKey32] for epoch [epoch] under [codeBytes16], signed by the device whose seed is
     * [signerSeed32]. The salt and the wrap nonce are fresh from [random], in that order, so a test can
     * fix them. Epoch 0 is refused: genesis is 1.
     */
    fun wrapRecovery(
        workspaceKey32: ByteArray,
        epoch: UInt,
        codeBytes16: ByteArray,
        signerSeed32: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(workspaceKey32.size == KEY_SIZE) { "A workspace key is 32 bytes." }
        require(codeBytes16.size == CODE_SIZE) { "A recovery code is $CODE_SIZE bytes." }
        require(signerSeed32.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes." }
        require(epoch != 0u) { "The key epoch starts at 1." }
        val signerPub = BcCurveOps.edPublicKey(signerSeed32)
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val wrapNonce = ByteArray(WRAP_NONCE_SIZE).also(random::nextBytes)
        val head = ByteArray(WRAPPED_AT)
        MAGIC.toByteArray(Charsets.US_ASCII).copyInto(head, MAGIC_AT)
        head[VERSION_AT] = VERSION.toByte()
        head[SUITE_AT] = SUITE.toByte()
        SyncEnvelope.putUInt32(head, EPOCH_AT, epoch)
        SyncEnvelope.senderId(signerPub).copyInto(head, SIGNER_ID_AT)
        salt.copyInto(head, SALT_AT)
        wrapNonce.copyInto(head, WRAP_NONCE_AT)
        var wrapKey: ByteArray? = null
        try {
            wrapKey = HkdfSha256.derive(salt, codeBytes16, hkdfInfo(epoch), KEY_SIZE)
            val wrapped = Aes256Gcm.seal(wrapKey, wrapNonce, head, workspaceKey32)
            val signed = head + wrapped
            return signed + BcCurveOps.edSign(signerSeed32, signed)
        } finally {
            wrapKey?.fill(0)
        }
    }

    /**
     * Unwraps a recovery slot with [codeBytes16]. The signer device's signature is verified first, with
     * the public key [signerPubFor] answers for the slot's signer id (null — an unknown signer — is
     * refused there, before any HKDF); only then is the workspace key unwrapped.
     */
    fun unwrapRecovery(
        slot: ByteArray,
        codeBytes16: ByteArray,
        signerPubFor: (ByteArray) -> ByteArray?,
    ): Unwrapped {
        require(codeBytes16.size == CODE_SIZE) { "A recovery code is $CODE_SIZE bytes." }
        if (slot.size != SLOT_SIZE) {
            throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.Truncated,
                "This recovery slot is ${slot.size} bytes, not $SLOT_SIZE.",
            )
        }
        if (!MAGIC.toByteArray(Charsets.US_ASCII).indices.all { slot[MAGIC_AT + it] == MAGIC[it].code.toByte() }) {
            throw SyncRecoverySlotException(SyncRecoverySlotException.Reason.BadMagic, "This is not an OCREC1 recovery slot.")
        }
        val version = slot[VERSION_AT].toInt()
        if (version != VERSION) {
            throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.BadVersion,
                if (version > VERSION) "This recovery slot was made by a newer version of Cercis. Update the app first."
                else "This recovery slot is damaged: version $version.",
            )
        }
        val suite = slot[SUITE_AT].toInt()
        if (suite != SUITE) {
            throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.BadSuite,
                "This recovery slot uses suite $suite, which this version does not know.",
            )
        }
        val epoch = SyncEnvelope.getUInt32(slot, EPOCH_AT)
        if (epoch == 0u) {
            throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.BadEpoch,
                "This recovery slot carries epoch 0, which does not exist.",
            )
        }
        val signerId = slot.copyOfRange(SIGNER_ID_AT, SIGNER_ID_AT + SIGNER_ID_SIZE)
        val signerPub = signerPubFor(signerId.copyOf())
            ?: throw SyncRecoverySlotException(
                SyncRecoverySlotException.Reason.UnknownSigner,
                "This recovery slot's signer is not a known device.",
            )
        if (!BcCurveOps.edVerify(signerPub, slot.copyOf(SIGNATURE_AT), slot.copyOfRange(SIGNATURE_AT, SLOT_SIZE))) {
            throw SyncRecoverySlotException(SyncRecoverySlotException.Reason.BadSignature, "This recovery slot's signature does not verify.")
        }
        val salt = slot.copyOfRange(SALT_AT, SALT_AT + SALT_SIZE)
        val wrapNonce = slot.copyOfRange(WRAP_NONCE_AT, WRAP_NONCE_AT + WRAP_NONCE_SIZE)
        var wrapKey: ByteArray? = null
        try {
            wrapKey = HkdfSha256.derive(salt, codeBytes16, hkdfInfo(epoch), KEY_SIZE)
            val workspaceKey = try {
                Aes256Gcm.open(wrapKey, wrapNonce, slot.copyOf(WRAPPED_AT), slot, WRAPPED_AT, WRAPPED_SIZE)
            } catch (e: GeneralSecurityException) {
                throw SyncRecoverySlotException(
                    SyncRecoverySlotException.Reason.UnwrapFailed,
                    "This recovery slot does not unwrap with this recovery code.",
                )
            }
            if (workspaceKey.size != KEY_SIZE) {
                throw SyncRecoverySlotException(SyncRecoverySlotException.Reason.UnwrapFailed, "The unwrapped workspace key is not 32 bytes.")
            }
            return Unwrapped(epoch, workspaceKey, signerId)
        } finally {
            wrapKey?.fill(0)
        }
    }

    /** The HKDF info for a recovery wrap: the protocol prefix, then the epoch as big-endian 32-bit. */
    internal fun hkdfInfo(epoch: UInt): ByteArray {
        val epochBytes = ByteArray(4).also { SyncEnvelope.putUInt32(it, 0, epoch) }
        return HKDF_INFO_PREFIX.toByteArray(Charsets.US_ASCII) + epochBytes
    }

    /** The full SHA-256 hex fingerprint of a public key, lowercase: the form pairing codes carry. */
    internal fun sha256Hex(bytes: ByteArray): String =
        SyncHex.encode(MessageDigest.getInstance("SHA-256").digest(bytes))
}
