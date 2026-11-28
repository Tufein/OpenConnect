package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.homeserver.AddressProblem
import nl.tufein.openconnect.core.homeserver.PushOutcome
import nl.tufein.openconnect.homeserver.HomeServerAction
import nl.tufein.openconnect.homeserver.HomeServerUi

/**
 * v1.31.0 (J3): *Your own server*. The address and the phone token, a switch for after every sync, *Send now*, and a
 * line that says in words what the last push did. It names the host the data goes to, so nobody has to guess.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeServerBody(ui: HomeServerUi, onAction: (HomeServerAction) -> Unit) {
    var address by rememberSaveable(ui.address) { mutableStateOf(ui.address) }
    var token by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.settings_home_server_body), style = MaterialTheme.typography.bodyMedium)
    if (!ui.canStoreToken) {
        Text(stringResource(R.string.settings_home_server_no_vault), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        return
    }
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text(stringResource(R.string.settings_home_server_address)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().testTag("home-server-address"),
    )
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(if (ui.hasToken) R.string.settings_home_server_token_saved else R.string.settings_home_server_token)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag("home-server-token"),
    )
    ui.problem?.let {
        Text(stringResource(problemText(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("home-server-problem"))
    }
    PrimaryButton(
        onClick = { onAction(HomeServerAction.Save(address, token)); token = "" },
        enabled = address.isNotBlank() && (token.isNotBlank() || address.trim() != ui.address),
        modifier = Modifier.testTag("home-server-save"),
    ) { Text(stringResource(R.string.settings_home_server_save)) }
    ui.host?.let {
        Text(stringResource(R.string.settings_home_server_where, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("home-server-host"))
    }
    SwitchRow(checked = ui.on, onCheckedChange = { onAction(HomeServerAction.Switch(it)) }, enabled = ui.ready, modifier = Modifier.testTag("home-server-switch")) {
        Text(stringResource(R.string.settings_home_server_switch), style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton(onClick = { onAction(HomeServerAction.SendNow) }, enabled = ui.ready && !ui.busy, modifier = Modifier.testTag("home-server-send")) {
            Text(stringResource(if (ui.busy) R.string.settings_home_server_sending else R.string.settings_home_server_send))
        }
        if (ui.ready) {
            SecondaryButton(onClick = { onAction(HomeServerAction.SendAllAgain) }, enabled = !ui.busy, modifier = Modifier.testTag("home-server-again")) {
                Text(stringResource(R.string.settings_home_server_again))
            }
        }
        if (ui.address.isNotBlank() || ui.hasToken) {
            SecondaryButton(onClick = { onAction(HomeServerAction.Forget) }, enabled = !ui.busy, modifier = Modifier.testTag("home-server-forget")) {
                Text(stringResource(R.string.settings_home_server_forget))
            }
        }
    }
    status(ui)?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("home-server-status"))
    }
}

private fun problemText(problem: AddressProblem): Int = when (problem) {
    AddressProblem.EMPTY, AddressProblem.NOT_HTTPS -> R.string.home_server_problem_https
    AddressProblem.NO_HOST -> R.string.home_server_problem_no_host
    AddressProblem.HAS_LOGIN -> R.string.home_server_problem_login
    AddressProblem.HAS_QUERY -> R.string.home_server_problem_query
}

/** The last push of this session in words, or when the last good one was. */
@Composable
private fun status(ui: HomeServerUi): String? {
    val last = ui.last
    val at = ui.lastAt
    if (last == null || at == null) return ui.lastOk?.let { stringResource(R.string.home_server_status_last_ok, Fmt.dateTime(it)) }
    val time = Fmt.time(at)
    val text = when (last.outcome) {
        PushOutcome.SENT -> stringResource(R.string.home_server_status_sent, time, last.activities, last.days, last.nights)
        PushOutcome.NOTHING_NEW -> stringResource(R.string.home_server_status_nothing, time)
        PushOutcome.BAD_TOKEN -> stringResource(R.string.home_server_status_bad_token)
        PushOutcome.NOT_FOUND -> stringResource(R.string.home_server_status_not_found)
        PushOutcome.REDIRECTED -> stringResource(R.string.home_server_status_redirected)
        PushOutcome.TOO_LARGE -> stringResource(R.string.home_server_status_too_large)
        PushOutcome.REFUSED -> stringResource(R.string.home_server_status_refused, last.status ?: 400)
        PushOutcome.SERVER_ERROR -> stringResource(R.string.home_server_status_server_error, last.status ?: 500)
        PushOutcome.NETWORK -> stringResource(R.string.home_server_status_network)
    }
    val extra = buildList {
        if (last.serverAlreadyThere > 0) add(stringResource(R.string.home_server_status_already_there, last.serverAlreadyThere))
        if (last.remaining > 0) add(stringResource(R.string.home_server_status_remaining, last.remaining))
    }
    return (listOf(text) + extra).joinToString(" ")
}
