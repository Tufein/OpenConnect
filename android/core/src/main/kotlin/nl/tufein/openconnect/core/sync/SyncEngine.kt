// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.Repository
import nl.tufein.openconnect.core.SleepSummary
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate

/**
 * One envelope as the relay stores it: the relay's sequence number for the workspace and the opaque
 * OCSYNC bytes. The sequence is the cursor a receiver walks; the bytes are never interpreted by a relay.
 */
data class RelayEnvelope(val seq: Long, val envelope: ByteArray) {
    // ByteArrays compare by reference in a data class; this is a value, so compare contents (as Opened does).
    override fun equals(other: Any?): Boolean =
        other is RelayEnvelope && seq == other.seq && envelope.contentEquals(other.envelope)

    override fun hashCode(): Int = 31 * seq.hashCode() + envelope.contentHashCode()
}

/** The relay's answer to a posted envelope: its sequence number, and whether it already had that `message_id`. */
data class PostResult(val seq: Long, val duplicate: Boolean)

/**
 * The relay seam (M2 PR-C1): how envelopes are fetched and posted, and nothing about HTTP. PR-C2 implements
 * this on the relay endpoints of docs/SYNC-PROTOCOL.md (`GET`/`POST /api/sync/envelopes`); the engine here
 * never sees a socket, a token or a URL. Implementations throw (for example [java.io.IOException]) on a
 * network failure — the engine treats a failed post as "not sent" and a `duplicate` answer as sent.
 */
interface SyncTransport {
    /** Envelopes with a relay sequence after [after], oldest first, at most [limit] of them. */
    fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope>

    /** Posts one sealed envelope. A `message_id` the relay already has answers `duplicate` (200), which is success. */
    fun postEnvelope(bytes: ByteArray): PostResult
}

/**
 * A device's keys, behind an interface because C1 must not know where keys live (the app's vault is C2):
 * this device's sender id and signing seed, the workspace key per epoch, and the Ed25519 public keys of the
 * paired senders. All raw bytes, as in [SyncEnvelope]: a 16-byte sender id, 32-byte seeds, keys and public keys.
 */
interface SyncKeys {
    /** This device's sender id: `SHA-256(own Ed25519 public key)[0:16]`, 16 bytes. */
    val ownSenderId: ByteArray

    /** This device's Ed25519 seed, 32 bytes. Sealing derives the public key from it, in [BcCurveOps] only. */
    val signerSeed: ByteArray

    /** The epoch new envelopes are sealed under; receivers accept it and anything above what they have seen. */
    val currentEpoch: UInt

    /** The 32-byte workspace key for [epoch], or null when this device has no key for that epoch. */
    fun workspaceKeyFor(epoch: UInt): ByteArray?

    /** The 32-byte Ed25519 public key for a paired [senderId], or null when that sender is not paired. */
    fun senderPubFor(senderId: ByteArray): ByteArray?
}

/** What the ledger remembers about one synced record: its winning conflict tuple, its poll-diff hash and whether it is deleted. */
data class SyncRecordState(
    val kind: String,
    val id: String,
    val stampMs: Long,
    val senderIdHex: String,
    val messageIdHex: String,
    /** SHA-256 hex of the winning record's JSON for a put; null for an activity tombstone. The push poll-diff compares against this. */
    val hashHex: String?,
    val deleted: Boolean,
) {
    /** The tuple this record won with; an incoming record must beat it strictly to be applied. */
    fun conflictKey(): ConflictKey =
        ConflictKey(stampMs, SyncHex.decode(senderIdHex, 16, "sender id"), SyncHex.decode(messageIdHex, 16, "message id"))
}

