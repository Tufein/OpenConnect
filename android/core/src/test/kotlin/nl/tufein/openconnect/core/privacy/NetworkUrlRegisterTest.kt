package nl.tufein.openconnect.core.privacy

import nl.tufein.openconnect.core.garmin.GarminHttp
import nl.tufein.openconnect.core.garmin.GarminResponse
import nl.tufein.openconnect.core.garmin.PersonalApiClient
import nl.tufein.openconnect.core.garmin.UrlConnectionGarminHttp
import nl.tufein.openconnect.core.homeserver.AddressCheck
import nl.tufein.openconnect.core.homeserver.AddressProblem
import nl.tufein.openconnect.core.homeserver.HomeServerAddress
import nl.tufein.openconnect.core.homeserver.UrlConnectionHomeServerHttp
import nl.tufein.openconnect.core.oura.OuraAuth
import nl.tufein.openconnect.core.oura.OuraClient
import nl.tufein.openconnect.core.oura.OuraHttp
import nl.tufein.openconnect.core.oura.OuraResponse
import nl.tufein.openconnect.core.oura.OuraStore
import nl.tufein.openconnect.core.oura.OuraTokens
import nl.tufein.openconnect.core.oura.UrlConnectionOuraHttp
import nl.tufein.openconnect.core.reports.AnthropicReportProvider
import nl.tufein.openconnect.core.reports.GeminiReportProvider
import nl.tufein.openconnect.core.reports.HttpResult
import nl.tufein.openconnect.core.reports.HttpTransport
import nl.tufein.openconnect.core.reports.UrlConnectionTransport
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.core.sync.UrlConnectionSyncTransport
import nl.tufein.openconnect.core.updates.UpdateHttp
import nl.tufein.openconnect.core.updates.UrlConnectionUpdateHttp
import nl.tufein.openconnect.core.updates.get
import nl.tufein.openconnect.core.updates.parseRelease
import nl.tufein.openconnect.core.weather.OpenMeteo
import nl.tufein.openconnect.core.weather.PlaceSearch
import nl.tufein.openconnect.core.weather.UrlConnectionWeatherHttp
import nl.tufein.openconnect.core.weather.WeatherHttp
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The privacy register says which host each subject may reach. [NetworkSeamTest] checks that the seams exist and serve a
 * subject; this test builds the addresses each seam really opens and holds them against that register, then pins the
 * redirect policy of every concrete seam.
 *
 * What the concrete seams do with a redirect (checked in [eachSeamKeepsItsDocumentedRedirectPolicy]):
 * - Garmin, Oura and the AI transport leave `HttpURLConnection`'s own default, which is to follow;
 * - the person's own server and Open-Meteo switch following off (a redirect could lead off the host they named);
 * - the updater switches following on, because GitHub answers a release-asset download with a redirect to
 *   `objects.githubusercontent.com`, which the register now names.
 *
 * The home server is the one exception in the register: its host is the address the person typed, so [PrivacyPlace]
 * has no fixed entry for it. This test pins that the push really goes to that typed host and nothing else.
 */
class NetworkUrlRegisterTest {
    @Test
    fun everyUrlASeamOpensIsHttpsAndOnARegisteredHost() {
        val urlsBySubject = linkedMapOf(
            PrivacySubject.GARMIN to garminUrls(),
            PrivacySubject.OURA to ouraUrls(),
            PrivacySubject.CLAUDE to aiUrls(anthropic = true),
            PrivacySubject.GEMINI to aiUrls(anthropic = false),
            PrivacySubject.GITHUB to updaterUrls(),
            PrivacySubject.WEATHER to weatherUrls(),
        )

        for ((subject, urls) in urlsBySubject) {
            assertTrue(urls.isNotEmpty(), "no URL was recorded for ${subject.key}")
            val registered = PrivacyRegister.bySubject.getValue(subject)
                .operations.flatMap { it.destination.hosts }
                .toSet()
            assertTrue(registered.isNotEmpty(), "${subject.key} has no registered host")
            for (url in urls) {
                // A negative plain-http check: every address the app builds is HTTPS.
                assertTrue(url.startsWith("https://"), "${subject.key} opened a non-HTTPS URL: $url")
                val host = URI(url).host
                assertTrue(
                    host in registered,
                    "${subject.key} opened $host, which its register entry does not name: $url",
                )
            }
        }
    }

