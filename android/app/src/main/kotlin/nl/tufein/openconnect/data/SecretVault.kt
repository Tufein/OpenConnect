package nl.tufein.openconnect.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * The app's own secret store: a normal preferences file holding one encrypted JSON blob. The encryption key lives in the
 * Android Keystore, so the file alone is useless. Existing secrets from the old AndroidX store are copied once, after
 * which the old file is only a fallback.
 */
internal class SecretVault(
    private val backing: SharedPreferences,
    private val cipher: SecretCipher,
) : SharedPreferences {

    private val values = LinkedHashMap<String, String>()
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    init {
        load()
    }

    private fun load() {
        val raw = backing.getString(BLOB_KEY, null) ?: return
        require(raw.startsWith(PREFIX)) { "unknown secret vault format" }
        val encrypted = Base64.getDecoder().decode(raw.substring(PREFIX.length))
        val json = String(cipher.decrypt(encrypted), StandardCharsets.UTF_8)
        val stored = JSONObject(json)
        stored.keys().forEach { key -> values[key] = stored.getString(key) }
    }

    /**
     * Copies the old AndroidX secrets into this vault once. The marker stays behind even when every secret is later
     * removed, so an old file can never bring a deleted key back.
     */
    @Synchronized
    fun migrateFrom(legacy: SharedPreferences?) {
        if (backing.getBoolean(MIGRATED_KEY, false)) return
        if (legacy == null) return
        val old = legacy.all.entries.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }
        if (old.isEmpty()) {
            backing.edit().putBoolean(MIGRATED_KEY, true).commit()
            return
        }
        // A value already in the vault wins: it was written by this version, so it is newer than the old store.
        val copied = old.filter { (key, _) -> key !in values }
        if (copied.isNotEmpty()) {
            copied.forEach { (key, value) -> values[key] = value }
            persist()
            copied.forEach { (key, value) -> check(getString(key, null) == value) { "secret $key did not survive the migration" } }
        }
        backing.edit().putBoolean(MIGRATED_KEY, true).commit()
    }

    @Synchronized
    private fun persist() {
        val json = JSONObject()
        values.forEach { (key, value) -> json.put(key, value) }
        val encrypted = cipher.encrypt(json.toString().toByteArray(StandardCharsets.UTF_8))
        val encoded = PREFIX + Base64.getEncoder().encodeToString(encrypted)
        check(backing.edit().putString(BLOB_KEY, encoded).commit()) { "could not write the secret vault" }
    }

    @Synchronized
    private fun applyChanges(changes: Map<String, String?>, clear: Boolean) {
        val touched = mutableSetOf<String>()
        if (clear) {
            touched += values.keys
            values.clear()
        }
        changes.forEach { (key, value) ->
            touched += key
            if (value == null) values.remove(key) else values[key] = value
        }
        if (touched.isEmpty()) return
        persist()
        touched.forEach { key -> listeners.toList().forEach { it.onSharedPreferenceChanged(this, key) } }
    }

    override fun getAll(): MutableMap<String, *> = synchronized(this) { LinkedHashMap<String, Any>(values) }

    override fun getString(key: String?, defValue: String?): String? =
        synchronized(this) { if (key == null) defValue else values[key] ?: defValue }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        throw UnsupportedOperationException("the secret vault only stores strings")

    override fun getInt(key: String?, defValue: Int): Int =
        throw UnsupportedOperationException("the secret vault only stores strings")

    override fun getLong(key: String?, defValue: Long): Long =
        throw UnsupportedOperationException("the secret vault only stores strings")

    override fun getFloat(key: String?, defValue: Float): Float =
        throw UnsupportedOperationException("the secret vault only stores strings")

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        throw UnsupportedOperationException("the secret vault only stores strings")

    override fun contains(key: String?): Boolean = synchronized(this) { key != null && values.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener == null) return
        synchronized(this) { if (listener !in listeners) listeners += listener }
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener == null) return
        synchronized(this) { listeners -= listener }
    }

    private inner class Editor : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, String?>()
        private var clear = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            changes[key ?: throw NullPointerException("key")] = value
            return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
            throw UnsupportedOperationException("the secret vault only stores strings")

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor =
            throw UnsupportedOperationException("the secret vault only stores strings")

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor =
            throw UnsupportedOperationException("the secret vault only stores strings")

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor =
            throw UnsupportedOperationException("the secret vault only stores strings")

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
            throw UnsupportedOperationException("the secret vault only stores strings")

        override fun remove(key: String?): SharedPreferences.Editor {
            changes[key ?: throw NullPointerException("key")] = null
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clear = true
            changes.clear()
            return this
        }

        override fun commit(): Boolean {
            applyChanges(changes, clear)
            return true
        }

        override fun apply() {
            commit()
        }
    }

    companion object {
        private const val BLOB_KEY = "vault"
        private const val MIGRATED_KEY = "migrated"
        private const val PREFIX = "v1:"

        fun open(context: Context, cipher: SecretCipher): SecretVault =
            SecretVault(context.getSharedPreferences("secret_vault", Context.MODE_PRIVATE), cipher)
    }
}
