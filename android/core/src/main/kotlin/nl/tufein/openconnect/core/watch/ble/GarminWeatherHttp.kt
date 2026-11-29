/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * Which addresses a newer Garmin watch asks for its weather, and what the answers look like (field names, units, the
 * icon numbers), follow Gadgetbridge's WeatherInterceptor, HttpHandler, GarminHttpRequest and DataTransferHandler; the
 * binary "GarminJson" that a Connect IQ web request is answered in follows its GarminJson,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 José Rebelo, Daniele Gobbetti, Thomas Kuehne and other Gadgetbridge contributors.
 * The message layouts are those of Garmin's gdi_connect_iq_http.proto and gdi_data_transfer.proto as Gadgetbridge has them.
 */
package nl.tufein.openconnect.core.watch.ble

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.weather.Sky
import nl.tufein.openconnect.core.weather.Weather
import nl.tufein.openconnect.core.weather.WeatherDay
import nl.tufein.openconnect.core.weather.WeatherHour
import nl.tufein.openconnect.core.weather.WeatherService
import nl.tufein.openconnect.core.weather.WeatherWords
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream

/**
 * v1.51.0: a newer Garmin watch (a fenix 8 among them) does not ask for its weather with a FIT record but with a web
 * address, the way the Garmin Connect app's own server would answer: it sends a protobuf question that holds an address
 * on `api.gcs.garmin.com` and the phone, standing in for the internet, answers with the JSON that server gives. Only
 * those addresses are answered, from [Weather]; every other web question of the watch gets "timed out" as before.
 */
object GarminWeatherHttp {
    // ---------------------------------------------------------------------------- the question

    private const val HTTP_SERVICE = 2
    private const val WEB_REQUEST = 1
    private const val WEB_RESPONSE = 2
    private const val RAW_REQUEST = 5
    private const val RAW_RESPONSE = 6

    /** A web question from the watch: the address, the method and what the answer has to look like. */
    sealed interface Ask {
        val url: String
        val method: String
    }

    /** `raw_resource_request`: the whole answer inline, or (with [useDataXfer]) fetched by the watch afterwards. */
    class RawAsk(override val url: String, override val method: String, val headers: Map<String, String>, val useDataXfer: Boolean) : Ask

    /** `connect_iq_http_request`: a Connect IQ app's web request, answered in Garmin's binary JSON. */
    class WebAsk(override val url: String, override val method: String, val includeHeaders: Boolean, val maxResponseLength: Int, val json: Boolean) : Ask

    /** The web question inside a Smart message, or null when [smart] is something else. */
    fun parse(smart: ByteArray): Ask? {
        val service = ProtoReader.find(smart, HTTP_SERVICE)?.data ?: return null
        ProtoReader.find(service, RAW_REQUEST)?.data?.let { raw ->
            var url: String? = null
            var method = 0L
            var xfer = false
            val headers = LinkedHashMap<String, String>()
            for (f in ProtoReader(raw).all()) {
                when (f.number) {
                    1 -> url = f.text()
                    3 -> method = f.value
                    5 -> f.data?.let { h ->
                        val pair = ProtoReader(h).all()
                        val key = pair.firstOrNull { it.number == 1 }?.text()
                        val value = pair.firstOrNull { it.number == 2 }?.text()
                        if (key != null && value != null) headers[key.lowercase()] = value
                    }
                    6 -> xfer = f.value != 0L
                }
            }
            return RawAsk(url ?: return null, methodName(method), headers, xfer)
        }
        ProtoReader.find(service, WEB_REQUEST)?.data?.let { web ->
            var url: String? = null
            var method = 0L
            var include = false
            var max = 0
            var type = 0L
            for (f in ProtoReader(web).all()) {
                when (f.number) {
                    1 -> url = f.text()
                    2 -> method = f.value
                    5 -> max = f.value.toInt()
                    6 -> include = f.value != 0L
                    8 -> type = f.value
                }
            }
            return WebAsk(url ?: return null, methodName(method), include, max, json = type == 0L)
        }
        return null
    }

