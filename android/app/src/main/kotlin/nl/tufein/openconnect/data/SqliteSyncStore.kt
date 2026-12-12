package nl.tufein.openconnect.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import nl.tufein.openconnect.core.sync.SyncPairedSender
import nl.tufein.openconnect.core.sync.SyncRecordState
import nl.tufein.openconnect.core.sync.SyncStateStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Hex and base64 for the sync ids and keys, in the small forms the sync tables and the vault carry. The core's
 * own hex is internal to that module, so the app keeps this twin — validation is the point either way: an id
 * that is not exactly the promised length is refused, never guessed at.
 */
internal object SyncBytes {
    private const val HEX = "0123456789abcdef"

    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xff
            append(HEX[v shr 4])
            append(HEX[v and 0x0f])
        }
    }

    fun unhex(text: String, expectedBytes: Int? = null): ByteArray {
        val normalised = text.lowercase()
        require(expectedBytes == null || normalised.length == expectedBytes * 2) { "This sync id has ${text.length} hex characters, not ${expectedBytes?.times(2)}." }
        require(normalised.length % 2 == 0 && normalised.all { it in HEX }) { "This sync id is not hex." }
        return ByteArray(normalised.length / 2) { i ->
            ((HEX.indexOf(normalised[2 * i]) shl 4) or HEX.indexOf(normalised[2 * i + 1])).toByte()
        }
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)

    /**
     * Base64url without padding, the form the recovery slot travels in (M2 PR-D2): it survives a
     * copy-and-paste through anything that treats the text as a URL or trims its ends, where the plain
     * base64 form would break.
     */
    fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun unb64url(text: String): ByteArray = Base64.getUrlDecoder().decode(text.trim())
}

/**
 * M2 PR-C2: the sync engine's durable state on schema 16, in the same database file and through the same
 * helper as [SqliteRepository] — one connection, which is what makes the atomicity below possible at all.
 *
 * The ledger rows of `sync_records` carry the conflict tuple (stamp, sender id, message id) and the poll-diff
 * hash as the blobs the schema declares; `sync_state` carries the small values as text under the keys
 * `highest_epoch`, `pull_cursor_seq`, `last_stamp_ms`, `paired_senders_json` and `workspace_id`. Paired
 * senders are a JSON array of `{sender_id, pubkey_b64}` objects — the app data layer's existing JSON-in-a-row
 * convention (org.json, as in the vault and the remembered watches), so a damaged value reads as "no senders
 * paired yet" rather than taking the engine down with it. M2 PR-D1 adds an optional `xpubkey_b64` to each
 * object (the sender's X25519 public key, for wrapping a fresh epoch slot at revocation): entries written
 * before D1 have no such field and read back with a null X25519 pub until a later pairing teaches this
 * device one, with no data lost.
 *
 * [transaction] is [SqliteRepository.inTransaction]: the engine wraps one pulled envelope (repository apply,
 * ledger entry, applied message, cursor, epoch and stamp movement) and one successful push's ledger marking
 * in it, with all network work outside. The repository's own writes nest inside it (Android transactions nest
 * as a stack on the one connection), so a failure halfway through an apply rolls the repository write back
 * together with everything here, and the next sync walks the envelope again from the unmoved cursor.
 *
 * [putRecord] is open so a test can fail the ledger write halfway through an apply and prove the rollback.
 */
open class SqliteSyncStore(private val repo: SqliteRepository) : SyncStateStore {

    override fun <T> transaction(block: () -> T): T = repo.inTransaction(block)

    override fun record(kind: String, id: String): SyncRecordState? =
        repo.readableDatabase.query("sync_records", null, "kind = ? AND record_id = ?", arrayOf(kind, id), null, null, null).use { c ->
            if (c.moveToFirst()) c.syncRecord() else null
        }

