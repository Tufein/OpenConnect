/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * Which records a Garmin watch gets for its weather (a current report, twelve hours, today and four more days, in the
 * three field sets below) and how a request looks follow Gadgetbridge's WeatherRequestMessage and GarminSupport.encodeWeather,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo, Thomas Kuehne and other Gadgetbridge contributors.
 * The field numbers are those of the FIT profile's `weather_conditions` message (number 128).
 */
package nl.tufein.openconnect.core.watch.ble

import nl.tufein.openconnect.core.weather.Weather
import nl.tufein.openconnect.core.weather.WeatherService
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.51.0: the weather for a Garmin watch that asks with GFDI message 5014 and takes the answer as FIT records (older
 * watches; a fenix 8 also asks over the web, see [GarminWeatherHttp]). The watch names a place; the answer is one
 * definition message that says which fields the records have, and then data messages in pieces the watch's packet size
 * allows, each sent when the watch has confirmed the one before.
 */
object GarminWeather {
    /** What the watch asks in 5014: a format number, a place (null when it has none) and how many hours it wants. */
    data class Request(val format: Int, val latitude: Double?, val longitude: Double?, val hours: Int) {
        val hasPlace: Boolean get() = latitude != null && longitude != null && WeatherService.valid(latitude, longitude)
    }

    /** The question in a WEATHER_REQUEST, or null when it is too short to be one. */
    fun parseRequest(message: GfdiMessage): Request? {
        if (message.payload.size < 10) return null
        val r = message.reader()
        val format = r.byte()
        val latitude = WeatherService.degreesFromSemicircles(r.int())
        val longitude = WeatherService.degreesFromSemicircles(r.int())
        return Request(format, latitude, longitude, r.byte())
    }

    /** The messages for one report: the definition, then the data in pieces, and how many records of each kind they hold. */
    class Push(val definition: GfdiMessage, val data: List<GfdiMessage>, val current: Int, val hourly: Int, val daily: Int)

    private const val WEATHER_CONDITIONS = 128
    private const val CURRENT = 0
    private const val HOURLY_FORECAST = 1
    private const val DAILY_FORECAST = 2

    /** FIT base types: the number that goes in a definition, the size in bytes and the "no value" bytes. */
    private enum class Base(val code: Int, val size: Int, val invalid: Long) {
        ENUM(0x00, 1, 0xFF), SINT8(0x01, 1, 0x7F), UINT8(0x02, 1, 0xFF), UINT16(0x84, 2, 0xFFFF), SINT32(0x85, 4, 0x7FFFFFFF),
        UINT32(0x86, 4, 0xFFFFFFFFL), FLOAT32(0x88, 4, 0xFFFFFFFFL),
    }

    private class F(val number: Int, val base: Base)

    // the field numbers and types of `weather_conditions`, in the order they are written
    private val TIMESTAMP = F(253, Base.UINT32)
    private val REPORT = F(0, Base.ENUM)
    private val TEMPERATURE = F(1, Base.SINT8)
    private val CONDITION = F(2, Base.ENUM)
    private val WIND_DIRECTION = F(3, Base.UINT16)
    private val WIND_SPEED = F(4, Base.UINT16)
    private val RAIN_CHANCE = F(5, Base.UINT8)
    private val FEELS_LIKE = F(6, Base.SINT8)
    private val HUMIDITY = F(7, Base.UINT8)
    private val OBSERVED_AT = F(9, Base.UINT32)
    private val LATITUDE = F(10, Base.SINT32)
    private val LONGITUDE = F(11, Base.SINT32)
    private val DAY_OF_WEEK = F(12, Base.ENUM)
    private val HIGH = F(13, Base.SINT8)
    private val LOW = F(14, Base.SINT8)
    private val DEW_POINT = F(15, Base.SINT8)
    private val UV_INDEX = F(16, Base.FLOAT32)
    private val AIR_QUALITY = F(17, Base.ENUM)
    private val PRESSURE = F(18, Base.UINT32)