/**
 * The engine's durable state, minimal for its needs (M2 PR-C1): per-record ledger entries, the applied
 * message ids (idempotency), the relay cursor, the highest epoch seen, the stamp clamp's last stamp and the
 * paired senders' public keys. C1 is in-memory ([InMemorySyncStore]); C2 persists this on schema 16.
 *
 * M2 PR-C2 makes the apply atomic: [transaction] is the one seam the engine wraps each pulled envelope in
 * (repository apply + ledger entry + applied message + cursor + epoch/stamp movement, all-or-nothing) and
 * each successful push's ledger marking in. The in-memory store runs the block directly; a database-backed
 * store runs it inside its database transaction, and a failure halfway rolls the whole envelope back, so the
 * next [SyncEngine.syncOnce] walks it again from the unmoved cursor. Fetching and posting stay outside:
 * no network I/O ever runs inside the block.
 */
interface SyncStateStore {
    /** The ledger entry for `(kind, id)`, or null when no message for that record was ever applied or sent. */
    fun record(kind: String, id: String): SyncRecordState?

    /** Stores (replaces) the ledger entry for `(kind, id)`. */
    fun putRecord(record: SyncRecordState)

    /** Every ledger entry, for the push poll-diff's tombstone scan. */
    fun records(): List<SyncRecordState>

    /** Whether [messageIdHex] was already applied (or sent by this device), so a replay applies nothing again. */
    fun isMessageApplied(messageIdHex: String): Boolean

    fun markMessageApplied(messageIdHex: String)

    /** The applied message ids, for tests and the C2 persistence shape. */
    fun appliedMessages(): Set<String>

    /** The relay sequence up to which this device has walked, poison included (see [SyncEngine]). */
    fun cursor(): Long

    fun setCursor(seq: Long)

    /** The highest envelope epoch this device has opened; a lower epoch is a rollback and is refused. */
    fun highestEpoch(): UInt

    fun setHighestEpoch(epoch: UInt)

    /** The last stamp claimed or seen, the base of the clamp `max(nowMs, lastStamp + 1)`. */
    fun lastStamp(): Long

    fun setLastStamp(stampMs: Long)

    fun senderPubFor(senderId: ByteArray): ByteArray?

    fun putSenderPub(senderId: ByteArray, pub: ByteArray)

    /**
     * Runs [block] atomically: either every repository and store mutation inside it lands, or (when it throws)
     * none does. The default runs the block directly, which is all an in-memory store can promise; a persistent
     * store overrides this with its database transaction. The engine only wraps work that does no network I/O.
     */
    fun <T> transaction(block: () -> T): T = block()
}

/**
 * One paired sender as stored (M2 PR-D1): its sender id, its Ed25519 public key (what envelopes and
 * slots are verified against) and, when known, its X25519 public key (what a fresh epoch slot is wrapped
 * for at revocation). A sender paired before its X25519 public key was stored — a pairing code carries
 * none for the pairing device — keeps a null here until a later pairing teaches it one; revocation then
 * skips it with an explicit reason instead of guessing.
 */
data class SyncPairedSender(val senderId: ByteArray, val edPub: ByteArray, val xPub: ByteArray?) {
    override fun equals(other: Any?): Boolean =
        other is SyncPairedSender && senderId.contentEquals(other.senderId) && edPub.contentEquals(other.edPub) &&
            xPub.contentEquals(other.xPub)

    override fun hashCode(): Int {
        var result = senderId.contentHashCode()
        result = 31 * result + edPub.contentHashCode()
        result = 31 * result + xPub.contentHashCode()
        return result
    }
}

/** [SyncStateStore] in memory: the C1 store, and the shape C2 persists. Single-threaded, like the engine. */
class InMemorySyncStore : SyncStateStore {
    private val records = LinkedHashMap<Pair<String, String>, SyncRecordState>()
    private val applied = LinkedHashSet<String>()
    private val senders = LinkedHashMap<String, Pair<ByteArray, ByteArray?>>()
    private var cursorValue = 0L
    private var highestEpochValue = 0u
    private var lastStampValue = 0L

