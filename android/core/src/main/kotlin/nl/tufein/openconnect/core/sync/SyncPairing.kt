// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** A pairing code or pairing acceptance was refused, and [reason] says which frozen refusal it was. Nothing was unwrapped or stored. */
class SyncPairingException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** Not base64url-without-padding JSON with exactly the frozen v1 fields at their frozen lengths. */
        BadCode,

        /** The code's `v` is not 1 (unknown or made by a newer version). */
        BadVersion,

        /** The code's `fingerprint` is not the full SHA-256 hex of its `senderEdPub`. */
        FingerprintMismatch,

        /** The code (or a candidate slot) is for a different device than this one. */
        WrongRecipient,

        /** No fetched slot binds this pairing (sender, recipient, recipient X25519 pub, ephemeral pub). */
        NoSlotForPairing,

        /** A binding slot's signature does not verify under the public key from the code. */
        BadSignature,

        /** The pairing device named by a slot is not the one the code named. */
        UnknownSender,

        /** The X25519 agreement is all zero bytes (a small-order peer public key): refused before any unwrap. */
        ZeroAgreement,

        /** The derived wrap key does not unwrap the workspace key (wrong recipient key). */
        UnwrapFailed,

        /** A binding slot is structurally unsound (size, magic, version, suite or epoch). */
        BadSlot,
    }
}

/**
 * A parsed pairing code (M2 PR-D1, docs/SYNC-PROTOCOL.md *Pairing code v1*): public values only — the
 * pairing device's Ed25519 public key and its fingerprint, the relay base it named, the one-time nonce,
 * the new device's X25519 public key and the pairing device's one-off ephemeral X25519 public key for
 * this pairing's slot. No workspace key and no private key is ever in a code.
 */
data class PairingCode(
    val version: Int,
    val relayBase: String,
    val senderEdPub: ByteArray,
    val fingerprint: String,
    val nonce: ByteArray,
    val recipientXPub: ByteArray,
    val ephemeralXPub: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is PairingCode && version == other.version && relayBase == other.relayBase &&
            senderEdPub.contentEquals(other.senderEdPub) && fingerprint == other.fingerprint &&
            nonce.contentEquals(other.nonce) && recipientXPub.contentEquals(other.recipientXPub) &&
            ephemeralXPub.contentEquals(other.ephemeralXPub)

    override fun hashCode(): Int {
        var result = version.hashCode()
        result = 31 * result + relayBase.hashCode()
        result = 31 * result + senderEdPub.contentHashCode()
        result = 31 * result + fingerprint.hashCode()
        result = 31 * result + nonce.contentHashCode()
        result = 31 * result + recipientXPub.contentHashCode()
        result = 31 * result + ephemeralXPub.contentHashCode()
        return result
    }
}

/** What a successful pairing acceptance (or rotation-slot acceptance) gives back. */
data class AcceptedPairing(
    val epoch: UInt,
    val workspaceKey: ByteArray,
    /** The pairing (signer) device's sender id. */
    val senderId: ByteArray,
    /** The pairing device's Ed25519 public key, as named by the code (pairing) or the paired store (rotation). */
    val senderEdPub: ByteArray,
    /** This (recipient) device's sender id. */
    val recipientId: ByteArray,
    /** The relay base from the pairing code; null for a rotation slot, which travels without a code. */
    val relayBase: String?,
) {
    override fun equals(other: Any?): Boolean =
        other is AcceptedPairing && epoch == other.epoch && workspaceKey.contentEquals(other.workspaceKey) &&
            senderId.contentEquals(other.senderId) && senderEdPub.contentEquals(other.senderEdPub) &&
            recipientId.contentEquals(other.recipientId) && relayBase == other.relayBase

    override fun hashCode(): Int {
        var result = epoch.hashCode()
        result = 31 * result + workspaceKey.contentHashCode()
        result = 31 * result + senderId.contentHashCode()
        result = 31 * result + senderEdPub.contentHashCode()
        result = 31 * result + recipientId.contentHashCode()
        result = 31 * result + relayBase.hashCode()
        return result
    }
}

