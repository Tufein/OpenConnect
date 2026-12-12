package nl.tufein.openconnect.sync

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.tufein.openconnect.core.sync.SyncRecoverySlot
import nl.tufein.openconnect.data.SyncBytes
import nl.tufein.openconnect.ui.DeviceSyncRecovery
import nl.tufein.openconnect.ui.DeviceSyncRequest
import nl.tufein.openconnect.ui.DeviceSyncUi
import nl.tufein.openconnect.ui.PairedDeviceUi

/**
 * The device-sync card's own state and actions (M2 PR-D2): the switch, the status line, the pairing
 * routes, the paired devices and the recovery material, all around the [DeviceSyncController] of D1.
 *
 * This is the pattern of the *Your own server* card: no Android types here, the network stays in the
 * controller, and the screen only reads a state and sends actions. The card never touches a key or the
 * network while the switch is off — the switch action is the only one that can turn it on, and the
 * switch is off by default.
 *
 * Nothing here logs a pairing code, a recovery code or a request: those are shown on screen and
 * copied by hand, and they never reach a log line.
 */
class DeviceSyncCardController(
    private val controller: DeviceSyncController,
    private val settings: DeviceSyncSettings,
    /** Whether the home-server address and token are there: without them the relay cannot be reached. */
    private val configured: () -> Boolean,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val _state = MutableStateFlow(snapshot())
    val state: StateFlow<DeviceSyncUi> = _state.asStateFlow()

    private fun snapshot() = DeviceSyncUi(
        enabled = settings.enabled,
        configured = configured(),
    )

    /** Re-reads the switch and the devices: the card shows what is true now, not what was true when it opened. */
    fun refresh() {
        _state.update { current ->
            val enabled = settings.enabled
            current.copy(
                enabled = enabled,
                configured = configured(),
                request = if (enabled) request() else null,
                devices = if (enabled) controller.pairedDevices().map { device ->
                    PairedDeviceUi(device.shortId, device.knowsX25519, device.isThisDevice)
                } else emptyList(),
            )
        }
    }

    /** The switch: on plans the periodic job, off cancels it (both in the controller of D1). */
    fun switch(on: Boolean) {
        if (on) controller.enable() else controller.disable()
        _state.update { it.copy(enabled = settings.enabled, reason = null) }
        refresh()
    }

    /**
     * This device's own public keys, as the request the other device needs. Public values only: the
     * private halves stay in the vault, and nothing is written by reading them.
     */
    fun request(): DeviceSyncRequest? {
        val identity = controller.deviceIdentity() ?: return null
        return DeviceSyncRequest(
            senderIdHex = SyncBytes.hex(identity.senderId),
            edPublicKeyB64 = SyncBytes.b64(identity.edPublicKey),
            xPublicKeyB64 = SyncBytes.b64(identity.xPublicKey),
        )
    }

    /**
     * Makes a pairing code for a new device, from the request the new device pasted in. The request is
     * two lines (the Ed25519 public key and the X25519 public key, base64); a damaged one is refused
     * with a readable problem, and nothing is put to the relay in that case.
     */
    fun makePairing(requestText: String) = scope.launch(io) {
        val parsed = parseRequest(requestText)
        if (parsed == null) {
            _state.update {
                it.copy(
                    outcome = DeviceSyncOutcome.Rejected,
                    reason = BAD_REQUEST,
                    pairingCode = null,
                    workspaceId = null,
                )
            }
            return@launch
        }
        val result = controller.pairNewDevice(parsed.first, parsed.second)
        _state.update {
            it.copy(
                outcome = result.outcome,
                pairingCode = result.code,
                workspaceId = settings.workspaceId,
                reason = result.reason,
            )
        }
        refresh()
    }

    /** Finishes a pairing on the new device: the pairing code and the workspace id, both pasted in. */
    fun acceptPairing(code: String, workspaceId: String) = scope.launch(io) {
        val result = controller.pairFromCode(code, workspaceId.ifBlank { null })
        _state.update { it.copy(outcome = result.outcome, reason = result.reason) }
        refresh()
    }

    /**
     * Revokes a paired device: the epoch is rotated forward-only, so the device cannot read anything
     * from the next epoch on. What it copied while it was paired stays copied; the card says so.
     */
    fun revoke(shortId: String) = scope.launch(io) {
        val device = controller.pairedDevices().firstOrNull { it.shortId == shortId }
        if (device == null) {
            _state.update { it.copy(outcome = DeviceSyncOutcome.Rejected, reason = BAD_REQUEST) }
            return@launch
        }
        val result = controller.revokeDevice(device.senderId)
        _state.update { it.copy(outcome = result.outcome, reason = result.reason) }
        refresh()
    }

    /**
     * Makes the recovery material: a fresh recovery code and the slot bytes for the current epoch. Both
     * are returned once and are not written anywhere — the owner has to keep them offline.
     */
    fun makeRecovery() = scope.launch(io) {
        val material = controller.createRecovery()
        _state.update {
            it.copy(
                recovery = material?.let { m ->
                    DeviceSyncRecovery(codeText = m.codeText, slotBase64 = SyncBytes.b64url(m.slotBytes))
                },
                outcome = if (material == null) DeviceSyncOutcome.Rejected else it.outcome,
                reason = if (material == null) NO_WORKSPACE_KEY else it.reason,
            )
        }
    }

    /** Forgets the recovery material after the owner closed the dialog: there is no second copy. */
    fun dismissRecovery() = _state.update { it.copy(recovery = null) }

    /**
     * Recovers on a fresh install: the recovery code, the slot bytes and the signer's public key, all
     * pasted in. Nothing here needs the network or the switch.
     */
    fun recover(codeText: String, slotText: String, signerText: String) = scope.launch(io) {
        val codeBytes = try {
            SyncRecoverySlot.decodeRecoveryCode(codeText)
        } catch (_: Exception) {
            null
        }
        val slotBytes = try {
            SyncBytes.unb64url(slotText)
        } catch (_: Exception) {
            null
        }
        val signer = try {
            SyncBytes.unb64(signerText)
        } catch (_: Exception) {
            null
        }
        if (codeBytes == null || slotBytes == null || signer == null) {
            _state.update {
                it.copy(outcome = DeviceSyncOutcome.Rejected, reason = BAD_RECOVERY)
            }
            return@launch
        }
        val result = controller.recoverFromCode(codeText, slotBytes, signer)
        _state.update { it.copy(outcome = result.outcome, reason = result.reason) }
        refresh()
    }

    /**
     * The outcome of a background round, as the status line shows it (M2 PR-D2): the same vocabulary the
     * controller and the worker use, so the person reads one language for it everywhere.
     */
    fun report(result: DeviceSyncResult) {
        _state.update {
            it.copy(
                outcome = result.outcome,
                pulled = result.pulled,
                pushed = result.pushed,
                reason = null,
            )
        }
    }

    /** The pairing request as the two lines it is: the Ed25519 public key and the X25519 public key. */
    private fun parseRequest(text: String): Pair<ByteArray, ByteArray>? {
        val lines = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (lines.size < 2) return null
        val ed = runCatching { SyncBytes.unb64(lines[0]) }.getOrNull() ?: return null
        val x = runCatching { SyncBytes.unb64(lines[1]) }.getOrNull() ?: return null
        if (ed.size != 32 || x.size != 32) return null
        return ed to x
    }

    private companion object {
        /** Why a request was refused, in the controller's own words (the card shows them as they are). */
        const val BAD_REQUEST = "That is not a device request: it needs the device's two public keys (32 bytes each, base64)."

        /** Why a recovery was refused before it even reached the controller. */
        const val BAD_RECOVERY = "The recovery code, the slot or the signer's public key was not readable."

        /** Why no recovery material could be made: there is no workspace key yet. */
        const val NO_WORKSPACE_KEY = "There is no workspace key yet; run a sync round first."
    }
}
