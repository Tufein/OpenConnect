// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M2 PR-C2: the HTTPS relay transport against a recording fake connection — the same seam style as the
 * home-server tests ([nl.tufein.openconnect.core.privacy.NetworkUrlRegisterTest]). No socket is opened; the
 * fake records what the transport set on the connection and answers the status and body each test chooses.
 */
class UrlConnectionSyncTransportTest {

    /** A recording `HttpURLConnection`: captures method, headers, body and redirect policy; answers from memory. */
    private class RecordingConnection(url: URL, var status: Int, var body: ByteArray) : HttpURLConnection(url) {
        var recordedMethod: String = "GET"
            private set
        val headers = LinkedHashMap<String, String>()
        val sent = ByteArrayOutputStream()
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
        override fun getResponseCode(): Int = status
        override fun getResponseMessage(): String = "test"
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun getErrorStream(): InputStream? = null
        override fun getOutputStream(): OutputStream = sent
        override fun getHeaderFields(): Map<String, List<String>> = emptyMap()
        override fun setRequestMethod(method: String) {
            this.recordedMethod = method
        }

        override fun getRequestMethod(): String = recordedMethod
        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) headers[key] = value
        }

        override fun addRequestProperty(key: String?, value: String?) = setRequestProperty(key, value)
        override fun getRequestProperty(key: String?): String? = headers[key]
        override fun setFixedLengthStreamingMode(contentLength: Int) {}
    }

    private class FakeServer(var status: Int = 200, var body: String = "{}") {
        val connections = ArrayList<RecordingConnection>()
        val factory: (URL) -> HttpURLConnection = { url -> RecordingConnection(url, status, body.toByteArray()).also(connections::add) }
        fun single(): RecordingConnection = connections.single()
        fun transport(
            address: String? = "https://my-own-server.example:8443",
            token: String? = "a-phone-token",
            workspace: String? = "0123456789abcdef0123456789abcdef",
        ) = UrlConnectionSyncTransport(address = { address }, token = { token }, workspaceId = { workspace }, openConnection = factory)
    }

    @Test
    fun `listEnvelopes asks after and limit with the bearer and workspace headers, and never follows a redirect`() {
        val envelope = byteArrayOf(1, 2, 3, 4)
        val server = FakeServer(
            body = """{"items":[{"seq":41,"epoch":1,"sender_id":"aa","message_id":"bb","envelope_b64":"${Base64.getEncoder().encodeToString(envelope)}"}],"next_after":41}""",
        )
        val pulled = server.transport().listEnvelopes(after = 40L, limit = 100)
        assertEquals(listOf(RelayEnvelope(41L, envelope)), pulled)
        server.single().also { conn ->
            assertEquals("GET", conn.recordedMethod)
            assertEquals("https://my-own-server.example:8443/api/sync/envelopes?after=40&limit=100", conn.url.toString())
            assertEquals("Bearer a-phone-token", conn.headers["Authorization"])
            assertEquals("0123456789abcdef0123456789abcdef", conn.headers["X-Workspace-Id"])
            assertEquals(false, conn.redirectSetTo, "a redirect is never followed with the token")
            assertFalse(conn.instanceFollowRedirects)
            assertEquals(20_000, conn.connectTimeout)
            assertEquals(60_000, conn.readTimeout)
            assertTrue(conn.disconnected)
        }
    }

    @Test
    fun `postEnvelope maps 201 to a fresh seq and 200 duplicate to duplicate`() {
        val created = FakeServer(status = 201, body = """{"seq":7}""")
        assertEquals(PostResult(7L, false), created.transport().postEnvelope(byteArrayOf(9, 9)))
        created.single().also { conn ->
            assertEquals("POST", conn.recordedMethod)
            assertEquals("https://my-own-server.example:8443/api/sync/envelopes", conn.url.toString())
            assertEquals("application/octet-stream", conn.headers["Content-Type"])
            assertTrue(conn.sent.toByteArray().contentEquals(byteArrayOf(9, 9)))
        }

        val duplicate = FakeServer(status = 200, body = """{"duplicate":true,"seq":7}""")
        assertEquals(PostResult(7L, true), duplicate.transport().postEnvelope(byteArrayOf(9, 9)))
    }

    @Test
    fun `the status mapping keeps 403, 404, 409, 413, 422, redirects and 5xx apart`() {
        fun failure(status: Int): SyncTransportException {
            val server = FakeServer(status = status, body = """{"detail":"nope"}""")
            return assertFailsWith<SyncTransportException> { server.transport().postEnvelope(byteArrayOf(1)) }
        }
        assertEquals(SyncTransportFailure.FORBIDDEN, failure(403).failure)
        assertEquals(SyncTransportFailure.NOT_FOUND, failure(404).failure)
        assertEquals(SyncTransportFailure.REFUSED, failure(422).failure)
        assertEquals(422, failure(422).status)
        assertEquals(SyncTransportFailure.REFUSED, failure(409).failure)
        assertEquals(SyncTransportFailure.TOO_LARGE, failure(413).failure)
        assertEquals(SyncTransportFailure.REDIRECTED, failure(302).failure)
        assertEquals(SyncTransportFailure.SERVER_ERROR, failure(500).failure)

        // The kind is also kept where a caller whose engine swallowed the throw can still read it.
        val server = FakeServer(status = 403, body = "{}")
        val transport = server.transport()
        assertFailsWith<SyncTransportException> { transport.postEnvelope(byteArrayOf(1)) }
        assertEquals(SyncTransportFailure.FORBIDDEN, transport.lastFailure?.failure)
        assertFalse(server.single().instanceFollowRedirects)
    }

    @Test
    fun `a plain-http address is refused before any connection is opened, like the home-server seam`() {
        val server = FakeServer()
        val failure = assertFailsWith<SyncTransportException> {
            server.transport(address = "http://my-own-server.example").listEnvelopes(0L, 10)
        }
        assertEquals(SyncTransportFailure.REFUSED, failure.failure)
        assertTrue(server.connections.isEmpty(), "no connection was opened for the plain-http address")

        // A pasted full push address has its push path taken off, so the sync paths hang off the same base.
        val pushed = FakeServer(body = """{"items":[],"next_after":0}""")
        pushed.transport(address = "https://my-own-server.example:8443/api/phone/push").listEnvelopes(0L, 10)
        assertEquals("https://my-own-server.example:8443/api/sync/envelopes?after=0&limit=10", pushed.single().url.toString())
    }

    @Test
    fun `registerSender puts the promised JSON and putSlot and fetchSlots carry the opaque slot bytes`() {
        val registering = FakeServer(status = 201, body = """{"sender_id":"aa","pubkey_b64":"AA=="}""")
        registering.transport().registerSender("AABB", "AQID", 1u)
        registering.single().also { conn ->
            assertEquals("PUT", conn.recordedMethod)
            assertEquals("https://my-own-server.example:8443/api/sync/senders", conn.url.toString())
            assertEquals("application/json", conn.headers["Content-Type"])
            val sent = conn.sent.toString(Charsets.UTF_8)
            assertTrue("\"sender_id\":\"aabb\"" in sent, sent)
            assertTrue("\"pubkey_b64\":\"AQID\"" in sent, sent)
            assertTrue("\"epoch\":1" in sent, sent)
        }

        val slotBytes = ByteArray(SyncSlot.SLOT_SIZE) { it.toByte() }
        val putting = FakeServer(status = 201, body = """{"recipient_id":"aa","epoch":1}""")
        putting.transport().putSlot(slotBytes)
        putting.single().also { conn ->
            assertEquals("PUT", conn.recordedMethod)
            assertEquals("https://my-own-server.example:8443/api/sync/slots", conn.url.toString())
            assertEquals("application/octet-stream", conn.headers["Content-Type"])
            assertTrue(conn.sent.toByteArray().contentEquals(slotBytes))
        }

        val fetching = FakeServer(
            body = """{"items":[{"recipient_id":"AABB","epoch":1,"slot_b64":"${Base64.getEncoder().encodeToString(slotBytes)}"}]}""",
        )
        assertEquals(listOf(RelaySlot("aabb", 1u, slotBytes)), fetching.transport().fetchSlots(1u))
        assertEquals("https://my-own-server.example:8443/api/sync/slots?epoch=1", fetching.single().url.toString())
    }

    @Test
    fun `an unparsable success body is a bad reply, kept distinct from a network failure`() {
        val server = FakeServer(status = 200, body = "not json at all")
        val transport = server.transport()
        val failure = assertFailsWith<SyncTransportException> { transport.listEnvelopes(0L, 10) }
        assertEquals(SyncTransportFailure.BAD_REPLY, failure.failure)
        assertEquals(SyncTransportFailure.BAD_REPLY, transport.lastFailure?.failure)
    }
}
