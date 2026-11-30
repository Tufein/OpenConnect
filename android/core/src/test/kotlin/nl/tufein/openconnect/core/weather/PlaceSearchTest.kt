// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * v1.56.0 (B14): the place for the watch's weather, for the moment the watch names none. The person types a name, the
 * phone asks Open-Meteo's search for it and shows at most five answers. These tests read a real-shaped answer, check
 * what leaves the phone (the typed name and the language, nothing else) and what is stored (a name and a place rounded
 * to about a kilometre).
 */
class PlaceSearchTest {
    private val asked = CopyOnWriteArrayList<String>()

    private fun search(answer: String): PlaceSearch = PlaceSearch { url ->
        asked += url
        answer.toByteArray(Charsets.UTF_8)
    }

    private val utrecht = """
        {"results":[
          {"id":2745912,"name":"Utrecht","latitude":52.09083,"longitude":5.12222,"elevation":8.0,"feature_code":"PPLA",
           "country_code":"NL","admin1_id":2745909,"timezone":"Europe/Amsterdam","population":334176,"country_id":2750405,
           "country":"Nederland","admin1":"Utrecht"},
          {"id":5780993,"name":"Utrecht","latitude":40.7608,"longitude":-111.89105,"country_code":"US","country":"Verenigde Staten",
           "admin1":"Utah"},
          {"id":1,"name":"Utrechtse Heuvelrug","latitude":52.05,"longitude":5.4,"country":"Nederland"}
        ],"generationtime_ms":0.74}
    """.trimIndent()

    @Test
    fun `the address holds the typed name, the language and a count, and nothing else`() {
        val url = PlaceSearch { error("not asked") }.url("  Den Haag  ", "nl")
        assertEquals("https://geocoding-api.open-meteo.com/v1/search?name=Den+Haag&count=5&language=nl&format=json", url)
        // a name with characters that mean something in an address is encoded, so it cannot add a parameter
        val tricky = PlaceSearch { error("not asked") }.url("a&latitude=1#b", "en")
        assertTrue("name=a%26latitude%3D1%23b&" in tricky, tricky)
        assertEquals(1, tricky.count { it == '?' })
        assertEquals(4, tricky.count { it == '&' } + 1, "four parameters: name, count, language, format")
    }

    @Test
    fun `a language the app does not offer is asked in English and a long name is cut`() {
        val search = PlaceSearch { error("not asked") }
        assertTrue("language=en&" in search.url("Rome", "xx"))
        val long = search.url("a".repeat(500), "nl")
        assertTrue(long.length < 200, "a long name cannot make a long address (${long.length})")
    }

    @Test
    fun `the answer becomes places with a name, a line that tells them apart and a place rounded to a kilometre`() {
        val places = search(utrecht).search("Utrecht", "nl")
        assertEquals(3, places.size)
        assertEquals(WeatherPlace("Utrecht", "Utrecht, Nederland", 52.09, 5.12), places[0])
        assertEquals(WeatherPlace("Utrecht", "Utah, Verenigde Staten", 40.76, -111.89), places[1])
        assertEquals(WeatherPlace("Utrechtse Heuvelrug", "Nederland", 52.05, 5.4), places[2], "a missing region is simply left out")
        assertEquals("Utrecht, Utrecht, Nederland", places[0].label)
        assertEquals(1, asked.size)
        assertTrue(asked[0].startsWith("https://geocoding-api.open-meteo.com/v1/search?name=Utrecht&"), asked[0])
    }

    @Test
    fun `an answer without results is no places, and at most five are kept`() {
        assertEquals(emptyList(), search("""{"generationtime_ms":0.6}""").search("Qwxz", "en"))
        assertEquals(emptyList(), search("""{"results":[]}""").search("Qwxz", "en"))
        val many = (1..9).joinToString(",", "{\"results\":[", "]}") { """{"name":"P$it","latitude":${40 + it}.5,"longitude":${it}.5}""" }
        val places = search(many).search("Pa", "en")
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5"), places.map { it.name })
    }

    @Test
    fun `entries that are not a place are dropped and the same place is shown once`() {
        val json = """
            {"results":[
              {"name":"","latitude":52.0,"longitude":5.0},
              {"name":"No latitude","longitude":5.0},
              {"name":"Off the map","latitude":91.0,"longitude":5.0},
              {"name":"Null island","latitude":0.0,"longitude":0.0},
              {"name":"Text place","latitude":"52.0","longitude":"5.0"},
              "not an object",
              {"name":"Zwolle","latitude":52.5168,"longitude":6.083,"country":"Nederland"},
              {"name":"Zwolle","latitude":52.5169,"longitude":6.0831,"country":"Nederland"}
            ]}
        """.trimIndent()
        assertEquals(listOf("Zwolle"), search(json).search("Zwolle", "nl").map { it.name })
    }

    @Test
    fun `a name that the service sends back too long is cut before it is shown or stored`() {
        val json = """{"results":[{"name":"${"N".repeat(400)}","latitude":52.0,"longitude":5.0,"country":"${"C".repeat(400)}"}]}"""
        val place = search(json).search("Nn", "en").single()
        assertTrue(place.name.length <= PlaceSearch.MAX_NAME)
        assertTrue(place.detail.length <= PlaceSearch.MAX_DETAIL)
    }

    @Test
    fun `a name that is too short is not sent anywhere`() {
        val search = search(utrecht)
        assertEquals(emptyList(), search.search("", "nl"))
        assertEquals(emptyList(), search.search("  a ", "nl"))
        assertEquals(emptyList(), search.search("\n", "nl"))
        assertEquals(0, asked.size, "nothing left the phone")
        assertEquals(3, search.search("ab", "nl").size, "two letters are enough to ask")
    }

    @Test
    fun `an answer that is not JSON is refused and a network error stays an IOException`() {
        assertFailsWith<WeatherException> { search("<html>no</html>").search("Utrecht", "nl") }
        assertFailsWith<WeatherException> { search("[1,2]").search("Utrecht", "nl") }
        assertFailsWith<IOException> { PlaceSearch { throw IOException("offline") }.search("Utrecht", "nl") }
    }
}
