// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M2 PR-C1 (daily/sleep kinds by PR-C3): the payload inside the envelope. A put and a tombstone round-trip
 * through the existing `Backup.activityJson` serialisation, a daily/sleep put through `dailyJson`/`sleepJson`;
 * everything the sync block promises — sender, kind, one record in the right array, a tombstone without an
 * activity, no tombstones for daily/sleep — is refused fail-closed when it is not so, before the record is read.
 */
class SyncPayloadTest {
    private val signerSeed = ByteArray(32) { it.toByte() }
    private val otherSeed = ByteArray(32) { (0x80 + it).toByte() }
    private val senderId = SyncEnvelope.senderId(BcCurveOps.edPublicKey(signerSeed))
    private val senderHex = SyncHex.encode(senderId)
    private val otherHex = SyncHex.encode(SyncEnvelope.senderId(BcCurveOps.edPublicKey(otherSeed)))
    private val createdAt = Instant.parse("2026-12-12T10:00:00Z")
    private val stampMs = 1_700_000_000_000L

    private val activity = Activity(
        id = "act-1",
        source = "test",
        name = "Morning run",
        sport = Sport.RUNNING,
        startTime = Instant.parse("2026-12-12T07:30:00Z"),
        durationS = 1800.0,
        distanceM = 5000.0,
        avgHr = 150,
        track = listOf(
            TrackPoint(time = Instant.parse("2026-12-12T07:30:00Z"), lat = 52.09, lon = 5.12, hr = 140),
            TrackPoint(time = Instant.parse("2026-12-12T07:31:00Z"), lat = 52.10, lon = 5.13, hr = 152),
        ),
    )

    private val daily = DailySummary(
        date = LocalDate.parse("2026-12-12"),
        steps = 12345,
        stepsGoal = 10000,
        distanceM = 9876.5,
        activeKcal = 321,
        floorsClimbed = 7,
        moderateIntensityMin = 42,
        vigorousIntensityMin = 13,
        restingHr = 52,
        hrvMs = 61,
        spo2Avg = 97,
        respirationAvg = 14.5,
    )

    private val sleep = SleepSummary(
        date = LocalDate.parse("2026-12-12"),
        durationS = 28800,
        deepS = 5400,
        lightS = 16200,
        remS = 5400,
        awakeS = 1800,
        score = 86,
        start = Instant.parse("2026-12-11T23:05:00Z"),
        end = Instant.parse("2026-12-12T07:05:00Z"),
    )

    private fun putPlain() = SyncPayload.encodeActivity(activity, stampMs, senderHex, createdAt)
    private fun tombstonePlain() = SyncPayload.encodeTombstone(activity.id, stampMs, senderHex, createdAt)
    private fun dailyPlain() = SyncPayload.encodeDaily(daily, stampMs, senderHex, createdAt)
    private fun sleepPlain() = SyncPayload.encodeSleep(sleep, stampMs, senderHex, createdAt)

