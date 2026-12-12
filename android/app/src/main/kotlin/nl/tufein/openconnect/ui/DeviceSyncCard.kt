package nl.tufein.openconnect.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.sync.DeviceSyncOutcome

/**
 * *Sync between devices* (M2 PR-D2): the card in Settings that switches the encrypted device sync on and
 * off, and that pairs, revokes and recovers.
 *
 * While the switch is off the card shows the switch and what it would do, and nothing else: no button
 * reaches the network, a key or a slot while the sync is off. With the switch on, the card shows the
 * status line, the two pairing routes, the list of paired devices with a revoke button each, and the
 * recovery buttons.
 *
 * The pairing routes follow the D1 protocol honestly. A pairing code is bound to one device: the
 * existing device needs the *new* device's public keys before it can make a slot for it. So the new
 * device shows its public keys as a request ([DeviceSyncRequest]), the existing device pastes that
 * request and gets a pairing code plus the workspace id, and the new device pastes both back to finish
 * the pairing. Nothing is scanned and no camera is used: everything is copied and pasted by hand.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceSyncBody(
    ui: DeviceSyncUi,
    onSwitch: (Boolean) -> Unit,
    onRefresh: () -> Unit = {},
    onMakePairing: (request: String) -> Unit,
    onAcceptPairing: (code: String, workspaceId: String) -> Unit,
    onRevoke: (shortId: String) -> Unit,
    onMakeRecovery: () -> Unit,
    onRecover: (code: String, slot: String, signer: String) -> Unit,
) {
    var requestText by rememberSaveable { mutableStateOf("") }
    var pairingCodeText by rememberSaveable { mutableStateOf("") }
    var workspaceText by rememberSaveable { mutableStateOf("") }
    var recoveryCodeText by rememberSaveable { mutableStateOf("") }
    var recoverySlotText by rememberSaveable { mutableStateOf("") }
    var signerText by rememberSaveable { mutableStateOf("") }
    var revoking by remember { mutableStateOf<String?>(null) }
    // The context and the clipboard labels are read here, not inside the click lambdas: a composable call
    // cannot be made from a lambda that is only run later.
    val context = LocalContext.current
    val copyRequestLabel = stringResource(R.string.settings_sync_copy_request)
    val copyCodeLabel = stringResource(R.string.settings_sync_copy_code)
    val copyWorkspaceLabel = stringResource(R.string.settings_sync_copy_workspace)
    // The card reads the stored switch and the paired devices when it opens: it shows what is true now,
    // not what was true when the screen was built.
    LaunchedEffect(Unit) { onRefresh() }

    Text(stringResource(R.string.settings_sync_body), style = MaterialTheme.typography.bodyMedium)
    SwitchRow(
        checked = ui.enabled,
        onCheckedChange = onSwitch,
        modifier = Modifier.testTag("device-sync-switch"),
    ) {
        Text(stringResource(R.string.settings_sync_switch), style = MaterialTheme.typography.bodyMedium)
    }
    if (!ui.enabled) {
        // Off: the card says what turning it on would do, and stops there.
        Text(
            stringResource(R.string.settings_sync_off_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("device-sync-off-note"),
        )
        return
    }

    syncStatus(ui)?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = if (ui.statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("device-sync-status"),
        )
    }
    ui.reason?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("device-sync-problem"))
    }
    if (!ui.configured) {
        Text(
            stringResource(R.string.settings_sync_not_configured),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("device-sync-not-configured"),
        )
    }

    // The new device: it shows its own public keys, so the existing device can make a slot for it.
    ui.request?.let { request ->
        Text(stringResource(R.string.settings_sync_request_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.settings_sync_request_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            request.asText(),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("device-sync-request"),
        )
        SecondaryButton(
            onClick = { copyToClipboard(context, request.asText(), copyRequestLabel) },
            modifier = Modifier.fillMaxWidth().testTag("device-sync-copy-request"),
        ) { Text(stringResource(R.string.settings_sync_copy_request)) }
    }

    // The existing device: it pastes the new device's request and gets a pairing code back.
    Text(stringResource(R.string.settings_sync_pair_new_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.settings_sync_pair_new_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = requestText,
        onValueChange = { requestText = it },
        label = { Text(stringResource(R.string.settings_sync_request_field)) },
        singleLine = false,
        minLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-request-field"),
    )
    PrimaryButton(
        onClick = { onMakePairing(requestText.trim()) },
        enabled = ui.configured && requestText.isNotBlank(),
        modifier = Modifier.fillMaxWidth().testTag("device-sync-make-pairing"),
    ) { Text(stringResource(R.string.settings_sync_pair_new_button)) }

    ui.pairingCode?.let { code ->
        Text(
            stringResource(R.string.settings_sync_pairing_code),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The code as a picture, for a phone held next to the other one; the text under it is the same
        // code, for the case where the two phones are not next to each other.
        PairingQrCode(code)
        Text(code, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("device-sync-pairing-code"))
        SecondaryButton(
            onClick = { copyToClipboard(context, code, copyCodeLabel) },
            modifier = Modifier.fillMaxWidth().testTag("device-sync-copy-code"),
        ) { Text(stringResource(R.string.settings_sync_copy_code)) }
        ui.workspaceId?.let { workspace ->
            Text(
                stringResource(R.string.settings_sync_workspace_id),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(workspace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("device-sync-workspace-id"))
            SecondaryButton(
                onClick = { copyToClipboard(context, workspace, copyWorkspaceLabel) },
                modifier = Modifier.fillMaxWidth().testTag("device-sync-copy-workspace"),
            ) { Text(stringResource(R.string.settings_sync_copy_workspace)) }
        }
        Text(
            stringResource(R.string.settings_sync_pairing_code_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("device-sync-pairing-note"),
        )
    }

    // The new device: it pastes the pairing code and the workspace id back.
    Text(stringResource(R.string.settings_sync_pair_existing_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.settings_sync_pair_existing_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = pairingCodeText,
        onValueChange = { pairingCodeText = it },
        label = { Text(stringResource(R.string.settings_sync_pairing_code_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-code-field"),
    )
    OutlinedTextField(
        value = workspaceText,
        onValueChange = { workspaceText = it },
        label = { Text(stringResource(R.string.settings_sync_workspace_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-workspace-field"),
    )
    PrimaryButton(
        onClick = { onAcceptPairing(pairingCodeText.trim(), workspaceText.trim()) },
        enabled = pairingCodeText.isNotBlank() && workspaceText.isNotBlank(),
        modifier = Modifier.fillMaxWidth().testTag("device-sync-accept"),
    ) { Text(stringResource(R.string.settings_sync_pair_existing_button)) }

    // The devices this one knows.
    if (ui.devices.isNotEmpty()) {
        Text(stringResource(R.string.settings_sync_devices_title), style = MaterialTheme.typography.titleMedium)
        for (device in ui.devices) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (device.isThisDevice) stringResource(R.string.settings_sync_device_this, device.shortId)
                        else stringResource(R.string.settings_sync_device_other, device.shortId),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("device-sync-device-${device.shortId}"),
                    )
                    if (!device.isThisDevice && !device.knowsX25519) {
                        Text(
                            stringResource(R.string.settings_sync_device_no_key),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!device.isThisDevice) {
                    QuietButton(onClick = { revoking = device.shortId }, modifier = Modifier.testTag("device-sync-revoke-${device.shortId}")) {
                        Text(stringResource(R.string.settings_sync_revoke))
                    }
                }
            }
        }
        Text(
            stringResource(R.string.settings_sync_revoke_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // Recovery: make it once, or use it on a fresh install.
    Text(stringResource(R.string.settings_sync_recovery_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.settings_sync_recovery_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SecondaryButton(
        onClick = onMakeRecovery,
        enabled = ui.configured,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-make-recovery"),
    ) { Text(stringResource(R.string.settings_sync_make_recovery)) }
    OutlinedTextField(
        value = recoveryCodeText,
        onValueChange = { recoveryCodeText = it },
        label = { Text(stringResource(R.string.settings_sync_recovery_code_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-recovery-code-field"),
    )
    OutlinedTextField(
        value = recoverySlotText,
        onValueChange = { recoverySlotText = it },
        label = { Text(stringResource(R.string.settings_sync_recovery_slot_field)) },
        singleLine = false,
        minLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("device-sync-recovery-slot-field"),
    )
    OutlinedTextField(
        value = signerText,
        onValueChange = { signerText = it },
        label = { Text(stringResource(R.string.settings_sync_signer_field)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag("device-sync-signer-field"),
    )
    SecondaryButton(
        onClick = { onRecover(recoveryCodeText.trim(), recoverySlotText.trim(), signerText.trim()) },
        enabled = recoveryCodeText.isNotBlank() && recoverySlotText.isNotBlank() && signerText.isNotBlank(),
        modifier = Modifier.fillMaxWidth().testTag("device-sync-recover"),
    ) { Text(stringResource(R.string.settings_sync_recover_button)) }

    revoking?.let { shortId ->
        AlertDialog(
            onDismissRequest = { revoking = null },
            title = { Text(stringResource(R.string.settings_sync_revoke_title)) },
            text = { Text(stringResource(R.string.settings_sync_revoke_confirm, shortId)) },
            confirmButton = {
                PrimaryButton(onClick = { revoking = null; onRevoke(shortId) }, modifier = Modifier.testTag("device-sync-revoke-confirm")) {
                    Text(stringResource(R.string.settings_sync_revoke))
                }
            },
            dismissButton = { QuietButton(onClick = { revoking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * The recovery material, in a dialog of its own (M2 PR-D2): the code and the slot bytes, each with a
 * copy button, and a warning that this is the only time they are on screen. Closing the dialog throws
 * them away; there is no second copy anywhere in the app.
 */
