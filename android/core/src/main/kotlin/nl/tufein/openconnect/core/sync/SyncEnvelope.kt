// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom

/** An envelope was refused, and [reason] says which frozen refusal in docs/SYNC-PROTOCOL.md it was. Nothing was decrypted. */
class SyncEnvelopeException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** Shorter than the 198-byte overhead, a header length that is not 58, or a length the layout cannot hold. */
        Truncated,

        /** The first six bytes are not `OCSYNC`. */
        BadMagic,

        /** Version is not 1 (unknown or made by a newer version). */
        BadVersion,

        /** Suite is not 1, so the algorithm combination is not AES-256-GCM + X25519/HKDF-SHA256 + Ed25519. */
        BadSuite,

        /** The epoch is lower than the highest epoch already seen for this workspace (or zero). */
        RollbackEpoch,

        /** [SyncEnvelope.senderId] names no currently paired sender: revoked, or never paired. */
        UnknownSender,

        /** The Ed25519 signature over everything before it does not verify under the sender's public key. */
        BadSignature,

        /** There is no workspace key for this epoch. */
        WrongKey,

        /** The workspace key does not unwrap the message key (GCM tag failure). */
        UnwrapFailed,

        /** The message key does not open the ciphertext (GCM tag failure after a valid signature). */
        DecryptFailed,
    }
}

/**
 * One sync message as one sealed envelope (M2 PR-A, suite 1 in docs/SYNC-PROTOCOL.md):
 *
 * ```
 * "OCSYNC" | version 1 | suite 1 | key_epoch (4, big-endian) | message_id (16) | sender_id (16) | nonce (12)
 * | header_len (2, big-endian, = 58) | wrap_nonce (12) | wrapped_message_key (48, AD = bytes 0..70)
 * | ciphertext + tag (AD = bytes 0..118) | signature (64, over everything before it)
 * ```
 *
 * The message key is fresh per envelope and wrapped under the epoch's workspace key; the payload nonce is never
 * reused under the same message key because the key is never reused. Receiving refuses, in this order and before
 * any decryption: truncated or bad magic/header length, unknown version or suite, a rollback epoch, an unknown
 * or revoked sender, a bad signature; only then does it unwrap the message key and decrypt.
 */
object SyncEnvelope {
    const val MAGIC = "OCSYNC"
    const val VERSION = 1
    const val SUITE = 1

    /** The fixed header the fields from `magic` through `header_len` sum to. */
    const val HEADER_LEN = 58

    /** Where the payload ciphertext starts: everything before it (including the wrapped message key) is 118 bytes. */
    const val CIPHERTEXT_AT = 118

    /** What the envelope adds to a payload: 118 fixed bytes + 16-byte tag + 64-byte signature. */
    const val OVERHEAD = 198

    private const val MAGIC_AT = 0
    private const val MAGIC_SIZE = 6
    private const val VERSION_AT = 6
    private const val SUITE_AT = 7
    private const val EPOCH_AT = 8
    private const val MESSAGE_ID_AT = 12
    private const val MESSAGE_ID_SIZE = 16
    private const val SENDER_ID_AT = 28
    private const val SENDER_ID_SIZE = 16
    private const val NONCE_AT = 44
    private const val NONCE_SIZE = 12
    private const val HEADER_LEN_AT = 56
    private const val WRAP_NONCE_AT = 58
    private const val WRAP_NONCE_SIZE = 12
    private const val WRAPPED_KEY_AT = 70
    private const val WRAPPED_KEY_SIZE = 48
    private const val SIGNATURE_SIZE = 64
    private const val KEY_SIZE = 32

    /** What a successful [open] gives back: the decrypted payload and the header fields that name it. */
    data class Opened(val epoch: UInt, val messageId: ByteArray, val senderId: ByteArray, val plain: ByteArray) {
        // ByteArrays compare by reference in a data class; this envelope is a value, so compare contents.
        override fun equals(other: Any?): Boolean =
            other is Opened && epoch == other.epoch && messageId.contentEquals(other.messageId) &&
                senderId.contentEquals(other.senderId) && plain.contentEquals(other.plain)

