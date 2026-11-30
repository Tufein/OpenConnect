// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.59.0: the watch check reads the lines the Bluetooth side already writes. The lines here are copied from the code
 * that writes them (the session, the notifications, find my phone); the last tests let a session talk to the fake watch
 * and read its real log, so a line that changes shape breaks a test instead of the check.
 */
class WatchFeatureCheckTest {
    private fun check(line: String) = WatchFeatureCheck.classify(line)

    private fun assertState(feature: WatchFeature, state: FeatureState, line: String) =
        assertEquals(feature to state, check(line), line)

    // --------------------------------------------------------------------------------------------- the live services

    @Test
    fun `each live service is asked, refused, working or in trouble`() {
        val names = listOf(
            "heart rate" to WatchFeature.HEART_RATE,
            "steps" to WatchFeature.STEPS,
            "calories" to WatchFeature.CALORIES,
            "floors" to WatchFeature.FLOORS,
            "body battery" to WatchFeature.BODY_BATTERY,
            "breathing" to WatchFeature.BREATHING,
        )
        for ((name, feature) in names) {
            assertState(feature, FeatureState.ASKED, "real-time $name on handle 4")
            assertState(feature, FeatureState.ASKED, "sync: real-time $name on handle 4") // the app's prefix for a sync connection
            assertState(feature, FeatureState.REFUSED, "real-time $name refused (status 2)")
            assertState(feature, FeatureState.WORKS, "real-time $name: the first reading arrived")
            assertState(feature, FeatureState.PROBLEM, "real-time $name: a packet of 2 bytes this app cannot read")
            assertState(feature, FeatureState.PROBLEM, "real-time $name: IllegalStateException")
        }
        assertNull(check("the watch closed its real-time steps"), "a closed service says nothing about whether it worked")
    }

    // --------------------------------------------------------------------------------------------- the other features

