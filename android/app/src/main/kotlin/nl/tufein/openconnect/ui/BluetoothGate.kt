// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import nl.tufein.openconnect.watch.bluetoothPermissions
import nl.tufein.openconnect.watch.hasBluetoothPermissions

/**
 * v1.54.0 (B15): the Bluetooth permission for something tapped away from the Watch tab (a route to the watch). The result runs
 * the action at once when the permission is there, or asks Android for it and runs the action only when it is given; a
 * refusal does nothing, as on the Watch tab, where the card says the permission is missing.
 */
@Composable
fun rememberBluetoothGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) after?.invoke()
        after = null
    }
    return { action ->
        if (hasBluetoothPermissions(context)) {
            action()
        } else {
            after = action
            launcher.launch(bluetoothPermissions())
        }
    }
}
