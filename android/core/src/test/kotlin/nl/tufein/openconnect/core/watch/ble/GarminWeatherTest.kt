// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import nl.tufein.openconnect.core.weather.Sky
import nl.tufein.openconnect.core.weather.Weather
import nl.tufein.openconnect.core.weather.WeatherFailure
import nl.tufein.openconnect.core.weather.WeatherFixtures
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.core.weather.WeatherResult
import nl.tufein.openconnect.core.weather.WeatherService
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.51.0: a watch that asks for weather with GFDI 5014 gets FIT records: one definition message, then the data in pieces
 * the watch's packet size allows, each after the watch confirmed the last. The records are read back here by a small
 * reader written from the FIT format, not from the writer; the fields are those of the profile's `weather_conditions`
 * message (128). A real watch has not confirmed any of it yet.
 */
class GarminWeatherTest {
    private val scheduler = ExecutorScheduler()
    private var watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    // ------------------------------------------------------------------------------ a FIT reader for the tests

    private class Field(val number: Int, val size: Int, val base: Int)
    private class Definition(val local: Int, val global: Int, val fields: List<Field>) {
        val recordSize get() = 1 + fields.sumOf { it.size }
    }

    private fun readDefinitions(bytes: ByteArray): List<Definition> {
        val out = ArrayList<Definition>()
        var i = 0
        while (i < bytes.size) {
            val header = bytes[i].toInt() and 0xFF
            assertEquals(0x40, header and 0xF0, "a definition record")
            assertEquals(0, bytes[i + 1].toInt(), "reserved")
            assertEquals(0, bytes[i + 2].toInt(), "little endian")
            val global = (bytes[i + 3].toInt() and 0xFF) or ((bytes[i + 4].toInt() and 0xFF) shl 8)
            val count = bytes[i + 5].toInt() and 0xFF
            val fields = (0 until count).map { n ->
                val at = i + 6 + n * 3
                Field(bytes[at].toInt() and 0xFF, bytes[at + 1].toInt() and 0xFF, bytes[at + 2].toInt() and 0xFF)
            }
            out += Definition(header and 0x0F, global, fields)
            i += 6 + count * 3
        }
        return out
    }

    /** One record as field number to raw value (null for the "no value" bytes). */
    private fun readRecords(data: List<ByteArray>, defs: List<Definition>): List<Pair<Int, Map<Int, Long?>>> {
        val out = ArrayList<Pair<Int, Map<Int, Long?>>>()
        for (message in data) {
            var i = 0
            while (i < message.size) {
                val local = message[i].toInt() and 0x0F
                val def = defs.first { it.local == local }
                val buf = ByteBuffer.wrap(message, i + 1, def.recordSize - 1).order(ByteOrder.LITTLE_ENDIAN)
                val values = LinkedHashMap<Int, Long?>()
                for (f in def.fields) {
                    val raw: Long = when (f.size) {
                        1 -> buf.get().toLong() and 0xFF
                        2 -> buf.getShort().toLong() and 0xFFFF
                        else -> buf.getInt().toLong() and 0xFFFFFFFFL
                    }
                    // the base type says what "no value" is, and whether the number is signed
                    val invalid = when (f.base) { 0x01 -> 0x7FL; 0x85 -> 0x7FFFFFFFL; else -> (1L shl (8 * f.size)) - 1 }
                    values[f.number] = when {
                        raw == invalid -> null
                        f.base == 0x01 -> raw.toByte().toLong()
                        f.base == 0x85 -> raw.toInt().toLong()
                        else -> raw
                    }
                }
                out += local to values
                i += def.recordSize
            }
        }
        return out
    }

    // ------------------------------------------------------------------------------ the encoding on its own

    @Test
    fun `a request names a format, a place and a number of hours`() {
        val request = GarminWeather.parseRequest(
            GfdiMessage.build(GfdiType.WEATHER_REQUEST) { byte(1); int(WeatherService.semicirclesFromDegrees(52.37)); int(WeatherService.semicirclesFromDegrees(4.89)); byte(12) },
        )
        assertNotNull(request)
        assertEquals(1, request.format)
        assertEquals(12, request.hours)
        assertEquals(52.37, request.latitude!!, 1e-6)
        assertEquals(4.89, request.longitude!!, 1e-6)
        assertTrue(request.hasPlace)

        val nowhere = GarminWeather.parseRequest(GfdiMessage.build(GfdiType.WEATHER_REQUEST) { byte(1); int(Int.MAX_VALUE); int(Int.MAX_VALUE); byte(12) })
        assertNotNull(nowhere)
        assertNull(nowhere.latitude)
        assertTrue(!nowhere.hasPlace, "0x7FFFFFFF is the no-position value")

        assertNull(GarminWeather.parseRequest(GfdiMessage.build(GfdiType.WEATHER_REQUEST) { byte(1) }), "too short to be a request")
    }

