package nl.tufein.openconnect.sync

import nl.tufein.openconnect.core.homeserver.AddressCheck
import nl.tufein.openconnect.core.homeserver.HomeServerAddress
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.RemainingDevice
import nl.tufein.openconnect.core.sync.SkippedDevice
import nl.tufein.openconnect.core.sync.SyncEngine
import nl.tufein.openconnect.core.sync.SyncEnvelope
import nl.tufein.openconnect.core.sync.SyncKeyDerivation
import nl.tufein.openconnect.core.sync.SyncKeys
import nl.tufein.openconnect.core.sync.SyncPairing
import nl.tufein.openconnect.core.sync.SyncPairingException
import nl.tufein.openconnect.core.sync.SyncRecoverySlot
import nl.tufein.openconnect.core.sync.SyncRecoverySlotException
import nl.tufein.openconnect.core.sync.SyncSlot
import nl.tufein.openconnect.core.sync.SyncSlotException
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.core.sync.SyncTransportFailure
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.data.SqliteSyncStore
import nl.tufein.openconnect.data.SyncBytes
import java.security.SecureRandom

/**
 * Where the device-sync switch, workspace id and this device's keys live: the switch and workspace id as plain
 * preferences, the keys as Base64 strings in the secret vault (the vault stores strings only —
 * [nl.tufein.openconnect.data.SettingsStore.sync] is the real one; tests pass a map). The relay address and
 * phone token are not here: they are the existing home-server settings, read through the controller's providers.
 */
interface DeviceSyncSettings {
    /** Whether the encrypted device sync may run at all. Off by default; only the switch (D2, later) turns it on. */
    var enabled: Boolean

    /** The 32-hex workspace id, or null before the first bootstrap generated one. */
    var workspaceId: String?

    /** Whether secrets can be stored at all; generating keys nobody can keep would mint a new device every run. */
    val canStoreKeys: Boolean

    /** This device's Ed25519 seed (32 bytes, Base64), or null before the first bootstrap generated it. */
    var signerSeedB64: String?

    /** This device's X25519 private key (32 bytes, Base64), or null before the first bootstrap generated it. */
    var x25519PrivateB64: String?

    /** The epoch-1 workspace key (32 bytes, Base64) once bootstrapped, or null before that. */
    var workspaceKeyEpoch1B64: String?

    /**
     * The workspace key of a later epoch (32 bytes, Base64), or null when this device holds none for it
     * (M2 PR-D1). The default keeps the C2 shape for existing implementations: epoch 1 reads the
     * [workspaceKeyEpoch1B64] vault entry that C2 wrote, later epochs have no key; the real settings
     * store overrides both functions with one vault entry per epoch, epoch 1 keeping its C2 entry so an
     * existing genesis key stays findable where C2 put it.
     */
    fun workspaceKeyB64ForEpoch(epoch: UInt): String? = if (epoch == GENESIS_EPOCH_FOR_SETTINGS) workspaceKeyEpoch1B64 else null

    /** Stores a later epoch's workspace key; see [workspaceKeyB64ForEpoch]. */
    fun putWorkspaceKeyB64(epoch: UInt, value: String?) {
        if (epoch == GENESIS_EPOCH_FOR_SETTINGS) workspaceKeyEpoch1B64 = value
    }

    companion object {
        /** Genesis is epoch 1, here and in core; named once so the defaults above cannot drift from it. */
        const val GENESIS_EPOCH_FOR_SETTINGS = 1u
    }
}

/** How one [DeviceSyncController.syncInBackground] ended, for the worker and (later) the UI to read. */
enum class DeviceSyncOutcome {
    /** The switch is off: nothing ran, no keys were touched, no network was attempted. */
    Disabled,

    /** On, but the home-server address or token is missing or unusable (or keys cannot be stored). */
    NotConfigured,

    /** The relay could not be reached, redirected, was too large, errored, or answered gibberish: try again next tick. */
    NoNetwork,

    /** The server answered 404: no sync relay there, or no phone token set on it. */
    RelayNotFound,

    /** The relay refused our own bytes (403/409/422), a stored key is damaged, or no slot unwraps for this device. */
    Rejected,

    /** Something local failed unexpectedly (the sync state rolled back either way; nothing was half-applied). */
    Failed,