    @Test
    fun yourOwnServerGoesOnlyToTheAddressYouTyped() {
        val typed = "https://my-own-server.example:8443"
        val check = HomeServerAddress.check(typed) as AddressCheck.Ok
        assertEquals("my-own-server.example", check.host)
        assertEquals("https://my-own-server.example:8443/api/phone/push", check.pushUrl)
        assertTrue(
            PrivacyRegister.hostsFor(PrivacyPlace.OWN_SERVER).isEmpty(),
            "the person's own host is theirs, so the register must not claim a fixed one",
        )
    }

    @Test
    fun eachSeamKeepsItsDocumentedRedirectPolicy() {
        val garmin = connections("{}")
        UrlConnectionGarminHttp(openConnection = garmin.factory)
            .send("GET", "https://personal.connectapi.garmin.com/usersummary-service/v2/dailysummaries", emptyMap(), 1_000)
        garmin.single().also {
            assertEquals("personal.connectapi.garmin.com", it.url.host)
            assertNull(it.redirectSetTo, "Garmin leaves the redirect choice at the HttpURLConnection default")
            assertTrue(it.instanceFollowRedirects, "the HttpURLConnection default is to follow")
            assertTrue(it.disconnected)
        }

        val oura = connections("{}")
        UrlConnectionOuraHttp(openConnection = oura.factory)
            .send("GET", "https://api.ouraring.com/v2/usercollection/daily_activity", emptyMap(), null, 1_000)
        oura.single().also {
            assertEquals("api.ouraring.com", it.url.host)
            assertNull(it.redirectSetTo, "Oura leaves the redirect choice at the HttpURLConnection default")
            assertTrue(it.instanceFollowRedirects, "the HttpURLConnection default is to follow")
            assertTrue(it.disconnected)
        }

        val ai = connections("{}")
        UrlConnectionTransport(openConnection = ai.factory)
            .post("https://api.anthropic.com/v1/messages", emptyMap(), "{}", 1_000)
        ai.single().also {
            assertEquals("api.anthropic.com", it.url.host)
            assertNull(it.redirectSetTo, "the AI transport leaves the redirect choice at the HttpURLConnection default")
            assertTrue(it.instanceFollowRedirects, "the HttpURLConnection default is to follow")
            assertTrue(it.disconnected)
        }

        val homeServer = connections("{}")
        UrlConnectionHomeServerHttp(openConnection = homeServer.factory)
            .post("https://my-own-server.example/api/phone/push", "token", ByteArray(0))
        homeServer.single().also {
            assertEquals("my-own-server.example", it.url.host)
            assertEquals(false, it.redirectSetTo, "the home server never follows a redirect with its token")
            assertFalse(it.instanceFollowRedirects)
            assertTrue(it.disconnected)
        }

        // M2 PR-C2: the sync relay transport rides the same typed address and the same token, so it takes the
        // same redirect rule — and it is the HOME_SERVER subject's seam in the register.
        val sync = connections("""{"seq":1}""")
        UrlConnectionSyncTransport(
            address = { "https://my-own-server.example" },
            token = { "token" },
            workspaceId = { "0123456789abcdef0123456789abcdef" },
            openConnection = sync.factory,
        ).postEnvelope(byteArrayOf(1))
        sync.single().also {
            assertEquals("my-own-server.example", it.url.host)
            assertEquals("/api/sync/envelopes", it.url.path)
            assertEquals(false, it.redirectSetTo, "the sync transport never follows a redirect with its token")
            assertFalse(it.instanceFollowRedirects)
            assertTrue(it.disconnected)
        }

        val weather = connections("{}")
        UrlConnectionWeatherHttp(openConnection = weather.factory)
            .get("https://api.open-meteo.com/v1/forecast?latitude=52.09&longitude=5.12")
        weather.single().also {
            assertEquals("api.open-meteo.com", it.url.host)
            assertEquals(false, it.redirectSetTo, "Open-Meteo requests never follow a redirect")
            assertFalse(it.instanceFollowRedirects)
            assertTrue(it.disconnected)
        }

        val updater = connections("")
        UrlConnectionUpdateHttp(openConnection = updater.factory)
            .get("https://github.com/Tufein/OpenConnect/releases/download/v2.2.0/openconnect-v2.2.0.apk")
        updater.single().also {
            assertEquals("github.com", it.url.host)
            assertEquals(true, it.redirectSetTo, "the updater follows GitHub's asset redirect")
            assertTrue(it.instanceFollowRedirects)
            assertTrue(it.disconnected)
        }
        assertTrue(
            "objects.githubusercontent.com" in PrivacyRegister.hostsFor(PrivacyPlace.GITHUB),
            "the updater follows GitHub's redirect, so the register must name the asset host",
        )
    }

