package nl.tufein.openconnect.core.findphone

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.33.0 (B5): when the phone rings for the watch, and what makes it stop. */
class FindPhoneTest {
    private class CountingAlarm : PhoneAlarm {
        var starts = 0
        var stops = 0
        override fun start() { starts++ }
        override fun stop() { stops++ }
    }

    /** Runs nothing by itself: the test moves the time. */
    private class HandTimer : FindPhoneTimer {
        val pending = mutableListOf<Pair<Long, () -> Unit>>()
        var cancelled = 0
        override fun after(ms: Long, action: () -> Unit): FindPhoneTimer.Cancel {
            val entry = ms to action
            pending += entry
            return FindPhoneTimer.Cancel { if (pending.remove(entry)) cancelled++ }
        }
        fun runAll() = pending.toList().also { pending.clear() }.forEach { it.second() }
    }

    private val alarm = CountingAlarm()
    private val timer = HandTimer()
    private var on = true
    private val log = mutableListOf<String>()
    private val find = FindPhone(alarm, enabled = { on }, timer = timer, log = { log += it })

    @Test
    fun theWatchAskingRingsThePhoneWithATimeLimit() {
        assertTrue(find.watchAsks())
        assertTrue(find.ringing)
        assertEquals(1, alarm.starts)
        assertEquals(listOf(FindPhone.MAX_MS), timer.pending.map { it.first })
    }

    @Test
    fun theWatchCancellingStopsIt() {
        find.watchAsks()
        find.stop(FindPhoneStop.WATCH)
        assertFalse(find.ringing)
        assertEquals(1, alarm.stops)
        assertEquals(FindPhoneStop.WATCH, find.lastStop)
        assertTrue(timer.pending.isEmpty(), "the time limit is called off")
    }

    @Test
    fun youTappingStopStopsIt() {
        find.watchAsks()
        find.stop(FindPhoneStop.YOU)
        assertEquals(1, alarm.stops)
        assertEquals(FindPhoneStop.YOU, find.lastStop)
    }

    @Test
    fun itStopsByItselfWhenTheCancelNeverComes() {
        find.watchAsks()
        timer.runAll()
        assertFalse(find.ringing)
        assertEquals(1, alarm.stops)
        assertEquals(FindPhoneStop.TIME_UP, find.lastStop)
    }

    @Test
    fun askingAgainKeepsOneSoundAndStartsTheTimeOver() {
        find.watchAsks()
        find.watchAsks()
        assertEquals(1, alarm.starts, "one sound, not two on top of each other")
        assertEquals(1, timer.pending.size)
        assertEquals(1, timer.cancelled, "the first time limit made way for a new one")
    }

    @Test
    fun switchedOffTheWatchIsHeardButThePhoneStaysQuiet() {
        on = false
        assertFalse(find.watchAsks())
        assertFalse(find.ringing)
        assertEquals(0, alarm.starts)
        assertTrue(timer.pending.isEmpty())
        assertTrue(log.any { "off" in it }, "the log says why nothing rang")
    }

    @Test
    fun switchingOffWhileItRingsStopsIt() {
        find.watchAsks()
        on = false
        find.stop(FindPhoneStop.SWITCHED_OFF)
        assertEquals(1, alarm.stops)
    }

    @Test
    fun stoppingWhatIsNotRingingDoesNothing() {
        find.stop(FindPhoneStop.WATCH)
        find.stop(FindPhoneStop.YOU)
        assertEquals(0, alarm.stops)
        assertNull(find.lastStop)
    }

    @Test
    fun anAlarmThatFailsLeavesNothingRinging() {
        val broken = object : PhoneAlarm {
            override fun start() = error("no speaker")
            override fun stop() = Unit
        }
        val find = FindPhone(broken, enabled = { true }, timer = timer, log = { log += it })
        assertFalse(find.watchAsks())
        assertFalse(find.ringing)
        assertTrue(timer.pending.isEmpty())
    }
}
