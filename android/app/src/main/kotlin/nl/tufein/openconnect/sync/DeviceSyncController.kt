package nl.tufein.openconnect.sync

import nl.tufein.openconnect.core.homeserver.AddressCheck
import nl.tufein.openconnect.core.homeserver.HomeServerAddress
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.SyncEngine
import nl.tufein.openconnect.core.sync.SyncEnvelope
import nl.tufein.openconnect.core.sync.SyncKeyDerivation
import nl.tufein.openconnect.core.sync.SyncKeys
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
 * M2 PR-C2: the app-side device sync — keys, bootstrap, scheduling. No UI and no pairing flow in C2 (D1/D2):
 * this controller is the whole seam a later switch binds to.
 *
 * Keys: this device's Ed25519 seed and X25519 private key are generated once and kept as Base64 strings in the
 * secret vault through [DeviceSyncSettings]; an existing key is always reused, never regenerated over itself.
 * The sender id is `SHA-256(Ed25519 public key of the seed)[0:16]`, derived the one way core derives it.
 *
 * Bootstrap (only when this device has no epoch-1 workspace key yet): register this sender with the relay, then
 * look at the epoch-1 slots. A slot for this device that unwraps with sender = this device gives the workspace
 * key. No slots at all means this device is the genesis device: a fresh workspace key is wrapped for itself
 * (recipient and pairing sender both this device) and put. Slots that exist but none for this device means the
 * workspace already lives elsewhere — pairing that device in is D1's flow, and generating a rival genesis key
 * here would split the workspace, so the round ends [DeviceSyncOutcome.Rejected] instead.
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
        if (!settings.enabled) return DeviceSyncResult(DeviceSyncOutcome.Disabled)
        val typedAddress = address()?.takeIf { it.isNotBlank() } ?: return DeviceSyncResult(DeviceSyncOutcome.NotConfigured)
        if (HomeServerAddress.check(typedAddress) !is AddressCheck.Ok) return DeviceSyncResult(DeviceSyncOutcome.NotConfigured)
        if (token().isNullOrBlank()) return DeviceSyncResult(DeviceSyncOutcome.NotConfigured)
        if (!settings.canStoreKeys) return DeviceSyncResult(DeviceSyncOutcome.NotConfigured)
        workspaceIdOrGenerate()
        val material = try {
            loadOrCreateKeys()
        } catch (_: IllegalArgumentException) {
            // A stored key that is not the promised 32 bytes fails closed: regenerating over it would orphan
            // whatever this device already synced under it.
            return DeviceSyncResult(DeviceSyncOutcome.Rejected)
        }
        val transport = transportFactory()
        val workspaceKey = try {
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
        val keys = VaultKeys(material, workspaceKey)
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
     * Registers this sender, then makes sure this device holds the epoch-1 workspace key: from the vault when it
     * already does, from its own slot when the relay has one, or from a fresh genesis key wrapped for itself.
     * Null means "no key could be had honestly" (the caller reports Rejected); transport/slot refusals throw.
     */
    private fun bootstrap(transport: RelayTransport, material: KeyMaterial): ByteArray? {
        val senderHex = SyncBytes.hex(material.senderId)
        transport.registerSender(senderHex, SyncBytes.b64(material.edPublicKey), GENESIS_EPOCH)
        store.putSenderPub(material.senderId, material.edPublicKey)
        storedKey(settings.workspaceKeyEpoch1B64, "epoch-1 workspace key")?.let { return it }
        val slots = transport.fetchSlots(GENESIS_EPOCH)
        val own = slots.filter { it.recipientIdHex.equals(senderHex, ignoreCase = true) && it.epoch == GENESIS_EPOCH }
        if (own.isEmpty()) {
            if (slots.isNotEmpty()) return null
            val fresh = ByteArray(32).also(random::nextBytes)
            val slot = SyncSlot.wrap(fresh, GENESIS_EPOCH, material.edPublicKey, material.xPublicKey, material.signerSeed, random)
            transport.putSlot(slot)
            settings.workspaceKeyEpoch1B64 = SyncBytes.b64(fresh)
            return fresh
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
                return unwrapped.workspaceKey
            }
        }
        return null
    }

    /** The engine's keys: this device from the vault, paired senders from the persistent store (then this device). */
    private inner class VaultKeys(
        private val material: KeyMaterial,
        private val epoch1WorkspaceKey: ByteArray,
    ) : SyncKeys {
        override val ownSenderId: ByteArray get() = material.senderId.copyOf()

        override val signerSeed: ByteArray get() = material.signerSeed.copyOf()

        override val currentEpoch: UInt get() = GENESIS_EPOCH

        override fun workspaceKeyFor(epoch: UInt): ByteArray? =
            if (epoch == GENESIS_EPOCH) epoch1WorkspaceKey.copyOf() else null

        override fun senderPubFor(senderId: ByteArray): ByteArray? =
            store.senderPubFor(senderId) ?: if (senderId.contentEquals(material.senderId)) material.edPublicKey.copyOf() else null
    }

    companion object {
        /** C2 knows genesis only; key rotation (a later epoch) is pairing/recovery work, not bootstrap. */
        const val GENESIS_EPOCH = 1u
    }
}
