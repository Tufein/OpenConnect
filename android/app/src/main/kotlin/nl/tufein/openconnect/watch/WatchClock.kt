// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v1.62.0 (B22): the watch keeps the phone's time and time zone, as with Garmin Connect. Land in another time zone, or set
 * the phone's clock by hand, and the open notification connection tells the watch; it does so too each time that
 * connection comes up, so a change made while the watch was out of reach reaches it at the next connection. The watch then
 * asks for the time and gets the phone's zone and its next two clock changes (the session's answer, unchanged).
 *
 * Android announces a change with a broadcast ([phoneClockChanged]); the connection announces itself through
 * [LiveWatchRegistry.onPublished] ([connected]). Changes close together (a new zone often comes with a new clock) are told
 * once, after [settleMs].
 */
class WatchClock(
    private val registry: LiveWatchRegistry,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val settleMs: Long = 2_000L,
) {
    private val lock = Any()
    private var pending: Job? = null

    /** Whether a change of the phone's own is waiting to be told, so a missing connection is worth a line in the log. */
    private var changeWaiting = false

    init {
        registry.onPublished = { connected() }
    }

    /** The phone's clock was set or its time zone changed ([zone] tells which, for the log). */
    fun phoneClockChanged(zone: Boolean) {
        log(if (zone) "time: the phone's time zone changed" else "time: the phone's clock was set")
        schedule(change = true)
    }

    /** The notification connection to a watch came up. */
    fun connected() = schedule(change = false)

    private fun schedule(change: Boolean) {
        synchronized(lock) {
            pending?.cancel()
            changeWaiting = changeWaiting || change
            pending = scope.launch {
                delay(settleMs)
                tell()
            }
        }
    }

    private fun tell() {
        val change = synchronized(lock) { changeWaiting.also { changeWaiting = false } }
        val link = registry.current()
        when {
            link == null -> if (change) log("time: no open connection to the watch; it gets the time at the next connection")
            !link.tellTime() -> log("time: the connection to the watch could not tell it")
        }
    }
}
