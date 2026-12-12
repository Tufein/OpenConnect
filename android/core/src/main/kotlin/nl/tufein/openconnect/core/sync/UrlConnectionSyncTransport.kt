// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.homeserver.AddressCheck
import nl.tufein.openconnect.core.homeserver.HomeServerAddress
import nl.tufein.openconnect.core.homeserver.PUSH_PATH
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Why a relay call failed — the distinct kinds the app's device-sync outcome is drawn from. The engine keeps
 * its C1 behaviour for every kind (a failed post stops the batch, a failed fetch aborts the round); the kind is
 * what the caller reads back through [RelayTransport.lastFailure] or the thrown exception to report honestly.
 */
enum class SyncTransportFailure {
    /** No answer: no network, the server is off, or its certificate is not trusted. Retry next tick. */
    NETWORK,

    /** The relay answered with a redirect; the app never follows one with its token. Retry next tick. */
    REDIRECTED,

    /** 404: no sync relay at that address, or no phone token set on the server. Retry next tick (the outcome names it). */
    NOT_FOUND,

    /** 413: one envelope is larger than the relay accepts (25 MiB). Retry next tick, where the same record goes again. */
    TOO_LARGE,

    /** 403: the relay does not know this sender yet. On our own envelope that is a bootstrap/programming fault. */
    FORBIDDEN,

    /** 422 (or a 409 registration/slot conflict): the relay refused the bytes. On our own envelope, visible programming fault. */
    REFUSED,

    /** The relay answered, but not with what the protocol promises (5xx, or an unparsable 2xx body). Retry next tick. */
    SERVER_ERROR,

    /** A 2xx body that does not parse as the promised JSON, or a reply past the size cap. Retry next tick. */
    BAD_REPLY,
}

/** A relay call failed, with the [failure] kind the caller maps to its outcome, and the HTTP [status] when there was one. */
class SyncTransportException(
    val failure: SyncTransportFailure,
    val status: Int? = null,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/** One slot as the relay lists it: who it is for, its epoch and its opaque 232 bytes. */
data class RelaySlot(val recipientIdHex: String, val epoch: UInt, val slot: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is RelaySlot && recipientIdHex == other.recipientIdHex && epoch == other.epoch && slot.contentEquals(other.slot)

    override fun hashCode(): Int = 31 * recipientIdHex.hashCode() + 31 * epoch.hashCode() + slot.contentHashCode()
}

/**
 * What device bootstrap needs beyond the engine's two calls (M2 PR-C2): registering this sender and fetching or
 * putting per-device key slots. [lastFailure] is the failure the most recent call threw, kept so a caller whose
 * engine swallowed the exception (the engine turns a failed post into `pushFailed`) can still tell a 403 refusal
 * from a network hiccup.
 */
interface RelayTransport : SyncTransport {
    val lastFailure: SyncTransportException?

    /** `PUT /api/sync/senders`: 201 for a new sender, 200 for the same pubkey again, 409 for a different one. */
    fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt)

    /** `PUT /api/sync/slots`: the 232 opaque slot bytes; 201 new, 200 identical again, 409 a different slot. */
    fun putSlot(slot: ByteArray)

    /** `GET /api/sync/slots?epoch=…`: every slot the relay holds for that epoch, as opaque bytes. */
    fun fetchSlots(epoch: UInt): List<RelaySlot>
}

/**
 * The relay endpoints of PR-B over HTTPS (M2 PR-C2), shaped exactly like the home-server seam it sits beside:
 * the address is the one the person typed (validated by [HomeServerAddress], HTTPS only, a pasted full push
 * address has its push path taken off), the token is the existing home-server phone token, a redirect is reported
 * and never followed so the token cannot be sent anywhere in plain text, and timeouts are the home-server ones
 * (20 s connect, 60 s read). No new HTTP stack and no new address rules: the check above is the whole rule.
 *
 * Error mapping (status → [SyncTransportFailure], every row thrown as [SyncTransportException] and also kept in
 * [lastFailure]):
 *
 * | status | kind | caller treats it as |
 * |---|---|---|
 * | 2xx as documented | — | success (a 200 duplicate post included) |
 * | 300–399 | REDIRECTED | retry next tick |
 * | 403 | FORBIDDEN | rejected: own envelope/slot from an unregistered sender — a bootstrap fault, never silent success |
 * | 404 | NOT_FOUND | relay not found (no token set on the server looks exactly like this) |
 * | 409 | REFUSED | rejected: sender or slot already exists with different bytes |
 * | 413 | TOO_LARGE | retry next tick (the batch already stopped; the record is sent again later) |
 * | 422 | REFUSED | rejected: bad signature/version/epoch-rollback or malformed bytes — a programming fault on our own bytes |
 * | other (5xx…) | SERVER_ERROR | retry next tick |
 * | no answer ([IOException]) | NETWORK | retry next tick |
 * | 2xx with an unparsable/oversized body | BAD_REPLY | retry next tick |
 *
 * The server never decrypts: what crosses here is ciphertext envelopes, wrapped slots, sender registrations and
 * the workspace header — never plaintext and never a private key.
 */