@Composable
fun DeviceSyncRecoveryDialog(recovery: DeviceSyncRecovery, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val copyCodeLabel = stringResource(R.string.settings_sync_copy_recovery_code)
    val copySlotLabel = stringResource(R.string.settings_sync_copy_recovery_slot)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_sync_recovery_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.settings_sync_recovery_once),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("device-sync-recovery-warning"),
                )
                Text(
                    stringResource(R.string.settings_sync_recovery_code_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(recovery.codeText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("device-sync-recovery-code"))
                SecondaryButton(
                    onClick = { copyToClipboard(context, recovery.codeText, copyCodeLabel) },
                    modifier = Modifier.fillMaxWidth().testTag("device-sync-copy-recovery-code"),
                ) { Text(stringResource(R.string.settings_sync_copy_recovery_code)) }
                Text(
                    stringResource(R.string.settings_sync_recovery_slot_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(recovery.slotBase64, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("device-sync-recovery-slot"))
                SecondaryButton(
                    onClick = { copyToClipboard(context, recovery.slotBase64, copySlotLabel) },
                    modifier = Modifier.fillMaxWidth().testTag("device-sync-copy-recovery-slot"),
                ) { Text(stringResource(R.string.settings_sync_copy_recovery_slot)) }
            }
        },
        confirmButton = { QuietButton(onClick = onDismiss, modifier = Modifier.testTag("device-sync-recovery-close")) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The status line of the card: what the last round or step did, in the app's own words. */
@Composable
private fun syncStatus(ui: DeviceSyncUi): String? = when (ui.outcome) {
    null -> null
    DeviceSyncOutcome.Disabled -> stringResource(R.string.settings_sync_status_disabled)
    DeviceSyncOutcome.NotConfigured -> stringResource(R.string.settings_sync_status_not_configured)
    DeviceSyncOutcome.NoNetwork -> stringResource(R.string.settings_sync_status_no_network)
    DeviceSyncOutcome.RelayNotFound -> stringResource(R.string.settings_sync_status_relay_not_found)
    DeviceSyncOutcome.Rejected -> stringResource(R.string.settings_sync_status_rejected)
    DeviceSyncOutcome.Failed -> stringResource(R.string.settings_sync_status_failed)
    DeviceSyncOutcome.Ok -> {
        val pulled = ui.pulled
        val pushed = ui.pushed
        if (pulled == null || pushed == null) stringResource(R.string.settings_sync_status_ok)
        else stringResource(R.string.settings_sync_status_ok_counts, pulled, pushed)
    }
}

/** Puts [text] on the clipboard, so a code or a request can be pasted on the other device. */
private fun copyToClipboard(context: Context, text: String, label: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
