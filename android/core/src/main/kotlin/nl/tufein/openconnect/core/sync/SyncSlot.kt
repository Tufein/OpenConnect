// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.GeneralSecurityException
import java.security.SecureRandom

/** A slot was refused, and [reason] says why. Nothing was unwrapped. */
class SyncSlotException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** Not the fixed 232-byte slot size. */
        Truncated,

        /** The first six bytes are not `OCSLOT`. */
        BadMagic,

        /** Version is not 1 (unknown or made by a newer version). */
        BadVersion,

        /** Suite is not 1, so the algorithm combination is not AES-256-GCM + X25519/HKDF-SHA256 + Ed25519. */
        BadSuite,

        /** Epoch zero: genesis is epoch 1, and a slot never carries epoch 0. */
        BadEpoch,

        /** The sender id names no currently paired pairing device: revoked, or never paired. */
        UnknownSender,

        /** The pairing device's Ed25519 signature over bytes 0..168 does not verify. */
        BadSignature,

        /** The X25519 agreement is all zero bytes (a small-order peer public key): refused before any unwrap. */
        ZeroAgreement,

        /** The derived wrap key does not unwrap the workspace key (GCM tag failure). */
        UnwrapFailed,
    }
}

/**
 * The per-device slot that carries one epoch's workspace key to one device (M2 PR-A, suite 1):
 *
 * ```
 * "OCSLOT" | version 1 | suite 1 | key_epoch (4, big-endian) | recipient_id (16) | sender_id (16)
 * | recipient_x25519_pub (32) | ephemeral_x25519_pub (32) | wrap_nonce (12)
 * | wrapped_workspace_key (48, AD = bytes 0..120) | signature (64, over bytes 0..168, by the pairing device)
 * ```
 *
 * `recipient_id` is `SHA-256(recipient Ed25519 public key)[0:16]` and `sender_id` the same for the pairing
 * device's Ed25519 public key. The wrap key is HKDF-SHA256 with the ephemeral public key as salt, the X25519
 * agreement as input key material, and `OCSYNC1-slot-wrap-v1 || BE32(epoch) || recipient_x_pub ||
 * ephemeral_pub` as info (see docs/SYNC-PROTOCOL.md). Receiving verifies the pairing device's signature first
 * (an unknown sender is refused there), then refuses an all-zero agreement, and only then unwraps. A device
 * pairing itself in makes a slot the same way, with itself as both recipient and pairing sender.
 */
object SyncSlot {
    const val MAGIC = "OCSLOT"
    const val VERSION = 1
    const val SUITE = 1

    /** The whole slot, always exactly this size. */
    const val SLOT_SIZE = 232

    /** Where the wrapped workspace key starts, and the associated data for wrapping it is everything before it. */
    const val WRAPPED_AT = 120

    /** Where the pairing device's signature starts; it covers everything before it. */
    const val SIGNATURE_AT = 168

    /** The HKDF info prefix that binds a wrap to this protocol, suite and purpose. */
    const val HKDF_INFO_PREFIX = "OCSYNC1-slot-wrap-v1"

    private const val MAGIC_AT = 0
    private const val VERSION_AT = 6
    private const val SUITE_AT = 7
    private const val EPOCH_AT = 8
    private const val RECIPIENT_ID_AT = 12
    private const val RECIPIENT_ID_SIZE = 16
    private const val SENDER_ID_AT = 28
    private const val SENDER_ID_SIZE = 16
    private const val RECIPIENT_X_PUB_AT = 44
    private const val EPHEMERAL_X_PUB_AT = 76
    private const val KEY_SIZE = 32
    private const val WRAP_NONCE_AT = 108
    private const val WRAP_NONCE_SIZE = 12
    private const val WRAPPED_SIZE = 48
    private const val SIGNATURE_SIZE = 64

    /** What a successful [unwrap] gives back: the workspace key and the header fields that name its slot. */
    data class Unwrapped(val epoch: UInt, val workspaceKey: ByteArray, val senderId: ByteArray, val recipientId: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is Unwrapped && epoch == other.epoch && workspaceKey.contentEquals(other.workspaceKey) &&
                senderId.contentEquals(other.senderId) && recipientId.contentEquals(other.recipientId)

        override fun hashCode(): Int {
            var result = epoch.hashCode()
            result = 31 * result + workspaceKey.contentHashCode()
            result = 31 * result + senderId.contentHashCode()
            result = 31 * result + recipientId.contentHashCode()
            return result
        }
    }

