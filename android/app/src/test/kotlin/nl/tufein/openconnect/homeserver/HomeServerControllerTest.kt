package nl.tufein.openconnect.homeserver

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.homeserver.AddressProblem
import nl.tufein.openconnect.core.homeserver.HomeServerHttp
import nl.tufein.openconnect.core.homeserver.HomeServerReply
import nl.tufein.openconnect.core.homeserver.PushLedger
import nl.tufein.openconnect.core.homeserver.PushOutcome
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.31.0 (J3): the card's controller. Nothing goes out until an HTTPS address and a token are stored and the person
 * sends or switches on; another server starts from nothing; *Forget server* leaves nothing behind.
 */
class HomeServerControllerTest {
    private val today = LocalDate.of(2026, 11, 28)
    private val now = Instant.parse("2026-11-28T21:45:00Z")

    private class MemorySettings(override val canStoreToken: Boolean = true) : HomeServerSettings {
        override var address: String? = null
        override var token: String? = null
            set(value) {
                field = if (canStoreToken) value?.trim()?.takeIf { it.isNotBlank() } else null
            }
        override var on: Boolean = false
        override var ledger: String? = null
        override var lastOkMs: Long = 0L
    }

    private class Server(var status: Int = 200) : HomeServerHttp {
        val requests = mutableListOf<Triple<String, String, String>>()

        override fun post(url: String, token: String, gzipJson: ByteArray): HomeServerReply {
            requests += Triple(url, token, GZIPInputStream(gzipJson.inputStream()).readBytes().toString(Charsets.UTF_8))
            return HomeServerReply(status, """{"activities":{"new":1,"updated":0,"already_there":0}}""")
        }
    }

    private val repo = InMemoryRepository().apply {
        upsertActivity(Activity(id = "a1", name = "Run", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-27T07:00:00Z"), durationS = 1800.0, distanceM = 5000.0))
    }

    private fun controller(settings: HomeServerSettings, server: Server) = HomeServerController(
        repo = repo, http = server, settings = settings, scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined,
        today = { today }, now = { now },
    )

    @Test
    fun `an address that is not https is refused and nothing is stored`() {
        val settings = MemorySettings()
        val c = controller(settings, Server())
        c.act(HomeServerAction.Save("http://home.example", "token-123"))
        assertEquals(AddressProblem.NOT_HTTPS, c.state.value.problem)
        assertNull(settings.address)
        assertNull(settings.token)
        assertFalse(c.state.value.ready)
    }

    @Test
    fun `a good address and a token make it ready, and a blank token keeps the stored one`() {
        val settings = MemorySettings()
        val c = controller(settings, Server())
        c.act(HomeServerAction.Save("https://home.example/", "token-123"))
        assertEquals("home.example", c.state.value.host)
        assertTrue(c.state.value.ready)
        assertNull(c.state.value.problem)
        c.act(HomeServerAction.Save("https://home.example/", ""))
        assertEquals("token-123", settings.token)
    }

    @Test
    fun `nothing goes out until the person sends or switches on`() {
        val settings = MemorySettings()
        val server = Server()
        val c = controller(settings, server)
        c.act(HomeServerAction.Save("https://home.example", "token-123"))
        c.autoPush()
        assertTrue(server.requests.isEmpty(), "a sync does not push while the switch is off")

        c.act(HomeServerAction.SendNow)
        assertEquals(1, server.requests.size, "Send now works with the switch off")
        val (url, token, body) = server.requests.single()
        assertEquals("https://home.example/api/phone/push", url)
        assertEquals("token-123", token)
        assertTrue("\"a1\"" in body)
        assertEquals(PushOutcome.SENT, c.state.value.last?.outcome)
        assertEquals(now, c.state.value.lastOk)
    }

    @Test
    fun `switching on pushes at once and after every sync, and only what is new`() {
        val settings = MemorySettings()
        val server = Server()
        val c = controller(settings, server)
        c.act(HomeServerAction.Switch(true))
        assertFalse(settings.on, "not without an address and a token")

        c.act(HomeServerAction.Save("https://home.example", "token-123"))
        c.act(HomeServerAction.Switch(true))
        assertTrue(settings.on)
        assertEquals(1, server.requests.size)
        repo.upsertActivity(Activity(id = "a2", startTime = Instant.parse("2026-11-28T18:00:00Z")))
        c.autoPush()
        assertEquals(2, server.requests.size)
        assertTrue("\"a2\"" in server.requests.last().third && "\"a1\"" !in server.requests.last().third)
    }

    @Test
    fun `send everything again forgets the ledger, and another server starts from nothing`() {
        val settings = MemorySettings()
        val server = Server()
        val c = controller(settings, server)
        c.act(HomeServerAction.Save("https://home.example", "token-123"))
        c.act(HomeServerAction.SendNow)
        assertEquals(setOf("a1"), PushLedger.decode(settings.ledger).sentIds)

        c.act(HomeServerAction.SendAllAgain)
        assertTrue("\"a1\"" in server.requests.last().third)

        c.act(HomeServerAction.Save("https://other.example", ""))
        assertNull(settings.ledger, "a new server has had nothing yet")
        assertNull(c.state.value.last)
        assertEquals("token-123", settings.token)
    }

    @Test
    fun `a refused token is shown and nothing counts as sent`() {
        val settings = MemorySettings()
        val c = controller(settings, Server(status = 401))
        c.act(HomeServerAction.Save("https://home.example", "wrong"))
        val result = runBlocking { c.push(force = true) }
        assertEquals(PushOutcome.BAD_TOKEN, result?.outcome)
        assertEquals(PushOutcome.BAD_TOKEN, c.state.value.last?.outcome)
        assertEquals(emptySet(), PushLedger.decode(settings.ledger).sentIds)
        assertNull(c.state.value.lastOk)
    }

    @Test
    fun `forget leaves nothing behind`() {
        val settings = MemorySettings()
        val c = controller(settings, Server())
        c.act(HomeServerAction.Save("https://home.example", "token-123"))
        c.act(HomeServerAction.Switch(true))
        c.act(HomeServerAction.Forget)
        assertNull(settings.address)
        assertNull(settings.token)
        assertNull(settings.ledger)
        assertFalse(settings.on)
        assertEquals(0L, settings.lastOkMs)
        assertEquals(HomeServerUi(), c.state.value)
    }

    @Test
    fun `a phone that cannot keep the token encrypted never becomes ready`() {
        val settings = MemorySettings(canStoreToken = false)
        val c = controller(settings, Server())
        c.act(HomeServerAction.Save("https://home.example", "token-123"))
        assertFalse(c.state.value.canStoreToken)
        assertFalse(c.state.value.ready)
        assertNull(runBlocking { c.push(force = true) })
    }
}