    @Test
    fun theSeamsThatAcceptATypedOrFixedAddressRefusePlainHttp() {
        val factory: (URL) -> HttpURLConnection = { error("no connection should be opened for a plain-http address") }
        assertFailsWith<IllegalArgumentException> {
            UrlConnectionHomeServerHttp(openConnection = factory).post("http://my-own-server.example/api/phone/push", "token", ByteArray(0))
        }
        assertFailsWith<SyncTransportException> {
            UrlConnectionSyncTransport(
                address = { "http://my-own-server.example" },
                token = { "token" },
                workspaceId = { "0123456789abcdef0123456789abcdef" },
                openConnection = factory,
            ).postEnvelope(byteArrayOf(1))
        }
        assertFailsWith<IllegalArgumentException> {
            UrlConnectionWeatherHttp(openConnection = factory).get("http://api.open-meteo.com/v1/forecast")
        }
        assertFailsWith<IllegalArgumentException> {
            UrlConnectionUpdateHttp(openConnection = factory).get("http://github.com/Tufein/OpenConnect/releases/download/v2.2.0/x.apk")
        }
        assertEquals(
            AddressProblem.NOT_HTTPS,
            (HomeServerAddress.check("http://my-own-server.example") as AddressCheck.Bad).problem,
        )
    }

    private fun garminUrls(): List<String> {
        val urls = mutableListOf<String>()
        val http = GarminHttp { _, url, _, _ ->
            urls += url
            when {
                url.endsWith(PersonalApiClient.TOKEN_PATH) -> GarminResponse(200, "token-0123456789abcdef".toByteArray())
                "/download-service/" in url -> GarminResponse(200, byteArrayOf(1))
                else -> GarminResponse(200, "{}".toByteArray())
            }
        }
        val client = PersonalApiClient(http, apiKey = { "key" }, clock = { Instant.parse("2026-12-05T12:00:00Z") })
        client.verify()
        client.getJson("/usersummary-service/v2/dailysummaries", listOf("startDate" to "2026-11-01", "endDate" to "2026-11-02"))
        client.download("/download-service/files/activity/1")
        return urls
    }

    private fun ouraUrls(): List<String> {
        val urls = mutableListOf<String>()
        val http = OuraHttp { _, url, _, _, _ ->
            urls += url
            if (url == OuraAuth.TOKEN_URL) {
                OuraResponse(200, """{"access_token":"access-1","expires_in":86400,"refresh_token":"refresh-1"}""")
            } else {
                OuraResponse(200, """{"data":[],"next_token":null}""")
            }
        }
        val store = MemoryStore()
        val auth = OuraAuth(http, store) { Instant.parse("2026-12-05T12:00:00Z") }
        val authorize = auth.begin()
        // The browser opens this address; the app only builds it. It is still a URL the Oura subject leads to.
        urls += authorize
        val state = OuraAuth.params(authorize).getValue("state")
        auth.finish("openconnect://oura?code=code-1&state=$state")
        val client = OuraClient(http, auth)
        client.documents("daily_activity", "2026-11-01", "2026-11-02")
        client.latestBattery()
        return urls
    }

