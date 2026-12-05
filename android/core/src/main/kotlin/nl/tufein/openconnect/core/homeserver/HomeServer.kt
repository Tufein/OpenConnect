package nl.tufein.openconnect.core.homeserver

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.Backup
import nl.tufein.openconnect.core.Repository
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

/**
 * v1.31.0 (J3): the phone writes to the person's own OpenConnect server.
 *
 * Off until the person types the server's address and its phone token and switches it on. Then, after every sync that
 * brought something new, the app sends what the server has not had yet, in the open format of `docs/OPEN-FORMAT.md`
 * (only the activities with their tracks, the days and the nights) to `POST /api/phone/push`, gzip-compressed, with the
 * token as `Authorization: Bearer`. Only HTTPS, and a redirect is never followed, so the token cannot be sent anywhere
 * in plain text. The server's rules are in `src/openconnect/services/phone_push.py`; the guide is `docs/HOME-SERVER.md`.
 */
const val PUSH_PATH = "/api/phone/push"

enum class AddressProblem { EMPTY, NOT_HTTPS, NO_HOST, HAS_LOGIN, HAS_QUERY }

sealed interface AddressCheck {
    /** [pushUrl] is where the data goes; [host] is what the card and the privacy page name. */
    data class Ok(val pushUrl: String, val host: String) : AddressCheck

    data class Bad(val problem: AddressProblem) : AddressCheck
}

