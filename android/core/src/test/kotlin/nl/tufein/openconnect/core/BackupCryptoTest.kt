// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.security.SecureRandom
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * v1.25.0 (H4): a backup that can be protected with a password. The envelope is AES-256-GCM with a key from
 * PBKDF2-HMAC-SHA256, written in docs/OPEN-FORMAT.md. Without the password there is no content, a wrong password is a
 * clear refusal, and a damaged file never decrypts to something that looks right.
 */
class BackupCryptoTest {
    private val password = "correct horse battery staple"
    private val plain = "a backup, as gzip bytes in real life".toByteArray()

    /** A few iterations are enough to test the envelope; the real count is checked on its own below. */
    private fun encrypt(data: ByteArray = plain, pw: String = password) = BackupCrypto.encrypt(data, pw, iterations = 10)

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `pbkdf2 gives the published answers`() {
        // Test vectors for PBKDF2-HMAC-SHA256 with the password "password" and the salt "salt" (also what hashlib gives).
        val cases = mapOf(
            1 to "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            2 to "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            4096 to "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
        )
        for ((rounds, expected) in cases) {
            assertContentEquals(hex(expected), BackupCrypto.pbkdf2("password".toByteArray(), "salt".toByteArray(), rounds, 32), "$rounds rounds")
        }
    }

    @Test
    fun `pbkdf2 can give more than one block`() {
        val long = BackupCrypto.pbkdf2("password".toByteArray(), "salt".toByteArray(), 1, 64)
        assertEquals(64, long.size)
        assertContentEquals(BackupCrypto.pbkdf2("password".toByteArray(), "salt".toByteArray(), 1, 32), long.copyOf(32))
    }

    @Test
    fun `what is encrypted comes back with the same password`() {
        assertContentEquals(plain, BackupCrypto.decrypt(encrypt(), password))
    }

    @Test
    fun `an empty backup and a big one survive`() {
        assertContentEquals(ByteArray(0), BackupCrypto.decrypt(encrypt(ByteArray(0)), password))
        val big = ByteArray(3_000_000) { (it * 31).toByte() }
        assertContentEquals(big, BackupCrypto.decrypt(encrypt(big), password))
    }