/** One device a rotation would wrap a fresh slot for; a null public key is skipped with a reason, never guessed at. */
data class RemainingDevice(
    val recipientId: ByteArray,
    val edPub: ByteArray?,
    val xPub: ByteArray?,
) {
    override fun equals(other: Any?): Boolean =
        other is RemainingDevice && recipientId.contentEquals(other.recipientId) &&
            edPub.contentEquals(other.edPub) && xPub.contentEquals(other.xPub)

    override fun hashCode(): Int {
        var result = recipientId.contentHashCode()
        result = 31 * result + edPub.contentHashCode()
        result = 31 * result + xPub.contentHashCode()
        return result
    }
}

/** One fresh slot a rotation made, and the recipient id it is for. */
data class RotationSlot(val recipientId: ByteArray, val slot: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is RotationSlot && recipientId.contentEquals(other.recipientId) && slot.contentEquals(other.slot)

    override fun hashCode(): Int = 31 * recipientId.hashCode() + slot.contentHashCode()
}

/** A remaining device a rotation could not wrap a slot for, with the explicit reason (reported, not silent). */
data class SkippedDevice(val recipientId: ByteArray, val reason: String) {
    override fun equals(other: Any?): Boolean =
        other is SkippedDevice && recipientId.contentEquals(other.recipientId) && reason == other.reason

    override fun hashCode(): Int = 31 * recipientId.hashCode() + reason.hashCode()
}

/**
 * What a rotation produced: the new epoch and its workspace key (the caller stores it in the vault), one
 * fresh slot per wrapped remaining device, every skipped device with its reason, and a recovery slot for
 * the new epoch when a recovery code was supplied.
 */
data class RotationResult(
    val newEpoch: UInt,
    val newWorkspaceKey: ByteArray,
    val slots: List<RotationSlot>,
    val skipped: List<SkippedDevice>,
    val recoverySlot: ByteArray?,
) {
    override fun equals(other: Any?): Boolean =
        other is RotationResult && newEpoch == other.newEpoch && newWorkspaceKey.contentEquals(other.newWorkspaceKey) &&
            slots == other.slots && skipped == other.skipped && recoverySlot.contentEquals(other.recoverySlot)

    override fun hashCode(): Int {
        var result = newEpoch.hashCode()
        result = 31 * result + newWorkspaceKey.contentHashCode()
        result = 31 * result + slots.hashCode()
        result = 31 * result + skipped.hashCode()
        result = 31 * result + recoverySlot.contentHashCode()
        return result
    }
}

/**
 * A live pairing offer (M2 PR-D1): the pairing code string plus, inside this object only, the ephemeral
 * X25519 private key behind the code's `ephemeralXPub`. Making the pairing slot is a method of this
 * object, so a code string on its own can never make a slot and the ephemeral private key never leaves
 * core. [wipe] (or closing) destroys the ephemeral key; a wiped offer makes no more slots.
 */
class PairingOffer internal constructor(
    /** The pairing code to show (or hand over out of band): the frozen v1 form, public values only. */
    val code: String,
    /** The code's decoded fields, for the caller that wants to show or log them. */
    val parsed: PairingCode,
    private val ephemeralPriv: ByteArray,
    private val pairingSeed: ByteArray,
) : AutoCloseable {
    private var wiped = false

    /**
     * Wraps [workspaceKey32] for epoch [epoch] for the recipient device whose Ed25519 public key is
     * [recipientEdPub32], signed by this pairing device, using this offer's ephemeral key — so the slot's
     * ephemeral pub is the code's `ephemeralXPub`, the binding the new device checks. Only the slot's
     * wrap nonce is drawn from [random].
     */
    fun createPairingSlot(
        workspaceKey32: ByteArray,
        epoch: UInt,
        recipientEdPub32: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        check(!wiped) { "This pairing offer was wiped; its ephemeral key no longer exists." }
        // The recipient X25519 public key is the code's (the new device checked it is its own before
        // fetching, and the slot names it again in its header for the HKDF), so it comes from the offer.
        return SyncSlot.wrapWithEphemeral(
            workspaceKey32,
            epoch,
            recipientEdPub32,
            parsed.recipientXPub,
            pairingSeed,
            ephemeralPriv,
            random,
        )
    }

    /** Destroys the ephemeral private key (and this offer's copy of the pairing seed). Idempotent; the code string stays readable. */
    fun wipe() {
        ephemeralPriv.fill(0)
        pairingSeed.fill(0)
        wiped = true
    }

    override fun close() = wipe()
}

