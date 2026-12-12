package nl.tufein.openconnect.ui

import nl.tufein.openconnect.sync.DeviceSyncOutcome
import nl.tufein.openconnect.sync.DeviceSyncResult

/**
 * What the device-sync card in Settings shows (M2 PR-D2). The screen itself owns no state: everything
 * here comes from the controller and the settings, and every action goes back through a callback, the
 * way the *Your own server* card works.
 *
 * The switch is off by default and the card shows nothing that touches the network or a key while it
 * is off: [enabled] false means only the switch and its explanation are on screen.
 */
data class DeviceSyncUi(
    /** The device-sync switch, as it is stored (off until the person turns it on). */
    val enabled: Boolean = false,
    /** Whether the home-server address and token are there: without them the relay cannot be reached. */
    val configured: Boolean = false,
    /** The outcome of the last thing that happened, as the status line shows it. */
    val outcome: DeviceSyncOutcome? = null,
    /** How much came in and went out in the last round (null when the round did not get that far). */
    val pulled: Int? = null,
    val pushed: Int? = null,
    /** Why the last step was refused, in the controller's own words. */
    val reason: String? = null,
    /**
     * This device's own pairing request (M2 PR-D2): the public keys the *existing* device needs to
     * make a slot for this device. Null when this device has no keys yet (a fresh install that never
     * synced). The private halves are never in here.
     */
    val request: DeviceSyncRequest? = null,
    /** The pairing code just made for a new device: shown once, with the workspace id beside it. */
    val pairingCode: String? = null,
    /** The workspace id the pairing code belongs to; both go to the new device together. */
    val workspaceId: String? = null,
    /** The devices this one knows, so the owner can see and revoke them. */
    val devices: List<PairedDeviceUi> = emptyList(),
    /** The recovery material just made: shown once, then gone for good. */
    val recovery: DeviceSyncRecovery? = null,
) {
    /** Whether the status line is a failure (the card draws those in the error colour). */
    val statusIsError: Boolean
        get() = outcome != null && outcome != DeviceSyncOutcome.Ok && outcome != DeviceSyncOutcome.Disabled

    /** The status line for the last round, or null when there was none yet. */
    fun status(): String? = when (outcome) {
        null -> null
        DeviceSyncOutcome.Disabled -> "disabled"
        DeviceSyncOutcome.NotConfigured -> "not-configured"
        DeviceSyncOutcome.NoNetwork -> "no-network"
        DeviceSyncOutcome.RelayNotFound -> "relay-not-found"
        DeviceSyncOutcome.Rejected -> "rejected"
        DeviceSyncOutcome.Failed -> "failed"
        DeviceSyncOutcome.Ok -> "ok"
    }
}

/** One paired device as the list shows it. */
data class PairedDeviceUi(
    /** The short sender id (eight hex characters) to recognise the device by. */
    val shortId: String,
    /** Whether this device's X25519 public key is known; a revocation skips a device without it. */
    val knowsX25519: Boolean,
    /** Whether this is the device the person is looking at (it cannot revoke itself). */
    val isThisDevice: Boolean,
)

/**
 * This device's public identity as the pairing request (M2 PR-D2): the sender id, the Ed25519 public
 * key and the X25519 public key, base64. These are public values; the private keys stay in the vault.
 */
data class DeviceSyncRequest(
    val senderIdHex: String,
    val edPublicKeyB64: String,
    val xPublicKeyB64: String,
) {
    /** The request as one block of text, to copy and paste to the other device. */
    fun asText(): String = "$edPublicKeyB64\n$xPublicKeyB64"
}

/**
 * The recovery material, shown exactly once (M2 PR-D2): the recovery code in its 32-hex form and the
 * recovery slot bytes in base64url. After the owner closes it, it is gone: nothing keeps a copy.
 */
data class DeviceSyncRecovery(
    val codeText: String,
    val slotBase64: String,
)

/** The pull and push counts of a round, for the status line. */
internal fun DeviceSyncResult.counts(): Pair<Int, Int> = pulled to pushed