    /** One pull-then-push round completed; see [DeviceSyncResult.pulled] and [DeviceSyncResult.pushed]. */
    Ok,
}

/** The outcome of one background round, with the engine's pull/push counts when it got that far. */
data class DeviceSyncResult(
    val outcome: DeviceSyncOutcome,
    val pulled: Int = 0,
    val pushed: Int = 0,
)

/**
 * The outcome of a pairing or recovery step (M2 PR-D1): the shared [DeviceSyncOutcome] vocabulary plus,
 * when the refusal is distinct in core (bad code, fingerprint mismatch, bad signature, wrong recipient,
 * unknown signer, wrong recovery code…), that reason in [reason] for the caller (D2) to show honestly.
 * [code] is set only by a successful `pairNewDevice`; [epoch] is the epoch whose workspace key landed.
 */
data class PairingResult(
    val outcome: DeviceSyncOutcome,
    val code: String? = null,
    val epoch: UInt? = null,
    val reason: String? = null,
)

/** The outcome of a revocation (M2 PR-D1): the new epoch, how many slots were put, who was skipped and why, and the recovery slot when one was made. */
data class RevokeResult(
    val outcome: DeviceSyncOutcome,
    val newEpoch: UInt? = null,
    val slotsPut: Int = 0,
    val skipped: List<SkippedDevice> = emptyList(),
    val recoverySlot: ByteArray? = null,
    val reason: String? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is RevokeResult && outcome == other.outcome && newEpoch == other.newEpoch && slotsPut == other.slotsPut &&
            skipped == other.skipped && recoverySlot.contentEquals(other.recoverySlot) && reason == other.reason

    override fun hashCode(): Int {
        var result = outcome.hashCode()
        result = 31 * result + newEpoch.hashCode()
        result = 31 * result + slotsPut.hashCode()
        result = 31 * result + skipped.hashCode()
        result = 31 * result + recoverySlot.contentHashCode()
        result = 31 * result + reason.hashCode()
        return result
    }
}

/**
 * M2 PR-C2: the app-side device sync — keys, bootstrap, scheduling. M2 PR-D1 adds the pairing,
 * revocation and recovery seams below (`pairNewDevice`/`pairFromCode`, `revokeDevice`,
 * `recoverFromCode`) in core-backed form, still with no UI (D2 binds screens to these): this controller
 * is the whole seam a later switch and those screens bind to.
 *
 * Keys: this device's Ed25519 seed and X25519 private key are generated once and kept as Base64 strings in the
 * secret vault through [DeviceSyncSettings]; an existing key is always reused, never regenerated over itself.
 * The sender id is `SHA-256(Ed25519 public key of the seed)[0:16]`, derived the one way core derives it.
 *
 * Bootstrap (only when this device holds no workspace key yet): register this sender with the relay, then
 * look at the epoch-1 slots. A slot for this device that unwraps with sender = this device gives the workspace
 * key. No slots at all means this device is the genesis device: a fresh workspace key is wrapped for itself
 * (recipient and pairing sender both this device) and put. Slots that exist but none for this device means the
 * workspace already lives elsewhere — pairing that device in is [pairFromCode]'s flow, and generating a rival
 * genesis key here would split the workspace, so the round ends [DeviceSyncOutcome.Rejected] instead. With a
 * vault key in hand, bootstrap also discovers rotated epochs a paired peer made for this device (D1); the
 * genesis path above is C2's, unchanged.
 *
 * [enable]/[disable] persist the switch through settings and plan or cancel the periodic worker through
 * [onBackgroundWanted] (the app passes WorkManager's set, as the other controllers pass theirs). D2's switch
 * only has to call these two.
 */