    /**
     * Wraps [workspaceKey32] for a recipient device, signed by the pairing device whose seed is [pairingSeed32]
     * (its public key, and so its sender id, is derived from the seed). The ephemeral X25519 pair and the wrap
     * nonce are fresh from [random], in that order, so a test can fix them. Genesis is epoch 1: epoch 0 is refused.
     */
    fun wrap(
        workspaceKey32: ByteArray,
        epoch: UInt,
        recipientEdPub32: ByteArray,
        recipientXPub32: ByteArray,
        pairingSeed32: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(workspaceKey32.size == KEY_SIZE) { "A workspace key is 32 bytes." }
        require(recipientEdPub32.size == KEY_SIZE) { "A recipient Ed25519 public key is 32 bytes." }
        require(recipientXPub32.size == KEY_SIZE) { "A recipient X25519 public key is 32 bytes." }
        require(pairingSeed32.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes." }
        require(epoch != 0u) { "The key epoch starts at 1." }
        val pairingPub = BcCurveOps.edPublicKey(pairingSeed32)
        val ephemeralPriv = ByteArray(KEY_SIZE).also(random::nextBytes)
        var agreement: ByteArray? = null
        var wrapKey: ByteArray? = null
        try {
            val ephemeralPub = BcCurveOps.xPublicKey(ephemeralPriv)
            agreement = agreement(ephemeralPriv, recipientXPub32)
            val wrapNonce = ByteArray(WRAP_NONCE_SIZE).also(random::nextBytes)
            val head = ByteArray(WRAPPED_AT)
            MAGIC.toByteArray(Charsets.US_ASCII).copyInto(head, MAGIC_AT)
            head[VERSION_AT] = VERSION.toByte()
            head[SUITE_AT] = SUITE.toByte()
            SyncEnvelope.putUInt32(head, EPOCH_AT, epoch)
            SyncEnvelope.senderId(recipientEdPub32).copyInto(head, RECIPIENT_ID_AT)
            SyncEnvelope.senderId(pairingPub).copyInto(head, SENDER_ID_AT)
            recipientXPub32.copyInto(head, RECIPIENT_X_PUB_AT)
            ephemeralPub.copyInto(head, EPHEMERAL_X_PUB_AT)
            wrapNonce.copyInto(head, WRAP_NONCE_AT)
            wrapKey = HkdfSha256.derive(ephemeralPub, agreement, hkdfInfo(epoch, recipientXPub32, ephemeralPub), KEY_SIZE)
            val wrapped = Aes256Gcm.seal(wrapKey, wrapNonce, head, workspaceKey32)
            val signed = head + wrapped
            return signed + BcCurveOps.edSign(pairingSeed32, signed)
        } finally {
            ephemeralPriv.fill(0)
            agreement?.fill(0)
            wrapKey?.fill(0)
        }
    }

    /**
     * Unwraps a slot for the recipient holding [recipientXPriv32]. The pairing device's signature is verified
     * first, with the public key [senderPubFor] answers for the slot's sender id (null — an unknown or revoked
     * pairing device — is refused there, before any agreement); then an all-zero X25519 agreement is refused;
     * only then is the workspace key unwrapped.
     */
    fun unwrap(
        slot: ByteArray,
        recipientXPriv32: ByteArray,
        senderPubFor: (ByteArray) -> ByteArray?,
    ): Unwrapped {
        require(recipientXPriv32.size == KEY_SIZE) { "An X25519 scalar is 32 bytes." }
        if (slot.size != SLOT_SIZE) {
            throw SyncSlotException(SyncSlotException.Reason.Truncated, "This sync slot is ${slot.size} bytes, not $SLOT_SIZE.")
        }
        if (!MAGIC.toByteArray(Charsets.US_ASCII).indices.all { slot[MAGIC_AT + it] == MAGIC[it].code.toByte() }) {
            throw SyncSlotException(SyncSlotException.Reason.BadMagic, "This is not an OCSLOT sync slot.")
        }
        val version = slot[VERSION_AT].toInt()
        if (version != VERSION) {
            throw SyncSlotException(
                SyncSlotException.Reason.BadVersion,
                if (version > VERSION) "This sync slot was made by a newer version of Cercis. Update the app first."
                else "This sync slot is damaged: version $version.",
            )
        }
        val suite = slot[SUITE_AT].toInt()
        if (suite != SUITE) {
            throw SyncSlotException(SyncSlotException.Reason.BadSuite, "This sync slot uses suite $suite, which this version does not know.")
        }
        val epoch = SyncEnvelope.getUInt32(slot, EPOCH_AT)
        if (epoch == 0u) {
            throw SyncSlotException(SyncSlotException.Reason.BadEpoch, "This sync slot carries epoch 0, which does not exist.")
        }
        val senderId = slot.copyOfRange(SENDER_ID_AT, SENDER_ID_AT + SENDER_ID_SIZE)
        val senderPub = senderPubFor(senderId.copyOf())
            ?: throw SyncSlotException(SyncSlotException.Reason.UnknownSender, "This sync slot's pairing device is not a currently paired device.")
        if (!BcCurveOps.edVerify(senderPub, slot.copyOf(SIGNATURE_AT), slot.copyOfRange(SIGNATURE_AT, SLOT_SIZE))) {
            throw SyncSlotException(SyncSlotException.Reason.BadSignature, "This sync slot's signature does not verify.")
        }
        val recipientXPub = slot.copyOfRange(RECIPIENT_X_PUB_AT, RECIPIENT_X_PUB_AT + KEY_SIZE)
        val ephemeralPub = slot.copyOfRange(EPHEMERAL_X_PUB_AT, EPHEMERAL_X_PUB_AT + KEY_SIZE)
        var agreement: ByteArray? = null
        var wrapKey: ByteArray? = null
        try {
            agreement = agreement(recipientXPriv32, ephemeralPub)
            wrapKey = HkdfSha256.derive(ephemeralPub, agreement, hkdfInfo(epoch, recipientXPub, ephemeralPub), KEY_SIZE)
            val wrapNonce = slot.copyOfRange(WRAP_NONCE_AT, WRAP_NONCE_AT + WRAP_NONCE_SIZE)
            val workspaceKey = try {
                Aes256Gcm.open(wrapKey, wrapNonce, slot.copyOf(WRAPPED_AT), slot, WRAPPED_AT, WRAPPED_SIZE)
            } catch (e: GeneralSecurityException) {
                throw SyncSlotException(SyncSlotException.Reason.UnwrapFailed, "This sync slot does not unwrap for this device.")
            }
            if (workspaceKey.size != KEY_SIZE) {
                throw SyncSlotException(SyncSlotException.Reason.UnwrapFailed, "The unwrapped workspace key is not 32 bytes.")
            }
            return Unwrapped(epoch, workspaceKey, senderId, slot.copyOfRange(RECIPIENT_ID_AT, RECIPIENT_ID_AT + RECIPIENT_ID_SIZE))
        } finally {
            agreement?.fill(0)
            wrapKey?.fill(0)
        }
    }

    /**
     * The HKDF info for a slot wrap: the protocol prefix, the epoch as big-endian 32-bit, the recipient's X25519
     * public key and the ephemeral public key, concatenated in that order.
     */
    internal fun hkdfInfo(epoch: UInt, recipientXPub32: ByteArray, ephemeralPub32: ByteArray): ByteArray {
        val epochBytes = ByteArray(4).also { SyncEnvelope.putUInt32(it, 0, epoch) }
        return HKDF_INFO_PREFIX.toByteArray(Charsets.US_ASCII) + epochBytes + recipientXPub32 + ephemeralPub32
    }

    /** The X25519 agreement, refusing the all-zero result a small-order peer public key produces. */
    private fun agreement(priv32: ByteArray, pub32: ByteArray): ByteArray {
        val shared = try {
            BcCurveOps.xAgreement(priv32, pub32)
        } catch (e: RuntimeException) {
            // BouncyCastle refuses some small-order agreements outright; for the caller that is the same refusal.
            throw SyncSlotException(SyncSlotException.Reason.ZeroAgreement, "This sync slot's key agreement is zero: the peer public key has small order.")
        }
        if (shared.all { it == 0.toByte() }) {
            shared.fill(0)
            throw SyncSlotException(SyncSlotException.Reason.ZeroAgreement, "This sync slot's key agreement is zero: the peer public key has small order.")
        }
        return shared
    }
}