    private fun aiUrls(anthropic: Boolean): List<String> {
        val urls = mutableListOf<String>()
        val body = if (anthropic) {
            """{"content":[{"type":"text","text":"OK"}]}"""
        } else {
            """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
        }
        val transport = HttpTransport { url, _, _, _ ->
            urls += url
            HttpResult(200, emptyMap(), body)
        }
        if (anthropic) {
            AnthropicReportProvider("key", transport).checkKey()
        } else {
            GeminiReportProvider("key", transport).checkKey()
        }
        return urls
    }

    private fun updaterUrls(): List<String> {
        val urls = mutableListOf<String>()
        val release = assertNotNull(
            parseRelease(
                """
                {"tag_name":"v2.2.0","body":"","prerelease":false,"draft":false,
                 "assets":[
                   {"name":"openconnect-v2.2.0.apk","size":12345678,
                    "browser_download_url":"https://github.com/Tufein/OpenConnect/releases/download/v2.2.0/openconnect-v2.2.0.apk"},
                   {"name":"openconnect-v2.2.0.apk.sha256","size":65,
                    "browser_download_url":"https://github.com/Tufein/OpenConnect/releases/download/v2.2.0/openconnect-v2.2.0.apk.sha256"}
                 ]}
                """.trimIndent(),
            ),
        )
        val http = UpdateHttp { url, _ ->
            urls += url
            if (url.endsWith(".sha256")) "0".repeat(64).toByteArray() else ByteArray(0)
        }
        // The same address UpdateController asks for the release list.
        http.get("https://api.github.com/repos/Tufein/OpenConnect/releases/latest")
        http.get(release.apkUrl)
        http.get(assertNotNull(release.checksumUrl))
        return urls
    }

    private fun weatherUrls(): List<String> {
        val urls = mutableListOf<String>()
        val http = WeatherHttp { url ->
            urls += url
            when {
                "geocoding-api" in url -> """{"results":[]}"""
                else -> """{"current":{"time":"2026-12-05T12:00","temperature_2m":7.5}}"""
            }.toByteArray()
        }
        OpenMeteo(http).fetch(52.09, 5.12, 1_764_936_000L)
        PlaceSearch(http).search("Utrecht", "nl")
        return urls
    }

    private class MemoryStore : OuraStore {
        override val canStoreSecrets = true
        override var clientId: String? = "client-1"
        override var clientSecret: String? = "secret-FAKE"
        override var redirectUri: String = OuraAuth.DEFAULT_REDIRECT
        override var tokens: OuraTokens? = null
        override var pendingLogin: String? = null
    }

    /** A recording `HttpURLConnection`: it answers 200 from memory and keeps what the seam set on it. */
    private class RecordingConnection(url: URL, private val body: ByteArray) : HttpURLConnection(url) {
        var redirectSetTo: Boolean? = null
            private set
        private var follow = true
        var disconnected = false
            private set

        override fun connect() {}
        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false
        override fun setInstanceFollowRedirects(followRedirects: Boolean) {
            redirectSetTo = followRedirects
            follow = followRedirects
        }

        override fun getInstanceFollowRedirects(): Boolean = follow
        override fun getResponseCode(): Int = 200
        override fun getResponseMessage(): String = "OK"
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun getErrorStream(): InputStream? = null
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getHeaderFields(): Map<String, List<String>> = emptyMap()
        override fun setRequestMethod(method: String) {}
        override fun getRequestMethod(): String = "GET"
        override fun setRequestProperty(key: String?, value: String?) {}
        override fun addRequestProperty(key: String?, value: String?) {}
        override fun getRequestProperty(key: String?): String? = null
        override fun setFixedLengthStreamingMode(contentLength: Long) {}
        override fun setFixedLengthStreamingMode(contentLength: Int) {}
    }

    private class Connections(val factory: (URL) -> HttpURLConnection, private val list: MutableList<RecordingConnection>) {
        fun single(): RecordingConnection = list.single()
    }

    private fun connections(body: String): Connections {
        val list = mutableListOf<RecordingConnection>()
        return Connections({ url -> RecordingConnection(url, body.toByteArray()).also(list::add) }, list)
    }
}
