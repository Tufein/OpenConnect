// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.33.0 (B5): the watch's *Find my phone* (GFDI 5039) and its cancel (5040) reach the app, after the watch got the
 * answer it always got. Before v1.33.0 both were only acknowledged.
 */
class FindMyPhoneSessionTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun connect(): GarminBleSession {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-28T09:00:00Z") }, zone = { ZoneId.of("Europe/Brussels") }, log = { log += it },
        )
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        return session
    }

    private fun answersTo(type: Int) = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == type }

    @Test
    fun `find my phone and its cancel reach the app after the acknowledgement`() {
        val session = connect()
        val heard = CopyOnWriteArrayList<Boolean>()
        session.onFindPhone = { start -> heard += start }

        watch.say(GfdiMessage.build(GfdiType.FIND_MY_PHONE_REQUEST) { byte(30) })
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(listOf(true), heard)
        val ack = answersTo(GfdiType.FIND_MY_PHONE_REQUEST).single()
        assertEquals(GfdiStatus.ACK, ack.payload[2].toInt(), "the watch still gets its plain ACK")

        watch.say(GfdiMessage.build(GfdiType.FIND_MY_PHONE_CANCEL) {})
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(listOf(true, false), heard)
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.FIND_MY_PHONE_CANCEL).single().payload[2].toInt())
        assertTrue(log.any { "looking for the phone" in it }, "the log on the card says it happened")
        session.close()
    }

    @Test
    fun `a listener that throws never costs the watch its answer or the link`() {
        val session = connect()
        session.onFindPhone = { error("the app had a bad moment") }
        watch.say(GfdiMessage.build(GfdiType.FIND_MY_PHONE_REQUEST) {})
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(1, answersTo(GfdiType.FIND_MY_PHONE_REQUEST).size)
        assertEquals(80, session.awaitBattery(2_000), "the session still answers afterwards")
        session.close()
    }
}