    /** The three field sets Gadgetbridge sends, one per kind of record; the air quality is always there, and always "no value". */
    private val CURRENT_FIELDS = listOf(
        TIMESTAMP, REPORT, TEMPERATURE, CONDITION, WIND_DIRECTION, WIND_SPEED, RAIN_CHANCE, FEELS_LIKE, HUMIDITY, OBSERVED_AT,
        LATITUDE, LONGITUDE, HIGH, LOW, DEW_POINT, AIR_QUALITY,
    )
    private val HOURLY_FIELDS = listOf(
        TIMESTAMP, REPORT, TEMPERATURE, CONDITION, WIND_DIRECTION, WIND_SPEED, RAIN_CHANCE, FEELS_LIKE, HUMIDITY, DEW_POINT,
        UV_INDEX, AIR_QUALITY, PRESSURE,
    )
    private val DAILY_FIELDS = listOf(
        TIMESTAMP, REPORT, CONDITION, RAIN_CHANCE, DAY_OF_WEEK, HIGH, LOW, HUMIDITY, WIND_SPEED, WIND_DIRECTION, UV_INDEX,
        AIR_QUALITY, PRESSURE,
    )

    /** At most this many records of each kind, as Gadgetbridge sends (the watch's widgets show 12 hours and 5 days). */
    const val MAX_HOURS = 12
    const val MAX_DAYS = 5

    /** FIT counts seconds from 1989-12-31T00:00:00Z. */
    private const val FIT_EPOCH = GarminDirectoryEntry.GARMIN_EPOCH

    /**
     * The messages for [weather]. [maxMessageBytes] is the most one message may hold (the watch's packet size, as it said
     * in its introduction; 375 when it said nothing useful).
     */
    fun encode(weather: Weather, maxMessageBytes: Int = 375): Push {
        val records = ArrayList<ByteArray>()
        records += record(0, CURRENT_FIELDS) { f ->
            val n = weather.now
            when (f) {
                TIMESTAMP -> fitTime(n.atSec)
                REPORT -> CURRENT.toLong()
                TEMPERATURE -> degrees(n.tempC)
                CONDITION -> n.sky?.fit?.toLong()
                WIND_DIRECTION -> n.windDeg?.let { Math.floorMod(it, 360).toLong() }
                WIND_SPEED -> speed(n.windMs)
                RAIN_CHANCE -> percent(n.precipitationProbability)
                FEELS_LIKE -> degrees(n.feelsC)
                HUMIDITY -> percent(n.humidity)
                OBSERVED_AT -> fitTime(n.atSec)
                LATITUDE -> WeatherService.semicirclesFromDegrees(weather.latitude).toLong()
                LONGITUDE -> WeatherService.semicirclesFromDegrees(weather.longitude).toLong()
                HIGH -> weather.days.firstOrNull()?.let { degrees(it.highC) }
                LOW -> weather.days.firstOrNull()?.let { degrees(it.lowC) }
                DEW_POINT -> degrees(n.dewC)
                else -> null
            }
        }
        val hours = weather.hours.take(MAX_HOURS)
        for (h in hours) {
            records += record(1, HOURLY_FIELDS) { f ->
                when (f) {
                    TIMESTAMP -> fitTime(h.atSec)
                    REPORT -> HOURLY_FORECAST.toLong()
                    TEMPERATURE -> degrees(h.tempC)
                    CONDITION -> h.sky?.fit?.toLong()
                    WIND_DIRECTION -> h.windDeg?.let { Math.floorMod(it, 360).toLong() }
                    WIND_SPEED -> speed(h.windMs)
                    RAIN_CHANCE -> percent(h.precipitationProbability)
                    FEELS_LIKE -> degrees(h.feelsC)
                    HUMIDITY -> percent(h.humidity)
                    DEW_POINT -> degrees(h.dewC)
                    UV_INDEX -> h.uvIndex?.let { java.lang.Float.floatToIntBits(it.coerceIn(0.0, 10.0).toFloat()).toLong() and 0xFFFFFFFFL }
                    PRESSURE -> h.pressureHpa?.let { Math.round(it * 100.0) }
                    else -> null
                }
            }
        }
        val days = weather.days.take(MAX_DAYS)
        for (d in days) {
            records += record(2, DAILY_FIELDS) { f ->
                when (f) {
                    // every daily record carries the time of the report, as Gadgetbridge does; the day is in day_of_week
                    TIMESTAMP -> fitTime(weather.now.atSec)
                    REPORT -> DAILY_FORECAST.toLong()
                    CONDITION -> d.sky?.fit?.toLong()
                    RAIN_CHANCE -> percent(d.precipitationProbability)
                    DAY_OF_WEEK -> (d.dayOfWeek % 7).toLong() // FIT: Sunday 0, Monday 1 .. Saturday 6
                    HIGH -> degrees(d.highC)
                    LOW -> degrees(d.lowC)
                    WIND_SPEED -> speed(d.windMs)
                    WIND_DIRECTION -> d.windDeg?.let { Math.floorMod(it, 360).toLong() }
                    UV_INDEX -> d.uvIndexMax?.let { java.lang.Float.floatToIntBits(it.coerceIn(0.0, 10.0).toFloat()).toLong() and 0xFFFFFFFFL }
                    else -> null
                }
            }
        }

        val definition = GfdiMessage.build(GfdiType.FIT_DEFINITION) {
            bytes(definition(0, CURRENT_FIELDS))
            if (hours.isNotEmpty()) bytes(definition(1, HOURLY_FIELDS))
            if (days.isNotEmpty()) bytes(definition(2, DAILY_FIELDS))
        }
        // a message is [length 2][type 2][records][crc 2]
        val room = (maxMessageBytes - 6).coerceAtLeast(64)
        val data = ArrayList<GfdiMessage>()
        var chunk = ByteArrayOutputStream()
        for (r in records) {
            if (chunk.size() > 0 && chunk.size() + r.size > room) {
                data += GfdiMessage(GfdiType.FIT_DATA, chunk.toByteArray())
                chunk = ByteArrayOutputStream()
            }
            chunk.write(r)
        }
        if (chunk.size() > 0) data += GfdiMessage(GfdiType.FIT_DATA, chunk.toByteArray())
        return Push(definition, data, current = 1, hourly = hours.size, daily = days.size)
    }

