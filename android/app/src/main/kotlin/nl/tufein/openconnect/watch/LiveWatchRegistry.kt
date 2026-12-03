// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.core.watch.ble.PhoneMusic
import java.util.concurrent.atomic.AtomicInteger

/**
 * A watch has room for one phone connection. When notifications are on, that connection stays open all day, so a sync
 * must not open a second one: it reads through the open one instead. And while a sync does open its own, the notification
 * side must not try to connect at the same time. This is where the two find out about each other.
 */
class LiveWatchRegistry {
    /** The open notification connection: what a sync needs to read through it. */
    class Live(
        val address: String,
        val name: String,
        val files: GarminFileAccess,
        /** False once the connection is lost or closed. */
        val usable: () -> Boolean,
        /** Tells the watch a sync is over. */
        val finishSync: () -> Unit,
        /** Asks the open connection for a fresh charge, so a sync through it does not leave the card on an old value. */
        val refreshBattery: () -> Unit = {},
        /** Starts Garmin's real-time heart rate over this open connection; close the result to stop it. */
        val startHeartRate: (onBpm: (Int, Int?) -> Unit, onEnded: (String?) -> Unit) -> AutoCloseable =
            { _, _ -> AutoCloseable { } },
        /**
         * v1.53.0 (B13): asks the watch to ring (true) or stop (false) over this open connection, telling [onRinging]
         * what the watch answers; false when the connection cannot ask. Passing null takes the listener away again.
         */
        val ring: (start: Boolean, onRinging: ((Boolean) -> Unit)?) -> Boolean = { _, _ -> false },
        /**
         * v1.60.0 (B20): asks the watch for its Connect IQ apps over this open connection, telling [onListing] the answer
         * (null when it could not be read); false when the connection cannot ask.
         */
        val askApps: (onListing: (nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing?) -> Unit) -> Boolean = { false },
        /**
         * v1.62.0 (B22): tells the watch the phone's time changed, so it asks for the time and the zone again; false when
         * the connection cannot tell it.
         */
        val tellTime: () -> Boolean = { false },
        /**
         * v1.63.0 (B23): tells the watch whether it may upload new files by itself (it then asks the phone to sync); false
         * when the connection cannot tell it.
         */
        val changeAutoUpload: (Boolean) -> Boolean = { false },
        /**
         * v2.0.0-rc.4: switches the music player on this open connection, so the music switch works without a reconnect.
         */
        val changeMusic: (PhoneMusic?) -> Unit = {},
        /**
         * v2.0.0-rc.3: ends this connection so its owner makes it again. A sync through it calls this when the watch
         * stopped answering (the directory never arrived): the link stands but is stuck, and only a fresh one reads.
         */
        val restart: () -> Unit = {},
    )

    @Volatile private var live: Live? = null
    private val syncing = AtomicInteger(0)

    /** Makes [connection] available to syncs; closing the result takes it away again (if it is still the current one). */
    fun publish(connection: Live): AutoCloseable {
        live = connection
        // v1.62.0 (B22): a listener that fails must not cost the connection anything
        runCatching { onPublished(connection) }
        return AutoCloseable { if (live === connection) live = null }
    }

    /**
     * v1.62.0 (B22): hears each open connection as it comes up. The app sets this once, to its watch clock; called on a
     * Bluetooth thread, so the listener only starts work and returns.
     */
    @Volatile var onPublished: (Live) -> Unit = {}

    /** v1.62.0 (B22): the open connection, whichever watch it is to, when there is one that still works. */
    fun current(): Live? = live?.takeIf { it.usable() }

    /** The open connection to the watch at [address], when there is one that still works. */
    fun sharedFor(address: String): Live? = live?.takeIf { it.address.equals(address, ignoreCase = true) && it.usable() }

    /** A sync that opens its own connection says so for as long as it holds it. */
    fun beginSync(): AutoCloseable {
        syncing.incrementAndGet()
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        return AutoCloseable { if (done.compareAndSet(false, true)) syncing.decrementAndGet() }
    }

    /** True while a sync holds its own connection; the notification side waits. */
    val syncBusy: Boolean get() = syncing.get() > 0

    /**
     * v1.61.0 (B21): the open connection heard the watch at an address ask for a sync. The app sets this once, to its
     * watch controller; called on a Bluetooth thread, so the listener only starts work and returns.
     */
    @Volatile var onSyncWanted: (address: String, request: nl.tufein.openconnect.core.watch.ble.GarminSyncRequest) -> Unit = { _, _ -> }
}
