// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.tufein.openconnect.core.weather.Sky
import nl.tufein.openconnect.core.weather.Weather
import nl.tufein.openconnect.core.weather.WeatherFailure
import nl.tufein.openconnect.core.weather.WeatherFixtures
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.core.weather.WeatherResult
import nl.tufein.openconnect.core.weather.WeatherService
import nl.tufein.openconnect.core.weather.WeatherWords
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * v1.51.0: a newer Garmin watch asks for its weather with a web address on Garmin's weather server, inside a protobuf
 * question, and the phone answers with the JSON that server would give. The questions are built here by hand, from the
 * field numbers of Garmin's `gdi_connect_iq_http.proto`; a real fenix 8 has not been seen asking yet.
 */
class GarminWeatherHttpTest {
    private val scheduler = ExecutorScheduler()
    private var watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()
    private val weather: Weather = WeatherFixtures.weather()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    // ------------------------------------------------------------------------------ questions, built by hand

    private fun rawQuestion(url: String, headers: Map<String, String> = emptyMap(), byTransfer: Boolean = false, method: Int = 1): ByteArray {
        var raw = ProtoWriter.string(1, url) + ProtoWriter.number(2, 65_536) + ProtoWriter.number(3, method.toLong())
        for ((k, v) in headers) raw += ProtoWriter.bytes(5, ProtoWriter.string(1, k) + ProtoWriter.string(2, v))
        if (byTransfer) raw += ProtoWriter.number(6, 1)
        return ProtoWriter.bytes(2, ProtoWriter.bytes(5, raw))
    }

    private fun webQuestion(url: String, max: Int = 100_000, includeHeaders: Boolean = false): ByteArray =
        ProtoWriter.bytes(
            2,
            ProtoWriter.bytes(
                1,
                ProtoWriter.string(1, url) + ProtoWriter.number(2, 1) + ProtoWriter.number(5, max.toLong()) +
                    ProtoWriter.number(6, if (includeHeaders) 1 else 0) + ProtoWriter.number(8, 0),
            ),
        )

    private val v2Current = "https://api.gcs.garmin.com/weather/v2/current?lat=52.37&lon=4.9"

    // ------------------------------------------------------------------------------ the pure parts

    @Test
    fun `a raw resource request is read with its address, method, headers and the transfer flag`() {
        val ask = GarminWeatherHttp.parse(rawQuestion(v2Current, mapOf("Accept-Encoding" to "gzip"), byTransfer = true))
        assertTrue(ask is GarminWeatherHttp.RawAsk)
        assertEquals(v2Current, ask.url)
        assertEquals("GET", ask.method)
        assertEquals("gzip", ask.headers["accept-encoding"], "header names are lower-cased")
        assertTrue(ask.useDataXfer)
    }

    @Test
    fun `a Connect IQ web request is read with its limits`() {
        val ask = GarminWeatherHttp.parse(webQuestion(v2Current, max = 2048, includeHeaders = true))
        assertTrue(ask is GarminWeatherHttp.WebAsk)
        assertEquals(2048, ask.maxResponseLength)
        assertTrue(ask.includeHeaders)
        assertTrue(ask.json)
    }

    @Test
    fun `other protobuf questions are not web questions`() {
        assertNull(GarminWeatherHttp.parse(byteArrayOf(0x0a, 2, 0x0a, 0)), "the calendar")
        assertNull(GarminWeatherHttp.parse(ByteArray(0)))
        assertNull(GarminWeatherHttp.parse(byteArrayOf(0x12, 0)), "a web service with no question in it")
    }

    @Test
    fun `the log may name the host and the path but never the place`() {
        assertEquals("api.gcs.garmin.com/weather/v2/current", GarminWeatherHttp.describe(v2Current))
        assertEquals("an address that is not readable", GarminWeatherHttp.describe("not an address"))
    }

