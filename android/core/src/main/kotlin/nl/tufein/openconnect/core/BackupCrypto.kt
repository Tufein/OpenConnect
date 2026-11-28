// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The password does not open this file, or the file is damaged: AES-GCM cannot tell those two apart, and neither can we. */
class WrongBackupPasswordException : Exception("Wrong password, or the file is damaged.")

/**
 * A backup protected with a password (v1.25.0, H4). The whole backup file is sealed in one envelope:
 *
 * ```
 * "OCENC" 0x01 | rounds (4 bytes, big-endian) | salt (16) | nonce (12) | AES-256-GCM ciphertext and tag (16)
 * ```
 *
 * The key is PBKDF2-HMAC-SHA256 over the password with that salt and number of rounds. Everything before the ciphertext
 * is authenticated as associated data, so a changed header fails like a changed byte of content. The password is
 * normalised (NFKC) first so the same letters typed another way open the same file, and encoded as UTF-8. PBKDF2 is
 * written out here on top of HMAC instead of asking the platform for it, so the key is the same on every phone and
 * every Java; a test checks it against the published vectors and a file made with Python.
 *
 * What this does not do: there is no way back from a forgotten password, and a short or common password is only as
 * strong as it is. The envelope is described in docs/OPEN-FORMAT.md.
 */
object BackupCrypto {
    private const val VERSION = 1
    private val MAGIC = byteArrayOf('O'.code.toByte(), 'C'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte())
    private const val VERSION_AT = 5
    private const val ROUNDS_AT = 6
    private const val SALT_AT = 10
    private const val SALT_SIZE = 16
    private const val NONCE_AT = SALT_AT + SALT_SIZE
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private const val TAG_SIZE = TAG_BITS / 8

    /** Everything before the ciphertext. */
    const val HEADER_SIZE = NONCE_AT + NONCE_SIZE

    /** What the envelope adds to a backup, in bytes. */
    const val OVERHEAD = HEADER_SIZE + TAG_SIZE

    /** The OWASP advice for PBKDF2-HMAC-SHA256. Written in the file, so it can be raised later without breaking old files. */
    const val ITERATIONS = 600_000

    /** A bigger number in a file is not a backup but a way to keep the phone busy; refused before any work is done. */
    const val MAX_ITERATIONS = 10_000_000

    const val MIN_PASSWORD_LENGTH = 8

    /** Long enough and not just spaces. Only checked when a file is made; a file that exists opens with whatever it was made with. */
    fun acceptable(password: String): Boolean = normalise(password).let { it.length >= MIN_PASSWORD_LENGTH && it.isNotBlank() }

    fun isEncrypted(bytes: ByteArray): Boolean = bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun encrypt(
        plain: ByteArray,
        password: String,
        iterations: Int = ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(acceptable(password)) { "The password must have at least $MIN_PASSWORD_LENGTH characters." }
        require(iterations in 1..MAX_ITERATIONS) { "The number of rounds is out of range." }
        val header = ByteArray(HEADER_SIZE)
        MAGIC.copyInto(header)
        header[VERSION_AT] = VERSION.toByte()
        ByteBuffer.wrap(header).putInt(ROUNDS_AT, iterations)
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        salt.copyInto(header, SALT_AT)
        nonce.copyInto(header, NONCE_AT)
        val sealed = cipher(Cipher.ENCRYPT_MODE, key(password, salt, iterations), nonce, header).doFinal(plain)
        return header + sealed
    }

    /**
     * The backup inside an envelope. [BackupException] for a file that is not an envelope, is cut short or comes from a
     * newer version; [WrongBackupPasswordException] when the password does not open it (or a byte was changed).
     */
    fun decrypt(bytes: ByteArray, password: String): ByteArray {
        if (!isEncrypted(bytes)) throw BackupException("This file is not protected with a password.")
        if (bytes.size < OVERHEAD) throw BackupException("This protected backup is cut short.")
        val version = bytes[VERSION_AT].toInt()
        if (version != VERSION) {
            throw BackupException(
                if (version > VERSION) "This backup was protected by a newer version of Cercis. Update the app first."
                else "This protected backup is damaged.",
            )
        }
        val rounds = ByteBuffer.wrap(bytes).getInt(ROUNDS_AT)
        if (rounds !in 1..MAX_ITERATIONS) throw BackupException("This protected backup is damaged.")
        val header = bytes.copyOf(HEADER_SIZE)
        val salt = bytes.copyOfRange(SALT_AT, SALT_AT + SALT_SIZE)
        val nonce = bytes.copyOfRange(NONCE_AT, NONCE_AT + NONCE_SIZE)
        return try {
            cipher(Cipher.DECRYPT_MODE, key(password, salt, rounds), nonce, header).doFinal(bytes, HEADER_SIZE, bytes.size - HEADER_SIZE)
        } catch (e: GeneralSecurityException) {
            throw WrongBackupPasswordException()
        }
    }

    private fun normalise(password: String) = Normalizer.normalize(password, Normalizer.Form.NFKC)

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val raw = pbkdf2(normalise(password).toByteArray(Charsets.UTF_8), salt, iterations, 32)
        return SecretKeySpec(raw, "AES").also { raw.fill(0) }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, nonce: ByteArray, header: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
        }

    /** PBKDF2 (RFC 8018) with HMAC-SHA256. An empty password is a zero byte for HMAC, which pads its key with zeros anyway. */
    internal fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (password.isEmpty()) ByteArray(1) else password, "HmacSHA256"))
        val blockSize = mac.macLength
        val out = ByteArray(length)
        var block = 1
        var written = 0
        while (written < length) {
            mac.update(salt)
            mac.update(ByteBuffer.allocate(4).putInt(block).array())
            var u = mac.doFinal()
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = mac.doFinal(u)
                for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
            }
            val take = minOf(blockSize, length - written)
            t.copyInto(out, written, 0, take)
            written += take
            block++
        }
        return out
    }
}