    @Test
    fun `weather goes from a question to an answer the watch confirmed, or to a reason it did not`() {
        assertState(WatchFeature.WEATHER, FeatureState.ASKED, "weather: the watch asks (format 1, 12 hours, with a place)")
        assertState(WatchFeature.WEATHER, FeatureState.WORKS, "weather: the watch has the weather")
        assertState(WatchFeature.WEATHER, FeatureState.WORKS, "weather: answered the current weather, 1234 bytes")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: the watch named no place, so there is nothing to look up")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: none to send (network)")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: none for the forecast (network); the watch hears \"timed out\"")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: a request that could not be read")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: the watch threw an answer away")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: the watch answered NAK, code 3, to its FIT definition")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: IOException")
        assertState(WatchFeature.WEATHER, FeatureState.PROBLEM, "weather: IOException while answering the forecast")
        assertNull(check("weather: sending 1 current, 12 hourly and 5 daily records"), "on the way, not there yet")
        assertNull(check("weather: the watch named no place; the place chosen in the app is used"))
    }

    @Test
    fun `calendar works when appointments went out, and was only asked when there were none`() {
        val asked = GarminProtobuf.LOG_PREFIX + "calendar_events_service, calendar_request; "
        assertState(WatchFeature.CALENDAR, FeatureState.WORKS, asked + "answered: 3 calendar events")
        assertState(WatchFeature.CALENDAR, FeatureState.WORKS, asked + "answered: 2 calendar events (1 did not fit)")
        assertState(WatchFeature.CALENDAR, FeatureState.ASKED, asked + "answered: no calendar events")
        assertNull(check(GarminProtobuf.LOG_PREFIX + "http_service, connect_iq_http_request; answered: no network (this app does not fetch web pages for Connect IQ)"))
        assertState(WatchFeature.CALENDAR, FeatureState.PROBLEM, "calendar: SecurityException")
    }

    @Test
    fun `music works when a button on the watch reached the phone`() {
        assertState(WatchFeature.MUSIC, FeatureState.WORKS, "watch music: toggle play pause")
        assertState(WatchFeature.MUSIC, FeatureState.WORKS, "watch music: next track")
        assertState(WatchFeature.MUSIC, FeatureState.PROBLEM, "watch music: no player on the phone to do it")
        assertState(WatchFeature.MUSIC, FeatureState.PROBLEM, "watch music: a command this app does not know (77)")
        assertState(WatchFeature.MUSIC, FeatureState.PROBLEM, "watch music: could not follow the phone's player (SecurityException)")
        assertState(WatchFeature.MUSIC, FeatureState.PROBLEM, "watch music: the update did not go out (CLOSED)")
        assertState(WatchFeature.MUSIC, FeatureState.PROBLEM, "watch music: IllegalStateException")
        assertNull(check("music on the phone: playing"), "the phone's own player says nothing about the watch")
    }

    @Test
    fun `notifications work when the watch confirms one or asks for its details`() {
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.WORKS, "the watch confirmed an announcement: ACK")
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.WORKS, "the watch asked for the details of notification 12 (TITLE, MESSAGE)")
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.ASKED, "the watch switched notifications on (its message: 01 02)")
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.ASKED, "the watch switched notifications on (its message: 01), but they are off on the phone")
        assertNull(check("the watch switched notifications off (its message: 00)"))
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.PROBLEM, "the watch confirmed an announcement: NAK")
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.PROBLEM, "the watch has not answered announcement 5 within 10 s (heard 3 s ago)")
        assertState(WatchFeature.NOTIFICATIONS, FeatureState.PROBLEM, "the watch did not confirm a notification chunk; giving up on it")
    }

    @Test
    fun `find my phone and find my watch`() {
        assertState(WatchFeature.FIND_PHONE, FeatureState.WORKS, "ringing for the watch")
        assertState(WatchFeature.FIND_PHONE, FeatureState.ASKED, "the watch looked for the phone; Find my phone is off on the watch card")
        assertState(WatchFeature.FIND_PHONE, FeatureState.PROBLEM, "find my phone could not ring: SecurityException")

        // the link marks these lines once more with "find my watch: "
        assertState(WatchFeature.FIND_WATCH, FeatureState.ASKED, "find my watch: find my watch: asked the watch to ring")
        assertState(WatchFeature.FIND_WATCH, FeatureState.WORKS, "find my watch: the watch is ringing")
        assertState(WatchFeature.FIND_WATCH, FeatureState.WORKS, "find my watch: the watch was found (stopped on the watch)")
        assertState(WatchFeature.FIND_WATCH, FeatureState.REFUSED, "find my watch: the watch said no")
        assertState(WatchFeature.FIND_WATCH, FeatureState.PROBLEM, "find my watch: an answer this app does not use")
        assertState(WatchFeature.FIND_WATCH, FeatureState.PROBLEM, "find my watch: IllegalStateException")
    }

    @Test
    fun `files to the watch work when the watch has the whole file`() {
        assertState(WatchFeature.UPLOAD, FeatureState.ASKED, "upload: upload: asking the watch for room for a course file of 1234 bytes")
        assertState(WatchFeature.UPLOAD, FeatureState.WORKS, "upload: upload: the watch has the whole file")
        assertState(WatchFeature.UPLOAD, FeatureState.WORKS, "upload: the watch has this file already")
        assertState(WatchFeature.UPLOAD, FeatureState.REFUSED, "upload: the watch said no to the new file (NO_SPACE)")
        assertState(WatchFeature.UPLOAD, FeatureState.REFUSED, "upload: the watch said no to the upload (NAK)")
        assertState(WatchFeature.UPLOAD, FeatureState.PROBLEM, "upload: the watch's answer to the new file could not be read")
        assertState(WatchFeature.UPLOAD, FeatureState.PROBLEM, "upload: the watch wants the file from byte 512, not from the start")
        assertState(WatchFeature.UPLOAD, FeatureState.PROBLEM, "upload: the watch stopped the upload (CRC_ERROR)")
        assertState(WatchFeature.UPLOAD, FeatureState.PROBLEM, "upload: the watch confirmed byte 100, but the piece ended at 200")
        assertNull(check("upload: the watch made room for the file"), "a step on the way")
        assertNull(check("upload: the watch has 50% of the file"), "half way is not there yet")
    }

    @Test
    fun `the list of Connect IQ apps works when the watch listed them`() {
        // the link marks these lines once more with "apps: "
        assertState(WatchFeature.CONNECT_IQ, FeatureState.ASKED, "apps: connect iq: asked the watch for its apps")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.WORKS, "apps: connect iq: the watch listed 12 apps")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.WORKS, "connect iq: the watch listed 0 apps")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.PROBLEM, "connect iq: the answer came in pieces that do not fit together (a piece is missing)")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.PROBLEM, "connect iq: an answer this app cannot read")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.PROBLEM, "apps: connect iq: the watch did not answer within 20 s")
        assertState(WatchFeature.CONNECT_IQ, FeatureState.PROBLEM, "connect iq: IllegalStateException")
    }

    @Test
    fun `lines about nothing in particular say nothing`() {
        for (line in listOf(
            "Bluetooth: connection up (status 0)",
            "to the watch: SYSTEM_EVENT",
            "watch battery: 80%",
            "GFDI on handle 1 (reliable)",
            "handshake done with fenix 8 Pro",
            "closing all handles",
            "packet for unknown handle 6",
        )) {
            assertNull(check(line), line)
        }
    }

    @Test
    fun `the watch's introduction gives its model and software`() {
        assertEquals(
            "fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8",
            WatchFeatureCheck.watchLine("sync: watch: fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8"),
        )
        assertNull(WatchFeatureCheck.watchLine("find my watch: asked the watch to ring"))
        assertNull(WatchFeatureCheck.watchLine("watch battery: 80%"))
    }

    @Test
    fun `a new question does not hide a feature that works, anything else does`() {
        assertEquals(FeatureState.ASKED, WatchFeatureCheck.merge(null, FeatureState.ASKED))
        assertEquals(FeatureState.WORKS, WatchFeatureCheck.merge(FeatureState.WORKS, FeatureState.ASKED))
        assertEquals(FeatureState.PROBLEM, WatchFeatureCheck.merge(FeatureState.WORKS, FeatureState.PROBLEM))
        assertEquals(FeatureState.REFUSED, WatchFeatureCheck.merge(FeatureState.WORKS, FeatureState.REFUSED))
        assertEquals(FeatureState.WORKS, WatchFeatureCheck.merge(FeatureState.PROBLEM, FeatureState.WORKS))
        assertEquals(FeatureState.ASKED, WatchFeatureCheck.merge(FeatureState.PROBLEM, FeatureState.ASKED))
    }

    // --------------------------------------------------------------------------------------------- against a session

    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    @Test
    fun `the real log of a session gives each live service its state`() {
        val log = CopyOnWriteArrayList<String>()
        val watch = FakeGarminWatch(files = emptyMap(), refuseStats = setOf(MultiLink.SERVICE_REALTIME_FLOORS))
        watches += watch
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("Stefan's phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += "sync: $it" },
        )
        session.liveSteps = true
        session.liveStats = true
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        val wanted = listOf("steps on handle", "calories on handle", "body battery on handle", "breathing on handle", "floors refused")
        val end = System.nanoTime() + 5_000_000_000L
        while (wanted.any { w -> log.none { "real-time $w" in it } } && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(wanted.all { w -> log.any { "real-time $w" in it } }, log.toString())

        watch.sendSteps(100)
        watch.sendSteps(101)
        watch.sendStat(MultiLink.SERVICE_REALTIME_BODY_BATTERY, byteArrayOf(55))
        watch.sendStat(MultiLink.SERVICE_REALTIME_RESPIRATION, byteArrayOf(-2))
        watch.drain()

        val states = HashMap<WatchFeature, FeatureState>()
        for (line in log) {
            val (feature, state) = WatchFeatureCheck.classify(line) ?: continue
            states[feature] = WatchFeatureCheck.merge(states[feature], state)
        }
        assertEquals(FeatureState.WORKS, states[WatchFeature.STEPS], "a reading came")
        assertEquals(FeatureState.WORKS, states[WatchFeature.BODY_BATTERY])
        assertEquals(FeatureState.REFUSED, states[WatchFeature.FLOORS])
        assertEquals(FeatureState.ASKED, states[WatchFeature.CALORIES], "a handle, no reading")
        assertEquals(FeatureState.ASKED, states[WatchFeature.BREATHING], "a value the watch does not know is no reading")
        assertNull(states[WatchFeature.HEART_RATE], "not asked for on this connection")
        assertEquals(1, log.count { "real-time steps: the first reading arrived" in it }, "once per connection, however many come")
        session.close()
    }
}