    /** The put payload with its root or sync block rewritten by [change]: the damaged-payload factory. */
    private fun mutated(plain: ByteArray, change: (JsonObject, JsonObject) -> Pair<JsonObject, JsonObject>): ByteArray {
        val root = Json.parseToJsonElement(plain.toString(Charsets.UTF_8)).jsonObject
        val sync = root.getValue("sync").jsonObject
        val (newRoot, newSync) = change(root, sync)
        return buildJsonObject {
            newRoot.forEach { (key, value) -> put(key, if (key == "sync") newSync else value) }
            if ("sync" !in newRoot) put("sync", newSync)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun JsonObject.withEntry(key: String, value: JsonElement): JsonObject =
        JsonObject(entries.associate { it.key to it.value } + (key to value))

    private fun JsonObject.withoutEntry(key: String): JsonObject =
        JsonObject(entries.filter { it.key != key }.associate { it.key to it.value })

    private fun syncWithout(sync: JsonObject, key: String): JsonObject = sync.withoutEntry(key)

    private fun syncWith(sync: JsonObject, key: String, value: JsonElement): JsonObject = sync.withEntry(key, value)

    private fun refused(plain: ByteArray, sender: ByteArray = senderId) {
        assertFailsWith<SyncPayloadException> { SyncPayload.decode(plain, sender) }
    }

    @Test
    fun `a put round-trips with its activity intact`() {
        val decoded = SyncPayload.decode(putPlain(), senderId)
        assertEquals("activity", decoded.kind)
        assertEquals(activity.id, decoded.id)
        assertEquals(false, decoded.deleted)
        assertEquals(stampMs, decoded.updatedAtMs)
        assertEquals(stampMs, decoded.stampMs)
        assertEquals(senderHex, decoded.senderIdHex)
        assertEquals(activity, decoded.activity, "the activity of a put is the activity that was encoded")
    }

    @Test
    fun `the put is open format v1 with empty daily and sleep and one sync block`() {
        val root = Json.parseToJsonElement(putPlain().toString(Charsets.UTF_8)).jsonObject
        assertEquals("openconnect-backup", (root.getValue("format") as JsonPrimitive).content)
        assertEquals(1, (root.getValue("version") as JsonPrimitive).content.toInt())
        assertEquals(1, (root.getValue("activities") as JsonArray).size)
        assertEquals(0, (root.getValue("daily") as JsonArray).size)
        assertEquals(0, (root.getValue("sleep") as JsonArray).size)
        val sync = root.getValue("sync").jsonObject
        assertEquals("activity", (sync.getValue("kind") as JsonPrimitive).content)
        assertEquals(activity.id, (sync.getValue("id") as JsonPrimitive).content)
        assertEquals(senderHex, (sync.getValue("senderId") as JsonPrimitive).content)
    }

    @Test
    fun `a tombstone round-trips with no activity`() {
        val decoded = SyncPayload.decode(tombstonePlain(), senderId)
        assertEquals(true, decoded.deleted)
        assertEquals(activity.id, decoded.id)
        assertEquals(stampMs, decoded.updatedAtMs)
        assertNull(decoded.activity)
        val root = Json.parseToJsonElement(tombstonePlain().toString(Charsets.UTF_8)).jsonObject
        assertEquals(0, (root.getValue("activities") as JsonArray).size, "a tombstone carries no activity")
    }

    @Test
    fun `a daily put round-trips with its record intact and its date as id`() {
        val decoded = SyncPayload.decode(dailyPlain(), senderId)
        assertEquals("daily", decoded.kind)
        assertEquals(daily.date.toString(), decoded.id)
        assertEquals(false, decoded.deleted)
        assertEquals(stampMs, decoded.updatedAtMs)
        assertEquals(senderHex, decoded.senderIdHex)
        assertNull(decoded.activity)
        assertNull(decoded.sleep)
        assertEquals(daily, decoded.daily, "the daily summary of a put is the summary that was encoded")
        val root = Json.parseToJsonElement(dailyPlain().toString(Charsets.UTF_8)).jsonObject
        assertEquals(0, (root.getValue("activities") as JsonArray).size)
        assertEquals(1, (root.getValue("daily") as JsonArray).size)
        assertEquals(0, (root.getValue("sleep") as JsonArray).size)
        val sync = root.getValue("sync").jsonObject
        assertEquals("daily", (sync.getValue("kind") as JsonPrimitive).content)
        assertEquals(daily.date.toString(), (sync.getValue("id") as JsonPrimitive).content)
    }

    @Test
    fun `a sleep put round-trips with its record intact and its date as id`() {
        val decoded = SyncPayload.decode(sleepPlain(), senderId)
        assertEquals("sleep", decoded.kind)
        assertEquals(sleep.date.toString(), decoded.id)
        assertEquals(false, decoded.deleted)
        assertEquals(stampMs, decoded.updatedAtMs)
        assertEquals(senderHex, decoded.senderIdHex)
        assertNull(decoded.activity)
        assertNull(decoded.daily)
        assertEquals(sleep, decoded.sleep, "the sleep summary of a put is the summary that was encoded")
        val root = Json.parseToJsonElement(sleepPlain().toString(Charsets.UTF_8)).jsonObject
        assertEquals(0, (root.getValue("activities") as JsonArray).size)
        assertEquals(0, (root.getValue("daily") as JsonArray).size)
        assertEquals(1, (root.getValue("sleep") as JsonArray).size)
        val sync = root.getValue("sync").jsonObject
        assertEquals("sleep", (sync.getValue("kind") as JsonPrimitive).content)
        assertEquals(sleep.date.toString(), (sync.getValue("id") as JsonPrimitive).content)
    }

    @Test
    fun `a deleted daily or sleep payload is refused, carrying a record or not`() {
        // Deleted flag flipped on a put (still carrying its record).
        refused(mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "deleted", JsonPrimitive(true)) })
        refused(mutated(sleepPlain()) { root, sync -> root to syncWith(sync, "deleted", JsonPrimitive(true)) })
        // Deleted flag set and the record taken out: still refused, there is no tombstone to read it as.
        refused(
            mutated(dailyPlain()) { root, sync ->
                root.withEntry("daily", JsonArray(emptyList())) to syncWith(sync, "deleted", JsonPrimitive(true))
            },
        )
        refused(
            mutated(sleepPlain()) { root, sync ->
                root.withEntry("sleep", JsonArray(emptyList())) to syncWith(sync, "deleted", JsonPrimitive(true))
            },
        )
    }