class UrlConnectionSyncTransport(
    private val address: () -> String?,
    private val token: () -> String?,
    private val workspaceId: () -> String?,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : RelayTransport {

    @Volatile
    override var lastFailure: SyncTransportException? = null
        private set

    override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> {
        require(limit > 0) { "A page limit is positive." }
        val body = request("GET", "/api/sync/envelopes?after=$after&limit=$limit", null, null)
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's envelope list is not the promised JSON.", e)
        }
        val items = root["items"]?.jsonArray ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's envelope list has no items.")
        return items.map { item ->
            val o = item.jsonObject
            val seq = o["seq"]?.jsonPrimitive?.let { it.longOrNullCompat() }
                ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "An envelope from the relay has no seq.")
            val encoded = o["envelope_b64"]?.jsonPrimitive?.contentOrNull
                ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "An envelope from the relay has no envelope_b64.")
            val bytes = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw failure(SyncTransportFailure.BAD_REPLY, 200, "An envelope from the relay is not base64.", e)
            }
            RelayEnvelope(seq, bytes)
        }
    }

    override fun postEnvelope(bytes: ByteArray): PostResult {
        val body = request("POST", ENVELOPES_PATH, bytes, "application/octet-stream")
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's post answer is not the promised JSON.", e)
        }
        val seq = root["seq"]?.jsonPrimitive?.longOrNullCompat()
            ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's post answer has no seq.")
        val duplicate = root["duplicate"]?.jsonPrimitive?.contentOrNull == "true"
        return PostResult(seq, duplicate)
    }

    override fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt) {
        val body = buildJsonObject {
            put("sender_id", senderIdHex.lowercase())
            put("pubkey_b64", pubkeyB64)
            put("epoch", epoch.toInt())
        }.toString().toByteArray(Charsets.UTF_8)
        request("PUT", "/api/sync/senders", body, "application/json")
    }

    override fun putSlot(slot: ByteArray) {
        require(slot.size == SyncSlot.SLOT_SIZE) { "A sync slot is ${SyncSlot.SLOT_SIZE} bytes, not ${slot.size}." }
        request("PUT", "/api/sync/slots", slot, "application/octet-stream")
    }

    override fun fetchSlots(epoch: UInt): List<RelaySlot> {
        val body = request("GET", "/api/sync/slots?epoch=${epoch.toInt()}", null, null)
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's slot list is not the promised JSON.", e)
        }
        val items = root["items"]?.jsonArray ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "The relay's slot list has no items.")
        return items.map { item ->
            val o = item.jsonObject
            val recipient = o["recipient_id"]?.jsonPrimitive?.contentOrNull
                ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "A slot from the relay has no recipient_id.")
            val encoded = o["slot_b64"]?.jsonPrimitive?.contentOrNull
                ?: throw failure(SyncTransportFailure.BAD_REPLY, 200, "A slot from the relay has no slot_b64.")
            val bytes = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw failure(SyncTransportFailure.BAD_REPLY, 200, "A slot from the relay is not base64.", e)
            }
            RelaySlot(recipient.lowercase(), o["epoch"]?.jsonPrimitive?.intOrNull?.toUInt() ?: epoch, bytes)
        }
    }

    /**
     * One relay call. Returns the body text of a documented 2xx; every other status, and every [IOException] on the
     * way, becomes a [SyncTransportException] of the mapped kind (and is kept in [lastFailure] before it is thrown).
     */
    private fun request(method: String, path: String, body: ByteArray?, contentType: String?): String {
        lastFailure = null
        val base = baseUrl()
        val bearer = token()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Device sync has no phone token to call the relay with.")
        val workspace = workspaceId()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Device sync has no workspace id to call the relay with.")
        val connection = try {
            openConnection(URL("$base$path"))
        } catch (e: IOException) {
            throw failure(SyncTransportFailure.NETWORK, null, "The relay could not be reached.", e)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer $bearer")
            connection.setRequestProperty("X-Workspace-Id", workspace)
            connection.setRequestProperty("User-Agent", "Cercis")
            if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw failureFor(status)
            val stream = connection.inputStream
            val text = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > MAX_REPLY) {
                        throw failure(SyncTransportFailure.BAD_REPLY, status, "The relay's reply is past ${MAX_REPLY / (1024 * 1024)} MiB.")
                    }
                    out.write(buffer, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: ""
            return text
        } catch (e: SyncTransportException) {
            throw e
        } catch (e: IOException) {
            throw failure(SyncTransportFailure.NETWORK, null, "The relay could not be reached.", e)
        } finally {
            connection.disconnect()
        }
    }

    /** The typed home-server address as a base: the push path a pasted full address carries is taken off, exactly as the push derives it. */
    private fun baseUrl(): String {
        val typed = address()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Device sync has no home-server address to reach the relay at.")
        val ok = HomeServerAddress.check(typed) as? AddressCheck.Ok
            ?: throw failure(SyncTransportFailure.REFUSED, null, "The home-server address is not a usable HTTPS address.")
        return ok.pushUrl.removeSuffix(PUSH_PATH)
    }

    private fun failureFor(status: Int): SyncTransportException {
        val kind = when (status) {
            in 300..399 -> SyncTransportFailure.REDIRECTED
            403 -> SyncTransportFailure.FORBIDDEN
            404 -> SyncTransportFailure.NOT_FOUND
            409, 422 -> SyncTransportFailure.REFUSED
            413 -> SyncTransportFailure.TOO_LARGE
            else -> SyncTransportFailure.SERVER_ERROR
        }
        return failure(kind, status, "The relay answered $status.")
    }

    private fun failure(kind: SyncTransportFailure, status: Int?, message: String, cause: Throwable? = null): SyncTransportException =
        SyncTransportException(kind, status, message, cause).also { lastFailure = it }

    private companion object {
        const val ENVELOPES_PATH = "/api/sync/envelopes"

        /** The envelope list can hold a page of full envelopes; the post and slot answers are a few bytes. One cap for both. */
        const val MAX_REPLY = 32 * 1024 * 1024

        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 60_000
    }
}

/** A JSON number's long value, read off its primitive text (seq can pass Int range on a busy relay). */
private fun kotlinx.serialization.json.JsonPrimitive.longOrNullCompat(): Long? = content.toLongOrNull()
