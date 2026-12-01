package nl.tufein.openconnect.data

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The secret vault on Robolectric, with a reversible fake standing in for the Android Keystore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecretVaultTest {
    private lateinit var context: Context
    private val cipher = XorCipher()

    @Before
    fun clean() {
        context = ApplicationProvider.getApplicationContext()
        listOf("secret_vault", "legacy").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun vault() = SecretVault.open(context, cipher)
    private fun legacy() = context.getSharedPreferences("legacy", Context.MODE_PRIVATE)

    @Test
    fun `secrets round-trip and survive a restart without landing in the file as text`() {
        val first = vault()
        first.edit().putString("anthropic_api_key", "sk-secret-value").commit()

        assertEquals("sk-secret-value", first.getString("anthropic_api_key", null))
        val raw = context.getSharedPreferences("secret_vault", Context.MODE_PRIVATE)
            .getString("vault", null)
            .orEmpty()
        assertFalse(raw.contains("sk-secret-value"), "the value is not stored as plain text")
        assertFalse(raw.contains("anthropic_api_key"), "the key is not stored as plain text")

        val restarted = vault()
        assertEquals("sk-secret-value", restarted.getString("anthropic_api_key", null))
    }

    @Test
    fun `remove and clear keep the vault in step`() {
        val v = vault()
        v.edit().putString("one", "1").putString("two", "2").commit()

        v.edit().remove("one").commit()
        assertNull(v.getString("one", null))
        assertEquals("2", v.getString("two", null))

        v.edit().clear().commit()
        assertTrue(v.all.isEmpty())
        assertNull(vault().getString("two", null))
    }

    @Test
    fun `migration copies the old strings once and never brings a deleted key back`() {
        val old = legacy()
        old.edit().putString("token", "abc").putString("key", "xyz").putInt("count", 3).commit()

        val v = vault()
        v.migrateFrom(old)
        assertEquals("abc", v.getString("token", null))
        assertEquals("xyz", v.getString("key", null))
        assertFalse(v.all.containsKey("count"), "only string secrets migrate")

        v.edit().remove("token").commit()
        val restarted = vault()
        restarted.migrateFrom(old)
        assertNull(restarted.getString("token", null), "the migration marker stops a resurrection")
        assertEquals("xyz", restarted.getString("key", null))
    }

    @Test
    fun `a newer value already in the vault wins over the old store`() {
        val v = vault()
        v.edit().putString("token", "new").commit()
        val old = legacy()
        old.edit().putString("token", "old").putString("other", "kept").commit()

        v.migrateFrom(old)
        assertEquals("new", v.getString("token", null))
        assertEquals("kept", v.getString("other", null))
    }

    @Test
    fun `an unknown blob format is refused instead of silently overwritten`() {
        context.getSharedPreferences("secret_vault", Context.MODE_PRIVATE)
            .edit().putString("vault", "not-a-vault").commit()

        assertFailsWith<IllegalArgumentException> { vault() }
    }

    @Test
    fun `listeners hear about committed changes and stop after unregistering`() {
        val v = vault()
        var heard: String? = null
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> heard = key }
        v.registerOnSharedPreferenceChangeListener(listener)

        v.edit().putString("token", "one").commit()
        assertEquals("token", heard)

        heard = null
        v.unregisterOnSharedPreferenceChangeListener(listener)
        v.edit().putString("token", "two").commit()
        assertNull(heard)
    }

    /** Reversible, so the test can prove the vault encrypts without needing the Android Keystore. */
    private class XorCipher : SecretCipher {
        override fun encrypt(plain: ByteArray): ByteArray = plain.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
        override fun decrypt(encrypted: ByteArray): ByteArray = encrypt(encrypted)
    }
}
