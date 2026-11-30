// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.63.0 (B23): after the handshake the phone tells the watch its settings, as Gadgetbridge does (DEVICE_SETTINGS 5026):
 * whether the watch may upload new files by itself (then it asks the phone to sync, v1.61.0), whether the phone gives
 * weather, and no weather alerts. Cercis never sent them before.
 */
class GarminDeviceSettingsTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun session(autoUpload: Boolean = true, weather: Boolean = false) = GarminBleSession(
        watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
        now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
    ).also {
        it.autoUpload = autoUpload
        if (weather) it.weather = PhoneWeather { _, _ -> error("not asked in this test") }
        watch.phone = it
    }

    private fun connect(autoUpload: Boolean = true, weather: Boolean = false): GarminBleSession = session(autoUpload, weather).also {
        it.start()
        it.awaitReady(5_000)
    }

    private fun settle() {
        watch.drain()
        Thread.sleep(100)
        watch.drain()
    }

    private fun settingsSent() = watch.fromPhone.filter { it.type == GfdiType.DEVICE_SETTINGS }

    @Test
    fun `the message is three settings, each with its index, a length of one and the value`() {
        // AUTO_UPLOAD_ENABLED is setting 6, WEATHER_CONDITIONS_ENABLED 7 and WEATHER_ALERTS_ENABLED 8, as in Gadgetbridge
        assertContentEquals(byteArrayOf(3, 6, 1, 1, 7, 1, 1, 8, 1, 0), GfdiOut.deviceSettings(autoUpload = true, weather = true).payload)
        assertContentEquals(byteArrayOf(3, 6, 1, 0, 7, 1, 0, 8, 1, 0), GfdiOut.deviceSettings(autoUpload = false, weather = false).payload)
        assertEquals(GfdiType.DEVICE_SETTINGS, GfdiOut.deviceSettings(true, false).type)
        assertEquals(5026, GfdiType.DEVICE_SETTINGS)
    }

    @Test
    fun `after the handshake the watch hears the settings once, after the messages it knew already`() {
        val session = connect(autoUpload = true, weather = true)
        settle()
        val sent = settingsSent()
        assertEquals(1, sent.size)
        assertContentEquals(byteArrayOf(3, 6, 1, 1, 7, 1, 1, 8, 1, 0), sent.single().payload)
        val types = watch.fromPhone.map { it.type }
        assertTrue(types.indexOf(GfdiType.DEVICE_SETTINGS) > types.indexOf(GfdiType.SYSTEM_EVENT), "after SYNC_READY: $types")
        assertTrue(log.contains("settings: told the watch (auto upload on, weather on)"), log.joinToString("\n"))
        session.close()
    }

    @Test
    fun `without weather on the phone and with the switch off the watch hears both`() {
        val session = connect(autoUpload = false, weather = false)
        settle()
        assertContentEquals(byteArrayOf(3, 6, 1, 0, 7, 1, 0, 8, 1, 0), settingsSent().single().payload)
        assertTrue(log.contains("settings: told the watch (auto upload off, weather off)"))
        session.close()
    }

    @Test
    fun `the watch's answer is in the log, a yes and a no`() {
        val session = connect()
        watch.say(GfdiMessage.response(GfdiType.DEVICE_SETTINGS))
        watch.say(GfdiMessage.response(GfdiType.DEVICE_SETTINGS, status = GfdiStatus.UNSUPPORTED))
        settle()
        assertTrue(log.contains("settings: the watch took them"), log.joinToString("\n"))
        assertTrue(log.contains("settings: the watch said UNSUPPORTED"), log.joinToString("\n"))
        assertFalse(log.any { it.startsWith("watch answered") && it.endsWith("to message 5026") }, "no generic line on top")
        session.close()
    }

    @Test
    fun `switching it on an open connection tells the watch again, and before or after the connection nothing goes out`() {
        val waiting = session()
        assertFalse(waiting.changeAutoUpload(false), "not started")
        assertFalse(waiting.autoUpload, "but it is kept for the handshake")

        val session = connect()
        settle()
        assertTrue(session.changeAutoUpload(false))
        settle()
        assertEquals(2, settingsSent().size)
        assertEquals(0, settingsSent().last().payload[3].toInt(), "auto upload off")
        session.close()
        assertFalse(session.changeAutoUpload(true), "closed")
        assertEquals(2, settingsSent().size)
    }

    @Test
    fun `the watch check counts telling as asked, a yes as works and a no as refused`() {
        assertEquals(WatchFeature.SETTINGS to FeatureState.ASKED, WatchFeatureCheck.classify("settings: told the watch (auto upload on, weather off)"))
        assertEquals(WatchFeature.SETTINGS to FeatureState.WORKS, WatchFeatureCheck.classify("sync: settings: the watch took them"))
        assertEquals(WatchFeature.SETTINGS to FeatureState.REFUSED, WatchFeatureCheck.classify("settings: the watch said NAK"))
        assertNull(WatchFeatureCheck.classify("settings: the connection to the watch could not tell it"))
        assertEquals("phone_settings", WatchFeature.SETTINGS.key)
        assertTrue(WatchFeature.SETTINGS.ordinal > WatchFeature.TIME.ordinal, "added after the older ones")
    }
}
