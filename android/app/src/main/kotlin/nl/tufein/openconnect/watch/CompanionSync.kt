package nl.tufein.openconnect.watch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * B3 (v2.4.0): Android's CompanionDeviceManager for the remembered watch. The app passes [AndroidCompanionSync]; tests
 * pass a fake. It is deliberately small: the Watch screen's one switch decides, the controller translates it, and this
 * interface is the only place that knows about a system association.
 *
 * Android reports presence from Android 12 (API 31); below that [presence] is false and the app keeps only the periodic
 * WorkManager job as its fallback. The association itself is a local OS pairing between this app and the watch: no
 * network, no account and no new data leaves the phone.
 *
 * v2.4.1: [state] says where the association stands, so the Watch screen can show it (and why it failed) instead of
 * one silent switch. A failure keeps Android's own words in [CompanionState.Failed.detail]: the system does not
 * translate them, and the screen puts its own localized line above them.
 */
interface CompanionSync {
    /** Whether this phone can report that the watch came near (Android 12 and newer). */
    val presence: Boolean

    /** Where the association with the remembered watch stands; starts at [CompanionState.NotAssociated]. */
    val state: StateFlow<CompanionState>

    /**
     * The person switched the background sync on or off. On, with a remembered [watch]: ask Android to associate it
     * (the system window appears once) and observe its presence. Off: stop observing and drop the association.
     * A null [watch] does nothing: there is nothing to associate yet.
     */
    fun set(enabled: Boolean, watch: GarminBleWatch?)

    /**
     * Called when the app starts: start observing an association that is already there, without asking Android again.
     * A switch that was left on must not put a system window on the screen at every start; turning it off and on again
     * is the way to ask for a new association.
     */
    fun resume(watch: GarminBleWatch?)

    /**
     * v2.4.1: ask Android again to associate [watch] (the *Link again* button). An association that is already there
     * is only observed again; otherwise the system window comes up, and a failure lands in [state] instead of being
     * swallowed. A null [watch] does nothing: there is nothing to associate yet.
     */
    fun reassociate(watch: GarminBleWatch?)

    /** The watch was forgotten or another one took its place: drop the association of [address] too. */
    fun forget(address: String?)
}

/** v2.4.1: where the CompanionDeviceManager association stands, for the line under the background switch. */
sealed interface CompanionState {
    /** No CompanionDeviceManager here (Android before 12): only the periodic job remains. */
    data object Unsupported : CompanionState

    /** Nothing is linked with Android: the switch (or *Link again*) is what asks. */
    data object NotAssociated : CompanionState

    /** Android has been asked and its system window is up (or its answer is still coming). */
    data object Pairing : CompanionState

    /** Linked, and Android is watching for the watch to come near. */
    data object Associated : CompanionState

    /** Android refused or failed; [detail] is the system's own text (not translated), or null when it gave none. */
    data class Failed(val detail: String?) : CompanionState
}

/** The default where no CompanionDeviceManager exists (bare tests): nothing to associate and nothing to observe. */
object NoCompanionSync : CompanionSync {
    override val presence: Boolean get() = false

    override val state: StateFlow<CompanionState> =
        MutableStateFlow<CompanionState>(CompanionState.Unsupported).asStateFlow()

    override fun set(enabled: Boolean, watch: GarminBleWatch?) = Unit

    override fun resume(watch: GarminBleWatch?) = Unit

    override fun reassociate(watch: GarminBleWatch?) = Unit

    override fun forget(address: String?) = Unit
}