class DeviceSyncController(
    private val repo: SqliteRepository,
    val store: SqliteSyncStore,
    private val settings: DeviceSyncSettings,
    private val address: () -> String?,
    private val token: () -> String?,
    private val transportFactory: () -> RelayTransport,
    private val onBackgroundWanted: (Boolean) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val random: SecureRandom = SecureRandom(),
) {
    /** Switches device sync on, persists it, and plans the periodic job. The call D2's switch will make. */
    fun enable() {
        settings.enabled = true
        onBackgroundWanted(true)
    }

    /** Switches device sync off, persists it, and cancels the periodic job. A run already going still checks the switch itself. */
    fun disable() {
        settings.enabled = false
        onBackgroundWanted(false)
    }

    fun setEnabled(on: Boolean) = if (on) enable() else disable()

    /**
     * One background round: nothing at all while the switch is off; otherwise bootstrap (register sender, own
     * slot) when needed and one engine pull-then-push over the persistent store. Failures come back as an
     * [DeviceSyncOutcome], never as a throw the worker would have to guess at.
     */
    fun syncInBackground(): DeviceSyncResult {
        configuredOutcome()?.let { return DeviceSyncResult(it) }
        workspaceIdOrGenerate()
        val material = materialOrNull() ?: return DeviceSyncResult(DeviceSyncOutcome.Rejected)
        val transport = transportFactory()
        val workspaceKeys = try {
            bootstrap(transport, material)
        } catch (e: SyncTransportException) {
            return DeviceSyncResult(outcomeFor(e))
        } catch (e: SyncSlotException) {
            return DeviceSyncResult(DeviceSyncOutcome.Rejected)
        } catch (_: IllegalArgumentException) {
            return DeviceSyncResult(DeviceSyncOutcome.Rejected)
        } catch (_: Exception) {
            return DeviceSyncResult(DeviceSyncOutcome.Failed)
        } ?: return DeviceSyncResult(DeviceSyncOutcome.Rejected)
        val keys = VaultKeys(material, workspaceKeys)
        val report = try {
            SyncEngine(repo, store, transport, keys, nowMs, random).syncOnce()
        } catch (e: SyncTransportException) {
            return DeviceSyncResult(outcomeFor(e))
        } catch (_: Exception) {
            // Including a failure halfway through applying one envelope: the store's transaction rolled the
            // whole envelope back, so the next round walks it again. Nothing is half-applied to report.
            return DeviceSyncResult(DeviceSyncOutcome.Failed)
        }
        if (report.pushFailed) {
            // The engine stops the batch on any failed post and still returns; the transport kept which kind it
            // was, so a 403 on our own envelope stays visible here instead of looking like a network hiccup.
            val failure = transport.lastFailure
            return DeviceSyncResult(if (failure != null) outcomeFor(failure) else DeviceSyncOutcome.NoNetwork, report.pulled, report.pushed)
        }
        return DeviceSyncResult(DeviceSyncOutcome.Ok, report.pulled, report.pushed)
    }

    /**
     * Pairs a new device in (M2 PR-D1, existing-device side), in one step: makes the pairing code for the
     * new device whose public keys the caller supplies out of band (showing/scanning them is D2's work),
     * wraps the current epoch's workspace key into the pairing slot with the offer's ephemeral key, and
     * puts the slot to the relay. The ephemeral private key never leaves the core offer object and is
     * wiped when the slot is made. The new device is stored as a paired sender with both its public keys,
     * so a later revocation can wrap a fresh slot for it. [PairingResult.code] is the code to hand over;
     * it carries public values only. Requires an existing workspace key (a sync round's genesis
     * bootstrap mints it); without one this refuses rather than inventing a rival workspace.
     */
    fun pairNewDevice(recipientEdPub: ByteArray, recipientXPub: ByteArray): PairingResult {
        configuredOutcome()?.let { return PairingResult(it) }
        val material = materialOrNull() ?: return PairingResult(DeviceSyncOutcome.Rejected, reason = "A stored device key is damaged.")
        if (recipientEdPub.size != 32 || recipientXPub.size != 32) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = "The new device's public keys are not 32 bytes each.")
        }
        val workspaceKeys = loadWorkspaceKeys()
        val currentEpoch = workspaceKeys.keys.maxOrNull()
            ?: return PairingResult(DeviceSyncOutcome.Rejected, reason = "No workspace key yet; run a sync round first.")
        workspaceIdOrGenerate()
        val typedAddress = address()?.trim().orEmpty()
        val offer = try {
            SyncPairing.createPairingOffer(material.signerSeed, typedAddress, recipientXPub, random)
        } catch (e: IllegalArgumentException) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = e.message)
        }
        val slot = try {
            offer.createPairingSlot(workspaceKeys.getValue(currentEpoch), currentEpoch, recipientEdPub, random)
        } catch (e: Exception) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = e.message)
        } finally {
            offer.wipe()
        }
        val transport = transportFactory()
        try {
            transport.putSlot(slot)
        } catch (e: SyncTransportException) {
            return PairingResult(outcomeFor(e), reason = e.message)
        }
        store.putPairedSender(SyncEnvelope.senderId(recipientEdPub), recipientEdPub, recipientXPub)
        return PairingResult(DeviceSyncOutcome.Ok, code = offer.code, epoch = currentEpoch)
    }

    /**
     * Pairs this device in from a pairing code (M2 PR-D1, new-device side): parses the code fail-closed,
     * probes the relay's slots epoch by epoch (1 upward, at most 64, stopping at the first empty epoch),
     * accepts the one slot that binds the code — signature verified against the code's public key, never
     * the server registry — and stores the unwrapped workspace key per epoch in the vault. The pairing
     * device is stored as a paired sender with the code's Ed25519 public key and a null X25519 public
     * key (a pairing code carries none for it; a later pairing it makes for this device can teach this
     * device one, and revocation skips a null-X25519 sender with an explicit reason until then).
     *
     * The workspace partition is not in a v1 pairing code: pass [workspaceId] (32 hex) when this device
     * must adopt the workspace's id before fetching — D2 obtains it out of band alongside the code — or
     * the already-configured/generated one is used, exactly as a sync round would.
     */
    fun pairFromCode(codeText: String, workspaceId: String? = null): PairingResult {
        configuredOutcome()?.let { return PairingResult(it) }
        val material = materialOrNull() ?: return PairingResult(DeviceSyncOutcome.Rejected, reason = "A stored device key is damaged.")
        if (workspaceId != null) {
            val adopted = workspaceId.trim().lowercase()
            if (!Regex("[0-9a-f]{32}").matches(adopted)) {
                return PairingResult(DeviceSyncOutcome.Rejected, reason = "The workspace id is not 32 hex characters.")
            }
            settings.workspaceId = adopted
            store.setWorkspaceId(adopted)
        } else {
            workspaceIdOrGenerate()
        }
        try {
            SyncPairing.parsePairingCode(codeText)
        } catch (e: SyncPairingException) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = "${e.reason}: ${e.message}")
        }
        val transport = transportFactory()
        val fetched = ArrayList<ByteArray>()
        var epoch = GENESIS_EPOCH
        var probes = 0
        while (probes < MAX_EPOCH_PROBES) {
            probes++
            val slots = try {
                transport.fetchSlots(epoch)
            } catch (e: SyncTransportException) {
                return PairingResult(outcomeFor(e), reason = e.message)
            }
            val forEpoch = slots.filter { SyncSlot.headerOf(it.slot)?.epoch == epoch }.map { it.slot }
            if (forEpoch.isEmpty()) break
            fetched += forEpoch
            val accepted = try {
                SyncPairing.acceptPairing(codeText, material.x25519Private, material.edPublicKey, fetched)
            } catch (e: SyncPairingException) {
                if (e.reason == SyncPairingException.Reason.NoSlotForPairing) {
                    null
                } else {
                    return PairingResult(DeviceSyncOutcome.Rejected, reason = "${e.reason}: ${e.message}")
                }
            }
            if (accepted != null) {
                try {
                    transport.registerSender(SyncBytes.hex(material.senderId), SyncBytes.b64(material.edPublicKey), accepted.epoch)
                } catch (e: SyncTransportException) {
                    return PairingResult(outcomeFor(e), reason = e.message)
                }
                store.putPairedSender(accepted.senderId, accepted.senderEdPub, null)
                store.putPairedSender(material.senderId, material.edPublicKey, material.xPublicKey)
                putWorkspaceKey(accepted.epoch, accepted.workspaceKey)
                store.setHighestEpoch(accepted.epoch)
                return PairingResult(DeviceSyncOutcome.Ok, epoch = accepted.epoch)
            }
            epoch++
        }
        return PairingResult(
            DeviceSyncOutcome.Rejected,
            reason = "${SyncPairingException.Reason.NoSlotForPairing}: No fetched slot belongs to this pairing code on this device.",
        )
    }

    /**
     * Revokes a paired device by epoch rotation (M2 PR-D1): draws a fresh workspace key for epoch+1,
     * wraps a fresh slot for every remaining paired device whose X25519 public key is known (this device
     * included; a sender paired before its X25519 pub was stored is skipped with an explicit reason in
     * [RevokeResult.skipped] and stays paired but unwrapped at the new epoch), puts the slots, and only
     * then stores the new key, drops the revoked device from the paired senders and moves the highest
     * epoch seen. With [recoveryCodeBytes16] a recovery slot for the new epoch is made too and returned
     * in [RevokeResult.recoverySlot] (offline material; it never goes to the relay). Rotation is
     * forward-only: the revoked device keeps earlier epochs it copied and gains nothing at epoch+1.
     */
    fun revokeDevice(recipientId: ByteArray, recoveryCodeBytes16: ByteArray? = null): RevokeResult {
        configuredOutcome()?.let { return RevokeResult(it) }
        if (recipientId.size != 16) return RevokeResult(DeviceSyncOutcome.Rejected, reason = "A recipient id is 16 bytes.")
        val material = materialOrNull() ?: return RevokeResult(DeviceSyncOutcome.Rejected, reason = "A stored device key is damaged.")
        if (recipientId.contentEquals(material.senderId)) {
            return RevokeResult(DeviceSyncOutcome.Rejected, reason = "This device cannot revoke itself.")
        }
        val currentEpoch = loadWorkspaceKeys().keys.maxOrNull()
            ?: return RevokeResult(DeviceSyncOutcome.Rejected, reason = "No workspace key yet; run a sync round first.")
        if (recoveryCodeBytes16 != null && recoveryCodeBytes16.size != SyncRecoverySlot.CODE_SIZE) {
            return RevokeResult(DeviceSyncOutcome.Rejected, reason = "A recovery code is ${SyncRecoverySlot.CODE_SIZE} bytes.")
        }
        workspaceIdOrGenerate()
        val remaining = store.pairedSenders()
            .filterNot { it.senderId.contentEquals(recipientId) }
            .map { RemainingDevice(it.senderId, it.edPub, it.xPub) }
            .toMutableList()
        if (remaining.none { it.recipientId.contentEquals(material.senderId) }) {
            remaining += RemainingDevice(material.senderId, material.edPublicKey, material.xPublicKey)
        }
        val newEpoch = currentEpoch + 1u
        val newWorkspaceKey = ByteArray(32).also(random::nextBytes)
        val rotation = try {
            SyncPairing.rotateEpoch(newEpoch, remaining, material.signerSeed, newWorkspaceKey, recoveryCodeBytes16, random)
        } catch (e: Exception) {
            return RevokeResult(DeviceSyncOutcome.Rejected, reason = e.message)
        }
        val transport = transportFactory()
        var slotsPut = 0
        for (rotationSlot in rotation.slots) {
            try {
                transport.putSlot(rotationSlot.slot)
                slotsPut++
            } catch (e: SyncTransportException) {
                return RevokeResult(outcomeFor(e), slotsPut = slotsPut, skipped = rotation.skipped, reason = e.message)
            }
        }
        putWorkspaceKey(newEpoch, rotation.newWorkspaceKey)
        store.setHighestEpoch(newEpoch)
        store.removePairedSender(recipientId)
        store.putPairedSender(material.senderId, material.edPublicKey, material.xPublicKey)
        return RevokeResult(
            outcome = DeviceSyncOutcome.Ok,
            newEpoch = newEpoch,
            slotsPut = slotsPut,
            skipped = rotation.skipped,
            recoverySlot = rotation.recoverySlot,
        )
    }

    /**
     * Recovers the workspace key from offline recovery material (M2 PR-D1): a recovery code text (the
     * 32-hex form), the recovery slot bytes the owner kept, and the signer device's Ed25519 public key
     * supplied out of band with that material. The slot's signature is verified first against a known
     * signer key (the supplied one, or an already-paired one) and only then unwrapped; the workspace key
     * is stored per epoch in the vault exactly as a pairing would store it, and the signer is stored as
     * a paired sender. No network, address or switch state is needed — this is the lost-every-device
     * path, on a fresh install with fresh device keys. There is no operator reset.
     */
    fun recoverFromCode(codeText: String, recoverySlot: ByteArray, expectedSignerEdPub: ByteArray): PairingResult {
        if (!settings.canStoreKeys) return PairingResult(DeviceSyncOutcome.NotConfigured)
        val material = materialOrNull() ?: return PairingResult(DeviceSyncOutcome.Rejected, reason = "A stored device key is damaged.")
        if (expectedSignerEdPub.size != 32) return PairingResult(DeviceSyncOutcome.Rejected, reason = "The signer public key is not 32 bytes.")
        val codeBytes = try {
            SyncRecoverySlot.decodeRecoveryCode(codeText)
        } catch (e: SyncRecoverySlotException) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = "${e.reason}: ${e.message}")
        }
        val expectedSignerId = SyncEnvelope.senderId(expectedSignerEdPub)
        val unwrapped = try {
            SyncRecoverySlot.unwrapRecovery(recoverySlot, codeBytes) { signerId ->
                if (signerId.contentEquals(expectedSignerId)) {
                    expectedSignerEdPub.copyOf()
                } else {
                    store.senderPubFor(signerId)
                }
            }
        } catch (e: SyncRecoverySlotException) {
            return PairingResult(DeviceSyncOutcome.Rejected, reason = "${e.reason}: ${e.message}")
        }
        val knownSignerXPub = store.pairedSenders().firstOrNull { it.senderId.contentEquals(unwrapped.signerId) }?.xPub
        putWorkspaceKey(unwrapped.epoch, unwrapped.workspaceKey)
        store.setHighestEpoch(unwrapped.epoch)
        store.putPairedSender(unwrapped.signerId, expectedSignerEdPub, knownSignerXPub)
        store.putPairedSender(material.senderId, material.edPublicKey, material.xPublicKey)
        return PairingResult(DeviceSyncOutcome.Ok, epoch = unwrapped.epoch)
    }

    /** The gate every networked device-sync step shares: switch on, usable address and token, keys storable. Null means go. */
    private fun configuredOutcome(): DeviceSyncOutcome? {
        if (!settings.enabled) return DeviceSyncOutcome.Disabled
        val typedAddress = address()?.takeIf { it.isNotBlank() } ?: return DeviceSyncOutcome.NotConfigured
        if (HomeServerAddress.check(typedAddress) !is AddressCheck.Ok) return DeviceSyncOutcome.NotConfigured
        if (token().isNullOrBlank()) return DeviceSyncOutcome.NotConfigured
        if (!settings.canStoreKeys) return DeviceSyncOutcome.NotConfigured
        return null
    }

    /** This device's vault keys, loaded or minted once; null when a stored key is damaged (fail closed, never regenerated over). */
    private fun materialOrNull(): KeyMaterial? = try {
        loadOrCreateKeys()
    } catch (_: IllegalArgumentException) {
        null
    }

    /** 404 is its own outcome; 403/422/409 on our own bytes are rejections; everything else is worth a retry. */
    private fun outcomeFor(failure: SyncTransportException): DeviceSyncOutcome = when (failure.failure) {
        SyncTransportFailure.NOT_FOUND -> DeviceSyncOutcome.RelayNotFound
        SyncTransportFailure.FORBIDDEN, SyncTransportFailure.REFUSED -> DeviceSyncOutcome.Rejected
        SyncTransportFailure.NETWORK, SyncTransportFailure.REDIRECTED, SyncTransportFailure.TOO_LARGE, SyncTransportFailure.SERVER_ERROR, SyncTransportFailure.BAD_REPLY -> DeviceSyncOutcome.NoNetwork
    }

    /** The workspace id from settings or the sync state, generated once (16 random bytes as hex) and kept in both. */
    private fun workspaceIdOrGenerate() {
        val valid = Regex("[0-9a-fA-F]{32}")
        val fromSettings = settings.workspaceId?.takeIf { valid.matches(it) }?.lowercase()
        val fromState = store.workspaceId()?.takeIf { valid.matches(it) }?.lowercase()
        val workspaceId = fromSettings ?: fromState ?: ByteArray(16).also(random::nextBytes).let(SyncBytes::hex)
        if (settings.workspaceId != workspaceId) settings.workspaceId = workspaceId
        store.setWorkspaceId(workspaceId)
    }

    private class KeyMaterial(
        val signerSeed: ByteArray,
        val x25519Private: ByteArray,
        val edPublicKey: ByteArray,
        val xPublicKey: ByteArray,
        val senderId: ByteArray,
    )

    /** A stored key decoded within its promised length; null when absent, refused when present but damaged. */
    private fun storedKey(b64: String?, what: String): ByteArray? {
        if (b64.isNullOrBlank()) return null
        val bytes = try {
            SyncBytes.unb64(b64.trim())
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Stored $what is not base64.", e)
        }
        require(bytes.size == 32) { "Stored $what is ${bytes.size} bytes, not 32." }
        return bytes
    }

    private fun loadOrCreateKeys(): KeyMaterial {
        val seed = storedKey(settings.signerSeedB64, "signer seed") ?: ByteArray(32).also(random::nextBytes)
            .also { settings.signerSeedB64 = SyncBytes.b64(it) }
        val xPriv = storedKey(settings.x25519PrivateB64, "X25519 private key") ?: ByteArray(32).also(random::nextBytes)
            .also { settings.x25519PrivateB64 = SyncBytes.b64(it) }
        val edPub = SyncKeyDerivation.edPublicKey(seed)
        return KeyMaterial(seed, xPriv, edPub, SyncKeyDerivation.xPublicKey(xPriv), SyncEnvelope.senderId(edPub))
    }

    /**
     * Registers this sender, then makes sure this device holds workspace keys: every epoch already in the
     * vault (epoch 1 first, read exactly where C2 put it — the genesis path below is unchanged), then any
     * rotated epoch a paired peer has made for this device. With no vault key at all, the C2 genesis flow
     * runs as before: from its own slot when the relay has one, or from a fresh genesis key wrapped for
     * itself; slots that exist but none for this device still mean the workspace lives elsewhere and
     * pairing is not faked (null, reported Rejected). Transport/slot refusals throw to the caller.
     */
    private fun bootstrap(transport: RelayTransport, material: KeyMaterial): Map<UInt, ByteArray>? {
        val senderHex = SyncBytes.hex(material.senderId)
        transport.registerSender(senderHex, SyncBytes.b64(material.edPublicKey), maxOf(GENESIS_EPOCH, store.highestEpoch()))
        store.putPairedSender(material.senderId, material.edPublicKey, material.xPublicKey)
        val workspaceKeys = loadWorkspaceKeys().toMutableMap()
        if (workspaceKeys.isEmpty()) {
            val slots = transport.fetchSlots(GENESIS_EPOCH)
            val own = slots.filter { it.recipientIdHex.equals(senderHex, ignoreCase = true) && it.epoch == GENESIS_EPOCH }
            if (own.isEmpty()) {
                if (slots.isNotEmpty()) return null
                val fresh = ByteArray(32).also(random::nextBytes)
                val slot = SyncSlot.wrap(fresh, GENESIS_EPOCH, material.edPublicKey, material.xPublicKey, material.signerSeed, random)
                transport.putSlot(slot)
                settings.workspaceKeyEpoch1B64 = SyncBytes.b64(fresh)
                workspaceKeys[GENESIS_EPOCH] = fresh
                return workspaceKeys
            }
            for (candidate in own) {
                val unwrapped = try {
                    SyncSlot.unwrap(candidate.slot, material.x25519Private) { senderId ->
                        // Only this device as pairing sender: a genesis slot is signed by the device it is for.
                        if (senderId.contentEquals(material.senderId)) material.edPublicKey.copyOf() else null
                    }
                } catch (_: SyncSlotException) {
                    continue
                }
                if (unwrapped.recipientId.contentEquals(material.senderId) && unwrapped.epoch == GENESIS_EPOCH) {
                    settings.workspaceKeyEpoch1B64 = SyncBytes.b64(unwrapped.workspaceKey)
                    workspaceKeys[GENESIS_EPOCH] = unwrapped.workspaceKey
                    return workspaceKeys
                }
            }
            return null
        }
        advanceEpochKeys(transport, material, workspaceKeys)
        return workspaceKeys
    }

    /**
     * Looks for rotated epochs made for this device (M2 PR-D1): probes the epoch after the newest vault
     * key upward (at most [MAX_EPOCH_PROBES] epochs), unwrapping this device's slot against a locally
     * paired signer (never the registry) and storing each key it honestly gets, until an epoch answers
     * empty, holds no slot for this device (revoked there — later epochs will hold none either), or holds
     * none it can unwrap. A sole device (no paired peer beyond itself) never probes: its next epoch can
     * only come from its own revocation, which stores the new key itself, so the C2 genesis rounds fetch
     * exactly the slots they fetched before D1.
     */
    private fun advanceEpochKeys(transport: RelayTransport, material: KeyMaterial, workspaceKeys: MutableMap<UInt, ByteArray>) {
        if (store.pairedSenders().size <= 1) return
        var epoch = workspaceKeys.keys.max() + 1u
        var probes = 0
        while (probes < MAX_EPOCH_PROBES) {
            probes++
            val slots = transport.fetchSlots(epoch).filter { SyncSlot.headerOf(it.slot)?.epoch == epoch }
            if (slots.isEmpty()) return
            val own = slots.filter { SyncSlot.headerOf(it.slot)?.recipientId?.contentEquals(material.senderId) == true }
            if (own.isEmpty()) return
            var advanced = false
            for (candidate in own) {
                val unwrapped = try {
                    SyncSlot.unwrap(candidate.slot, material.x25519Private) { senderId ->
                        store.senderPubFor(senderId) ?: if (senderId.contentEquals(material.senderId)) material.edPublicKey.copyOf() else null
                    }
                } catch (_: SyncSlotException) {
                    continue
                }
                if (unwrapped.recipientId.contentEquals(material.senderId) && unwrapped.epoch == epoch) {
                    putWorkspaceKey(epoch, unwrapped.workspaceKey)
                    workspaceKeys[epoch] = unwrapped.workspaceKey
                    store.setHighestEpoch(epoch)
                    advanced = true
                    break
                }
            }
            if (!advanced) return
            epoch++
        }
    }

    /**
     * The workspace keys this device holds, per epoch, from the vault: epoch 1 from its C2 entry, later
     * epochs (up to the highest epoch seen) from their D1 entries. A present-but-damaged key throws
     * [IllegalArgumentException] like every other stored key here: fail closed, never regenerated over.
     */
    private fun loadWorkspaceKeys(): Map<UInt, ByteArray> {
        val out = LinkedHashMap<UInt, ByteArray>()
        storedKey(settings.workspaceKeyEpoch1B64, "epoch-1 workspace key")?.let { out[GENESIS_EPOCH] = it }
        val highest = store.highestEpoch()
        var epoch = 2u
        while (epoch <= highest && epoch <= MAX_VAULT_EPOCH_PROBE) {
            storedKey(settings.workspaceKeyB64ForEpoch(epoch), "epoch-$epoch workspace key")?.let { out[epoch] = it }
            epoch++
        }
        return out
    }

    /** Stores one epoch's workspace key: epoch 1 in its C2 vault entry, later epochs in their own (see [DeviceSyncSettings]). */
    private fun putWorkspaceKey(epoch: UInt, workspaceKey: ByteArray) {
        require(workspaceKey.size == 32) { "A workspace key is 32 bytes." }
        if (epoch == GENESIS_EPOCH) {
            settings.workspaceKeyEpoch1B64 = SyncBytes.b64(workspaceKey)
        } else {
            settings.putWorkspaceKeyB64(epoch, SyncBytes.b64(workspaceKey))
        }
    }

    /** The engine's keys: this device from the vault, workspace keys per epoch, paired senders from the store (then this device). */
    private inner class VaultKeys(
        private val material: KeyMaterial,
        private val workspaceKeys: Map<UInt, ByteArray>,
    ) : SyncKeys {
        override val ownSenderId: ByteArray get() = material.senderId.copyOf()

        override val signerSeed: ByteArray get() = material.signerSeed.copyOf()

        /** The newest epoch this device actually holds a workspace key for; absent that, genesis (the C2 shape). */
        override val currentEpoch: UInt get() = workspaceKeys.keys.maxOrNull() ?: GENESIS_EPOCH

        override fun workspaceKeyFor(epoch: UInt): ByteArray? = workspaceKeys[epoch]?.copyOf()

        override fun senderPubFor(senderId: ByteArray): ByteArray? =
            store.senderPubFor(senderId) ?: if (senderId.contentEquals(material.senderId)) material.edPublicKey.copyOf() else null
    }

    companion object {
        /** Genesis is epoch 1; later epochs arrive by pairing, revocation and recovery (M2 PR-D1). */
        const val GENESIS_EPOCH = 1u

        /** How far epoch probing (pairing fetch, rotated-key discovery) looks past what a device holds. */
        const val MAX_EPOCH_PROBES = 64

        /** How many later-epoch vault entries a bootstrap reads back (2..=that), bounded against a damaged highest epoch. */
        const val MAX_VAULT_EPOCH_PROBE = 100000u
    }
}