object HomeServerAddress {
    /**
     * The push address for what the person typed: the server's own HTTPS address (also one under a path, for a server
     * behind a reverse proxy at a sub-folder), or the full push address pasted from the guide.
     */
    fun check(typed: String): AddressCheck {
        val text = typed.trim().trimEnd('/')
        if (text.isEmpty()) return AddressCheck.Bad(AddressProblem.EMPTY)
        val uri = try {
            URI(text)
        } catch (_: URISyntaxException) {
            return AddressCheck.Bad(AddressProblem.NO_HOST)
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return AddressCheck.Bad(AddressProblem.NOT_HTTPS)
        if (uri.rawUserInfo != null) return AddressCheck.Bad(AddressProblem.HAS_LOGIN)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return AddressCheck.Bad(AddressProblem.NO_HOST)
        if (uri.rawQuery != null || uri.rawFragment != null) return AddressCheck.Bad(AddressProblem.HAS_QUERY)
        val base = text.removeSuffix(PUSH_PATH).trimEnd('/')
        return AddressCheck.Ok("$base$PUSH_PATH", host)
    }
}

/** What the server answered: its status and (at most 64 KB of) its body. */
data class HomeServerReply(val status: Int, val body: String = "")

/** The one network seam: tests answer from memory, the app uses [UrlConnectionHomeServerHttp]. */
fun interface HomeServerHttp {
    @Throws(IOException::class)
    fun post(url: String, token: String, gzipJson: ByteArray): HomeServerReply
}

/**
 * HTTPS POST with the token as a bearer header. A redirect is reported, never followed: it could lead to plain HTTP.
 * [openConnection] is a seam for tests: production uses the real [URL.openConnection].
 */
class UrlConnectionHomeServerHttp(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : HomeServerHttp {
    override fun post(url: String, token: String, gzipJson: ByteArray): HomeServerReply {
        require(url.startsWith("https://")) { "Only HTTPS addresses are allowed" }
        val connection = openConnection(URL(url))
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Content-Encoding", "gzip")
            connection.setRequestProperty("User-Agent", "Cercis")
            connection.setFixedLengthStreamingMode(gzipJson.size)
            connection.outputStream.use { it.write(gzipJson) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (out.size() < MAX_REPLY) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: ""
            return HomeServerReply(status, body)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MAX_REPLY = 64 * 1024
    }
}

/**
 * What has gone to the server: the ids of the activities it has, and the first day to send again next time (the days
 * and nights of the last [HomeServerPush.DAYS_AGAIN] days are sent each time, because a day fills up as it goes and a
 * night arrives the morning after). Null [daysFrom] means nothing was sent yet: the first push sends all days.
 */
data class PushLedger(val sentIds: Set<String> = emptySet(), val daysFrom: LocalDate? = null) {
    fun encode(): String = buildJsonObject {
        put("ids", JsonArray(sentIds.sorted().map(::JsonPrimitive)))
        daysFrom?.let { put("daysFrom", it.toString()) }
    }.toString()

    companion object {
        /** An empty ledger for nothing stored or a damaged text: then everything is sent again, which the server takes calmly. */
        fun decode(text: String?): PushLedger {
            if (text.isNullOrBlank()) return PushLedger()
            return try {
                val o = Json.parseToJsonElement(text).jsonObject
                PushLedger(
                    sentIds = o["ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty(),
                    daysFrom = o["daysFrom"]?.jsonPrimitive?.contentOrNull?.let(LocalDate::parse),
                )
            } catch (_: Exception) {
                PushLedger()
            }
        }
    }
}

enum class PushOutcome {
    /** Everything new went across. */
    SENT,

    /** There was nothing the server did not have. */
    NOTHING_NEW,

    /** The server said the token is wrong (401 or 403). */
    BAD_TOKEN,

    /** 404: no OpenConnect at that address, a server older than v1.31.0, or no phone token set on it. */
    NOT_FOUND,

    /** The server answered with a redirect; the app does not follow one with the token. */
    REDIRECTED,

    /** One activity is larger than the server accepts. */
    TOO_LARGE,

    /** The server could not read what was sent (400). */
    REFUSED,

    /** The server had an error of its own (5xx or another status). */
    SERVER_ERROR,

    /** No answer: no network, the server is off, or its certificate is not trusted. */
    NETWORK,
}

/**
 * The result of one push. [ledger] is what to store whatever happened: batches that went across stay sent, so a push
 * that broke off half-way does not start from the beginning. [remaining] is how many activities are left for the next
 * push when this one stopped at its limit or on an error.
 */
data class PushResult(
    val outcome: PushOutcome,
    val ledger: PushLedger,
    val activities: Int = 0,
    val days: Int = 0,
    val nights: Int = 0,
    val remaining: Int = 0,
    val status: Int? = null,
    /** From the server's answers: new there, and already there from another source (and so not doubled). */
    val serverNew: Int = 0,
    val serverAlreadyThere: Int = 0,
)

class HomeServerPush(private val repo: Repository, private val http: HomeServerHttp) {
    fun run(pushUrl: String, token: String, ledger: PushLedger, today: LocalDate, now: Instant = Instant.now()): PushResult {
        val pending = repo.listActivities(limit = Int.MAX_VALUE).filter { it.id !in ledger.sentIds }.sortedByDescending { it.startTime }
        val from = ledger.daysFrom ?: FAR_PAST
        val days = repo.listDaily(from, today)
        val nights = repo.listSleep(from, today)
        if (pending.isEmpty() && days.isEmpty() && nights.isEmpty()) return PushResult(PushOutcome.NOTHING_NEW, ledger)

        var sent = ledger.sentIds
        var daysFrom = ledger.daysFrom
        var index = 0
        var size = BATCH
        var batches = 0
        var daysSent = false
        var serverNew = 0
        var serverThere = 0
        fun result(outcome: PushOutcome, status: Int? = null) = PushResult(
            outcome = outcome,
            ledger = PushLedger(sent, daysFrom),
            activities = sent.size - ledger.sentIds.size,
            days = if (daysSent) days.size else 0,
            nights = if (daysSent) nights.size else 0,
            remaining = pending.size - index,
            status = status,
            serverNew = serverNew,
            serverAlreadyThere = serverThere,
        )

        while ((index < pending.size || !daysSent) && batches < MAX_BATCHES) {
            val slice = pending.subList(index, minOf(index + size, pending.size))
            val full = slice.mapNotNull { repo.getActivity(it.id) }
            val body = gzip(
                Backup.writePart(full, if (daysSent) emptyList() else days, if (daysSent) emptyList() else nights, now),
            )
            val reply = try {
                http.post(pushUrl, token, body)
            } catch (_: IOException) {
                return result(PushOutcome.NETWORK)
            }
            when (reply.status) {
                in 200..299 -> {
                    sent = sent + slice.map { it.id }
                    index += slice.size
                    if (!daysSent) {
                        daysSent = true
                        daysFrom = today.minusDays(DAYS_AGAIN)
                    }
                    counts(reply.body)?.let { (new, there) ->
                        serverNew += new
                        serverThere += there
                    }
                    batches++
                }
                // Too large: fewer activities per request, down to one. One activity that is too large stops the push.
                413 -> if (slice.size > 1) size = maxOf(1, slice.size / 2) else return result(PushOutcome.TOO_LARGE, 413)
                401, 403 -> return result(PushOutcome.BAD_TOKEN, reply.status)
                404 -> return result(PushOutcome.NOT_FOUND, 404)
                in 300..399 -> return result(PushOutcome.REDIRECTED, reply.status)
                400, 422 -> return result(PushOutcome.REFUSED, reply.status)
                else -> return result(PushOutcome.SERVER_ERROR, reply.status)
            }
        }
        return result(PushOutcome.SENT)
    }

    /** The server's counts of new and already-there activities, or null for an answer it did not write. */
    private fun counts(body: String): Pair<Int, Int>? = try {
        val activities = Json.parseToJsonElement(body).jsonObject.getValue("activities").jsonObject
        (activities["new"]?.jsonPrimitive?.intOrNull ?: 0) to (activities["already_there"]?.jsonPrimitive?.intOrNull ?: 0)
    } catch (_: Exception) {
        null
    }

    companion object {
        /** Activities per request: with their tracks about a megabyte of JSON, a tenth of that compressed. */
        const val BATCH = 20

        /** Requests per push: 500 activities at most; the rest goes next time, so a first push does not run for an hour. */
        const val MAX_BATCHES = 25

        /** The days and nights of the last two days go again each time. */
        const val DAYS_AGAIN = 2L

        private val FAR_PAST: LocalDate = LocalDate.of(1970, 1, 1)

        fun gzip(text: String): ByteArray {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            return out.toByteArray()
        }
    }
}