    @Test
    fun `a daily or sleep payload whose sync id is not the record date is refused`() {
        refused(mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "id", JsonPrimitive("2026-12-13")) })
        refused(mutated(sleepPlain()) { root, sync -> root to syncWith(sync, "id", JsonPrimitive("2026-12-11")) })
        // And the other way round: the sync id of a daily payload naming a sleep-shaped record changes nothing.
        refused(mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "id", JsonPrimitive(daily.date.plusDays(1).toString())) })
    }

    @Test
    fun `a record in the wrong array is refused`() {
        // The daily record moved into the sleep list of a daily payload.
        refused(
            mutated(dailyPlain()) { root, sync ->
                val one = (root.getValue("daily") as JsonArray).single()
                root.withEntry("daily", JsonArray(emptyList()))
                    .withEntry("sleep", JsonArray(listOf(one))) to sync
            },
        )
        // The sleep record moved into the daily list of a sleep payload.
        refused(
            mutated(sleepPlain()) { root, sync ->
                val one = (root.getValue("sleep") as JsonArray).single()
                root.withEntry("sleep", JsonArray(emptyList()))
                    .withEntry("daily", JsonArray(listOf(one))) to sync
            },
        )
        // A daily-kind payload carrying its record twice, and one carrying an activity record.
        refused(
            mutated(dailyPlain()) { root, sync ->
                val one = (root.getValue("daily") as JsonArray).single()
                root.withEntry("daily", JsonArray(listOf(one, one))) to sync
            },
        )
        refused(
            mutated(dailyPlain()) { root, _ ->
                val act = (Json.parseToJsonElement(putPlain().toString(Charsets.UTF_8)).jsonObject.getValue("activities") as JsonArray).single()
                root.withEntry("activities", JsonArray(listOf(act))) to root.getValue("sync").jsonObject
            },
        )
    }

    @Test
    fun `a payload from another sender than its envelope is refused`() {
        val otherSender = SyncEnvelope.senderId(BcCurveOps.edPublicKey(otherSeed))
        refused(putPlain(), otherSender)
        refused(tombstonePlain(), otherSender)
        refused(dailyPlain(), otherSender)
        refused(sleepPlain(), otherSender)
        // And a sync block naming the other sender, opened against this envelope's sender, is the same refusal.
        refused(
            mutated(putPlain()) { root, sync -> root to syncWith(sync, "senderId", JsonPrimitive(otherHex)) },
        )
        refused(
            mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "senderId", JsonPrimitive(otherHex)) },
        )
    }

    @Test
    fun `a tombstone carrying an activity, and a put carrying none or several, are refused`() {
        refused(mutated(putPlain()) { root, sync -> root to syncWith(sync, "deleted", JsonPrimitive(true)) })
        refused(
            mutated(putPlain()) { root, _ ->
                root.withEntry("activities", JsonArray(emptyList())) to root.getValue("sync").jsonObject
            },
        )
        refused(
            mutated(putPlain()) { root, _ ->
                val one = (root.getValue("activities") as JsonArray).single()
                root.withEntry("activities", JsonArray(listOf(one, one))) to root.getValue("sync").jsonObject
            },
        )
        // A tombstone that lost its deleted flag to a string is not a put either: not a boolean, refused.
        refused(mutated(tombstonePlain()) { root, sync -> root to syncWith(sync, "deleted", JsonPrimitive("true")) })
    }

    @Test
    fun `an unknown kind is refused, samples and others included`() {
        // M2 PR-C3: daily and sleep left this list when they became kinds of record set v1.
        for (kind in listOf("samples", "body", "water", "userData", "bloodPressure", "activity2", "")) {
            refused(mutated(putPlain()) { root, sync -> root to syncWith(sync, "kind", JsonPrimitive(kind)) })
        }
        // A known kind naming another kind's payload is refused too: the record is not in this kind's array.
        refused(mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "kind", JsonPrimitive("sleep")) })
        refused(mutated(sleepPlain()) { root, sync -> root to syncWith(sync, "kind", JsonPrimitive("daily")) })
        refused(mutated(dailyPlain()) { root, sync -> root to syncWith(sync, "kind", JsonPrimitive("activity")) })
    }

    @Test
    fun `every missing or damaged sync-block field is refused fail-closed`() {
        val plain = putPlain()
        // No sync block at all.
        val root = Json.parseToJsonElement(plain.toString(Charsets.UTF_8)).jsonObject
        refused(root.withoutEntry("sync").toString().toByteArray())
        // Each field gone, one at a time.
        for (field in listOf("v", "kind", "id", "deleted", "updatedAt", "senderId")) {
            refused(mutated(plain) { r, sync -> r to syncWithout(sync, field) })
        }
        // Each field damaged, one at a time.
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "v", JsonPrimitive(2)) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "v", JsonPrimitive("1")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "id", JsonPrimitive("  ")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "id", JsonPrimitive("another-activity")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "updatedAt", JsonPrimitive("not-a-date")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "updatedAt", JsonPrimitive("1969-12-31T23:59:59Z")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "senderId", JsonPrimitive("abcd")) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "senderId", JsonPrimitive("z".repeat(32))) })
        refused(mutated(plain) { r, sync -> r to syncWith(sync, "deleted", JsonPrimitive("false")) })
        // The frame around the block: format, version, createdAt.
        refused(mutated(plain) { r, sync -> r.withoutEntry("createdAt") to sync })
        refused(mutated(plain) { r, sync -> r.withEntry("createdAt", JsonPrimitive("yesterday")) to sync })
        refused(mutated(plain) { r, sync -> r.withEntry("version", JsonPrimitive(2)) to sync })
        refused(mutated(plain) { r, sync -> r.withEntry("format", JsonPrimitive("something-else")) to sync })
        // Not JSON at all, and daily records the v1 set does not carry.
        refused("hello sync".toByteArray())
        refused(
            mutated(plain) { r, sync ->
                r.withEntry("daily", JsonArray(listOf(JsonObject(emptyMap())))) to sync
            },
        )
    }

    @Test
    fun `the conflict tuple compares stamp first, then sender bytes, then message bytes`() {
        val lowSender = ByteArray(16) { 0x10 }
        val highSender = ByteArray(16) { 0x20 }
        val lowMessage = ByteArray(16) { 0x01 }
        val highMessage = ByteArray(16) { 0x02 }
        fun key(stamp: Long, sender: ByteArray, message: ByteArray) = ConflictKey(stamp, sender, message)

        // The stamp decides, whatever the ids say.
        assertTrue(key(2, lowSender, lowMessage) > key(1, highSender, highMessage))
        assertTrue(key(1, highSender, highMessage) < key(2, lowSender, lowMessage))
        // Equal stamps: the greater sender id wins.
        assertTrue(key(5, highSender, lowMessage) > key(5, lowSender, highMessage))
        // Equal stamp and sender: the greater message id wins.
        assertTrue(key(5, lowSender, highMessage) > key(5, lowSender, lowMessage))
        assertEquals(key(5, lowSender, lowMessage), key(5, lowSender, lowMessage))
        // Unsigned: 0xff bytes are greater than 0x00, though as signed bytes they would be negative.
        assertTrue(key(5, ByteArray(16) { 0xff.toByte() }, lowMessage) > key(5, ByteArray(16) { 0 }, highMessage))
    }

    @Test
    fun `the activity hash is stable for the same activity and changes with it`() {
        assertEquals(SyncPayload.activityHashHex(activity), SyncPayload.activityHashHex(activity.copy()))
        assertTrue(SyncPayload.activityHashHex(activity) != SyncPayload.activityHashHex(activity.copy(name = "Evening run")))
        assertEquals(64, SyncPayload.activityHashHex(activity).length)
    }

    @Test
    fun `the daily and sleep hashes are stable for the same record and change with it`() {
        assertEquals(SyncPayload.dailyHashHex(daily), SyncPayload.dailyHashHex(daily.copy()))
        assertTrue(SyncPayload.dailyHashHex(daily) != SyncPayload.dailyHashHex(daily.copy(steps = daily.steps + 1)))
        assertEquals(64, SyncPayload.dailyHashHex(daily).length)
        assertEquals(SyncPayload.sleepHashHex(sleep), SyncPayload.sleepHashHex(sleep.copy()))
        assertTrue(SyncPayload.sleepHashHex(sleep) != SyncPayload.sleepHashHex(sleep.copy(durationS = sleep.durationS + 60)))
        assertEquals(64, SyncPayload.sleepHashHex(sleep).length)
    }
}