    @Test
    fun `the definitions say the three field sets of weather_conditions byte for byte`() {
        val push = GarminWeather.encode(WeatherFixtures.weather())
        assertEquals(GfdiType.FIT_DEFINITION, push.definition.type)
        val defs = readDefinitions(push.definition.payload)
        assertEquals(listOf(0, 1, 2), defs.map { it.local })
        assertTrue(defs.all { it.global == 128 }, "weather_conditions")

        // field number, size, base type: timestamp u32 (253), report enum (0), temperature s8 (1), condition enum (2) ...
        assertEquals(
            listOf(
                Triple(253, 4, 0x86), Triple(0, 1, 0x00), Triple(1, 1, 0x01), Triple(2, 1, 0x00), Triple(3, 2, 0x84),
                Triple(4, 2, 0x84), Triple(5, 1, 0x02), Triple(6, 1, 0x01), Triple(7, 1, 0x02), Triple(9, 4, 0x86),
                Triple(10, 4, 0x85), Triple(11, 4, 0x85), Triple(13, 1, 0x01), Triple(14, 1, 0x01), Triple(15, 1, 0x01),
                Triple(17, 1, 0x00),
            ),
            defs[0].fields.map { Triple(it.number, it.size, it.base) },
        )
        assertEquals(
            listOf(253, 0, 1, 2, 3, 4, 5, 6, 7, 15, 16, 17, 18),
            defs[1].fields.map { it.number },
            "hourly: no place, no high or low, but uv, pressure and dew point",
        )
        assertEquals(
            listOf(253, 0, 2, 5, 12, 13, 14, 7, 4, 3, 16, 17, 18),
            defs[2].fields.map { it.number },
            "daily: the day of the week and the day's extremes",
        )
        assertEquals(0x88, defs[1].fields.single { it.number == 16 }.base, "uv index is a float")
        assertEquals(0x86, defs[1].fields.single { it.number == 18 }.base, "pressure is in pascal, u32")
    }

    @Test
    fun `the records carry the weather in the units of the profile`() {
        val weather = WeatherFixtures.weather()
        val push = GarminWeather.encode(weather)
        val defs = readDefinitions(push.definition.payload)
        val records = readRecords(push.data.map { it.payload }, defs)

        assertEquals(1, push.current)
        assertEquals(3, push.hourly)
        assertEquals(2, push.daily)
        assertEquals(listOf(0, 1, 1, 1, 2, 2), records.map { it.first }, "current, hours, days, in that order")

        val fitSeconds = weather.now.atSec - 631065600L
        val now = records[0].second
        assertEquals(fitSeconds, now[253], "timestamp counts from 1989-12-31")
        assertEquals(0L, now[0], "current")
        assertEquals(8L, now[1], "8.1 degrees, whole")
        assertEquals(Sky.OVERCAST.fit.toLong(), now[2])
        assertEquals(240L, now[3])
        assertEquals(4500L, now[4], "metres per second times 1000")
        assertEquals(20L, now[5])
        assertEquals(5L, now[6], "feels like 5.2")
        assertEquals(81L, now[7])
        assertEquals(fitSeconds, now[9])
        assertEquals(WeatherService.semicirclesFromDegrees(52.37).toLong(), now[10])
        assertEquals(WeatherService.semicirclesFromDegrees(4.9).toLong(), now[11])
        assertEquals(9L, now[13], "today's high")
        assertEquals(5L, now[14], "today's low")
        assertEquals(5L, now[15], "dew point 4.9")
        assertNull(now[17], "no air quality: the field is there with no value")

        val firstHour = records[1].second
        assertEquals(1L, firstHour[0], "hourly forecast")
        assertEquals(weather.hours[0].atSec - 631065600L, firstHour[253])
        assertEquals(Sky.OVERCAST.fit.toLong(), firstHour[2])
        assertEquals(101120L, firstHour[18], "1011.2 hPa as pascal")
        assertEquals(0L, firstHour[16], "uv 0.0 as a float is zero bits")
        assertNull(records[3].second[16], "an hour without uv has no value")
        assertEquals(Sky.LIGHT_RAIN.fit.toLong(), records[2].second[2])

        val sunday = records[4].second
        assertEquals(2L, sunday[0], "daily forecast")
        assertEquals(0L, sunday[12], "FIT counts Sunday as 0")
        assertEquals(1L, records[5].second[12], "and Monday as 1")
        assertEquals(fitSeconds, sunday[253], "every daily record carries the time of the report")
        assertEquals(40L, sunday[5])
        assertEquals(8L, records[5].second[13], "Monday's high 7.5 rounds up")
        assertEquals(3L, records[5].second[14])
    }