/**
 * Pairing, revocation (epoch rotation) and rotation-slot acceptance in core (M2 PR-D1; formats frozen in
 * docs/SYNC-PROTOCOL.md *Pairing code v1* and *Pairing, revocation and recovery flows*). Trust always
 * roots in public keys verified locally — a pairing code's `senderEdPub` or a locally paired sender —
 * never in the server registry, so a relay that swaps a slot cannot substitute its own device.
 */
object SyncPairing {
    /** Pairing-code version: `v` in the JSON, and the only version this build reads or writes. */
    const val CODE_VERSION = 1

    private const val KEY_SIZE = 32
    private const val NONCE_SIZE = 16
    private const val MAX_CODE_LENGTH = 4096
    private const val MAX_RELAY_BASE_LENGTH = 2048

    private val CODE_FIELDS = setOf("v", "relayBase", "senderEdPub", "fingerprint", "nonce", "recipientXPub", "ephemeralXPub")
    private val URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toSet()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /** The fingerprint of an Ed25519 public key: the full SHA-256 as 64 lowercase hex characters. */
    fun fingerprintOf(edPublicKey32: ByteArray): String {
        require(edPublicKey32.size == KEY_SIZE) { "An Ed25519 public key is 32 bytes." }
        return SyncHex.encode(MessageDigest.getInstance("SHA-256").digest(edPublicKey32))
    }