    override fun record(kind: String, id: String): SyncRecordState? = records[kind to id]

    override fun putRecord(record: SyncRecordState) {
        records[record.kind to record.id] = record.copy(
            senderIdHex = SyncHex.encode(SyncHex.decode(record.senderIdHex, 16, "sender id")),
            messageIdHex = SyncHex.encode(SyncHex.decode(record.messageIdHex, 16, "message id")),
        )
    }

    override fun records(): List<SyncRecordState> = records.values.toList()

    override fun isMessageApplied(messageIdHex: String): Boolean = messageIdHex.lowercase() in applied

    override fun markMessageApplied(messageIdHex: String) {
        applied += messageIdHex.lowercase()
    }

    override fun appliedMessages(): Set<String> = applied.toSet()

    override fun cursor(): Long = cursorValue

    override fun setCursor(seq: Long) {
        if (seq > cursorValue) cursorValue = seq
    }

    override fun highestEpoch(): UInt = highestEpochValue

    override fun setHighestEpoch(epoch: UInt) {
        if (epoch > highestEpochValue) highestEpochValue = epoch
    }

    override fun lastStamp(): Long = lastStampValue

    override fun setLastStamp(stampMs: Long) {
        if (stampMs > lastStampValue) lastStampValue = stampMs
    }

    override fun senderPubFor(senderId: ByteArray): ByteArray? = senders[SyncHex.encode(senderId)]?.first?.copyOf()

    override fun putSenderPub(senderId: ByteArray, pub: ByteArray) {
        require(senderId.size == 16) { "A sender id is 16 bytes." }
        require(pub.size == 32) { "An Ed25519 public key is 32 bytes." }
        val hex = SyncHex.encode(senderId)
        // Re-registering a sender (the engine's seam) must not erase an X25519 public key stored for it.
        senders[hex] = pub.copyOf() to senders[hex]?.second?.copyOf()
    }

    /** The X25519 public key stored for a paired [senderId], or null when none is known for it yet. */
    fun senderXPubFor(senderId: ByteArray): ByteArray? = senders[SyncHex.encode(senderId)]?.second?.copyOf()

    /** Stores (replaces) a paired sender with both public keys; [xPub] may be null (see [SyncPairedSender]). */
    fun putPairedSender(senderId: ByteArray, edPub: ByteArray, xPub: ByteArray?) {
        require(senderId.size == 16) { "A sender id is 16 bytes." }
        require(edPub.size == 32) { "An Ed25519 public key is 32 bytes." }
        require(xPub == null || xPub.size == 32) { "An X25519 public key is 32 bytes." }
        senders[SyncHex.encode(senderId)] = edPub.copyOf() to xPub?.copyOf()
    }

    /** Every paired sender, in the order it was first stored. */
    fun pairedSenders(): List<SyncPairedSender> =
        senders.map { (hex, pair) -> SyncPairedSender(SyncHex.decode(hex, 16, "sender id"), pair.first.copyOf(), pair.second?.copyOf()) }

    /** Drops a paired sender (revocation). Returns whether one was stored. */
    fun removePairedSender(senderId: ByteArray): Boolean = senders.remove(SyncHex.encode(senderId)) != null
}

/** The `message_id` hex of an envelope, read from its header (bytes 12..28), or null when the bytes are too short to hold one. */
internal fun syncMessageIdHex(envelope: ByteArray): String? =
    if (envelope.size >= 28) SyncHex.encode(envelope.copyOfRange(12, 28)) else null

/**
 * A fake relay in memory, for tests and the two-virtual-workspaces story: it keeps envelopes with relay
 * sequence numbers starting at 1, dedupes posts on the header `message_id` (a repost answers the original
 * sequence with `duplicate`, like the real relay's 200), and serves everything after a cursor.
 * [inject] appends without dedupe and assigns the next sequence — the way a replayed or poisoned envelope
 * arrives at a receiver in seq order (a relay stores what it is given in the tests that use it).
 */