    @Test
    fun `the file says it is encrypted and holds nothing readable`() {
        val sealed = encrypt()
        assertTrue(BackupCrypto.isEncrypted(sealed))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertFalse(BackupCrypto.isEncrypted(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0)), "a gzip backup is not encrypted")
        assertFalse(BackupCrypto.isEncrypted(ByteArray(0)))
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("backup, as gzip"), "the content is not in the file")
        assertEquals(plain.size + BackupCrypto.OVERHEAD, sealed.size)
    }

    @Test
    fun `every file gets its own salt and nonce`() {
        val a = encrypt()
        val b = encrypt()
        assertNotEquals(a.toList(), b.toList())
        assertContentEquals(plain, BackupCrypto.decrypt(a, password))
        assertContentEquals(plain, BackupCrypto.decrypt(b, password))
    }

    @Test
    fun `a wrong password is refused and says so`() {
        assertFailsWith<WrongBackupPasswordException> { BackupCrypto.decrypt(encrypt(), "correct horse battery stapl") }
        assertFailsWith<WrongBackupPasswordException> { BackupCrypto.decrypt(encrypt(), "Correct horse battery staple") }
        assertFailsWith<WrongBackupPasswordException> { BackupCrypto.decrypt(encrypt(), "") }
    }

    @Test
    fun `a damaged file never decrypts`() {
        val sealed = encrypt()
        // One bit in the content, in the tag, and in each part of the header: all refused, none gives wrong data.
        for (position in listOf(BackupCrypto.HEADER_SIZE, sealed.size - 1, 7, 12, 30)) {
            val damaged = sealed.copyOf()
            damaged[position] = (damaged[position].toInt() xor 1).toByte()
            assertFailsWith<Exception>("byte $position") { BackupCrypto.decrypt(damaged, password) }
        }
    }

    @Test
    fun `a file that is cut short is refused`() {
        val sealed = encrypt()
        assertFailsWith<BackupException> { BackupCrypto.decrypt(sealed.copyOf(BackupCrypto.OVERHEAD - 1), password) }
        assertFailsWith<Exception> { BackupCrypto.decrypt(sealed.copyOf(sealed.size - 3), password) }
    }

    @Test
    fun `a file that is not encrypted is told apart`() {
        val error = assertFailsWith<BackupException> { BackupCrypto.decrypt(plain, password) }
        assertTrue(error.message!!.contains("not protected", ignoreCase = true), error.message)
    }

    @Test
    fun `a newer version asks for an update instead of guessing`() {
        val newer = encrypt()
        newer[5] = 2
        val error = assertFailsWith<BackupException> { BackupCrypto.decrypt(newer, password) }
        assertTrue(error.message!!.contains("update", ignoreCase = true), error.message)
    }

    @Test
    fun `an absurd number of rounds is refused before it costs anything`() {
        for (rounds in listOf(0, -1, BackupCrypto.MAX_ITERATIONS + 1)) {
            val sealed = encrypt()
            java.nio.ByteBuffer.wrap(sealed).putInt(6, rounds)
            assertFailsWith<BackupException>("$rounds rounds") { BackupCrypto.decrypt(sealed, password) }
        }
    }

    @Test
    fun `the real number of rounds is the current advice`() {
        assertTrue(BackupCrypto.ITERATIONS >= 600_000, "OWASP's figure for PBKDF2-HMAC-SHA256")
        assertTrue(BackupCrypto.ITERATIONS <= BackupCrypto.MAX_ITERATIONS)
    }

    @Test
    fun `a password that is too short is not accepted for a new file`() {
        assertFailsWith<IllegalArgumentException> { encrypt(pw = "short") }
        assertFailsWith<IllegalArgumentException> { encrypt(pw = "       ") }
        assertTrue(BackupCrypto.acceptable("12345678"))
        assertFalse(BackupCrypto.acceptable("1234567"))
        assertFalse(BackupCrypto.acceptable("        "), "spaces alone are not a password")
    }

    @Test
    fun `letters typed in another way are the same password`() {
        val composed = Normalizer.normalize("pässwörd — 日本語 ①", Normalizer.Form.NFC)
        val decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD)
        assertNotEquals(composed.length, decomposed.length)
        assertContentEquals(plain, BackupCrypto.decrypt(encrypt(pw = composed), decomposed))
        assertContentEquals(plain, BackupCrypto.decrypt(encrypt(pw = decomposed), composed))
    }

    @Test
    fun `a file made by another implementation still opens`() {
        // Made with Python (hashlib.pbkdf2_hmac and cryptography's AESGCM), from the layout in docs/OPEN-FORMAT.md:
        // "OCENC" 0x01, rounds (1000, big-endian), salt 00..0f, nonce 10..1b, then ciphertext and tag.
        val golden = hex(
            "4f43454e4301000003e8000102030405060708090a0b0c0d0e0f101112131415161718191a1b" +
                "7482dd4f08e69ec1180a590ec0d38500e3f041ba0d304459626738c6",
        )
        assertContentEquals("hello cercis".toByteArray(), BackupCrypto.decrypt(golden, password))
        assertFailsWith<WrongBackupPasswordException> { BackupCrypto.decrypt(golden, "not the password") }
    }

    @Test
    fun `the random numbers come from the secure source`() {
        // Same seed twice would give the same salt; the default must not be seedable like that.
        val fixed = object : SecureRandom() {
            override fun nextBytes(bytes: ByteArray) { bytes.fill(7) }
        }
        val a = BackupCrypto.encrypt(plain, password, iterations = 10, random = fixed)
        val b = BackupCrypto.encrypt(plain, password, iterations = 10, random = fixed)
        assertContentEquals(a, b, "with a fixed source the file is fixed, so the source is the only thing that varies it")
        val first = BackupCrypto.encrypt(plain, password, iterations = 10)
        val second = BackupCrypto.encrypt(plain, password, iterations = 10)
        assertNotEquals(first.copyOfRange(10, 38).toList(), second.copyOfRange(10, 38).toList(), "salt and nonce differ")
    }
}
