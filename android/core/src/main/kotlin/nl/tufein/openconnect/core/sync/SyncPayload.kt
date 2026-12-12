// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Backup
import java.security.MessageDigest
import java.time.Instant

/** A sync payload was refused, and nothing from it may be applied. Fail closed, like [SyncEnvelopeException]. */
class SyncPayloadException(message: String) : Exception(message)

/**
 * Hex for the ids the sync engine compares and stores: 16-byte sender and message ids as 32 lower-case hex
 * characters. Decoding is validation, so a stored or received id that is not exactly that is refused, not guessed at.
 */
internal object SyncHex {
    private const val HEX = "0123456789abcdef"

    fun encode(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xff
            append(HEX[v shr 4])
            append(HEX[v and 0x0f])
        }
    }

    fun decode(text: String, expectedBytes: Int?, what: String): ByteArray {
        val normalised = text.lowercase()
        if (expectedBytes != null && normalised.length != expectedBytes * 2) {
            throw SyncPayloadException("This sync payload has a $what of ${text.length} hex characters, not ${expectedBytes * 2}.")
        }
        if (normalised.length % 2 != 0 || normalised.any { it !in HEX }) {
            throw SyncPayloadException("This sync payload has a $what that is not hex.")
        }
        return ByteArray(normalised.length / 2) { i ->
            ((HEX.indexOf(normalised[2 * i]) shl 4) or HEX.indexOf(normalised[2 * i + 1])).toByte()
        }
    }

    /** Unsigned byte-by-byte comparison, the order the conflict rule needs for sender and message ids. */
    fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val diff = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (diff != 0) return diff
        }
        return a.size - b.size
    }
}

/**
 * The conflict key for one record (M2 PR-C1, docs/SYNC-PROTOCOL.md): the tuple
 * `(stamp_ms, sender_id, message_id)`, compared lexicographically, unsigned bytes for the ids. The greatest
 * tuple wins for its `(kind, record_id)`; there is no field-level merging, ever (a losing put changes nothing,
 * a losing tombstone deletes nothing).
 */
data class ConflictKey(val stampMs: Long, val senderId: ByteArray, val messageId: ByteArray) : Comparable<ConflictKey> {
    init {
        require(senderId.size == 16) { "A sender id is 16 bytes." }
        require(messageId.size == 16) { "A message id is 16 bytes." }
    }

    override fun compareTo(other: ConflictKey): Int {
        if (stampMs != other.stampMs) return stampMs.compareTo(other.stampMs)
        val bySender = SyncHex.compareUnsigned(senderId, other.senderId)
        if (bySender != 0) return bySender
        return SyncHex.compareUnsigned(messageId, other.messageId)
    }

    // ByteArrays compare by reference in a data class; this key is a value, so compare contents (as Opened does).
    override fun equals(other: Any?): Boolean =
        other is ConflictKey && stampMs == other.stampMs && senderId.contentEquals(other.senderId) && messageId.contentEquals(other.messageId)

    override fun hashCode(): Int {
        var result = stampMs.hashCode()
        result = 31 * result + senderId.contentHashCode()
        result = 31 * result + messageId.contentHashCode()
        return result
    }

    fun senderIdHex(): String = SyncHex.encode(senderId)

    fun messageIdHex(): String = SyncHex.encode(messageId)
}

/**
 * The payload inside one sync envelope (M2 PR-C1): open-format v1 JSON with exactly one record, plus the
 * `sync` block that says what that record is. Record set v1 is activities only — a put carries the activity
 * in `activities`, a tombstone carries none and says `"deleted": true`; `daily` and `sleep` are written empty
 * (their kinds are M2 PR-C3) and refused when non-empty. One record per envelope, so a payload never carries
 * a batch the conflict rule would have to take apart.
 *
 * Encoding reuses [Backup.activityJson] (and one-per-line layout via [Backup.onePerLine], as
 * [Backup.writePart] writes it) instead of inventing a second serialisation of an activity. Decoding parses
 * the sync block first and only then asks [Backup.activitiesOf] for the activity; [Backup.restore] is never
 * called on a sync payload, because a restore merges a whole backup unconditionally and knows no conflicts.
 */