class InMemorySyncTransport : SyncTransport {
    private val items = mutableListOf<RelayEnvelope>()
    private val byMessageId = LinkedHashMap<String, Long>()
    private var nextSeq = 1L

    var postAttempts: Int = 0
        private set

    val storedCount: Int get() = items.size

    override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> {
        require(limit > 0) { "A page limit is positive." }
        return items.filter { it.seq > after }.sortedBy { it.seq }.take(limit)
    }

    override fun postEnvelope(bytes: ByteArray): PostResult {
        postAttempts++
        val messageId = syncMessageIdHex(bytes)
        if (messageId != null) {
            byMessageId[messageId]?.let { return PostResult(it, duplicate = true) }
        }
        val seq = append(bytes)
        if (messageId != null) byMessageId[messageId] = seq
        return PostResult(seq, duplicate = false)
    }

    /** Appends [bytes] under the next sequence without dedupe; returns that sequence. For replay/poison tests. */
    fun inject(bytes: ByteArray): Long {
        val seq = append(bytes)
        val messageId = syncMessageIdHex(bytes)
        if (messageId != null && messageId !in byMessageId) byMessageId[messageId] = seq
        return seq
    }

    private fun append(bytes: ByteArray): Long {
        val seq = nextSeq++
        items += RelayEnvelope(seq, bytes.copyOf())
        return seq
    }
}

/** What one [SyncEngine.syncOnce] did: envelopes walked, records applied or superseded, refusals counted, records pushed. */
data class SyncReport(
    /** Envelopes fetched from the relay this round, refused and duplicate ones included. */
    val pulled: Int = 0,
    /** Valid winning records applied to the repository (puts upserted, tombstones trashed). */
    val applied: Int = 0,
    /** Valid records that lost the conflict rule: marked applied, terminally, but not applied to the repository. */
    val superseded: Int = 0,
    /** Envelopes refused (bad signature, unknown sender, rollback, damaged payload…): the poison count. */
    val refused: Int = 0,
    /** Envelopes whose `message_id` was already applied: skipped without opening. */
    val duplicatesSkipped: Int = 0,
    /** Records sealed and posted this round, duplicate answers included as the successes they are. */
    val pushed: Int = 0,
    /** A post failed with a network error: the batch stopped and that record's hash was not recorded. */
    val pushFailed: Boolean = false,
)

/**
 * The sync engine (M2 PR-C1, daily/sleep kinds by M2 PR-C3): pull, then push, over the pure seams above.
 * Record set v1 is activities, daily summaries and sleep summaries.
 *
 * Pull walks the relay in sequence order. Per envelope: a `message_id` already applied is skipped without
 * opening; otherwise the envelope is opened ([SyncEnvelope.open], signature before decryption, epoch from
 * the store) and its payload decoded ([SyncPayload.decode], sender and kind checked against the envelope).
 * A refusal — bad signature, unknown sender, rollback epoch, truncated, a damaged or mismatching payload —
 * is counted and the cursor still moves past that sequence number: that is the poison decision. One rotten
 * envelope can never wedge the walk behind it, and it is never applied; a redelivery under a new sequence
 * would be refused again on its own merits. A valid record then faces the conflict rule of
 * [SyncPayload]: against the ledger's tuple for its `(kind, record_id)`, strictly greater wins and is
 * applied (activity put = [Repository.upsertActivity], daily put = [Repository.upsertDaily], sleep put =
 * [Repository.upsertSleep], activity tombstone = [Repository.trashActivity] when the activity is locally
 * active — the existing trash, never a hard delete), anything else is superseded: marked applied
 * terminally in the ledger, repository untouched. Both outcomes advance the cursor. Daily and sleep have no
 * tombstones, so there is no delete path for them here (a `deleted: true` daily/sleep payload never gets
 * past [SyncPayload.decode]).
 *
 * Push is poll-diff, shaped after `HomeServerPush` but with hashes (the precedent decides what is new by
 * id; here they are SHA-256 of the record's JSON, per record): an active activity, a daily summary or a
 * sleep summary whose hash differs from the ledger's — or that the ledger has never seen, or (activities
 * only) has as deleted — goes out as a new put envelope; a ledger activity record that is not deleted but
 * is not locally active (trashed, restored-then-trashed again, or purged from the trash for good) goes out
 * as a tombstone, and a daily/sleep record missing locally sends nothing (no tombstone exists for it). One
 * record per envelope, stamped with the clamp `max(nowMs, lastStamp + 1)` so a sender's stamps never go
 * backwards even on a slow clock. A network failure stops the batch: already-posted records keep their
 * ledger entries, the failed one does not get its hash recorded, so the next tick sends it again (the
 * relay's `message_id` dedupe, and C2's transport retry of the same bytes, cover the case where the first
 * attempt did land server-side).
 *
 * No schema, worker, HTTP transport or UI in C1: everything durable is behind [SyncStateStore], everything
 * on the wire behind [SyncTransport]. C2 persists the store (schema 16) and makes apply-plus-ledger atomic
 * in one database transaction through [SyncStateStore.transaction] (see there); the order, conflict rule and
 * poison-cursor behaviour here are unchanged by that wiring.
 */
