// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.InMemoryWatchSource
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.47.0 (B11): more than one Garmin. One is the current watch; the others are remembered and one tap away. */
class MultipleWatchesTest {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:01", "fenix 8", paired = true)
    private val forerunner = GarminBleWatch("AA:BB:CC:DD:EE:02", "Forerunner 965", paired = true)
    private val venu = GarminBleWatch("AA:BB:CC:DD:EE:03", "Venu 3", paired = true)
    private val instinct = GarminBleWatch("AA:BB:CC:DD:EE:04", "Instinct 3", paired = true)
    private val changes = ArrayList<Pair<String?, String?>>()

    private fun sw(from: String?, to: String?): Pair<String?, String?> = from to to

    private fun empty() = OpenedWatch(InMemoryWatchSource("watch", emptyMap())) {}

    private fun controller(memory: GarminWatchMemory, ble: FakeGarminBle = FakeGarminBle { _, _ -> empty() }) = WatchController(
        repo = InMemoryRepository(),
        usb = FakeUsb { throw AssertionError("no USB here") },
        ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined),
        io = Dispatchers.Unconfined,
        zone = { ZoneId.of("Europe/Brussels") },
        garminBle = ble,
        garminMemory = memory,
        onWatchChanged = { from, to -> changes += from?.address to to?.address },
    )

    @Test
    fun `syncing a second watch makes it current and keeps the first one among the others`() {
        val memory = InMemoryGarminWatchMemory(fenix)
        val c = controller(memory)
        c.syncGarmin(forerunner.copy(paired = false))

        assertEquals(forerunner, memory.load())
        assertEquals(listOf(fenix), memory.others())
        assertEquals(forerunner, c.state.value.garmin.remembered)
        assertEquals(listOf(fenix), c.state.value.garmin.others)
        assertEquals(listOf(sw(fenix.address, forerunner.address)), changes, "the app hears the switch once")

        // syncing the current watch again changes nothing about the list and is no switch
        c.syncGarmin(forerunner)
        assertEquals(listOf(fenix), memory.others())
        assertEquals(1, changes.size)
        // the next app start shows the same
        assertEquals(listOf(fenix), controller(memory).state.value.garmin.others)
    }

    @Test
    fun `the others stay short, have no doubles and never hold the current watch`() {
        val memory = InMemoryGarminWatchMemory(fenix)
        val c = controller(memory)
        for (w in listOf(forerunner, venu, instinct, fenix)) c.syncGarmin(w)
        assertEquals(fenix, memory.load())
        assertEquals(listOf(instinct, venu, forerunner), memory.others(), "last used first, the current one left out")
        c.syncGarmin(GarminBleWatch("AA:BB:CC:DD:EE:05", "Enduro 3", paired = true))
        assertEquals(GarminWatchMemory.MAX_OTHERS, memory.others().size)
        assertEquals(listOf(fenix, instinct, venu), memory.others(), "the one used longest ago drops off")
    }

    @Test
    fun `using another watch switches without syncing`() {
        val ble = FakeGarminBle { _, _ -> throw AssertionError("a switch does not connect") }
        val memory = InMemoryGarminWatchMemory(forerunner, listOf(fenix))
        val c = controller(memory, ble)
        c.useGarmin(fenix)
        assertEquals(fenix, memory.load())
        assertEquals(listOf(forerunner), memory.others())
        assertEquals(listOf(sw(forerunner.address, fenix.address)), changes)
        assertTrue(ble.opened.isEmpty())
        assertEquals(WatchUi().sync, c.state.value.sync, "no sync status appears")
    }

    @Test
    fun `forgetting the current watch brings back the one before, and forgetting another keeps the current one`() {
        val memory = InMemoryGarminWatchMemory(fenix, listOf(forerunner, venu))
        val c = controller(memory)
        c.forgetOtherGarmin(venu)
        assertEquals(fenix, memory.load())
        assertEquals(listOf(forerunner), memory.others())
        assertTrue(changes.isEmpty(), "forgetting another watch is no switch")

        c.forgetGarmin()
        assertEquals(forerunner, memory.load())
        assertEquals(emptyList<GarminBleWatch>(), memory.others())
        assertEquals(forerunner, c.state.value.garmin.remembered)
        assertEquals(listOf(sw(fenix.address, forerunner.address)), changes)

        c.forgetGarmin()
        assertNull(memory.load())
        assertEquals(listOf(sw(forerunner.address, null)), changes.drop(1), "the last one leaves no current watch")
        c.forgetGarmin()
        assertEquals(2, changes.size, "nothing to forget is no change")
    }
}