object SyncPayload {
    const val FORMAT = Backup.FORMAT
    const val VERSION = Backup.VERSION
    const val SYNC_VERSION = 1
    const val KIND_ACTIVITY = "activity"

    /** What a successful [decode] gives back: the sync block, validated, and the activity of a put (`null` for a tombstone). */
    data class Decoded(
        val kind: String,
        val id: String,
        val deleted: Boolean,
        val updatedAtMs: Long,
        /** The sender named in the sync block, 32 lower-case hex characters; [decode] checked it against the envelope sender. */
        val senderIdHex: String,
        val activity: Activity?,
    ) {
        /** The sender stamp of this record, the first element of its [ConflictKey]. */
        val stampMs: Long get() = updatedAtMs

        fun conflictKey(messageId: ByteArray): ConflictKey =
            ConflictKey(updatedAtMs, SyncHex.decode(senderIdHex, 16, "sender id"), messageId)
    }

    /** A put: [activity] in `activities`, `"deleted": false`, the sync block naming [activity]'s id. */
    fun encodeActivity(activity: Activity, updatedAtMs: Long, senderIdHex: String, createdAt: Instant): ByteArray =
        encode(listOf(activity), deleted = false, id = activity.id, updatedAtMs, senderIdHex, createdAt)

    /** A tombstone: `activities` empty, `"deleted": true`, the sync block naming the gone activity's id. */
    fun encodeTombstone(id: String, updatedAtMs: Long, senderIdHex: String, createdAt: Instant): ByteArray =
        encode(emptyList(), deleted = true, id, updatedAtMs, senderIdHex, createdAt)