    override fun putRecord(record: SyncRecordState) {
        val values = ContentValues().apply {
            put("kind", record.kind)
            put("record_id", record.id)
            put("stamp_ms", record.stampMs)
            put("sender_id", SyncBytes.unhex(record.senderIdHex, 16))
            put("message_id", SyncBytes.unhex(record.messageIdHex, 16))
            put("deleted", if (record.deleted) 1 else 0)
            put("hash", record.hashHex?.let { SyncBytes.unhex(it) })
        }
        repo.writableDatabase.insertWithOnConflict("sync_records", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun records(): List<SyncRecordState> =
        repo.readableDatabase.query("sync_records", null, null, null, null, null, "kind, record_id").use { c ->
            val out = ArrayList<SyncRecordState>(c.count)
            while (c.moveToNext()) out.add(c.syncRecord())
            out
        }

    private fun android.database.Cursor.syncRecord(): SyncRecordState {
        val hashIndex = getColumnIndexOrThrow("hash")
        return SyncRecordState(
            kind = getString(getColumnIndexOrThrow("kind")),
            id = getString(getColumnIndexOrThrow("record_id")),
            stampMs = getLong(getColumnIndexOrThrow("stamp_ms")),
            senderIdHex = SyncBytes.hex(getBlob(getColumnIndexOrThrow("sender_id"))),
            messageIdHex = SyncBytes.hex(getBlob(getColumnIndexOrThrow("message_id"))),
            hashHex = if (isNull(hashIndex)) null else SyncBytes.hex(getBlob(hashIndex)),
            deleted = getInt(getColumnIndexOrThrow("deleted")) != 0,
        )
    }

    override fun isMessageApplied(messageIdHex: String): Boolean {
        // A blob key cannot ride a selection argument (those bind as text), so the id goes in as a blob literal.
        // The literal is built only from the hex encoding of the decoded bytes — digits and a–f, nothing else.
        val literal = SyncBytes.hex(SyncBytes.unhex(messageIdHex, 16))
        return repo.readableDatabase.rawQuery(
            "SELECT 1 FROM sync_messages WHERE message_id = X'$literal' LIMIT 1", null,
        ).use { it.moveToFirst() }
    }

    override fun markMessageApplied(messageIdHex: String) {
        val values = ContentValues().apply {
            put("message_id", SyncBytes.unhex(messageIdHex, 16))
            put("applied_ms", System.currentTimeMillis())
        }
        repo.writableDatabase.insertWithOnConflict("sync_messages", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun appliedMessages(): Set<String> =
        repo.readableDatabase.query("sync_messages", arrayOf("message_id"), null, null, null, null, null).use { c ->
            val out = LinkedHashSet<String>()
            while (c.moveToNext()) out.add(SyncBytes.hex(c.getBlob(0)))
            out
        }

    override fun cursor(): Long = stateLong(KEY_CURSOR)

    override fun setCursor(seq: Long) {
        if (seq > cursor()) putState(KEY_CURSOR, seq.toString())
    }

    override fun highestEpoch(): UInt = stateLong(KEY_HIGHEST_EPOCH).toUInt()

    override fun setHighestEpoch(epoch: UInt) {
        if (epoch.toLong() > stateLong(KEY_HIGHEST_EPOCH)) putState(KEY_HIGHEST_EPOCH, epoch.toString())
    }

    override fun lastStamp(): Long = stateLong(KEY_LAST_STAMP)

    override fun setLastStamp(stampMs: Long) {
        if (stampMs > lastStamp()) putState(KEY_LAST_STAMP, stampMs.toString())
    }

    /** The workspace this device syncs in, as the schema-16 state carries it alongside the settings copy. */
    fun workspaceId(): String? = stateValue(KEY_WORKSPACE_ID)?.takeIf { it.isNotBlank() }

    fun setWorkspaceId(workspaceId: String) {
        if (workspaceId != workspaceId()) putState(KEY_WORKSPACE_ID, workspaceId)
    }

    override fun senderPubFor(senderId: ByteArray): ByteArray? =
        pairedSenders().firstOrNull { it.senderId.contentEquals(senderId) }?.edPub?.copyOf()

    override fun putSenderPub(senderId: ByteArray, pub: ByteArray) {
        require(senderId.size == 16) { "A sender id is 16 bytes." }
        require(pub.size == 32) { "An Ed25519 public key is 32 bytes." }
        // Re-registering a sender (bootstrap, every round) must not erase an X25519 public key stored for it.
        val knownXPub = pairedSenders().firstOrNull { it.senderId.contentEquals(senderId) }?.xPub
        putPairedSender(senderId, pub, knownXPub)
    }

    /**
     * Every paired sender (sender id, Ed25519 public key, X25519 public key when known — M2 PR-D1);
     * a damaged stored value reads as none paired. Entries written before D1 carry no `xpubkey_b64`
     * and read back with xPub null.
     */
    fun pairedSenders(): List<SyncPairedSender> {
        val text = stateValue(KEY_PAIRED_SENDERS)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val o: JSONObject = array.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("sender_id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val pub = o.optString("pubkey_b64").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val edPub = runCatching { SyncBytes.unb64(pub) }.getOrNull()?.takeIf { it.size == 32 } ?: return@mapNotNull null
                val senderIdBytes = runCatching { SyncBytes.unhex(id, 16) }.getOrNull() ?: return@mapNotNull null
                val xText = o.optString("xpubkey_b64").takeIf { it.isNotBlank() }
                val xPub = xText?.let { runCatching { SyncBytes.unb64(it) }.getOrNull()?.takeIf { bytes -> bytes.size == 32 } }
                SyncPairedSender(senderIdBytes, edPub, xPub)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Stores (replaces) a paired sender with both public keys; [xPub] may be null (see [SyncPairedSender]). */
    fun putPairedSender(senderId: ByteArray, edPub: ByteArray, xPub: ByteArray?) {
        require(senderId.size == 16) { "A sender id is 16 bytes." }
        require(edPub.size == 32) { "An Ed25519 public key is 32 bytes." }
        require(xPub == null || xPub.size == 32) { "An X25519 public key is 32 bytes." }
        val without = pairedSenders().filterNot { it.senderId.contentEquals(senderId) }
        val entry = SyncPairedSender(senderId.copyOf(), edPub.copyOf(), xPub?.copyOf())
        putState(KEY_PAIRED_SENDERS, encodeSenders(without + entry))
    }

    /** Drops a paired sender (revocation). */
    fun removePairedSender(senderId: ByteArray) {
        val remaining = pairedSenders().filterNot { it.senderId.contentEquals(senderId) }
        putState(KEY_PAIRED_SENDERS, encodeSenders(remaining))
    }

    private fun encodeSenders(senders: List<SyncPairedSender>): String {
        val array = JSONArray()
        for (sender in senders) {
            val o = JSONObject().put("sender_id", SyncBytes.hex(sender.senderId)).put("pubkey_b64", SyncBytes.b64(sender.edPub))
            // The X25519 pub field is omitted while unknown, so a sender paired before D1 keeps its
            // exact C2 shape until a pairing teaches this device its X25519 pub.
            sender.xPub?.let { o.put("xpubkey_b64", SyncBytes.b64(it)) }
            array.put(o)
        }
        return array.toString()
    }

    private fun stateValue(key: String): String? =
        repo.readableDatabase.query("sync_state", arrayOf("value"), "key = ?", arrayOf(key), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun stateLong(key: String): Long = stateValue(key)?.toLongOrNull() ?: 0L

    private fun putState(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        repo.writableDatabase.insertWithOnConflict("sync_state", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    companion object {
        const val KEY_HIGHEST_EPOCH = "highest_epoch"
        const val KEY_CURSOR = "pull_cursor_seq"
        const val KEY_LAST_STAMP = "last_stamp_ms"
        const val KEY_PAIRED_SENDERS = "paired_senders_json"
        const val KEY_WORKSPACE_ID = "workspace_id"
    }
}