    /**
     * Creates a pairing offer: the pairing device (its seed is [pairingSeed32]) introduces the new device
     * whose X25519 public key is [recipientXPub32]. Draws from [random], in order: the ephemeral X25519
     * scalar (32 bytes), then the one-time nonce (16 bytes). The returned [PairingOffer] carries the code
     * string and, inside core only, the ephemeral private key the slot is made with.
     */
    fun createPairingOffer(
        pairingSeed32: ByteArray,
        relayBase: String,
        recipientXPub32: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): PairingOffer {
        require(pairingSeed32.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes." }
        require(recipientXPub32.size == KEY_SIZE) { "A recipient X25519 public key is 32 bytes." }
        require(relayBase.isNotBlank() && relayBase.length <= MAX_RELAY_BASE_LENGTH) { "A relay base address is required." }
        val ephemeralPriv = ByteArray(KEY_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val senderEdPub = BcCurveOps.edPublicKey(pairingSeed32)
        val parsed = PairingCode(
            version = CODE_VERSION,
            relayBase = relayBase.trim(),
            senderEdPub = senderEdPub,
            fingerprint = fingerprintOf(senderEdPub),
            nonce = nonce,
            recipientXPub = recipientXPub32.copyOf(),
            ephemeralXPub = BcCurveOps.xPublicKey(ephemeralPriv),
        )
        return PairingOffer(encodeCode(parsed), parsed, ephemeralPriv, pairingSeed32.copyOf())
    }

    /**
     * Makes the pairing slot for a live [offer]: the one-step form of `offer.createPairingSlot`, for a
     * caller holding the offer and the workspace key (the controller's pair flow makes code and slot in
     * one call). A code string alone can never make a slot — this needs the live object.
     */
    fun createPairingSlot(
        offer: PairingOffer,
        workspaceKey32: ByteArray,
        epoch: UInt,
        recipientEdPub32: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): ByteArray = offer.createPairingSlot(workspaceKey32, epoch, recipientEdPub32, random)

    /**
     * Parses and validates a pairing code fail-closed, in the frozen order of docs/SYNC-PROTOCOL.md:
     * code form (base64url without padding, at most [MAX_CODE_LENGTH] characters), JSON with exactly the
     * seven frozen fields at their frozen lengths, `v` = 1, then the fingerprint recomputed over
     * `senderEdPub`. Nothing is trusted until every check has passed.
     */
    fun parsePairingCode(codeText: String): PairingCode {
        val code = codeText.trim()
        if (code.isEmpty() || code.length > MAX_CODE_LENGTH || code.any { it !in URL_ALPHABET }) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code is not base64url without padding.")
        }
        val jsonBytes = try {
            Base64.getUrlDecoder().decode(code)
        } catch (e: IllegalArgumentException) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code is not base64url without padding.")
        }
        if (encoder.encodeToString(jsonBytes) != code) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code is not canonical base64url without padding.")
        }
        val root = try {
            Json.parseToJsonElement(String(jsonBytes, Charsets.UTF_8)).jsonObject
        } catch (e: Exception) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code does not carry the promised JSON.")
        }
        if (root.keys != CODE_FIELDS) {
            throw SyncPairingException(
                SyncPairingException.Reason.BadCode,
                "This pairing code must carry exactly the fields ${CODE_FIELDS.sorted().joinToString(", ")}.",
            )
        }
        val version = root["v"]?.jsonPrimitive?.intOrNull
            ?: throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code's version is not a number.")
        if (version != CODE_VERSION) {
            throw SyncPairingException(
                SyncPairingException.Reason.BadVersion,
                if (version > CODE_VERSION) "This pairing code was made by a newer version of Cercis. Update the app first."
                else "This pairing code is damaged: version $version.",
            )
        }
        val relayBase = root["relayBase"]?.jsonPrimitive?.contentOrNull
            ?: throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code has no relay address.")
        if (relayBase.isBlank() || relayBase.length > MAX_RELAY_BASE_LENGTH) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code's relay address is not usable.")
        }
        val senderEdPub = decodeField(root["senderEdPub"]?.jsonPrimitive?.contentOrNull, "senderEdPub", KEY_SIZE)
        val nonce = decodeField(root["nonce"]?.jsonPrimitive?.contentOrNull, "nonce", NONCE_SIZE)
        val recipientXPub = decodeField(root["recipientXPub"]?.jsonPrimitive?.contentOrNull, "recipientXPub", KEY_SIZE)
        val ephemeralXPub = decodeField(root["ephemeralXPub"]?.jsonPrimitive?.contentOrNull, "ephemeralXPub", KEY_SIZE)
        val fingerprint = root["fingerprint"]?.jsonPrimitive?.contentOrNull
            ?: throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code has no fingerprint.")
        if (fingerprint.length != 64 || fingerprint.any { it !in "0123456789abcdef" } || fingerprint != fingerprintOf(senderEdPub)) {
            throw SyncPairingException(
                SyncPairingException.Reason.FingerprintMismatch,
                "This pairing code's fingerprint does not match its sender public key.",
            )
        }
        return PairingCode(version, relayBase, senderEdPub, fingerprint, nonce, recipientXPub, ephemeralXPub)
    }

    /**
     * Accepts a pairing on the new device: parses [codeText] (fingerprint recomputed over the code's
     * `senderEdPub`), checks the code's `recipientXPub` is this device's own derived X25519 public key,
     * then takes the one fetched slot that binds the code (sender, recipient, recipient X25519 pub and
     * ephemeral pub all equal) and unwraps it with [ownXPriv32] — its signature verified against the
     * code's public key, never the server registry. Distinct refusals: see [SyncPairingException].
     */
    fun acceptPairing(
        codeText: String,
        ownXPriv32: ByteArray,
        ownEdPub32: ByteArray,
        slotBytesList: List<ByteArray>,
    ): AcceptedPairing {
        require(ownXPriv32.size == KEY_SIZE) { "An X25519 scalar is 32 bytes." }
        require(ownEdPub32.size == KEY_SIZE) { "An Ed25519 public key is 32 bytes." }
        val parsed = parsePairingCode(codeText)
        val ownXPub = BcCurveOps.xPublicKey(ownXPriv32)
        if (!ownXPub.contentEquals(parsed.recipientXPub)) {
            throw SyncPairingException(
                SyncPairingException.Reason.WrongRecipient,
                "This pairing code is for another device.",
            )
        }
        val ownSenderId = SyncEnvelope.senderId(ownEdPub32)
        val pairingSenderId = SyncEnvelope.senderId(parsed.senderEdPub)
        val candidates = slotBytesList.mapNotNull { slot ->
            val header = SyncSlot.headerOf(slot) ?: return@mapNotNull null
            if (header.senderId.contentEquals(pairingSenderId) && header.recipientId.contentEquals(ownSenderId) &&
                header.recipientXPub.contentEquals(parsed.recipientXPub) && header.ephemeralXPub.contentEquals(parsed.ephemeralXPub)
            ) {
                slot
            } else {
                null
            }
        }
        if (candidates.isEmpty()) {
            throw SyncPairingException(
                SyncPairingException.Reason.NoSlotForPairing,
                "No fetched slot belongs to this pairing code on this device.",
            )
        }
        var firstFailure: SyncPairingException? = null
        for (candidate in candidates) {
            try {
                val unwrapped = SyncSlot.unwrap(candidate, ownXPriv32) { senderId ->
                    if (senderId.contentEquals(pairingSenderId)) parsed.senderEdPub.copyOf() else null
                }
                return AcceptedPairing(
                    epoch = unwrapped.epoch,
                    workspaceKey = unwrapped.workspaceKey,
                    senderId = unwrapped.senderId,
                    senderEdPub = parsed.senderEdPub.copyOf(),
                    recipientId = unwrapped.recipientId,
                    relayBase = parsed.relayBase,
                )
            } catch (e: SyncSlotException) {
                if (firstFailure == null) firstFailure = e.toPairingException()
            }
        }
        throw firstFailure ?: throw SyncPairingException(SyncPairingException.Reason.NoSlotForPairing, "No fetched slot belongs to this pairing code on this device.")
    }

    /**
     * Accepts one rotation slot (epoch+1 after a revocation) on a remaining device: the slot header must
     * name this device as recipient, and its signature is verified against [senderPubFor] — the locally
     * paired signer keys, never the server registry — before the workspace key unwraps.
     */
    fun acceptRotationSlot(
        slot: ByteArray,
        ownXPriv32: ByteArray,
        ownEdPub32: ByteArray,
        senderPubFor: (ByteArray) -> ByteArray?,
    ): AcceptedPairing {
        require(ownXPriv32.size == KEY_SIZE) { "An X25519 scalar is 32 bytes." }
        require(ownEdPub32.size == KEY_SIZE) { "An Ed25519 public key is 32 bytes." }
        val header = SyncSlot.headerOf(slot)
            ?: throw SyncPairingException(SyncPairingException.Reason.BadSlot, "This is not a structurally sound sync slot.")
        val ownSenderId = SyncEnvelope.senderId(ownEdPub32)
        if (!header.recipientId.contentEquals(ownSenderId)) {
            throw SyncPairingException(SyncPairingException.Reason.WrongRecipient, "This slot is for another device.")
        }
        val unwrapped = try {
            SyncSlot.unwrap(slot, ownXPriv32, senderPubFor)
        } catch (e: SyncSlotException) {
            throw e.toPairingException()
        }
        val senderEdPub = senderPubFor(unwrapped.senderId.copyOf())
            ?: throw SyncPairingException(SyncPairingException.Reason.UnknownSender, "This slot's signer is not a paired device.")
        return AcceptedPairing(
            epoch = unwrapped.epoch,
            workspaceKey = unwrapped.workspaceKey,
            senderId = unwrapped.senderId,
            senderEdPub = senderEdPub,
            recipientId = unwrapped.recipientId,
            relayBase = null,
        )
    }

    /**
     * Revocation by epoch rotation: makes a fresh slot at [newEpoch] (the caller picks epoch+1) for every
     * remaining device that can be wrapped for, signed by the revoking device ([revokerSeed32]), plus a
     * recovery slot for the new epoch when [recoveryCodeBytes16] is supplied. A remaining device whose
     * public keys are missing or unusable (no Ed25519/X25519 public key known — for example a sender
     * paired before its X25519 pub was stored — or an all-zero agreement) is skipped with an explicit
     * reason in the result, never silently dropped. The revoked device is simply absent from
     * [remainingDevices]: rotation is forward-only, so it keeps what it copied at earlier epochs and
     * gains nothing at the new one.
     *
     * Draws from [random], in order: the new workspace key (only when [newWorkspaceKey32] is null), then
     * per wrapped device the slot's ephemeral scalar and wrap nonce (in list order), then the recovery
     * slot's salt and wrap nonce (when a recovery code is supplied).
     */
    fun rotateEpoch(
        newEpoch: UInt,
        remainingDevices: List<RemainingDevice>,
        revokerSeed32: ByteArray,
        newWorkspaceKey32: ByteArray? = null,
        recoveryCodeBytes16: ByteArray? = null,
        random: SecureRandom = SecureRandom(),
    ): RotationResult {
        require(revokerSeed32.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes." }
        require(newEpoch != 0u) { "The key epoch starts at 1." }
        if (newWorkspaceKey32 != null) require(newWorkspaceKey32.size == KEY_SIZE) { "A workspace key is 32 bytes." }
        if (recoveryCodeBytes16 != null) require(recoveryCodeBytes16.size == SyncRecoverySlot.CODE_SIZE) { "A recovery code is 16 bytes." }
        val newWorkspaceKey = newWorkspaceKey32?.copyOf() ?: ByteArray(KEY_SIZE).also(random::nextBytes)
        val slots = ArrayList<RotationSlot>()
        val skipped = ArrayList<SkippedDevice>()
        val seen = HashSet<String>()
        for (device in remainingDevices) {
            val recipientHex = SyncHex.encode(device.recipientId)
            fun skip(reason: String) {
                skipped += SkippedDevice(device.recipientId.copyOf(), reason)
            }
            if (device.recipientId.size != 16) {
                skip("Recipient id is not 16 bytes.")
                continue
            }
            if (!seen.add(recipientHex)) {
                skip("Duplicate remaining device; only the first entry was wrapped.")
                continue
            }
            val edPub = device.edPub
            if (edPub == null || edPub.size != KEY_SIZE) {
                skip("Ed25519 public key unknown, so no recipient id can be bound.")
                continue
            }
            if (!SyncEnvelope.senderId(edPub).contentEquals(device.recipientId)) {
                skip("Recipient id does not match its Ed25519 public key.")
                continue
            }
            val xPub = device.xPub
            if (xPub == null || xPub.size != KEY_SIZE) {
                skip("X25519 public key unknown (paired before it was stored); re-pair this device to revoke around it.")
                continue
            }
            try {
                val slot = SyncSlot.wrap(newWorkspaceKey, newEpoch, edPub, xPub, revokerSeed32, random)
                slots += RotationSlot(device.recipientId.copyOf(), slot)
            } catch (e: SyncSlotException) {
                skip("Slot wrap refused (${e.reason}): ${e.message}")
            }
        }
        val recoverySlot = recoveryCodeBytes16?.let { code ->
            SyncRecoverySlot.wrapRecovery(newWorkspaceKey, newEpoch, code, revokerSeed32, random)
        }
        return RotationResult(newEpoch, newWorkspaceKey, slots, skipped, recoverySlot)
    }

    /** The frozen code form of a parsed code: compact JSON (fields in the frozen order) as UTF-8, base64url without padding. */
    internal fun encodeCode(parsed: PairingCode): String {
        val json = buildJsonObject {
            put("v", parsed.version)
            put("relayBase", parsed.relayBase)
            put("senderEdPub", encoder.encodeToString(parsed.senderEdPub))
            put("fingerprint", parsed.fingerprint)
            put("nonce", encoder.encodeToString(parsed.nonce))
            put("recipientXPub", encoder.encodeToString(parsed.recipientXPub))
            put("ephemeralXPub", encoder.encodeToString(parsed.ephemeralXPub))
        }
        return encoder.encodeToString(json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun decodeField(text: String?, field: String, expectedBytes: Int): ByteArray {
        if (text == null || text.any { it !in URL_ALPHABET }) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code's $field is not base64url without padding.")
        }
        val bytes = try {
            Base64.getUrlDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            throw SyncPairingException(SyncPairingException.Reason.BadCode, "This pairing code's $field is not base64url without padding.")
        }
        if (bytes.size != expectedBytes || encoder.encodeToString(bytes) != text) {
            throw SyncPairingException(
                SyncPairingException.Reason.BadCode,
                "This pairing code's $field has ${bytes.size} bytes, not $expectedBytes.",
            )
        }
        return bytes
    }

    /** Slot-level refusals keep their distinct meaning when they surface through a pairing acceptance. */
    private fun SyncSlotException.toPairingException(): SyncPairingException = SyncPairingException(
        when (reason) {
            SyncSlotException.Reason.BadSignature -> SyncPairingException.Reason.BadSignature
            SyncSlotException.Reason.UnknownSender -> SyncPairingException.Reason.UnknownSender
            SyncSlotException.Reason.ZeroAgreement -> SyncPairingException.Reason.ZeroAgreement
            SyncSlotException.Reason.UnwrapFailed -> SyncPairingException.Reason.UnwrapFailed
            else -> SyncPairingException.Reason.BadSlot
        },
        message ?: "This sync slot was refused.",
    )
}
