// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import java.time.LocalDateTime
import java.time.ZoneId

/** One answer of Open-Meteo, cut down to what the app asks for: a Sunday afternoon in Amsterdam, four hours and two days. */
object WeatherFixtures {
    val AMSTERDAM: ZoneId = ZoneId.of("Europe/Amsterdam")

    /** 2026-11-29 (a Sunday) 16:30 in Amsterdam, in seconds since 1970. */
    val NOW_SEC: Long = LocalDateTime.parse("2026-11-29T16:30").atZone(AMSTERDAM).toEpochSecond()

    const val JSON = """
{"latitude":52.37,"longitude":4.9,"generationtime_ms":0.1,"utc_offset_seconds":3600,"timezone":"Europe/Amsterdam",
 "timezone_abbreviation":"GMT+1","elevation":3.0,
 "current_units":{"time":"iso8601","temperature_2m":"°C"},
 "current":{"time":"2026-11-29T16:30","interval":900,"temperature_2m":8.1,"relative_humidity_2m":81,
   "apparent_temperature":5.2,"weather_code":3,"surface_pressure":1011.2,"cloud_cover":100,
   "wind_speed_10m":4.5,"wind_direction_10m":240},
 "hourly":{"time":["2026-11-29T15:00","2026-11-29T16:00","2026-11-29T17:00","2026-11-29T18:00"],
   "temperature_2m":[8.4,8.1,7.6,7.0],"apparent_temperature":[5.5,5.2,4.8,4.1],
   "relative_humidity_2m":[80,81,83,85],"dew_point_2m":[5.0,4.9,4.7,4.5],
   "precipitation_probability":[10,20,40,60],"weather_code":[3,3,61,63],
   "surface_pressure":[1011.5,1011.2,1010.8,1010.1],"wind_speed_10m":[4.2,4.5,5.0,5.5],
   "wind_direction_10m":[235,240,245,250],"uv_index":[0.0,0.0,0.0,null]},
 "daily":{"time":["2026-11-29","2026-11-30"],"weather_code":[3,61],"temperature_2m_max":[9.0,7.5],
   "temperature_2m_min":[5.0,3.0],"precipitation_probability_max":[40,70],"uv_index_max":[0.6,0.5],
   "wind_speed_10m_max":[7.0,9.0],"wind_direction_10m_dominant":[240,250],
   "sunrise":["2026-11-29T07:50","2026-11-30T07:52"],"sunset":["2026-11-29T16:35","2026-11-30T16:34"]}}
"""

    /** The fixture, read. */
    fun weather(): Weather = OpenMeteo { error("no network in this test") }.parse(JSON, NOW_SEC)
}