class SyncEngine(
    private val repo: Repository,
    private val store: SyncStateStore,
    private val transport: SyncTransport,
    private val keys: SyncKeys,
    private val nowMs: () -> Long,
    private val random: SecureRandom = SecureRandom(),
) {
    private enum class PullOutcome { Applied, Superseded, Refused, Duplicate }

    fun syncOnce(): SyncReport {
        var pulled = 0
        var applied = 0
        var superseded = 0
        var refused = 0
        var duplicatesSkipped = 0

        while (true) {
            val batch = transport.listEnvelopes(store.cursor(), PAGE)
            if (batch.isEmpty()) break
            for (item in batch) {
                pulled++
                // One transaction per envelope (M2 PR-C2): apply + ledger + applied message + cursor land
                // together or not at all. The fetch above is outside it, and opening/decoding do no I/O, so
                // no network work ever runs inside the block. A failure inside rolls back and propagates:
                // the cursor has not moved, so the next round walks this envelope again.
                store.transaction {
                    when (process(item.envelope)) {
                        PullOutcome.Applied -> applied++
                        PullOutcome.Superseded -> superseded++
                        PullOutcome.Refused -> refused++
                        PullOutcome.Duplicate -> duplicatesSkipped++
                    }
                    // The cursor walks past every outcome, poison and duplicates included: see the class doc.
                    store.setCursor(item.seq)
                }
            }
            if (batch.size < PAGE) break
        }

        var pushed = 0
        var pushFailed = false
        for (action in pushActions()) {
            val stampMs = nextStampMs()
            val payload = when {
                action.deleted -> SyncPayload.encodeTombstone(action.id, stampMs, ownSenderHex(), Instant.ofEpochMilli(stampMs))
                action.kind == SyncPayload.KIND_DAILY -> SyncPayload.encodeDaily(action.daily!!, stampMs, ownSenderHex(), Instant.ofEpochMilli(stampMs))
                action.kind == SyncPayload.KIND_SLEEP -> SyncPayload.encodeSleep(action.sleep!!, stampMs, ownSenderHex(), Instant.ofEpochMilli(stampMs))
                else -> SyncPayload.encodeActivity(action.activity!!, stampMs, ownSenderHex(), Instant.ofEpochMilli(stampMs))
            }
            val workspaceKey = keys.workspaceKeyFor(keys.currentEpoch)
                ?: throw IllegalStateException("There is no workspace key for epoch ${keys.currentEpoch} to send with.")
            val envelope = SyncEnvelope.seal(payload, workspaceKey, keys.signerSeed, keys.currentEpoch, random)
            try {
                transport.postEnvelope(envelope)
            } catch (e: Exception) {
                pushFailed = true
                break
            }
            // Any answer counts, duplicate 200 included: the relay having it is the outcome sending wanted.
            // The post above is network work and stays outside; the ledger marking after it is one transaction
            // (M2 PR-C2), so the record entry and the applied-message mark land together or not at all.
            store.transaction {
                store.putRecord(
                    SyncRecordState(
                        kind = action.kind,
                        id = action.id,
                        stampMs = stampMs,
                        senderIdHex = ownSenderHex(),
                        messageIdHex = syncMessageIdHex(envelope) ?: throw IllegalStateException("A sealed envelope has no message id."),
                        hashHex = action.hashHex,
                        deleted = action.deleted,
                    ),
                )
                syncMessageIdHex(envelope)?.let(store::markMessageApplied)
            }
            pushed++
        }

        return SyncReport(pulled, applied, superseded, refused, duplicatesSkipped, pushed, pushFailed)
    }

    /** Opens, validates, conflicts and (when it wins) applies one pulled envelope. Refusals are outcomes, not crashes. */
    private fun process(envelope: ByteArray): PullOutcome {
        val knownMessageId = syncMessageIdHex(envelope)
        if (knownMessageId != null && store.isMessageApplied(knownMessageId)) return PullOutcome.Duplicate

        val opened = try {
            SyncEnvelope.open(
                envelope,
                workspaceKeyFor = { keys.workspaceKeyFor(it) },
                senderPubFor = { senderId -> store.senderPubFor(senderId) ?: keys.senderPubFor(senderId) },
                highestEpochSeen = store.highestEpoch(),
            )
        } catch (e: SyncEnvelopeException) {
            return PullOutcome.Refused
        } catch (e: IllegalArgumentException) {
            return PullOutcome.Refused
        }
        if (opened.epoch > store.highestEpoch()) store.setHighestEpoch(opened.epoch)

        val decoded = try {
            SyncPayload.decode(opened.plain, opened.senderId)
        } catch (e: SyncPayloadException) {
            return PullOutcome.Refused
        }
        if (decoded.updatedAtMs > store.lastStamp()) store.setLastStamp(decoded.updatedAtMs)

        val messageIdHex = SyncHex.encode(opened.messageId)
        val incoming = decoded.conflictKey(opened.messageId)
        val existing = store.record(decoded.kind, decoded.id)
        if (existing != null && incoming <= existing.conflictKey()) {
            store.markMessageApplied(messageIdHex)
            return PullOutcome.Superseded
        }

        val hashHex: String?
        if (decoded.deleted) {
            // Only activities have tombstones; a deleted daily/sleep payload is already refused by decode,
            // and refused again here rather than silently applied as a delete that does not exist.
            if (decoded.kind != SyncPayload.KIND_ACTIVITY) return PullOutcome.Refused
            if (repo.getActivity(decoded.id) != null) {
                repo.trashActivity(decoded.id, Instant.ofEpochMilli(decoded.updatedAtMs))
            }
            hashHex = null
        } else {
            when (decoded.kind) {
                SyncPayload.KIND_DAILY -> {
                    val daily = decoded.daily ?: return PullOutcome.Refused
                    repo.upsertDaily(daily)
                    hashHex = SyncPayload.dailyHashHex(daily)
                }

                SyncPayload.KIND_SLEEP -> {
                    val sleep = decoded.sleep ?: return PullOutcome.Refused
                    repo.upsertSleep(sleep)
                    hashHex = SyncPayload.sleepHashHex(sleep)
                }

                else -> {
                    val activity = decoded.activity ?: return PullOutcome.Refused
                    repo.upsertActivity(activity)
                    hashHex = SyncPayload.activityHashHex(activity)
                }
            }
        }
        store.putRecord(
            SyncRecordState(decoded.kind, decoded.id, decoded.updatedAtMs, decoded.senderIdHex, messageIdHex, hashHex, decoded.deleted),
        )
        store.markMessageApplied(messageIdHex)
        return PullOutcome.Applied
    }

    /** The next stamp for this device: its clock, never behind the last stamp it claimed or saw. */
    private fun nextStampMs(): Long {
        val stamp = maxOf(nowMs(), store.lastStamp() + 1)
        store.setLastStamp(stamp)
        return stamp
    }

    private fun ownSenderHex(): String = SyncHex.encode(keys.ownSenderId)

    private data class PushAction(
        val kind: String,
        val id: String,
        val deleted: Boolean,
        val activity: Activity? = null,
        val daily: DailySummary? = null,
        val sleep: SleepSummary? = null,
        val hashHex: String?,
    )

    /**
     * What the poll-diff would send now, one action per record, in kind-then-id order so stamps are assigned
     * deterministically: changed or new or restored records (activities, daily summaries, sleep summaries) as
     * puts, ledger-known non-deleted activities that are not locally active (trashed or purged) as tombstones.
     * A daily/sleep record the ledger knows but this device does not hold sends nothing: those kinds have no
     * tombstone, and a not-yet-pulled record must never read as a deletion.
     */
    private fun pushActions(): List<PushAction> {
        val ledger = store.records().associateBy { it.kind to it.id }
        val actions = mutableListOf<PushAction>()

        val active = repo.listActivities(limit = Int.MAX_VALUE)
            .mapNotNull { repo.getActivity(it.id) }
            .associateBy { it.id }
        for ((id, activity) in active) {
            val hash = SyncPayload.activityHashHex(activity)
            val known = ledger[SyncPayload.KIND_ACTIVITY to id]
            if (known == null || known.deleted || known.hashHex != hash) {
                actions += PushAction(SyncPayload.KIND_ACTIVITY, id, deleted = false, activity = activity, hashHex = hash)
            }
        }
        for ((kindId, known) in ledger) {
            if (kindId.first == SyncPayload.KIND_ACTIVITY && kindId.second !in active && !known.deleted) {
                actions += PushAction(SyncPayload.KIND_ACTIVITY, kindId.second, deleted = true, hashHex = null)
            }
        }

        // Every local daily and sleep record, over the same far bounds Backup lists with; hashed over the same
        // dailyJson/sleepJson the encode uses, so an unchanged record pulled from a peer hashes equal here.
        for (daily in repo.listDaily(ALL_DAILY_START, ALL_DAILY_END)) {
            val hash = SyncPayload.dailyHashHex(daily)
            val known = ledger[SyncPayload.KIND_DAILY to daily.date.toString()]
            if (known == null || known.deleted || known.hashHex != hash) {
                actions += PushAction(SyncPayload.KIND_DAILY, daily.date.toString(), deleted = false, daily = daily, hashHex = hash)
            }
        }
        for (sleep in repo.listSleep(ALL_DAILY_START, ALL_DAILY_END)) {
            val hash = SyncPayload.sleepHashHex(sleep)
            val known = ledger[SyncPayload.KIND_SLEEP to sleep.date.toString()]
            if (known == null || known.deleted || known.hashHex != hash) {
                actions += PushAction(SyncPayload.KIND_SLEEP, sleep.date.toString(), deleted = false, sleep = sleep, hashHex = hash)
            }
        }
        return actions.sortedWith(compareBy({ it.kind }, { it.id }))
    }

    private companion object {
        const val PAGE = 100

        /** The bounds Backup lists all daily/sleep records over (`FAR_PAST`/`FAR_FUTURE` there): every stored day. */
        val ALL_DAILY_START: LocalDate = LocalDate.of(1970, 1, 1)
        val ALL_DAILY_END: LocalDate = LocalDate.of(2200, 1, 1)
    }
}