        override fun hashCode(): Int {
            var result = epoch.hashCode()
            result = 31 * result + messageId.contentHashCode()
            result = 31 * result + senderId.contentHashCode()
            result = 31 * result + plain.contentHashCode()
            return result
        }
    }

    /** `SHA-256(public key)[0:16]`: the id of a paired sender (and, in a slot, of a recipient or a pairing device). */
    fun senderId(edPublicKey32: ByteArray): ByteArray {
        require(edPublicKey32.size == 32) { "An Ed25519 public key is 32 bytes." }
        return MessageDigest.getInstance("SHA-256").digest(edPublicKey32).copyOf(SENDER_ID_SIZE)
    }

    /**
     * Seals [plain] for one epoch. [messageId] and the nonces and the message key are fresh per envelope; a null
     * [messageId] draws one from [random], like `BackupCrypto` draws its salt and nonce, so a test can seal the
     * same bytes twice.
     */
    fun seal(
        plain: ByteArray,
        workspaceKey32: ByteArray,
        signerSeed32: ByteArray,
        epoch: UInt,
        random: SecureRandom = SecureRandom(),
        messageId: ByteArray? = null,
    ): ByteArray {
        require(workspaceKey32.size == KEY_SIZE) { "A workspace key is 32 bytes." }
        require(signerSeed32.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes." }
        require(epoch != 0u) { "The key epoch starts at 1." }
        val id = messageId?.copyOf() ?: ByteArray(MESSAGE_ID_SIZE).also(random::nextBytes)
        require(id.size == MESSAGE_ID_SIZE) { "A message id is 16 bytes." }
        val senderPub = BcCurveOps.edPublicKey(signerSeed32)
        val messageKey = ByteArray(KEY_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val wrapNonce = ByteArray(WRAP_NONCE_SIZE).also(random::nextBytes)
        try {
            val head = ByteArray(WRAPPED_KEY_AT)
            MAGIC.toByteArray(Charsets.US_ASCII).copyInto(head, MAGIC_AT)
            head[VERSION_AT] = VERSION.toByte()
            head[SUITE_AT] = SUITE.toByte()
            putUInt32(head, EPOCH_AT, epoch)
            id.copyInto(head, MESSAGE_ID_AT)
            senderId(senderPub).copyInto(head, SENDER_ID_AT)
            nonce.copyInto(head, NONCE_AT)
            head[HEADER_LEN_AT] = (HEADER_LEN ushr 8).toByte()
            head[HEADER_LEN_AT + 1] = HEADER_LEN.toByte()
            wrapNonce.copyInto(head, WRAP_NONCE_AT)
            val wrapped = Aes256Gcm.seal(workspaceKey32, wrapNonce, head, messageKey)
            val beforeCiphertext = head + wrapped
            val ciphertext = Aes256Gcm.seal(messageKey, nonce, beforeCiphertext, plain)
            val signed = beforeCiphertext + ciphertext
            return signed + BcCurveOps.edSign(signerSeed32, signed)
        } finally {
            messageKey.fill(0)
        }
    }

    /**
     * Opens an envelope, refusing in the frozen order (see the class doc) with nothing decrypted on a refusal:
     * truncated/bad magic, bad version or suite, rollback epoch, unknown or revoked sender, bad signature, and
     * only then unwrap and decrypt. [senderPubFor] answers the 32-byte Ed25519 public key for a sender id, or
     * null for a sender that is not currently paired; [workspaceKeyFor] answers the workspace key for an epoch.
     */
    fun open(
        bytes: ByteArray,
        workspaceKeyFor: (UInt) -> ByteArray?,
        senderPubFor: (ByteArray) -> ByteArray?,
        highestEpochSeen: UInt,
    ): Opened {
        if (bytes.size < OVERHEAD) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.Truncated, "This sync envelope is cut short: ${bytes.size} bytes, at least $OVERHEAD.")
        }
        if (!MAGIC.toByteArray(Charsets.US_ASCII).indices.all { bytes[MAGIC_AT + it] == MAGIC[it].code.toByte() }) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.BadMagic, "This is not an OCSYNC sync envelope.")
        }
        val headerLen = ((bytes[HEADER_LEN_AT].toInt() and 0xff) shl 8) or (bytes[HEADER_LEN_AT + 1].toInt() and 0xff)
        if (headerLen != HEADER_LEN) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.Truncated, "This sync envelope has a header length of $headerLen, not $HEADER_LEN.")
        }
        val version = bytes[VERSION_AT].toInt()
        if (version != VERSION) {
            throw SyncEnvelopeException(
                SyncEnvelopeException.Reason.BadVersion,
                if (version > VERSION) "This sync envelope was made by a newer version of Cercis. Update the app first."
                else "This sync envelope is damaged: version $version.",
            )
        }
        val suite = bytes[SUITE_AT].toInt()
        if (suite != SUITE) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.BadSuite, "This sync envelope uses suite $suite, which this version does not know.")
        }
        val epoch = getUInt32(bytes, EPOCH_AT)
        if (epoch == 0u || epoch < highestEpochSeen) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.RollbackEpoch, "This sync envelope is for epoch $epoch, but epoch $highestEpochSeen has already been seen.")
        }
        val senderId = bytes.copyOfRange(SENDER_ID_AT, SENDER_ID_AT + SENDER_ID_SIZE)
        val senderPub = senderPubFor(senderId.copyOf())
            ?: throw SyncEnvelopeException(SyncEnvelopeException.Reason.UnknownSender, "This sync envelope's sender is not a currently paired device.")
        val signedSize = bytes.size - SIGNATURE_SIZE
        if (!BcCurveOps.edVerify(senderPub, bytes.copyOf(signedSize), bytes.copyOfRange(signedSize, bytes.size))) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.BadSignature, "This sync envelope's signature does not verify.")
        }
        val workspaceKey = workspaceKeyFor(epoch)
            ?: throw SyncEnvelopeException(SyncEnvelopeException.Reason.WrongKey, "There is no workspace key for epoch $epoch.")
        if (workspaceKey.size != KEY_SIZE) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.WrongKey, "The workspace key for epoch $epoch is not 32 bytes.")
        }
        val wrapNonce = bytes.copyOfRange(WRAP_NONCE_AT, WRAP_NONCE_AT + WRAP_NONCE_SIZE)
        val messageKey = try {
            Aes256Gcm.open(workspaceKey, wrapNonce, bytes.copyOf(WRAPPED_KEY_AT), bytes, WRAPPED_KEY_AT, WRAPPED_KEY_SIZE)
        } catch (e: GeneralSecurityException) {
            throw SyncEnvelopeException(SyncEnvelopeException.Reason.UnwrapFailed, "The workspace key for epoch $epoch does not open this sync envelope.")
        }
        try {
            if (messageKey.size != KEY_SIZE) {
                throw SyncEnvelopeException(SyncEnvelopeException.Reason.UnwrapFailed, "The unwrapped message key is not 32 bytes.")
            }
            val nonce = bytes.copyOfRange(NONCE_AT, NONCE_AT + NONCE_SIZE)
            val plain = try {
                Aes256Gcm.open(messageKey, nonce, bytes.copyOf(CIPHERTEXT_AT), bytes, CIPHERTEXT_AT, signedSize - CIPHERTEXT_AT)
            } catch (e: GeneralSecurityException) {
                throw SyncEnvelopeException(SyncEnvelopeException.Reason.DecryptFailed, "This sync envelope's ciphertext does not open.")
            }
            return Opened(epoch, bytes.copyOfRange(MESSAGE_ID_AT, MESSAGE_ID_AT + MESSAGE_ID_SIZE), senderId, plain)
        } finally {
            messageKey.fill(0)
        }
    }

    /** Big-endian unsigned 32-bit, as the epoch field is written. */
    internal fun putUInt32(into: ByteArray, at: Int, value: UInt) {
        into[at] = (value shr 24).toByte()
        into[at + 1] = (value shr 16).toByte()
        into[at + 2] = (value shr 8).toByte()
        into[at + 3] = value.toByte()
    }

    internal fun getUInt32(from: ByteArray, at: Int): UInt =
        ((from[at].toInt() and 0xff).toUInt() shl 24) or ((from[at + 1].toInt() and 0xff).toUInt() shl 16) or
            ((from[at + 2].toInt() and 0xff).toUInt() shl 8) or (from[at + 3].toInt() and 0xff).toUInt()
}
