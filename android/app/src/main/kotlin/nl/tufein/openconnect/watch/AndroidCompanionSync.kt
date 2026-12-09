// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import android.app.Activity
import android.bluetooth.BluetoothDeviceFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build

/**
 * v2.4.0 (B3): the real CompanionDeviceManager, behind [CompanionSyncTrigger]. This is the only
 * file that calls it.
 *
 * Supported floor is Android 13 (API 33): `associate()` with an executor callback, `disassociate()`
 * with an id, and the watch profile all need it. Phones below that keep the WorkManager job.
 * The String presence API is used on every supported version: it is deprecated in API 36 but still
 * works, and the request-based replacement needs an integer id the String API already hands back.
 * Association is never re-bonding: the watch is already bonded, and the request is filtered to its
 * address, so the system picker can only offer that one watch.
 */
class AndroidCompanionSync(private val context: Context) : CompanionSyncTrigger {
    private val manager: CompanionDeviceManager? =
        if (Build.VERSION.SDK_INT >= 26) context.getSystemService(Context.COMPANION_DEVICE_SERVICE) as? CompanionDeviceManager else null

    override val available: Boolean
        get() = Build.VERSION.SDK_INT >= 33 &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP) &&
            manager != null

    @Volatile
    private var observingAssociation: CompanionAssociation.Associated? = null

    override val observing: Boolean get() = observingAssociation != null

    @Suppress("DEPRECATION")
    override fun startObserving(association: CompanionAssociation.Associated) {
        if (!available) return
        val cdm = manager ?: return
        try {
            cdm.startObservingDevicePresence(association.associationId)
            observingAssociation = association
        } catch (_: SecurityException) {
            // the association was revoked in Android's settings; the WorkManager job is the fallback
            observingAssociation = null
        }
    }

    @Suppress("DEPRECATION")
    override fun stopObserving() {
        val association = observingAssociation ?: return
        observingAssociation = null
        try {
            manager?.stopObservingDevicePresence(association.associationId)
        } catch (_: SecurityException) {
            // already gone; nothing is being watched any more
        }
    }

    override fun disassociate(associationId: String) {
        stopObserving()
        if (Build.VERSION.SDK_INT < 33) return // no programmatic removal below API 33; the person removes it in Android's settings
        try {
            manager?.disassociate(associationId.toIntOrNull() ?: return)
        } catch (_: SecurityException) {
            // already gone
        }
    }

    override fun requestAssociation(activity: Activity, address: String, onResult: (CompanionAssociation) -> Unit) {
        val cdm = manager
        if (!available || cdm == null) {
            onResult(CompanionAssociation.None)
            return
        }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
            .setSingleDevice(true)
            .build()
        // API 33+: the executor callback. The IntentSender opens Android's own consent dialog; no activity
        // result is needed, the system calls onAssociationCreated after the person accepts.
        cdm.associate(request, activity.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(sender: IntentSender) {
                try {
                    activity.startIntentSender(sender, null, 0, 0, 0)
                } catch (_: IntentSender.SendIntentException) {
                    onResult(CompanionAssociation.None)
                }
            }

            override fun onAssociationCreated(info: AssociationInfo) {
                // the id is the one Android lists for this association; the address is the one that was asked for.
                // AssociationInfo carries its own id from API 34; below that, the newest listed association is this one.
                val id = if (Build.VERSION.SDK_INT >= 34) info.id.toString()
                else runCatching { cdm.associations.lastOrNull() }.getOrNull()
                if (id == null) {
                    onResult(CompanionAssociation.None)
                    return
                }
                onResult(CompanionAssociation.Associated(address, id))
            }

            override fun onFailure(error: CharSequence?) {
                onResult(CompanionAssociation.None)
            }
        })
    }
}
