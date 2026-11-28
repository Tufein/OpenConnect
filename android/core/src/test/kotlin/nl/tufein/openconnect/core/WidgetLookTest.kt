package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** v1.36.0 (G8): the widget follows the app's style and letters. */
class WidgetLookTest {
    @Test
    fun theFrameFollowsTheRetroStyleAndThePixelLettersFollowTheLettersChoice() {
        assertEquals(WidgetLook(pixel = false, framed = false), WidgetLooks.of("editorial", "clear"))
        assertEquals(WidgetLook(pixel = false, framed = true), WidgetLooks.of("retro", "clear"))
        assertEquals(WidgetLook(pixel = true, framed = false), WidgetLooks.of("clean", "pixel"))
        assertEquals(WidgetLook(pixel = true, framed = true), WidgetLooks.of("retro", "pixel"))
        assertEquals(WidgetLook(pixel = false, framed = false), WidgetLooks.of(null, null), "nothing saved yet: the plain widget")
        assertEquals(WidgetLook(pixel = false, framed = false), WidgetLooks.of("classic", "something new"))
    }

    @Test
    fun readinessReadsLikeAnArcadeScore() {
        assertEquals("072", WidgetLooks.score(72))
        assertEquals("007", WidgetLooks.score(7))
        assertEquals("100", WidgetLooks.score(100))
        assertEquals("000", WidgetLooks.score(-5))
        assertEquals("999", WidgetLooks.score(1234))
    }
}
