// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** v1.48.0 (A7): an ordinary run keeps the fixed seeds; a night seed moves every test somewhere new, repeatably. */
class FuzzRunTest {
    @Test
    fun `without a night seed the fixed seed is used as it is`() {
        assertEquals(1L, FuzzRun.mix(1, null))
        assertEquals(kotlin.random.Random(7).nextLong(), kotlin.random.Random(FuzzRun.mix(7, null)).nextLong())
    }

    @Test
    fun `a night seed gives each test a different seed, the same every time`() {
        val night = 20261129L
        val seeds = (1L..20L).map { FuzzRun.mix(it, night) }
        assertEquals(seeds.size, seeds.toSet().size, "every test looks somewhere else")
        assertEquals(seeds, (1L..20L).map { FuzzRun.mix(it, night) }, "the same night seed repeats the night")
        assertNotEquals(seeds, (1L..20L).map { FuzzRun.mix(it, night + 1) }, "the next night looks elsewhere")
        (1L..20L).forEach { assertNotEquals(it, FuzzRun.mix(it, night)) }
    }

    @Test
    fun `an ordinary run has no night seed and scale one`() {
        // the build passes the properties only when the nightly workflow gives them; the line lands in the test report
        println("fuzz run: ${FuzzRun.describe()}")
        if (System.getProperty("openconnect.fuzz.seed") == null) {
            assertEquals(null, FuzzRun.nightSeed)
            assertEquals(1, FuzzRun.scale)
            assertEquals(1500, FuzzRun.count(1500))
            assertEquals("fixed seeds", FuzzRun.describe())
        }
    }
}
