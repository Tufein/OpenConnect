// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.tufein.openconnect.OpenConnectApp
import java.util.concurrent.TimeUnit

/**
 * v2.4.0 (B3): Android binds this when the associated watch appears nearby. It runs one background
 * sync and nothing else: no foreground service, no scan, no pairing. The sync is the same
 * [WatchController.syncGarminInBackground] the three-hour job and the Sync button use, so the
 * atomic claim dedupes them, and a sync killed mid-flight marks nothing archived: the sync service
 * archives only files it already stored (see `WatchSync.kt`), never when it was cancelled.
 */
class GarminCompanionService : CompanionDeviceService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Suppress("DEPRECATION") // onDeviceAppeared is deprecated in API 36; it still fires, and the event-based replacement is a follow-up, not a need for this release
    override fun onDeviceAppeared(info: AssociationInfo) {
        val app = applicationContext as? OpenConnectApp ?: return
        val container = runCatching { app.container }.getOrNull() ?: return
        // The system only binds this service for an associated device, and this app only ever associates
        // the remembered watch; the address is the stored association's, checked again inside the controller.
        val address = (container.watch.state.value.garmin.companion as? CompanionAssociation.Associated)?.address ?: return
        scope.launch {
            withTimeoutOrNull(SYNC_TIMEOUT_MS) { container.watch.companionDeviceAppeared(address) }
        }
    }

    @Suppress("DEPRECATION")
    override fun onDeviceDisappeared(info: AssociationInfo) {
        // Never cancels a running sync: it finishes on its own and releases the claim in `finally`.
    }

    private companion object {
        /** A watch sync can take minutes with many files; ten is the bound, after which the claim is released by `finally`. */
        val SYNC_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(10)
    }
}