    @Test
    fun `only Garmin's weather addresses are weather questions`() {
        fun weatherAsk(url: String, method: Int = 1): GarminWeatherHttp.WeatherAsk? =
            GarminWeatherHttp.weatherAsk(GarminWeatherHttp.parse(rawQuestion(url, method = method))!!)

        val v2 = weatherAsk(v2Current)
        assertNotNull(v2)
        assertEquals("/weather/v2/current", v2.path)
        assertEquals(52.37, v2.latitude!!, 1e-9)
        assertEquals(4.9, v2.longitude!!, 1e-9)
        assertTrue(v2.hasPlace)

        assertNotNull(weatherAsk("https://api.gcs.garmin.cn/weather/v1/forecast/day?lat=1.5&lon=2.5"))
        assertNotNull(weatherAsk("https://cache.dciwx.com/weather/pointWinds?lat=52&lon=5"))
        assertNull(weatherAsk("https://example.org/weather/v2/current?lat=52&lon=5"), "another host")
        assertNull(weatherAsk("https://api.gcs.garmin.com/other/v2/current?lat=52&lon=5"), "another path")
        assertNull(weatherAsk(v2Current, method = 3), "a POST")
        assertNull(weatherAsk("https://api.gcs.garmin.com.example.org/weather/v2/current"), "a host that only starts like Garmin's")

        val semicircles = weatherAsk(
            "https://api.gcs.garmin.com/weather/v2/current?lat=${WeatherService.semicirclesFromDegrees(52.37)}&lon=${WeatherService.semicirclesFromDegrees(4.9)}",
        )
        assertNotNull(semicircles)
        assertEquals(52.37, semicircles.latitude!!, 1e-6, "a number far beyond 180 is in semicircles")
        assertEquals(4.9, semicircles.longitude!!, 1e-6)

        val nowhere = weatherAsk("https://api.gcs.garmin.com/weather/v2/current")
        assertNotNull(nowhere)
        assertTrue(!nowhere.hasPlace)
        assertTrue(!weatherAsk("https://api.gcs.garmin.com/weather/v2/current?lat=0&lon=0")!!.hasPlace, "0,0 is no place")
    }

    private fun body(url: String, words: WeatherWords = WeatherWords.ENGLISH): JsonElement {
        val ask = GarminWeatherHttp.weatherAsk(GarminWeatherHttp.parse(rawQuestion(url))!!)!!
        return Json.parseToJsonElement(String(GarminWeatherHttp.body(ask, weather, words)!!, Charsets.UTF_8))
    }