    @Test
    fun `at most twelve hours and five days go to the watch`() {
        val base = WeatherFixtures.weather()
        val many = base.copy(hours = List(30) { base.hours[0].copy(atSec = base.hours[0].atSec + it * 3600L) }, days = List(7) { base.days[0] })
        val push = GarminWeather.encode(many)
        assertEquals(12, push.hourly)
        assertEquals(5, push.daily)
    }

    @Test
    fun `temperatures below zero and out of range stay in a signed byte`() {
        val base = WeatherFixtures.weather()
        val cold = base.copy(now = base.now.copy(tempC = -12.4, feelsC = -300.0, windMs = 99.0))
        val push = GarminWeather.encode(cold)
        val records = readRecords(push.data.map { it.payload }, readDefinitions(push.definition.payload))
        assertEquals(-12L, records[0].second[1])
        assertEquals(-127L, records[0].second[6], "clamped, and never the no-value byte 0x7F")
        assertEquals(65_530L, records[0].second[4], "a wind of 99 m/s is cut short of the no-value number")
    }

    @Test
    fun `the data goes in messages that fit the packet and hold whole records`() {
        val weather = WeatherFixtures.weather()
        val one = GarminWeather.encode(weather, maxMessageBytes = 4096)
        assertEquals(1, one.data.size)
        val small = GarminWeather.encode(weather, maxMessageBytes = 100)
        assertTrue(small.data.size > 1)
        assertTrue(small.data.all { it.encode().size <= 100 }, "no message is longer than the watch's packet")
        val whole = one.data.single().payload
        assertContentEquals(whole, small.data.map { it.payload }.reduce { a, b -> a + b }, "the same records, cut between records")
    }

    // ------------------------------------------------------------------------------ with a pretend watch

    private fun connect(source: PhoneWeather?, maxPacket: Int = 4096, onSent: (Weather) -> Unit = {}): GarminBleSession {
        watch = FakeGarminWatch(files = emptyMap(), maxPacketSize = maxPacket)
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-29T15:30:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.weather = source
        session.onWeatherSent = onSent
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        settle()
        return session
    }

