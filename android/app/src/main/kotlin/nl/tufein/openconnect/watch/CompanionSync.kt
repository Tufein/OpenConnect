package nl.tufein.openconnect.watch

/**
 * B3 (v2.4.0): Android's CompanionDeviceManager for the remembered watch. The app passes [AndroidCompanionSync]; tests
 * pass a fake. It is deliberately small: the Watch screen's one switch decides, the controller translates it, and this
 * interface is the only place that knows about a system association.
 *
 * Android reports presence from Android 12 (API 31); below that [presence] is false and the app keeps only the periodic
 * WorkManager job as its fallback. The association itself is a local OS pairing between this app and the watch: no
 * network, no account and no new data leaves the phone.
 */
interface CompanionSync {
    /** Whether this phone can report that the watch came near (Android 12 and newer). */
    val presence: Boolean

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

    /** The watch was forgotten or another one took its place: drop the association of [address] too. */
    fun forget(address: String?)
}

/** The default where no CompanionDeviceManager exists (bare tests): nothing to associate and nothing to observe. */
object NoCompanionSync : CompanionSync {
    override val presence: Boolean get() = false

    override fun set(enabled: Boolean, watch: GarminBleWatch?) = Unit

    override fun resume(watch: GarminBleWatch?) = Unit

    override fun forget(address: String?) = Unit
}
