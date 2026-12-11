// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.core.watch.ble.GarminBleSession
import nl.tufein.openconnect.core.watch.ble.PhoneMusic
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.withLock

/**
 * A phone has one active watch GATT slot. Acquisitions reserve that slot before establishment; once published, same-watch
 * operations borrow it and its owner cannot shut it down until the last borrower releases it.
 */
class LiveWatchRegistry {
    /** A different watch already owns the phone's single GATT slot. */
    class ConnectionBusyException(val activeAddress: String, val requestedAddress: String) :
        IllegalStateException("Another watch connection is already active; close it before connecting to a different watch")

    /** A connection ready to be shared: for notifications, or for a stand-alone live heart-rate stream. */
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
        /** v1.62.0 (B22): tells the watch the phone's time changed. */
        val tellTime: () -> Boolean = { false },
        /** v1.63.0 (B23): tells the watch whether it may upload new files by itself. */
        val changeAutoUpload: (Boolean) -> Boolean = { false },
        /** v2.0.0-rc.4: switches the music player on this open connection. */
        val changeMusic: (PhoneMusic?) -> Unit = {},
        /** v2.0.0-rc.3: ends this connection so its owner makes it again. */
        val restart: () -> Unit = {},
        /** True only when this connection was established with the notification protocol enabled. */
        val supportsNotifications: Boolean = false,
    )

    /** An exclusive reservation, or a borrower lease on an already-published connection. */
    class Acquisition internal constructor(
        val live: Live?,
        private val publishBlock: ((Live, () -> Unit) -> AutoCloseable)?,
        private val releaseBlock: () -> Unit,
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        /** Publish an exclusively-acquired connection, releasing the establishment reservation atomically. */
        fun publish(connection: Live, onClosed: () -> Unit = {}): AutoCloseable {
            check(live == null) { "A borrowed connection cannot publish another live connection" }
            check(!closed.get()) { "The acquisition is already closed" }
            val owner = requireNotNull(publishBlock).invoke(connection, onClosed)
            closed.set(true)
            return owner
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) releaseBlock()
        }
    }

    private class Entry(
        val live: Live,
        val onClosed: () -> Unit,
        val addressKey: String,
        var borrowers: Int = 0,
        @Volatile
        var ownerClosed: Boolean = false,
        var closeCallbackRun: Boolean = false,
    )

    /** Identity-bearing reservation. Only the acquisition that created this token may publish or release it. */
    private class Reservation(val addressKey: String)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var reservation: Reservation? = null
    private var draining: Entry? = null
    private var syncBorrowed: Entry? = null
    @Volatile private var entry: Entry? = null
    private val syncing = AtomicInteger(0)

    /**
     * Waits for an in-progress GATT operation to finish, then borrows the healthy Live at [address] or reserves the
     * phone's one global GATT slot. An occupied slot belonging to another address is rejected explicitly.
     */
    fun acquire(address: String, serializeSync: Boolean = false): Acquisition {
        val key = address.uppercase()
        while (true) {
            var cleanup: (() -> Unit)? = null
            var cleanupOwner: Entry? = null
            val acquired = lock.withLock {
                while (reservation != null || draining != null || (serializeSync && syncBorrowed != null)) {
                    try {
                        changed.await()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IllegalStateException("Interrupted while waiting for the watch connection", e)
                    }
                }
                val current = entry
                if (current != null && !current.ownerClosed) {
                    if (!runCatching { current.live.usable() }.getOrDefault(false)) {
                        entry = null
                        current.ownerClosed = true
                        draining = current
                        cleanupOwner = current
                        cleanup = closeCallbackIfReady(current)
                        if (current.borrowers > 0) null else {
                            val token = Reservation(key)
                            reservation = token
                            exclusive(token)
                        }
                    } else if (!current.live.address.equals(address, ignoreCase = true)) {
                        throw ConnectionBusyException(current.live.address, address)
                    } else {
                        current.borrowers++
                        if (serializeSync) syncBorrowed = current
                        Acquisition(current.live, null) { releaseBorrower(current, serializeSync) }
                    }
                } else {
                    val token = Reservation(key)
                    reservation = token
                    exclusive(token)
                }
            }
            val callback = cleanup
            val owner = cleanupOwner
            if (callback != null && owner != null) finishClose(owner, callback)
            cleanup = null
            cleanupOwner = null
            if (acquired != null) return acquired
        }
    }

    /** Compatibility entry point for existing publishers and tests; new GATT openings should use [acquire]. */
    fun publish(connection: Live): AutoCloseable {
        val installed = Entry(connection, {}, connection.address.uppercase())
        lock.withLock {
            if (reservation != null || draining != null) {
                val activeAddress = entry?.live?.address ?: reservation?.addressKey ?: draining?.live?.address.orEmpty()
                throw ConnectionBusyException(activeAddress, connection.address)
            }
            val current = entry
            if (current != null && !current.ownerClosed) throw ConnectionBusyException(current.live.address, connection.address)
            if (!runCatching { connection.usable() }.getOrDefault(false)) throw IllegalStateException("Cannot publish an unhealthy watch connection")
            entry = installed
        }
        notifyPublished(connection)
        return ownerHandle(installed)
    }

    private fun exclusive(token: Reservation) = Acquisition(
        live = null,
        publishBlock = { connection, onClosed -> publishReserved(token, connection, onClosed) },
        releaseBlock = { releaseReservation(token) },
    )

    private fun publishReserved(token: Reservation, connection: Live, onClosed: () -> Unit): AutoCloseable {
        val installed = Entry(connection, onClosed, token.addressKey)
        lock.withLock {
            check(reservation === token) { "The watch connection reservation was lost" }
            require(connection.address.equals(token.addressKey, ignoreCase = true)) {
                "A reservation for ${token.addressKey} cannot publish ${connection.address}"
            }
            if (!runCatching { connection.usable() }.getOrDefault(false)) {
                throw IllegalStateException("Cannot publish an unhealthy watch connection")
            }
            entry = installed
            reservation = null
            changed.signalAll()
        }
        notifyPublished(connection)
        return ownerHandle(installed)
    }

    private fun notifyPublished(connection: Live) {
        // A listener that fails must not cost the connection anything.
        runCatching { onPublished(connection) }.onFailure { }
    }

    private fun ownerHandle(installed: Entry): AutoCloseable {
        val done = AtomicBoolean(false)
        return AutoCloseable { if (done.compareAndSet(false, true)) closeOwner(installed) }
    }

    private fun releaseReservation(token: Reservation) {
        lock.withLock {
            if (reservation === token) {
                reservation = null
                changed.signalAll()
            }
        }
    }

    private fun releaseBorrower(borrowed: Entry, serializedSync: Boolean) {
        val callback = lock.withLock {
            if (borrowed.borrowers > 0) borrowed.borrowers--
            if (serializedSync && syncBorrowed === borrowed) syncBorrowed = null
            changed.signalAll()
            closeCallbackIfReady(borrowed)
        }
        callback?.let { finishClose(borrowed, it) }
    }

    private fun closeOwner(owner: Entry) {
        val callback = lock.withLock {
            if (owner.ownerClosed) return@withLock null
            owner.ownerClosed = true
            if (entry === owner) entry = null
            draining = owner
            changed.signalAll()
            closeCallbackIfReady(owner)
        }
        callback?.let { finishClose(owner, it) }
    }

    private fun finishClose(owner: Entry, callback: () -> Unit) {
        runCatching(callback).onFailure { }
        lock.withLock {
            if (draining === owner) draining = null
            changed.signalAll()
        }
    }

    /** Returns the shutdown callback once the owner has closed and every borrower has released its lease. */
    private fun closeCallbackIfReady(owner: Entry): (() -> Unit)? {
        if (!owner.ownerClosed || owner.borrowers != 0 || owner.closeCallbackRun) return null
        owner.closeCallbackRun = true
        return owner.onClosed
    }

    /** v1.62.0 (B22): hears each open connection as it comes up. */
    @Volatile var onPublished: (Live) -> Unit = {}

    /** The open connection, whichever watch it is to, when there is one that still works. */
    fun current(): Live? = entry?.takeIf { !it.ownerClosed && runCatching { it.live.usable() }.getOrDefault(false) }?.live

    /** The open connection to the watch at [address], when there is one that still works. */
    fun sharedFor(address: String): Live? = entry?.takeIf {
        !it.ownerClosed && it.live.address.equals(address, ignoreCase = true) && runCatching { it.live.usable() }.getOrDefault(false)
    }?.live

    /** A sync that opens its own connection says so for as long as it holds it. */
    fun beginSync(): AutoCloseable {
        syncing.incrementAndGet()
        val done = AtomicBoolean(false)
        return AutoCloseable { if (done.compareAndSet(false, true)) syncing.decrementAndGet() }
    }

    /** True while a sync holds its own connection; the notification side waits. */
    val syncBusy: Boolean get() = syncing.get() > 0

    /** v1.61.0 (B21): a request from the watch to sync. */
    @Volatile var onSyncWanted: (address: String, request: nl.tufein.openconnect.core.watch.ble.GarminSyncRequest) -> Unit = { _, _ -> }
}

/** Makes the session operations available to either kind of shared connection, including standalone HR sessions. */
internal fun liveForSession(
    address: String,
    name: String,
    files: GarminFileAccess,
    session: GarminBleSession,
    usable: () -> Boolean,
    refreshBattery: () -> Unit,
    restart: () -> Unit,
    supportsNotifications: Boolean = false,
): LiveWatchRegistry.Live = LiveWatchRegistry.Live(
    address = address,
    name = name,
    files = files,
    usable = usable,
    finishSync = { session.finishSync() },
    refreshBattery = refreshBattery,
    startHeartRate = { onBpm, onEnded -> session.startHeartRate(onBpm, onEnded) },
    ring = { start, onRinging ->
        session.onWatchRinging = onRinging ?: {}
        onRinging == null || session.findWatch(start)
    },
    askApps = { onListing ->
        session.onInstalledApps = onListing
        session.askInstalledApps()
    },
    tellTime = { session.tellTimeChanged() },
    changeAutoUpload = { on -> session.changeAutoUpload(on) },
    changeMusic = { player -> session.switchMusic(player) },
    restart = restart,
    supportsNotifications = supportsNotifications,
)