    private fun encode(activities: List<Activity>, deleted: Boolean, id: String, updatedAtMs: Long, senderIdHex: String, createdAt: Instant): ByteArray {
        require(id.isNotBlank()) { "A sync record needs an id." }
        require(updatedAtMs >= 0) { "A sync stamp is a sender-clock millisecond count, never negative." }
        val senderHex = SyncHex.encode(SyncHex.decode(senderIdHex, 16, "sender id"))
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("createdAt", createdAt.toString())
            put("activities", JsonArray(activities.map(Backup::activityJson)))
            put("daily", JsonArray(emptyList()))
            put("sleep", JsonArray(emptyList()))
            put(
                "sync",
                buildJsonObject {
                    put("v", SYNC_VERSION)
                    put("kind", KIND_ACTIVITY)
                    put("id", id)
                    put("deleted", JsonPrimitive(deleted))
                    put("updatedAt", Instant.ofEpochMilli(updatedAtMs).toString())
                    put("senderId", senderHex)
                },
            )
        }
        return Backup.onePerLine(root).toByteArray(Charsets.UTF_8)
    }

    /**
     * Reads and validates a payload against the envelope it arrived in. Refuses (with [SyncPayloadException],
     * nothing applied) on: not JSON objects, a bad format or version or `createdAt`, a missing or damaged
     * sync block (no `v` 1, no kind, blank id, a `deleted` that is missing or not a boolean, an `updatedAt`
     * that does not parse, a `senderId` that is not 32 hex characters), a sender that is not the envelope's
     * sender, an unknown kind, a tombstone carrying an activity, a put carrying zero or several activities,
     * an activity whose id is not the sync block's id, or a non-empty `daily`/`sleep` (not in record set v1).
     * The sync block is parsed and checked before the activity is read at all.
     */
    fun decode(plain: ByteArray, expectedSenderId: ByteArray): Decoded {
        if (expectedSenderId.size != 16) throw SyncPayloadException("This sync payload arrived from a sender id of ${expectedSenderId.size} bytes, not 16.")
        val expectedSenderHex = SyncHex.encode(expectedSenderId)
        val root: JsonObject = try {
            Json.parseToJsonElement(String(plain, Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject
        } catch (e: Exception) {
            throw SyncPayloadException("This sync payload is not a JSON object.")
        }
        if (root.str("format") != FORMAT) throw SyncPayloadException("This sync payload is not an open-format v1 payload.")
        if (root.int("version") != VERSION) throw SyncPayloadException("This sync payload has no version 1.")
        val createdAt = root.str("createdAt") ?: throw SyncPayloadException("This sync payload has no createdAt.")
        try {
            Instant.parse(createdAt)
        } catch (e: Exception) {
            throw SyncPayloadException("This sync payload has a damaged createdAt.")
        }

        // The sync block first: what this is, whose it claims to be, and whether it is a tombstone.
        val sync = root["sync"] as? JsonObject ?: throw SyncPayloadException("This sync payload has no sync block.")
        if (sync.int("v") != SYNC_VERSION) throw SyncPayloadException("This sync payload's sync block is not version 1.")
        val kind = sync.str("kind") ?: throw SyncPayloadException("This sync payload's sync block has no kind.")
        if (kind != KIND_ACTIVITY) throw SyncPayloadException("This sync payload's kind '$kind' is not in record set v1 (activities only).")
        val id = sync.str("id")?.takeIf { it.isNotBlank() } ?: throw SyncPayloadException("This sync payload's sync block has no record id.")
        val deleted = sync.boolean("deleted") ?: throw SyncPayloadException("This sync payload's sync block has no deleted flag.")
        val updatedAt = sync.str("updatedAt") ?: throw SyncPayloadException("This sync payload's sync block has no updatedAt.")
        val updatedAtMs = try {
            Instant.parse(updatedAt).toEpochMilli()
        } catch (e: Exception) {
            throw SyncPayloadException("This sync payload has a damaged updatedAt.")
        }
        if (updatedAtMs < 0) throw SyncPayloadException("This sync payload has a negative updatedAt.")
        val senderIdHex = SyncHex.encode(SyncHex.decode(sync.str("senderId") ?: throw SyncPayloadException("This sync payload's sync block has no senderId."), 16, "sender id"))
        if (senderIdHex != expectedSenderHex) {
            throw SyncPayloadException("This sync payload names a different sender than its envelope.")
        }

        // Then the record counts the deleted flag allows: one activity for a put, none for a tombstone.
        val activities = root["activities"] as? JsonArray ?: throw SyncPayloadException("This sync payload has no activities list.")
        for (key in listOf("daily", "sleep")) {
            val extra = root[key] ?: continue
            if (extra !is JsonArray || extra.isNotEmpty()) {
                throw SyncPayloadException("This sync payload carries $key records, which are not in record set v1.")
            }
        }
        if (deleted && activities.isNotEmpty()) throw SyncPayloadException("This sync payload is a tombstone that carries an activity.")
        if (!deleted && activities.size != 1) throw SyncPayloadException("This sync payload carries ${activities.size} activities, not one.")

        val parsed: List<Activity> = try {
            Backup.activitiesOf(plain)
        } catch (e: SyncPayloadException) {
            throw e
        } catch (e: Exception) {
            throw SyncPayloadException("This sync payload's activity is damaged (${e.message}).")
        }
        if (parsed.size != activities.size) throw SyncPayloadException("This sync payload's activities do not read back.")
        val activity = if (deleted) {
            null
        } else {
            val one = parsed.single()
            if (one.id != id) throw SyncPayloadException("This sync payload's activity is '${one.id}', not the sync block's '$id'.")
            one
        }
        return Decoded(kind, id, deleted, updatedAtMs, senderIdHex, activity)
    }

    /** The poll-diff hash of an activity: SHA-256 of its [Backup.activityJson] text in UTF-8, as hex. */
    fun activityHashHex(activity: Activity): String =
        SyncHex.encode(MessageDigest.getInstance("SHA-256").digest(Backup.activityJson(activity).toString().toByteArray(Charsets.UTF_8)))

    // Small safe readers on a primitives-only view: a quoted "1" or "false" is not the number/boolean it spells.
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()
}