    @Test
    fun `the current weather is the JSON Garmin's server gives, in the units asked for`() {
        val json = body(v2Current).jsonObject
        assertEquals(weather.now.atSec, json.getValue("epochSeconds").jsonPrimitive.content.toLong())
        val t = json.getValue("temperature").jsonObject
        assertEquals(8.1, t.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("CELSIUS", t.getValue("units").jsonPrimitive.content)
        assertEquals(WeatherWords.ENGLISH.of(Sky.OVERCAST), json.getValue("description").jsonPrimitive.content)
        assertEquals(Sky.OVERCAST.icon, json.getValue("icon").jsonPrimitive.int)
        assertEquals(5.2, json.getValue("feelsLikeTemperature").jsonObject.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals(81, json.getValue("relativeHumidity").jsonPrimitive.int)
        val wind = json.getValue("wind").jsonObject
        assertEquals(4.5, wind.getValue("speed").jsonObject.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("METERS_PER_SECOND", wind.getValue("speed").jsonObject.getValue("units").jsonPrimitive.content)
        assertEquals(240, wind.getValue("direction").jsonPrimitive.int)
        assertEquals("SW", wind.getValue("directionString").jsonPrimitive.content)
        val pressure = json.getValue("pressure").jsonObject
        assertEquals("INCHES_OF_MERCURY", pressure.getValue("units").jsonPrimitive.content)
        assertEquals(29.86, pressure.getValue("value").jsonPrimitive.content.toDouble(), 1e-9, "1011.2 hPa in inches of mercury")

        val fahrenheit = body("$v2Current&tempUnit=FAHRENHEIT").jsonObject.getValue("temperature").jsonObject
        assertEquals(46.6, fahrenheit.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("FAHRENHEIT", fahrenheit.getValue("units").jsonPrimitive.content)
    }

    @Test
    fun `the words of the sky follow the language asked for`() {
        val dutch = body(v2Current, WeatherWords.DUTCH).jsonObject.getValue("description").jsonPrimitive.content
        assertEquals(WeatherWords.DUTCH.of(Sky.OVERCAST), dutch)
        assertTrue(dutch != WeatherWords.ENGLISH.of(Sky.OVERCAST))
    }

    @Test
    fun `the day forecast counts the week the way its version does`() {
        val v2 = body("https://api.gcs.garmin.com/weather/v2/forecast/day?lat=52.37&lon=4.9&duration=5").jsonArray
        val v1 = body("https://api.gcs.garmin.com/weather/v1/forecast/day?lat=52.37&lon=4.9&duration=5").jsonArray
        assertEquals(2, v2.size, "the fixture has two days")
        assertEquals(7, v2[0].jsonObject.getValue("dayOfWeek").jsonPrimitive.int, "v2: Monday is 1, so Sunday is 7")
        assertEquals(1, v2[1].jsonObject.getValue("dayOfWeek").jsonPrimitive.int)
        assertEquals(1, v1[0].jsonObject.getValue("dayOfWeek").jsonPrimitive.int, "v1: Sunday is 1")
        assertEquals(2, v1[1].jsonObject.getValue("dayOfWeek").jsonPrimitive.int)
        assertEquals(9.0, v2[0].jsonObject.getValue("high").jsonObject.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals(40, v2[0].jsonObject.getValue("precipProb").jsonPrimitive.int)
        assertEquals(weather.days[0].sunriseSec, v2[0].jsonObject.getValue("epochSunrise").jsonPrimitive.content.toLong())

        val one = body("https://api.gcs.garmin.com/weather/v2/forecast/day?lat=52.37&lon=4.9&duration=1").jsonArray
        assertEquals(1, one.size, "duration limits the days")
    }

    @Test
    fun `the hour forecast leaves out what it does not know`() {
        val hours = body("https://api.gcs.garmin.com/weather/v2/forecast/hour?lat=52.37&lon=4.9&duration=13").jsonArray
        assertEquals(3, hours.size)
        assertEquals(weather.hours[0].atSec, hours[0].jsonObject.getValue("epochSeconds").jsonPrimitive.content.toLong())
        assertTrue("uvIndex" in hours[0].jsonObject)
        assertTrue("uvIndex" !in hours[2].jsonObject, "the last hour has no uv index, so the field is absent, not null")
        assertEquals(20, hours[0].jsonObject.getValue("precipProb").jsonPrimitive.int)
    }

    @Test
    fun `point winds come in knots and an unknown address gets no body`() {
        val winds = body("https://api.gcs.garmin.com/weather/pointWinds?lat=52.37&lon=4.9&rspFmt=json").jsonObject.getValue("CcPointWinds").jsonObject
        assertEquals(52.37, winds.getValue("lat").jsonPrimitive.content.toDouble(), 1e-9)
        val w = winds.getValue("W").jsonArray
        assertEquals(3, w.size)
        assertEquals(0, w[0].jsonObject.getValue("t").jsonPrimitive.int)
        assertEquals(8.7, w[0].jsonObject.getValue("s").jsonPrimitive.content.toDouble(), 1e-9, "4.5 m/s is 8.7 knots")

        fun bodyFor(url: String) = GarminWeatherHttp.body(GarminWeatherHttp.weatherAsk(GarminWeatherHttp.parse(rawQuestion(url))!!)!!, weather)
        assertNull(bodyFor("https://api.gcs.garmin.com/weather/v2/unknown?lat=52&lon=5"))
        assertNull(bodyFor("https://api.gcs.garmin.com/weather/pointWinds?lat=52&lon=5&rspFmt=xml"))
    }

    private fun smartField(bytes: ByteArray, vararg path: Int): ProtoReader.Field {
        var current = bytes
        var field: ProtoReader.Field? = null
        for (n in path) {
            field = ProtoReader.find(current, n) ?: fail("no field $n on the way $path in ${bytes.size} bytes")
            current = field.data ?: ByteArray(0)
        }
        return field!!
    }

    private fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(bytes.inputStream()).use { it.readBytes() }

    @Test
    fun `a raw answer is inline JSON, gzipped when the watch takes that`() {
        val ask = GarminWeatherHttp.parse(rawQuestion(v2Current)) as GarminWeatherHttp.RawAsk
        val text = "{\"a\":1}".toByteArray()
        val plain = GarminWeatherHttp.rawAnswer(ask, text)
        assertEquals(100L, smartField(plain, 2, 6, 1).value)
        assertEquals(200L, smartField(plain, 2, 6, 2).value)
        assertContentEquals(text, smartField(plain, 2, 6, 3).data)

        val gz = GarminWeatherHttp.rawAnswer(GarminWeatherHttp.parse(rawQuestion(v2Current, mapOf("Accept-Encoding" to "gzip"))) as GarminWeatherHttp.RawAsk, text)
        assertContentEquals(text, gunzip(smartField(gz, 2, 6, 3).data!!))
        val headers = ProtoReader(ProtoReader.find(ProtoReader.find(gz, 2)!!.data!!, 6)!!.data!!).all().filter { it.number == 5 }
        val names = headers.map { ProtoReader.find(it.data!!, 1)!!.text() }
        assertTrue("Content-Encoding" in names && "Content-Type" in names)
    }

    @Test
    fun `a timed out answer says nothing else`() {
        val raw = GarminWeatherHttp.parse(rawQuestion(v2Current))!!
        assertEquals(200L, smartField(GarminWeatherHttp.timedOut(raw), 2, 6, 1).value)
        val web = GarminWeatherHttp.parse(webQuestion(v2Current))!!
        assertEquals(300L, smartField(GarminWeatherHttp.timedOut(web), 2, 2, 1).value)
    }

    @Test
    fun `a Connect IQ answer is binary JSON, or too large when the watch cannot take it`() {
        val ask = GarminWeatherHttp.parse(webQuestion(v2Current, includeHeaders = true)) as GarminWeatherHttp.WebAsk
        val json = "{\"a\":1,\"b\":[\"x\",true]}".toByteArray()
        val answer = GarminWeatherHttp.webAnswer(ask, json)
        assertEquals(100L, smartField(answer, 2, 2, 1).value)
        assertEquals(200L, smartField(answer, 2, 2, 2).value)
        assertTrue(same(Json.parseToJsonElement(String(json)), decode(smartField(answer, 2, 2, 3).data!!)))
        assertNotNull(ProtoReader.find(ProtoReader.find(answer, 2)!!.data!!.let { ProtoReader.find(it, 2)!!.data!! }, 4), "headers were asked for")

        val tight = GarminWeatherHttp.parse(webQuestion(v2Current, max = 5)) as GarminWeatherHttp.WebAsk
        assertEquals(402L, smartField(GarminWeatherHttp.webAnswer(tight, json), 2, 2, 1).value)
    }

    @Test
    fun `binary JSON is byte for byte what Garmin's format says`() {
        // {"a":1}: strings section "a", data section map(1) { string@0 => sint32 1 }
        val expected = byteArrayOf(
            0xAB.toByte(), 0xCD.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0, 0, 0, 4, 0, 2, 0x61, 0,
            0xDA.toByte(), 0x7A, 0xDA.toByte(), 0x7A, 0, 0, 0, 0x0F, 0x0B, 0, 0, 0, 1, 3, 0, 0, 0, 0, 1, 0, 0, 0, 1,
        )
        assertContentEquals(expected, GarminJson.encode(Json.parseToJsonElement("{\"a\":1}")))
    }

    @Test
    fun `the whole weather answer survives the binary JSON round trip`() {
        for (path in listOf("current", "forecast/day", "forecast/hour")) {
            val json = body("https://api.gcs.garmin.com/weather/v2/$path?lat=52.37&lon=4.9")
            assertTrue(same(json, decode(GarminJson.encode(json))), path)
        }
        val mixed = Json.parseToJsonElement("{\"n\":null,\"big\":12345678901,\"f\":2.5,\"d\":8.1,\"neg\":-3,\"s\":\"é\",\"e\":{},\"l\":[]}")
        assertTrue(same(mixed, decode(GarminJson.encode(mixed))))
    }

    @Test
    fun `a data transfer hands out the data in the pieces the watch names`() {
        val data = ByteArray(300) { it.toByte() }
        val first = GarminDataTransfer.answer(GarminDataTransfer.Download(7, 0, 100), data)
        assertEquals(1L, smartField(first, 7, 2, 1).value, "success")
        assertEquals(7L, smartField(first, 7, 2, 2).value)
        assertEquals(0L, smartField(first, 7, 2, 3).value)
        assertContentEquals(data.copyOfRange(0, 100), smartField(first, 7, 2, 4).data)
        val last = GarminDataTransfer.answer(GarminDataTransfer.Download(7, 250, 100), data)
        assertContentEquals(data.copyOfRange(250, 300), smartField(last, 7, 2, 4).data, "the last piece is shorter")
        assertEquals(2L, smartField(GarminDataTransfer.answer(GarminDataTransfer.Download(9, 0, 100), null), 7, 2, 1).value, "invalid id")
        assertEquals(3L, smartField(GarminDataTransfer.answer(GarminDataTransfer.Download(7, 300, 100), data), 7, 2, 1).value, "invalid offset")
    }

    @Test
    fun `a data download request is read`() {
        val smart = ProtoWriter.bytes(7, ProtoWriter.bytes(1, ProtoWriter.number(1, 5) + ProtoWriter.number(2, 120) + ProtoWriter.number(3, 90)))
        val ask = GarminDataTransfer.parse(smart)!!
        assertEquals(Triple(5, 120, 90), Triple(ask.id, ask.offset, ask.maxChunk))
        assertNull(GarminDataTransfer.parse(rawQuestion(v2Current)))
    }

    // ------------------------------------------------------------------------------ a reader for the binary JSON

    private fun decode(bytes: ByteArray): JsonElement {
        val buf = ByteBuffer.wrap(bytes)
        var strings = ByteArray(0)
        if (buf.getInt(0) == 0xABCDABCD.toInt()) {
            buf.getInt()
            strings = ByteArray(buf.getInt()).also { buf.get(it) }
        }
        check(buf.getInt() == 0xDA7ADA7A.toInt()) { "data section" }
        val length = buf.getInt()
        val data = ByteBuffer.wrap(bytes, buf.position(), length)

        fun stringAt(offset: Int): String {
            val size = ((strings[offset].toInt() and 0xFF) shl 8) or (strings[offset + 1].toInt() and 0xFF)
            return String(strings, offset + 2, size - 1, Charsets.UTF_8)
        }

        val pending = ArrayDeque<(JsonElement) -> Unit>()
        var root: JsonElement? = null
        pending.add { root = it }
        while (pending.isNotEmpty()) {
            val put = pending.removeFirst()
            when (val type = data.get().toInt()) {
                0 -> put(JsonNull)
                1 -> put(JsonPrimitive(data.getInt()))
                2 -> put(JsonPrimitive(data.getFloat().toDouble()))
                3 -> put(JsonPrimitive(stringAt(data.getInt())))
                9 -> put(JsonPrimitive(data.get().toInt() != 0))
                0x0E -> put(JsonPrimitive(data.getLong()))
                0x0F -> put(JsonPrimitive(data.getDouble()))
                5 -> {
                    val count = data.getInt()
                    val items = arrayOfNulls<JsonElement>(count)
                    repeat(count) { i -> pending.add { items[i] = it } }
                    // the members arrive later, so the array is made when they are all in: remember to build it then
                    laterArrays += { put(JsonArray(items.map { it ?: JsonNull })) }
                }
                0x0B -> {
                    val count = data.getInt()
                    val members = LinkedHashMap<String, JsonElement>()
                    repeat(count) {
                        var key = ""
                        pending.add { key = it.jsonPrimitive.content }
                        pending.add { members[key] = it }
                    }
                    laterArrays += { put(JsonObject(members)) }
                }
                else -> fail("unknown type $type")
            }
        }
        // containers are handed on once everything is read; the innermost were queued last, so build from the end
        for (build in laterArrays.reversed()) build()
        laterArrays.clear()
        return root!!
    }

    private val laterArrays = ArrayList<() -> Unit>()

    /** Same structure and same values; numbers are compared as numbers. */
    private fun same(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { same(a.getValue(it), b.getValue(it)) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        a is JsonNull || b is JsonNull -> a is JsonNull && b is JsonNull
        a is JsonPrimitive && b is JsonPrimitive ->
            if (a.isString || b.isString) a.isString == b.isString && a.content == b.content
            else if (a.content == "true" || a.content == "false") a.content == b.content
            else a.doubleOrNull != null && a.doubleOrNull == b.doubleOrNull
        else -> false
    }

    // ------------------------------------------------------------------------------ with a pretend watch

    private fun connect(source: PhoneWeather?, maxPacket: Int = 4096, words: WeatherWords = WeatherWords.ENGLISH, onSent: (Weather) -> Unit = {}): GarminBleSession {
        watch = FakeGarminWatch(files = emptyMap(), maxPacketSize = maxPacket)
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-29T15:30:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.weather = source
        session.weatherWords = words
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
            check(System.currentTimeMillis() < until) { "gave up waiting for $what; log: $log" }
            Thread.sleep(20)
        }
    }

    private fun question(requestId: Int, smart: ByteArray) = watch.say(
        GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(requestId); int(0); int(smart.size); int(smart.size); bytes(smart) },
    )

    private fun answerTo(requestId: Int): ByteArray {
        waitUntil("the answer to $requestId") { watch.protobufAnswers.containsKey(requestId) }
        return watch.protobufAnswers.getValue(requestId)
    }

    private fun got() = WeatherResult.Got(weather, fromCache = false)

    @Test
    fun `a raw question gets the weather JSON in pieces that fit the watch's packet`() {
        val asked = CopyOnWriteArrayList<Pair<Double, Double>>()
        val sent = CopyOnWriteArrayList<Weather>()
        val session = connect({ lat, lon -> asked += lat to lon; got() }, maxPacket = 200, onSent = { sent += it })
        question(31, rawQuestion(v2Current))
        val answer = answerTo(31)

        assertEquals(1, watch.fromPhone.count { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_REQUEST }, "acknowledged once")
        assertEquals(listOf(52.37 to 4.9), asked.toList())
        assertTrue(watch.answerPieces.size > 1, "a few hundred bytes do not fit 180")
        assertEquals(0, watch.answerPieces.first()[0])
        assertTrue(watch.answerPieces.all { it[2] <= 180 }, "the packet limit minus the header: ${watch.answerPieces.map { it.toList() }}")
        assertEquals(watch.answerPieces.last()[1], answer.size, "the whole length is in every piece")

        assertEquals(100L, smartField(answer, 2, 6, 1).value)
        assertEquals(200L, smartField(answer, 2, 6, 2).value)
        val json = Json.parseToJsonElement(String(smartField(answer, 2, 6, 3).data!!, Charsets.UTF_8)).jsonObject
        assertEquals(8.1, json.getValue("temperature").jsonObject.getValue("value").jsonPrimitive.content.toDouble(), 1e-9)

        waitUntil("the app to hear of it") { sent.isNotEmpty() }
        assertTrue(log.any { it.startsWith("weather: answered api.gcs.garmin.com/weather/v2/current, ") })
        assertTrue(log.none { "52.3" in it || "4.9" in it }, "the log never says where the person is: $log")
        session.close()
    }

    @Test
    fun `a gzip answer is smaller and inflates to the same JSON`() {
        val session = connect({ _, _ -> got() }, maxPacket = 4096)
        question(32, rawQuestion(v2Current))
        question(33, rawQuestion(v2Current, mapOf("accept-encoding" to "gzip")))
        val plain = smartField(answerTo(32), 2, 6, 3).data!!
        val zipped = smartField(answerTo(33), 2, 6, 3).data!!
        assertTrue(zipped.size < plain.size)
        assertContentEquals(plain, gunzip(zipped))
        session.close()
    }

    @Test
    fun `an answer to fetch afterwards is handed over by number and fetched in pieces`() {
        val session = connect({ _, _ -> got() }, maxPacket = 4096)
        question(34, rawQuestion(v2Current, byTransfer = true))
        val answer = answerTo(34)
        val id = smartField(answer, 2, 6, 4, 1).value.toInt()
        val size = smartField(answer, 2, 6, 4, 2).value.toInt()
        assertTrue(size > 0)

        val got = ByteArrayOutputStream()
        var request = 100
        while (got.size() < size) {
            val offset = got.size()
            question(request, ProtoWriter.bytes(7, ProtoWriter.bytes(1, ProtoWriter.number(1, id.toLong()) + ProtoWriter.number(2, offset.toLong()) + ProtoWriter.number(3, 120))))
            val piece = answerTo(request++)
            assertEquals(1L, smartField(piece, 7, 2, 1).value, "success")
            got.write(smartField(piece, 7, 2, 4).data!!)
        }
        assertEquals(size, got.size())
        assertEquals(weather.now.atSec, Json.parseToJsonElement(String(got.toByteArray())).jsonObject.getValue("epochSeconds").jsonPrimitive.content.toLong())

        // the data is gone once it has been fetched
        question(request, ProtoWriter.bytes(7, ProtoWriter.bytes(1, ProtoWriter.number(1, id.toLong()) + ProtoWriter.number(2, 0) + ProtoWriter.number(3, 120))))
        assertEquals(2L, smartField(answerTo(request), 7, 2, 1).value, "invalid id")
        session.close()
    }

    @Test
    fun `a Connect IQ style question is answered in binary JSON`() {
        val session = connect({ _, _ -> got() }, maxPacket = 200)
        question(35, webQuestion("https://api.gcs.garmin.com/weather/v2/forecast/hour?lat=52.37&lon=4.9&duration=3"))
        val answer = answerTo(35)
        assertEquals(100L, smartField(answer, 2, 2, 1).value)
        val hours = decode(smartField(answer, 2, 2, 3).data!!).jsonArray
        assertEquals(3, hours.size)
        assertEquals(weather.hours[0].atSec, hours[0].jsonObject.getValue("epochSeconds").jsonPrimitive.content.toLong())
        session.close()
    }

    @Test
    fun `a question without a place or for another host is answered timed out as before`() {
        val calls = AtomicInteger()
        val session = connect({ _, _ -> calls.incrementAndGet(); got() }, maxPacket = 4096)
        question(41, rawQuestion("https://api.gcs.garmin.com/weather/v2/current"))
        assertEquals(200L, smartField(answerTo(41), 2, 6, 1).value, "no place: timed out")
        question(42, rawQuestion("https://example.org/weather/v2/current?lat=52&lon=5"))
        assertEquals(200L, smartField(answerTo(42), 2, 6, 1).value, "another host: timed out")
        question(43, webQuestion("https://example.org/x"))
        assertEquals(300L, smartField(answerTo(43), 2, 2, 1).value, "a Connect IQ question for another host: timed out")
        assertEquals(0, calls.get(), "none of them looked up any weather")
        assertTrue(log.any { it.startsWith("weather: api.gcs.garmin.com/weather/v2/current names no place") })
        session.close()
    }

    @Test
    fun `without a weather source a weather address is timed out, as in v1_50_0`() {
        val session = connect(null)
        question(44, rawQuestion(v2Current))
        assertEquals(200L, smartField(answerTo(44), 2, 6, 1).value)
        session.close()
    }

    @Test
    fun `when no weather can be had the watch hears timed out and the log says why`() {
        val session = connect({ _, _ -> WeatherResult.Failed(WeatherFailure.NO_NETWORK) })
        question(45, rawQuestion(v2Current))
        assertEquals(200L, smartField(answerTo(45), 2, 6, 1).value)
        assertTrue(log.any { it == "weather: none for api.gcs.garmin.com/weather/v2/current (no_network); the watch hears \"timed out\"" }, log.toString())
        session.close()
    }

    @Test
    fun `an address under weather that this app does not know is timed out too`() {
        val session = connect({ _, _ -> got() })
        question(46, rawQuestion("https://api.gcs.garmin.com/weather/v2/tides?lat=52.37&lon=4.9"))
        assertEquals(200L, smartField(answerTo(46), 2, 6, 1).value)
        assertTrue(log.any { it.contains("is an address this app does not know") })
        session.close()
    }

    @Test
    fun `a source that blows up costs the watch only its weather`() {
        val session = connect({ _, _ -> error("boom") })
        question(47, rawQuestion(v2Current))
        assertEquals(200L, smartField(answerTo(47), 2, 6, 1).value)
        assertTrue(log.any { it.startsWith("weather: IllegalStateException while answering") })
        question(48, rawQuestion(v2Current))
        assertEquals(200L, smartField(answerTo(48), 2, 6, 1).value, "and the link still works")
        session.close()
    }

    @Test
    fun `the phone's language goes into the description`() {
        val session = connect({ _, _ -> got() }, words = WeatherWords.DUTCH)
        question(49, rawQuestion(v2Current))
        val json = Json.parseToJsonElement(String(smartField(answerTo(49), 2, 6, 3).data!!)).jsonObject
        assertEquals(WeatherWords.DUTCH.of(Sky.OVERCAST), json.getValue("description").jsonPrimitive.content)
        session.close()
    }

    // ------------------------------------------------------------------------------ v1.56.0 (B14): a place the person chose

    @Test
    fun `a question without a place gets the weather of the place the person chose`() {
        val asked = CopyOnWriteArrayList<Pair<Double, Double>>()
        val session = connect({ lat, lon -> asked += lat to lon; got() })
        session.weatherPlace = { WeatherPlace("Utrecht", "Nederland", 52.09, 5.12) }
        question(50, rawQuestion("https://api.gcs.garmin.com/weather/v2/current"))
        assertEquals(100L, smartField(answerTo(50), 2, 6, 1).value, "answered, not timed out")
        assertEquals(listOf(52.09 to 5.12), asked.toList())
        assertTrue(log.any { it == "weather: api.gcs.garmin.com/weather/v2/current names no place; the place chosen in the app is used" }, log.toString())
        assertTrue(log.none { "52.09" in it || "5.12" in it || "Utrecht" in it }, "the log never says where the person is: $log")

        // the place in the question still wins, and a question for another host is still not ours
        question(51, rawQuestion(v2Current))
        assertEquals(100L, smartField(answerTo(51), 2, 6, 1).value)
        assertEquals(52.37 to 4.9, asked.last())
        question(52, rawQuestion("https://example.org/weather/v2/current?lat=52&lon=5"))
        assertEquals(200L, smartField(answerTo(52), 2, 6, 1).value, "another host: timed out")
        assertEquals(2, asked.size)
        session.close()
    }

    @Test
    fun `a chosen place that is no place leaves a question without a place timed out`() {
        val calls = AtomicInteger()
        val session = connect({ _, _ -> calls.incrementAndGet(); got() })
        session.weatherPlace = { WeatherPlace("Null island", "", 0.0, 0.0) }
        question(53, rawQuestion("https://api.gcs.garmin.com/weather/v2/current"))
        assertEquals(200L, smartField(answerTo(53), 2, 6, 1).value)
        session.weatherPlace = { error("settings are gone") }
        question(54, rawQuestion("https://api.gcs.garmin.com/weather/v2/current"))
        assertEquals(200L, smartField(answerTo(54), 2, 6, 1).value)
        assertEquals(0, calls.get())
        assertEquals(2, log.count { it == "weather: api.gcs.garmin.com/weather/v2/current names no place; the watch hears \"timed out\"" })
        session.close()
    }
}
