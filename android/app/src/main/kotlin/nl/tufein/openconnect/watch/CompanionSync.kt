// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import android.app.Activity

/**
 * v2.4.0 (B3): background sync without opening the app, via Android's CompanionDeviceManager.
 *
 * The manager is only a trigger, never a sync of its own: when the associated watch appears nearby,
 * Android binds [GarminCompanionService], which calls [WatchController.syncGarminInBackground] once.
 * That call is guarded by the atomic claim from v2.2.0, so it dedupes with the three-hour WorkManager
 * job and with the watch's own automatic sync, and the WorkManager job stays as the fallback.
 *
 * The floor is Android 13 (API 33): that is where `associate()` takes an executor callback and
 * `disassociate()` takes an id. Older phones keep the WorkManager job; see [NoCompanionSyncTrigger].
 * Nothing here knows whether Garmin Connect is installed: a watch pairs with one phone app at a time,
 * so if it is, it will likely stop syncing while Cercis is paired, and the trial must say so.
 */
sealed interface CompanionAssociation {
    /** The watch is paired with the phone for background sync; [associationId] is Android's id for it. */
    data class Associated(val address: String, val associationId: String) : CompanionAssociation

    /** No association (yet, or any more). */
    object None : CompanionAssociation

    /** An association was offered for a watch that is not the remembered one; it never replaces it. */
    data class WrongAddress(val address: String) : CompanionAssociation
}

/** Where the association is kept, apart from the Bluetooth switches. */
interface CompanionAssociationStore {
    fun load(): CompanionAssociation

    fun save(association: CompanionAssociation)

    fun clear()
}

/** An association kept in memory only; tests use this, the app uses the settings-backed one. */
class InMemoryCompanionAssociationStore(
    private var association: CompanionAssociation = CompanionAssociation.None,
) : CompanionAssociationStore {
    override fun load() = association

    override fun save(association: CompanionAssociation) {
        this.association = association
    }

    override fun clear() {
        association = CompanionAssociation.None
    }
}

/**
 * The seam around Android's CompanionDeviceManager. The controller never sees Android types through
 * it except for the pairing flow itself, which needs an [Activity] for the system's consent dialog;
 * the controller only calls [available], [observing], [startObserving], [stopObserving] and
 * [disassociate], so it stays testable with a fake.
 */
interface CompanionSyncTrigger {
    /** True when this phone can pair a watch for background sync: Android 13 or newer with companion-device setup. */
    val available: Boolean

    /** True while the system is watching for the associated watch to appear. */
    val observing: Boolean

    /** Asks Android to watch for [association]'s watch to appear. A no-op when [available] is false. */
    fun startObserving(association: CompanionAssociation.Associated)

    /** Stops watching; the association itself stays until [disassociate]. */
    fun stopObserving()

    /** Removes the association with [associationId] from Android, if the version allows it. */
    fun disassociate(associationId: String)

    /**
     * Starts Android's pairing flow for [address]: the system shows its own picker and consent dialog.
     * The answer comes back through [onResult]; the controller checks the address before keeping it.
     * The default never pairs: a phone without companion-device setup answers [CompanionAssociation.None].
     */
    fun requestAssociation(activity: Activity, address: String, onResult: (CompanionAssociation) -> Unit) {
        onResult(CompanionAssociation.None)
    }
}

/**
 * Phones without companion-device setup (Android 12 and older, or no feature): everything is a no-op,
 * and the WorkManager job is the whole background sync.
 */
object NoCompanionSyncTrigger : CompanionSyncTrigger {
    override val available = false
    override val observing = false
    override fun startObserving(association: CompanionAssociation.Associated) = Unit
    override fun stopObserving() = Unit
    override fun disassociate(associationId: String) = Unit
}
