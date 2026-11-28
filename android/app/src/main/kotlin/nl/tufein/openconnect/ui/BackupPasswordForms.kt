// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.BackupCrypto

/**
 * Asked before a protected backup is written (v1.25.0): the password twice, with the honest warning that nothing can
 * bring it back. It sits inside the Backup card instead of in a dialog window, so nothing floats above the screen and
 * TalkBack reads it in place. The password is held only in this form's state until the person confirms.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupPasswordForm(onConfirm: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val long = BackupCrypto.acceptable(password)
    val same = password == again
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().testTag("backup-password-form")) {
        Text(stringResource(R.string.backup_password_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.backup_password_body, BackupCrypto.MIN_PASSWORD_LENGTH), style = MaterialTheme.typography.bodyMedium)
        PasswordField(password, { password = it }, stringResource(R.string.backup_password_field), "backup-password")
        PasswordField(again, { again = it }, stringResource(R.string.backup_password_repeat), "backup-password-again")
        val problem = when {
            password.isNotEmpty() && !long -> stringResource(R.string.backup_password_short, BackupCrypto.MIN_PASSWORD_LENGTH)
            again.isNotEmpty() && !same -> stringResource(R.string.backup_password_mismatch)
            else -> null
        }
        if (problem != null) {
            Text(
                problem,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(onClick = { onConfirm(password) }, enabled = long && same && again.isNotEmpty(), modifier = Modifier.testTag("backup-password-confirm")) {
                Text(stringResource(R.string.backup_password_save))
            }
            QuietButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}

/** What the restore question is doing: waiting for the password, working on it, or telling that the last one was wrong. */
data class RestoreAsk(val open: Boolean = false, val busy: Boolean = false, val wrong: Boolean = false)

/** Asked when a backup that was picked for restoring turns out to have a password (v1.25.0); nothing is changed until it opens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestorePasswordForm(ask: RestoreAsk, onConfirm: (String) -> Unit, onCancel: () -> Unit) {
    if (!ask.open) return
    var password by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().testTag("restore-password-form")) {
        Text(stringResource(R.string.restore_password_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.restore_password_body), style = MaterialTheme.typography.bodyMedium)
        PasswordField(password, { password = it }, stringResource(R.string.backup_password_field), "restore-password")
        if (ask.wrong && !ask.busy) {
            Text(
                stringResource(R.string.restore_password_wrong),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (ask.busy) Text(stringResource(R.string.restore_password_working), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty() && !ask.busy, modifier = Modifier.testTag("restore-password-confirm")) {
                Text(stringResource(R.string.restore_password_open))
            }
            QuietButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, tag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}
