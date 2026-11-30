// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.ble.FeatureState
import nl.tufein.openconnect.core.watch.ble.WatchFeature
import nl.tufein.openconnect.notify.ForwardTrail
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.59.0: the watch check keeps, per feature, how far it got and when, read from the lines of the trail; never a line
 * itself. Which line means what is tested in the core (WatchFeatureCheckTest).
 */
class WatchCheckTest {
    private var clock = Instant.parse("2026-11-30T09:00:00Z").toEpochMilli()
    private val check = WatchCheck { clock }
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val fenix = "fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8"

    private fun seen(feature: WatchFeature) = check.report.value.features[feature]

    @Test
    fun `it starts empty and a line about nothing changes nothing`() {
        assertTrue(check.report.value.isEmpty)
        check.note("Bluetooth: connection up (status 0)")
        check.note("watch battery: 80%")
        check.note("com.whatsapp: sent")
        assertEquals(WatchCheck.Report(), check.report.value)
    }

    @Test
    fun `a feature goes from asked to works and keeps the time it last worked`() {
        check.note("sync: real-time steps on handle 4")
        assertEquals(WatchCheck.Seen(FeatureState.ASKED, clock), seen(WatchFeature.STEPS))

        clock += 2_000
        val worked = clock
        check.note("sync: real-time steps: the first reading arrived")
        assertEquals(WatchCheck.Seen(FeatureState.WORKS, worked), seen(WatchFeature.STEPS))

        clock += 60_000
        check.note("sync: real-time steps on handle 4") // the next connection asks again
        assertEquals(WatchCheck.Seen(FeatureState.WORKS, worked), seen(WatchFeature.STEPS), "a new question does not hide that it worked")

        clock += 60_000
        check.note("sync: real-time steps refused (status 2)")
        assertEquals(WatchCheck.Seen(FeatureState.REFUSED, clock), seen(WatchFeature.STEPS), "a refusal does: the newest news wins")
        assertEquals(setOf(WatchFeature.STEPS), check.report.value.features.keys, "the other features are not touched")
    }

    @Test
    fun `the watch that introduced itself last is the one shown`() {
        check.note("sync: watch: fenix 7 006-B3906-00, software 19.20, protocol 112, recognised as fenix 7")
        check.note("watch: $fenix")
        assertEquals(fenix, check.report.value.watch)
        assertFalse(check.report.value.isEmpty)
        assertTrue(check.report.value.features.isEmpty(), "an introduction is not a feature")
    }

    @Test
    fun `start over forgets everything`() {
        check.note("watch: $fenix")
        check.note("weather: the watch has the weather")
        check.clear()
        assertEquals(WatchCheck.Report(), check.report.value)
    }

    @Test
    fun `the text lists every feature in a fixed order with its state and local time`() {
        check.note("sync: watch: $fenix")
        check.note("weather: the watch has the weather")
        clock += 90_000
        check.note("find my watch: find my watch: the watch said no")
        assertEquals(
            """
            Cercis 1.59.0 watch check
            watch: $fenix
            notifications: not seen
            calendar: not seen
            music: not seen
            weather: works (2026-11-30 10:00)
            find_phone: not seen
            find_watch: refused (2026-11-30 10:01)
            live_heart_rate: not seen
            live_steps: not seen
            live_calories: not seen
            live_floors: not seen
            live_body_battery: not seen
            live_breathing: not seen
            files_to_watch: not seen
            connect_iq_apps: not seen
            sync_on_request: not seen
            time: not seen
            phone_settings: not seen
            """.trimIndent(),
            WatchCheck.text(check.report.value, "1.59.0", amsterdam),
        )
    }

    @Test
    fun `an empty check still has a line for every feature`() {
        val text = WatchCheck.text(WatchCheck.Report(), "1.59.0", amsterdam)
        assertTrue(text.startsWith("Cercis 1.59.0 watch check\nwatch: not introduced yet\nnotifications: not seen"), text)
        assertEquals(2 + WatchFeature.entries.size, text.lines().size)
    }

    @Test
    fun `nothing of the line itself is kept`() {
        check.note("weather: answered Utrecht 52.09 5.12, 1234 bytes")
        check.note("the watch asked for the details of notification 4711 (TITLE, MESSAGE)")
        check.note("com.whatsapp: sent")
        val report = check.report.value
        assertEquals(setOf(WatchFeature.WEATHER, WatchFeature.NOTIFICATIONS), report.features.keys)
        val text = WatchCheck.text(report, "1.59.0", amsterdam)
        for (secret in listOf("Utrecht", "52.09", "4711", "whatsapp", "TITLE")) {
            assertFalse(secret in text, "$secret in $text")
            assertFalse(secret in report.toString(), "$secret in $report")
        }
    }

    @Test
    fun `the trail hands the check every line, a repeat too, and a failing listener costs the trail nothing`() {
        val trail = ForwardTrail(onLine = check::note)
        trail.add("sync: real-time breathing on handle 7")
        trail.add("sync: real-time breathing: the first reading arrived")
        assertEquals(FeatureState.WORKS, seen(WatchFeature.BREATHING)?.state)

        val heard = mutableListOf<String>()
        val counting = ForwardTrail(onLine = { heard += it })
        counting.add("same")
        counting.add("same")
        assertEquals(listOf("same", "same"), heard, "the trail counts a repeat; the listener hears it")
        assertEquals(2, counting.flow.value.single().repeat)

        val broken = ForwardTrail(onLine = { error("broken") })
        broken.add("still here")
        assertEquals(listOf("still here"), broken.flow.value.map { it.text })
    }

    @Test
    fun `a trail with its own clock still keeps that clock`() {
        // ForwardTrail(150) { clock } was written before the listener existed; the clock must still be the last parameter
        val at = Instant.parse("2026-11-30T12:00:00Z")
        val trail = ForwardTrail(150) { at }
        trail.add("one")
        assertEquals(at, trail.flow.value.single().at)
    }
}
