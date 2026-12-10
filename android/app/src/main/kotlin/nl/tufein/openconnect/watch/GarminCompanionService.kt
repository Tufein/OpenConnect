package nl.tufein.openconnect.watch

import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import androidx.annotation.RequiresApi
import nl.tufein.openconnect.sync.companionWatchNear

/**
 * B3 (v2.4.0): Android binds this service when the watch associated through [AndroidCompanionSync] comes near or goes
 * away. It only hands the address to [companionWatchNear], which checks the switch and the remembered watch and then
 * schedules one run of the existing [nl.tufein.openconnect.sync.GarminBleSyncWorker]. It never scans, pairs or syncs here.
 *
 * Android 12 to 15 dispatch to the address form: the newer AssociationInfo form's default implementation passes the MAC
 * address on to it, so overriding that one is enough. Android 16 and newer dispatch to [onDevicePresenceEvent]. The
 * deprecated override is what older system versions call, so it stays, with the warning suppressed like the project's
 * other old Bluetooth calls.
 */
@RequiresApi(31)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class GarminCompanionService : CompanionDeviceService() {
    override fun onDeviceAppeared(address: String) {
        companionWatchNear(this, address)
    }

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (event.event != DevicePresenceEvent.EVENT_BLE_APPEARED &&
            event.event != DevicePresenceEvent.EVENT_BT_CONNECTED
        ) {
            return
        }
        val manager = getSystemService(CompanionDeviceManager::class.java) ?: return
        val address = manager.myAssociations
            .firstOrNull { it.id == event.associationId }
            ?.deviceMacAddress
            ?.toString()
        companionWatchNear(this, address)
    }
}