    private fun methodName(code: Long) = when (code) {
        1L -> "GET"
        2L -> "PUT"
        3L -> "POST"
        4L -> "DELETE"
        5L -> "PATCH"
        6L -> "HEAD"
        else -> "UNKNOWN"
    }

    /** The host and path of an address, for the log: never the query, which holds the place. */
    fun describe(url: String): String = parseUri(url)?.let { "${it.host}${it.path.orEmpty()}" } ?: "an address that is not readable"

    private fun parseUri(url: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf { it.host != null }

    /** A weather question: [path] after `/weather/`, the query and the place in degrees (null when the address names none). */
    class WeatherAsk(val path: String, val query: Map<String, String>, val latitude: Double?, val longitude: Double?) {
        val hasPlace: Boolean get() = latitude != null && longitude != null && WeatherService.valid(latitude, longitude)
    }

    /** The hosts Garmin's weather lives on, as the watch asks for them. */
    private val WEATHER_HOSTS = setOf("api.gcs.garmin.com", "api.gcs.garmin.cn", "cache.dciwx.com")

    /** [ask] as a weather question, or null when it is for another host or another path. */
    fun weatherAsk(ask: Ask): WeatherAsk? {
        val uri = parseUri(ask.url) ?: return null
        val path = uri.path.orEmpty()
        if (uri.host?.lowercase() !in WEATHER_HOSTS || !path.startsWith("/weather/") || ask.method != "GET") return null
        val query = queryOf(uri.rawQuery)
        return WeatherAsk(path, query, degrees(query["lat"]), degrees(query["lon"]))
    }

    private fun queryOf(raw: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (pair in raw.orEmpty().split('&')) {
            if (pair.isEmpty()) continue
            val at = pair.indexOf('=')
            val key = URLDecoder.decode(if (at < 0) pair else pair.substring(0, at), "UTF-8")
            out[key] = if (at < 0) "" else URLDecoder.decode(pair.substring(at + 1), "UTF-8")
        }
        return out
    }

    /** A number in the address is degrees, or Garmin's semicircles (a whole number far beyond 180), which are told apart by size. */
    private fun degrees(text: String?): Double? {
        val v = text?.toDoubleOrNull() ?: return null
        return if (kotlin.math.abs(v) > 180.0) WeatherService.degreesFromSemicircles(v.toInt()) else v
    }

    // ---------------------------------------------------------------------------- the answer's JSON

    private fun r1(v: Double) = Math.round(v * 10.0) / 10.0

    private fun temperature(celsius: Double, unit: String): JsonObject = when (unit) {
        "FAHRENHEIT" -> value(r1(celsius * 9.0 / 5.0 + 32.0), "FAHRENHEIT")
        "KELVIN" -> value(r1(celsius + 273.15), "KELVIN")
        else -> value(r1(celsius), "CELSIUS")
    }

    private fun speed(metresPerSecond: Double, unit: String): JsonObject =
        if (unit == "KILOMETERS_PER_HOUR") value(r1(metresPerSecond * 3.6), "KILOMETERS_PER_HOUR") else value(r1(metresPerSecond), "METERS_PER_SECOND")

    private fun value(v: Double, units: String) = buildJsonObject {
        put("value", v)
        put("units", units)
    }

    private fun wind(metresPerSecond: Double?, degrees: Int?, unit: String): JsonObject? {
        if (metresPerSecond == null && degrees == null) return null
        return buildJsonObject {
            if (metresPerSecond != null) put("speed", speed(metresPerSecond, unit))
            if (degrees != null) {
                put("directionString", compass(degrees))
                put("direction", Math.floorMod(degrees, 360))
            }
        }
    }

    private val COMPASS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    private fun compass(degrees: Int): String = COMPASS[Math.round(Math.floorMod(degrees, 360) / 45.0).toInt() % 8]

    /**
     * The JSON a watch gets for [ask] from [weather], or null for an address under `/weather/` this app does not know.
     * The words of the sky come from [words]. Fields without a value are left out, as Garmin's server leaves them out.
     */
    fun body(ask: WeatherAsk, weather: Weather, words: WeatherWords = WeatherWords.ENGLISH): ByteArray? {
        val tempUnit = ask.query["tempUnit"] ?: "CELSIUS"
        val json: JsonElement = when (ask.path) {
            "/weather/v1/current", "/weather/v2/current" -> current(weather, tempUnit, ask.query["speedUnit"] ?: "METERS_PER_SECOND", words)
            "/weather/v1/forecast/day", "/weather/v2/forecast/day" -> {
                val v2 = ask.path.startsWith("/weather/v2/")
                val duration = ask.query["duration"]?.toIntOrNull()?.coerceIn(1, 14) ?: 5
                buildJsonArray {
                    for (d in weather.days.take(duration)) add(day(d, v2, tempUnit, ask.query["speedUnit"] ?: "KILOMETERS_PER_HOUR", words))
                }
            }
            "/weather/v1/forecast/hour", "/weather/v2/forecast/hour" -> {
                val v2 = ask.path.startsWith("/weather/v2/")
                val duration = ask.query["duration"]?.toIntOrNull()?.coerceIn(1, 48) ?: 13
                buildJsonArray {
                    for (h in weather.hours.take(duration)) add(hour(h, v2, tempUnit, ask.query["speedUnit"] ?: "METERS_PER_SECOND", words))
                }
            }
            "/weather/pointWinds" -> {
                if ((ask.query["rspFmt"] ?: "json") != "json") return null
                pointWinds(weather, ask.latitude ?: weather.latitude, ask.longitude ?: weather.longitude)
            }
            else -> return null
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    private fun current(weather: Weather, tempUnit: String, speedUnit: String, words: WeatherWords): JsonObject {
        val n = weather.now
        return buildJsonObject {
            put("epochSeconds", n.atSec)
            put("temperature", temperature(n.tempC, tempUnit))
            n.sky?.let {
                put("description", words.of(it))
                put("icon", it.icon)
            }
            n.feelsC?.let { put("feelsLikeTemperature", temperature(it, tempUnit)) }
            n.dewC?.let { put("dewPoint", temperature(it, tempUnit)) }
            n.humidity?.let { put("relativeHumidity", it) }
            wind(n.windMs, n.windDeg, speedUnit)?.let { put("wind", it) }
            n.pressureHpa?.let {
                put("pressure", value(Math.round(it * 0.02953 * 100.0) / 100.0, "INCHES_OF_MERCURY"))
                put("pressureChange", value(0.0, "INCHES_OF_MERCURY"))
            }
            n.cloudCover?.let { put("cloudCoverage", it) }
        }
    }

    private fun day(d: WeatherDay, v2: Boolean, tempUnit: String, speedUnit: String, words: WeatherWords): JsonObject = buildJsonObject {
        // v2: 1 Monday .. 7 Sunday; v1: 1 Sunday .. 7 Saturday
        put("dayOfWeek", if (v2) d.dayOfWeek else d.dayOfWeek % 7 + 1)
        d.sky?.let {
            put("description", words.of(it))
            put("summary", words.of(it))
            put("icon", it.icon)
        }
        put("high", temperature(d.highC, tempUnit))
        put("low", temperature(d.lowC, tempUnit))
        d.precipitationProbability?.let { put("precipProb", it) }
        d.sunriseSec?.let { put("epochSunrise", it) }
        d.sunsetSec?.let { put("epochSunset", it) }
        wind(d.windMs, d.windDeg, speedUnit)?.let { put("wind", it) }
    }

    private fun hour(h: WeatherHour, v2: Boolean, tempUnit: String, speedUnit: String, words: WeatherWords): JsonObject = buildJsonObject {
        put("epochSeconds", h.atSec)
        h.sky?.let {
            put("description", words.of(it))
            put("icon", it.icon)
        }
        put("temp", temperature(h.tempC, tempUnit))
        h.precipitationProbability?.let { put("precipProb", it) }
        wind(h.windMs, h.windDeg, speedUnit)?.let { put("wind", it) }
        h.dewC?.let { put("dewPoint", temperature(it, tempUnit)) }
        // three decimals on v2, one on v1
        h.uvIndex?.let { put("uvIndex", if (v2) Math.round(it * 1000.0) / 1000.0 else r1(it)) }
        h.humidity?.let { put("relativeHumidity", it) }
        h.feelsC?.let { put("feelsLikeTemperature", temperature(it, tempUnit)) }
    }

    /** `{"CcPointWinds": {"i", "lat", "lon", "W": [{"t", "s", "d", "g"}]}}`: four hours of wind in knots, as Gadgetbridge builds it. */
    private fun pointWinds(weather: Weather, latitude: Double, longitude: Double): JsonObject = buildJsonObject {
        put(
            "CcPointWinds",
            buildJsonObject {
                put("i", weather.now.atSec)
                put("lat", latitude)
                put("lon", longitude)
                put(
                    "W",
                    buildJsonArray {
                        val first = weather.hours.firstOrNull()?.atSec ?: 0L
                        for (h in weather.hours.take(4)) {
                            val knots = (h.windMs ?: 0.0) * 3.6 / 1.852
                            add(
                                buildJsonObject {
                                    put("t", h.atSec - first)
                                    put("s", r1(knots))
                                    put("d", Math.floorMod(h.windDeg ?: 0, 360))
                                    put("g", r1(knots * 1.47))
                                },
                            )
                        }
                    },
                )
            },
        )
    }

    // ---------------------------------------------------------------------------- the answer's protobuf

    private const val RAW_OK = 100L
    private const val RAW_TIMED_OUT = 200L
    private const val WEB_OK = 100L
    private const val WEB_TIMED_OUT = 300L
    private const val WEB_TOO_LARGE = 402L

    private fun smart(inner: ByteArray): ByteArray = ProtoWriter.bytes(HTTP_SERVICE, inner)

    /** The answer to a [RawAsk]: 200 with [body], gzipped when the watch said it takes that (`accept-encoding: gzip`). */
    fun rawAnswer(ask: RawAsk, body: ByteArray): ByteArray {
        val gzip = ask.headers["accept-encoding"] == "gzip"
        val sent = if (gzip) gzip(body) else body
        return smart(
            ProtoWriter.bytes(
                RAW_RESPONSE,
                ProtoWriter.number(1, RAW_OK) + ProtoWriter.number(2, 200) + ProtoWriter.bytes(3, sent) + headers(gzip),
            ),
        )
    }

    /** The answer to a [RawAsk] that wants the data fetched afterwards: 200 and where to fetch it ([id], [size]). */
    fun rawAnswerByTransfer(id: Int, size: Int): ByteArray = smart(
        ProtoWriter.bytes(
            RAW_RESPONSE,
            ProtoWriter.number(1, RAW_OK) + ProtoWriter.number(2, 200) + ProtoWriter.bytes(4, ProtoWriter.number(1, id.toLong()) + ProtoWriter.number(2, size.toLong())) + headers(false),
        ),
    )

    private fun headers(gzip: Boolean): ByteArray {
        fun header(key: String, value: String) = ProtoWriter.bytes(5, ProtoWriter.string(1, key) + ProtoWriter.string(2, value))
        return header("Content-Type", "application/json") + if (gzip) header("Content-Encoding", "gzip") else ByteArray(0)
    }

    /** The answer to a [WebAsk]: [json] in Garmin's binary JSON, or "too large" when the watch said it cannot take that much. */
    fun webAnswer(ask: WebAsk, json: ByteArray): ByteArray {
        if (json.size > ask.maxResponseLength) {
            return smart(ProtoWriter.bytes(WEB_RESPONSE, ProtoWriter.number(1, WEB_TOO_LARGE) + ProtoWriter.number(2, 0)))
        }
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(String(json, Charsets.UTF_8))
        val body = GarminJson.encode(parsed)
        val headers = if (ask.includeHeaders) ProtoWriter.bytes(4, GarminJson.encode(buildJsonObject { put("Content-Type", "application/json") })) else ByteArray(0)
        return smart(
            ProtoWriter.bytes(
                WEB_RESPONSE,
                ProtoWriter.number(1, WEB_OK) + ProtoWriter.number(2, 200) + ProtoWriter.bytes(3, body) + headers + ProtoWriter.number(5, 0),
            ),
        )
    }

    /** "The request timed out", the answer to a question this app has nothing for. */
    fun timedOut(ask: Ask): ByteArray = when (ask) {
        is RawAsk -> smart(ProtoWriter.bytes(RAW_RESPONSE, ProtoWriter.number(1, RAW_TIMED_OUT)))
        is WebAsk -> smart(ProtoWriter.bytes(WEB_RESPONSE, ProtoWriter.number(1, WEB_TIMED_OUT) + ProtoWriter.number(2, 0)))
    }

    fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }
}

/**
 * Garmin's "binary JSON", the body of a Connect IQ web answer: a string section (`ab cd ab cd`, its length, then every
 * text once as `[length+1 u16][utf-8][0]`) and a data section (`da 7a da 7a`, its length), whose values are written breadth
 * first: a type byte (0 null, 1 sint32, 2 float, 3 string as an offset into the string section, 5 array and 0x0b map, both
 * with a count and their members after everything at their own level, 9 boolean, 0x0e sint64, 0x0f double). Numbers are
 * big endian. Only what this app writes is built; reading is for the tests.
 */
object GarminJson {
    private val STRINGS = byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xAB.toByte(), 0xCD.toByte())
    private val DATA = byteArrayOf(0xDA.toByte(), 0x7A, 0xDA.toByte(), 0x7A)

    fun encode(root: JsonElement): ByteArray {
        // every text once, in the order a breadth-first walk meets them
        val offsets = LinkedHashMap<String, Int>()
        val strings = ByteArrayOutputStream()
        fun intern(text: String) {
            if (text in offsets) return
            offsets[text] = strings.size()
            val bytes = text.toByteArray(Charsets.UTF_8)
            val length = bytes.size + 1
            strings.write(length shr 8)
            strings.write(length and 0xFF)
            strings.write(bytes)
            strings.write(0)
        }
        val walk = ArrayDeque<JsonElement>().apply { add(root) }
        while (walk.isNotEmpty()) {
            when (val e = walk.removeFirst()) {
                is JsonObject -> for ((key, member) in e) {
                    intern(key)
                    if (member is JsonPrimitive && member.isString) intern(member.content) else if (member is JsonObject || member is JsonArray) walk.add(member)
                }
                is JsonArray -> for (member in e) {
                    if (member is JsonPrimitive && member.isString) intern(member.content) else if (member is JsonObject || member is JsonArray) walk.add(member)
                }
                is JsonPrimitive -> if (e.isString) intern(e.content)
            }
        }

        val data = ByteArrayOutputStream()
        val queue = ArrayDeque<Any>().apply { add(root) }
        while (queue.isNotEmpty()) {
            when (val e = queue.removeFirst()) {
                is String -> {
                    data.write(0x03)
                    data.write(int(offsets.getValue(e)))
                }
                JsonNull -> data.write(0x00)
                is JsonPrimitive -> value(e, data, offsets)
                is JsonArray -> {
                    data.write(0x05)
                    data.write(int(e.size))
                    queue.addAll(e)
                }
                is JsonObject -> {
                    data.write(0x0B)
                    data.write(int(e.size))
                    for ((key, member) in e) {
                        queue.add(key)
                        queue.add(member)
                    }
                }
            }
        }

        val out = ByteArrayOutputStream()
        if (strings.size() > 0) {
            out.write(STRINGS)
            out.write(int(strings.size()))
            out.write(strings.toByteArray())
        }
        out.write(DATA)
        out.write(int(data.size()))
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    private fun value(p: JsonPrimitive, out: ByteArrayOutputStream, offsets: Map<String, Int>) {
        if (p.isString) {
            out.write(0x03)
            out.write(int(offsets.getValue(p.content)))
            return
        }
        when (p.content) {
            "true", "false" -> {
                out.write(0x09)
                out.write(if (p.content == "true") 1 else 0)
                return
            }
        }
        val whole = p.content.toLongOrNull()
        if (whole != null) {
            if (whole in Int.MIN_VALUE..Int.MAX_VALUE) {
                out.write(0x01)
                out.write(int(whole.toInt()))
            } else {
                out.write(0x0E)
                out.write(ByteBuffer.allocate(8).putLong(whole).array())
            }
            return
        }
        val d = p.content.toDouble()
        if (d == d.toFloat().toDouble()) {
            out.write(0x02)
            out.write(int(java.lang.Float.floatToIntBits(d.toFloat())))
        } else {
            out.write(0x0F)
            out.write(ByteBuffer.allocate(8).putDouble(d).array())
        }
    }

    private fun int(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()
}

/**
 * The watch's "give me the data you promised" (Garmin's data transfer service): an answer that is too long for the
 * watch's taste is handed over by number, and the watch then asks for it in pieces. The data lives in memory until it
 * has been fetched or the connection ends.
 */
object GarminDataTransfer {
    private const val SERVICE = 7
    private const val DOWNLOAD_REQUEST = 1
    private const val DOWNLOAD_RESPONSE = 2
    private const val SUCCESS = 1L
    private const val INVALID_ID = 2L
    private const val INVALID_OFFSET = 3L

    /** The watch's question: which data, from where, in pieces of at most [maxChunk] bytes (0 when it names no limit). */
    class Download(val id: Int, val offset: Int, val maxChunk: Int)

    fun parse(smart: ByteArray): Download? {
        val service = ProtoReader.find(smart, SERVICE)?.data ?: return null
        val request = ProtoReader.find(service, DOWNLOAD_REQUEST)?.data ?: return null
        val fields = ProtoReader(request).all()
        val id = fields.firstOrNull { it.number == 1 }?.value ?: return null
        val offset = fields.firstOrNull { it.number == 2 }?.value ?: return null
        return Download(id.toInt(), offset.toInt(), fields.firstOrNull { it.number == 3 }?.value?.toInt() ?: 0)
    }

    /** The answer: the piece of [data] that starts at the offset, or the reason there is none. */
    fun answer(ask: Download, data: ByteArray?): ByteArray {
        val status: Long
        var payload = ByteArray(0)
        if (data == null) {
            status = INVALID_ID
        } else if (ask.offset < 0 || ask.offset >= data.size) {
            status = INVALID_OFFSET
        } else {
            status = SUCCESS
            val end = if (ask.maxChunk > 0) minOf(data.size, ask.offset + ask.maxChunk) else data.size
            payload = data.copyOfRange(ask.offset, end)
        }
        var inner = ProtoWriter.number(1, status) + ProtoWriter.number(2, ask.id.toLong()) + ProtoWriter.number(3, ask.offset.toLong())
        if (status == SUCCESS) inner += ProtoWriter.bytes(4, payload)
        return ProtoWriter.bytes(SERVICE, ProtoWriter.bytes(DOWNLOAD_RESPONSE, inner))
    }
}
