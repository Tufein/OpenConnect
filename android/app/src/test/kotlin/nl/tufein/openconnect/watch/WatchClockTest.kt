// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.62.0 (B22): when the phone's clock or time zone changes, and each time the notification connection comes up, the
 * open connection tells the watch, once for changes close together. How the session tells it is in the core tests.
 */
class WatchClockTest {
    private val files = object : GarminFileAccess {
        override fun listDirectory() = emptyList<nl.tufein.openconnect.core.watch.ble.GarminDirectoryEntry>()

        override fun download(index: Int) = ByteArray(0)
    }

    private val log = CopyOnWriteArrayList<String>()
    private val tells = AtomicInteger()

    @Volatile private var canTell = true

    @Volatile private var open = true

    private val registry = LiveWatchRegistry()
    private val clock = WatchClock(registry, CoroutineScope(SupervisorJob() + Dispatchers.Default), log = { log += it }, settleMs = 40)

    private fun live() = LiveWatchRegistry.Live(
        "AA:BB:CC:DD:EE:FF", "fenix 8", files, usable = { open }, finishSync = {},
        tellTime = { tells.incrementAndGet(); canTell },
    )

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what; log: $log" }
            Thread.sleep(5)
        }
    }

    @Test
    fun `a new time zone reaches the watch over the open connection, once for changes close together`() {
        registry.publish(live())
        log.clear()
        Thread.sleep(150) // the tell for the connection coming up
        tells.set(0)

        clock.phoneClockChanged(zone = true)
        clock.phoneClockChanged(zone = false) // a new zone often comes with a new clock
        waitUntil("the tell") { tells.get() == 1 }
        Thread.sleep(150)
        assertEquals(1, tells.get(), "one tell for both")
        assertEquals(listOf("time: the phone's time zone changed", "time: the phone's clock was set"), log.toList())
    }

    @Test
    fun `each connection that comes up tells the watch the time, without a line in the log`() {
        val firstOwner = registry.publish(live())
        waitUntil("the tell") { tells.get() == 1 }
        firstOwner.close() // the old GATT owner closes before the next connection comes up
        registry.publish(live()) // the next day, after the watch was out of reach
        waitUntil("the second tell") { tells.get() == 2 }
        assertTrue(log.isEmpty(), log.toString())
    }

    @Test
    fun `without an open connection the log says the watch gets it at the next connection`() {
        clock.phoneClockChanged(zone = true)
        waitUntil("the line") { log.size == 2 }
        assertEquals("time: no open connection to the watch; it gets the time at the next connection", log.last())
        assertEquals(0, tells.get())

        val owner = registry.publish(live()) // the connection comes up, then drops before the tell
        open = false
        Thread.sleep(150)
        owner.close()
        assertEquals(0, tells.get())
        assertEquals(2, log.size, "a connection that comes up is not a change of the phone's own")
    }

    @Test
    fun `a connection that cannot tell the watch says so`() {
        canTell = false
        registry.publish(live())
        waitUntil("the line") { log.isNotEmpty() }
        assertEquals(listOf("time: the connection to the watch could not tell it"), log.toList())
    }

    @Test
    fun `a listener that fails costs the connection nothing`() {
        val failing = LiveWatchRegistry()
        failing.onPublished = { error("broken") }
        val one = live()
        failing.publish(one)
        assertEquals(one, failing.current())
        assertEquals(one, failing.sharedFor("aa:bb:cc:dd:ee:ff"))
    }
}
