package nl.tufein.openconnect.watch

/** B3 (v2.4.0): a CompanionDeviceManager that records what the controller asked, without an Android association. */
class FakeCompanionSync(override val presence: Boolean = true) : CompanionSync {
    /** Every switch change, as the address of the watch it was for (null when there was none). */
    val sets = ArrayList<Pair<Boolean, String?>>()

    /** Every start that only picked up an existing association. */
    val resumed = ArrayList<String?>()

    /** Every address whose association was dropped. */
    val forgotten = ArrayList<String?>()

    /** The last switch change, or null when the controller never asked. */
    val last: Pair<Boolean, String?>? get() = sets.lastOrNull()

    override fun set(enabled: Boolean, watch: GarminBleWatch?) {
        sets += enabled to watch?.address
    }

    override fun resume(watch: GarminBleWatch?) {
        resumed += watch?.address
    }

    override fun forget(address: String?) {
        forgotten += address
    }
}
