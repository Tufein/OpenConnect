// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import android.app.Activity

/**
 * v2.4.0 (B3): a scriptable CompanionDeviceManager for tests. The test plays the pairing and the
 * appearances; nothing here touches Android. [associationAnswer] is what [requestAssociation]
 * answers with when the test does not set it.
 */
class FakeCompanionSync(
    override var available: Boolean = true,
) : CompanionSyncTrigger {
    /** The association currently being watched, if any. */
    var observingAssociation: CompanionAssociation.Associated? = null
        private set

    override val observing: Boolean get() = observingAssociation != null

    /** Every address observing was started for, oldest first. */
    val observed = ArrayList<String>()

    /** Every association id disassociation was asked for, oldest first. */
    val disassociated = ArrayList<String>()

    /** What [requestAssociation] answers with; null means "the address that was asked for, id 1". */
    var associationAnswer: CompanionAssociation? = null

    override fun startObserving(association: CompanionAssociation.Associated) {
        observingAssociation = association
        observed += association.address
    }

    override fun stopObserving() {
        observingAssociation = null
    }

    override fun disassociate(associationId: String) {
        disassociated += associationId
        if (observingAssociation?.associationId == associationId) observingAssociation = null
    }

    override fun requestAssociation(activity: Activity, address: String, onResult: (CompanionAssociation) -> Unit) {
        onResult(associationAnswer ?: CompanionAssociation.Associated(address, "1"))
    }
}