    private fun settle() {
        watch.drain()
        Thread.sleep(150)
        watch.drain()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what" }
            Thread.sleep(20)
        }
    }

    private fun ask(latitude: Double?, longitude: Double?) = watch.say(
        GfdiMessage.build(GfdiType.WEATHER_REQUEST) {
            byte(1)
            int(latitude?.let { WeatherService.semicirclesFromDegrees(it) } ?: Int.MAX_VALUE)
            int(longitude?.let { WeatherService.semicirclesFromDegrees(it) } ?: Int.MAX_VALUE)
            byte(12)
        },
    )

    private fun answersTo(type: Int) = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == type }

    @Test
    fun `without a weather source the watch hears only an ACK, as before`() {
        val session = connect(null)
        ask(52.37, 4.89)
        settle()
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.WEATHER_REQUEST).single().payload[2].toInt())
        assertTrue(watch.fitDefinitions.isEmpty() && watch.fitData.isEmpty(), "nothing goes to the watch")
        assertTrue(log.none { it.startsWith("weather:") })
        session.close()
    }

    @Test
    fun `a request with a place gets an ACK, then the definition, then the data after each confirmation`() {
        val asked = CopyOnWriteArrayList<Pair<Double, Double>>()
        val sent = CopyOnWriteArrayList<Weather>()
        val session = connect(
            { lat, lon -> asked += lat to lon; WeatherResult.Got(WeatherFixtures.weather(), fromCache = false) },
            maxPacket = 120,
            onSent = { sent += it },
        )
        ask(52.37, 4.89)
        waitUntil("the weather to arrive") { sent.isNotEmpty() }

        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.WEATHER_REQUEST).single().payload[2].toInt(), "acknowledged first")
        assertEquals(1, asked.size)
        assertEquals(52.37, asked[0].first, 1e-6)
        assertEquals(4.89, asked[0].second, 1e-6)

        assertEquals(1, watch.fitDefinitions.size)
        assertTrue(watch.fitData.size > 1, "a packet of 120 bytes holds a few records, not all six")
        // the order on the wire: definition first, then the data messages in order
        val types = watch.fromPhone.map { it.type }.filter { it == GfdiType.FIT_DEFINITION || it == GfdiType.FIT_DATA }
        assertEquals(GfdiType.FIT_DEFINITION, types.first())
        assertTrue(types.drop(1).all { it == GfdiType.FIT_DATA })
        val records = readRecords(watch.fitData.toList(), readDefinitions(watch.fitDefinitions.single()))
        assertEquals(6, records.size, "1 current, 3 hours, 2 days")
        assertTrue(log.any { it.startsWith("weather: sending 1 current, 3 hourly and 2 daily") })
        assertTrue(log.any { it == "weather: the watch has the weather" })
        // the log never says where the person is
        assertTrue(log.none { "52.3" in it || "4.89" in it })
        session.close()
    }

    @Test
    fun `a request without a place is not looked up`() {
        val calls = AtomicInteger()
        val session = connect({ _, _ -> calls.incrementAndGet(); WeatherResult.Failed(WeatherFailure.NO_NETWORK) })
        ask(null, null)
        settle()
        assertEquals(0, calls.get())
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.WEATHER_REQUEST).single().payload[2].toInt(), "still acknowledged")
        assertTrue(log.any { it == "weather: the watch named no place, so there is nothing to look up" })
        assertTrue(watch.fitDefinitions.isEmpty())
        session.close()
    }

    @Test
    fun `when no weather can be had the watch gets nothing and the log says why`() {
        val session = connect({ _, _ -> WeatherResult.Failed(WeatherFailure.NO_NETWORK) })
        ask(52.37, 4.89)
        waitUntil("the lookup") { log.any { it.startsWith("weather: none to send") } }
        assertTrue(log.any { it == "weather: none to send (no_network)" })
        assertTrue(watch.fitDefinitions.isEmpty() && watch.fitData.isEmpty())
        session.close()
    }

    @Test
    fun `a source that blows up costs the watch nothing but the weather`() {
        val session = connect({ _, _ -> error("boom") })
        ask(52.37, 4.89)
        waitUntil("the failure to be logged") { log.any { it.startsWith("weather: IllegalStateException") } }
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.WEATHER_REQUEST).single().payload[2].toInt())
        ask(52.37, 4.89) // the link still works
        settle()
        assertEquals(2, answersTo(GfdiType.WEATHER_REQUEST).size)
        session.close()
    }

    // ------------------------------------------------------------------------------ v1.56.0 (B14): a place the person chose

    private val utrecht = WeatherPlace("Utrecht", "Nederland", 52.09, 5.12)

    @Test
    fun `a request without a place uses the place the person chose, and the log says so without saying where`() {
        val asked = CopyOnWriteArrayList<Pair<Double, Double>>()
        val sent = CopyOnWriteArrayList<Weather>()
        val session = connect({ lat, lon -> asked += lat to lon; WeatherResult.Got(WeatherFixtures.weather(), fromCache = false) }, onSent = { sent += it })
        session.weatherPlace = { utrecht }
        ask(null, null)
        waitUntil("the weather to arrive") { sent.isNotEmpty() }

        assertEquals(1, asked.size)
        assertEquals(52.09, asked[0].first, 1e-6)
        assertEquals(5.12, asked[0].second, 1e-6)
        assertEquals(1, watch.fitDefinitions.size, "the watch got its weather")
        assertTrue(log.any { it == "weather: the watch named no place; the place chosen in the app is used" })
        assertTrue(log.none { "52.09" in it || "5.12" in it || "Utrecht" in it }, "the log never says where the person is: $log")
        session.close()
    }

    @Test
    fun `the place the watch names wins over the one the person chose`() {
        val asked = CopyOnWriteArrayList<Pair<Double, Double>>()
        val sent = CopyOnWriteArrayList<Weather>()
        val session = connect({ lat, lon -> asked += lat to lon; WeatherResult.Got(WeatherFixtures.weather(), fromCache = false) }, onSent = { sent += it })
        session.weatherPlace = { utrecht }
        ask(52.37, 4.89)
        waitUntil("the weather to arrive") { sent.isNotEmpty() }

        assertEquals(1, asked.size)
        assertEquals(52.37, asked[0].first, 1e-6)
        assertTrue(log.none { "chosen in the app" in it }, "the chosen place is only a stand-in")
        session.close()
    }

    @Test
    fun `without a usable chosen place a request without a place is left alone, as in v1_55_0`() {
        val calls = AtomicInteger()
        val session = connect({ _, _ -> calls.incrementAndGet(); WeatherResult.Failed(WeatherFailure.NO_NETWORK) })
        // nothing chosen (the default), a place that is no place, and a source that fails
        for (choice in listOf<() -> WeatherPlace?>({ null }, { WeatherPlace("Null island", "", 0.0, 0.0) }, { error("settings are gone") })) {
            session.weatherPlace = choice
            ask(null, null)
            settle()
        }
        assertEquals(0, calls.get(), "nothing was looked up")
        assertEquals(3, answersTo(GfdiType.WEATHER_REQUEST).size, "each request was still acknowledged")
        assertEquals(3, log.count { it == "weather: the watch named no place, so there is nothing to look up" })
        assertTrue(watch.fitDefinitions.isEmpty())
        session.close()
    }
}