    /** A definition record: header (0x40 and the local number), a zero, little endian, the message number, the fields. */
    private fun definition(local: Int, fields: List<F>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x40 or local)
        out.write(0) // reserved
        out.write(0) // little endian
        out.write(WEATHER_CONDITIONS and 0xFF)
        out.write(WEATHER_CONDITIONS shr 8)
        out.write(fields.size)
        for (f in fields) {
            out.write(f.number)
            out.write(f.base.size)
            out.write(f.base.code)
        }
        return out.toByteArray()
    }

    /** A data record: header (the local number) and every field's value, or its "no value" bytes where [value] gives null. */
    private fun record(local: Int, fields: List<F>, value: (F) -> Long?): ByteArray {
        val size = 1 + fields.sumOf { it.base.size }
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(local.toByte())
        for (f in fields) {
            val v = value(f) ?: f.base.invalid
            when (f.base.size) {
                1 -> buf.put(v.toByte())
                2 -> buf.putShort(v.toShort())
                else -> buf.putInt(v.toInt())
            }
        }
        return buf.array()
    }

    private fun fitTime(epochSec: Long): Long = (epochSec - FIT_EPOCH).coerceIn(0, 0xFFFFFFFEL)

    /** A whole temperature in a signed byte; null for none. */
    private fun degrees(celsius: Double?): Long? = celsius?.let { Math.round(it).coerceIn(-127L, 126L) }

    private fun percent(value: Int?): Long? = value?.coerceIn(0, 100)?.toLong()

    /** Metres per second as thousandths, as the profile's scale says, in an unsigned 16 bits with room for the "no value". */
    private fun speed(metresPerSecond: Double?): Long? = metresPerSecond?.let { Math.round(it.coerceAtLeast(0.0) * 1000.0).coerceAtMost(65_530L) }
}
