// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The curve operations the sync envelope and slots need (M2 PR-A), behind one seam so the provider can be
 * swapped without touching the envelope code. Keys are raw bytes only: a 32-byte Ed25519 seed (never an
 * expanded key), a 32-byte X25519 scalar and 32-byte public keys. Public keys are derived from the seed or
 * scalar here, so there is one place that answers "what is the public half of this secret".
 *
 * The only implementation ([BcCurveOps]) uses the BouncyCastle lightweight API (`org.bouncycastle.crypto.*`).
 * No JCE provider is registered; the HKDF below is written out on [Mac] `HmacSHA256`, like the PBKDF2 in
 * `BackupCrypto`, so its answers are the same on every platform.
 */
internal interface SyncCurveOps {
    /** The X25519 public key for a 32-byte scalar. */
    fun xPublicKey(priv32: ByteArray): ByteArray

    /** The raw 32-byte X25519 agreement of a scalar and a peer public key. A small-order peer gives all zeros. */
    fun xAgreement(priv32: ByteArray, pub32: ByteArray): ByteArray

    /** The Ed25519 public key for a 32-byte seed. */
    fun edPublicKey(seed32: ByteArray): ByteArray

    /** The 64-byte Ed25519 signature of [msg] under a 32-byte seed. */
    fun edSign(seed32: ByteArray, msg: ByteArray): ByteArray

    /** Whether [sig64] is a valid Ed25519 signature of [msg] under [pub32]; malformed input is simply false. */
    fun edVerify(pub32: ByteArray, msg: ByteArray, sig64: ByteArray): Boolean
}

/**
 * The public halves of a device's secrets, for the one caller outside this module (M2 PR-C2: the app derives
 * its own Ed25519 public key — and with it its sender id — and its X25519 public key from the seeds and
 * scalars it keeps in the secret vault). Delegates to the same [BcCurveOps] the envelopes use, so there is
 * still exactly one place that answers "what is the public half of this secret"; no secret ever crosses here.
 */
object SyncKeyDerivation {
    /** The 32-byte Ed25519 public key for a 32-byte seed. */
    fun edPublicKey(seed32: ByteArray): ByteArray = BcCurveOps.edPublicKey(seed32)

    /** The 32-byte X25519 public key for a 32-byte scalar. */
    fun xPublicKey(priv32: ByteArray): ByteArray = BcCurveOps.xPublicKey(priv32)
}

/** [SyncCurveOps] on BouncyCastle's lightweight API. Nothing here registers a JCE provider. */
internal object BcCurveOps : SyncCurveOps {
    override fun xPublicKey(priv32: ByteArray): ByteArray {
        require(priv32.size == 32) { "An X25519 scalar is 32 bytes." }
        return X25519PrivateKeyParameters(priv32.copyOf()).generatePublicKey().encoded.copyOf()
    }

    override fun xAgreement(priv32: ByteArray, pub32: ByteArray): ByteArray {
        require(priv32.size == 32) { "An X25519 scalar is 32 bytes." }
        require(pub32.size == 32) { "An X25519 public key is 32 bytes." }
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(priv32.copyOf()))
        val out = ByteArray(32)
        agreement.calculateAgreement(X25519PublicKeyParameters(pub32.copyOf()), out, 0)
        return out
    }

    override fun edPublicKey(seed32: ByteArray): ByteArray {
        require(seed32.size == 32) { "An Ed25519 seed is 32 bytes." }
        return Ed25519PrivateKeyParameters(seed32.copyOf()).generatePublicKey().encoded.copyOf()
    }

    override fun edSign(seed32: ByteArray, msg: ByteArray): ByteArray {
        require(seed32.size == 32) { "An Ed25519 seed is 32 bytes." }
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed32.copyOf()))
        signer.update(msg, 0, msg.size)
        return signer.generateSignature()
    }

    override fun edVerify(pub32: ByteArray, msg: ByteArray, sig64: ByteArray): Boolean {
        if (pub32.size != 32 || sig64.size != 64) return false
        val signer = Ed25519Signer()
        signer.init(false, Ed25519PublicKeyParameters(pub32.copyOf()))
        signer.update(msg, 0, msg.size)
        return try {
            signer.verifySignature(sig64.copyOf())
        } catch (e: RuntimeException) {
            // A signature that is not even a canonical Ed25519 signature does not verify; it is not a crash.
            false
        }
    }
}

/**
 * HKDF (RFC 5869) with HMAC-SHA256, written out on [Mac] like the PBKDF2 in `BackupCrypto` instead of asking a
 * library for it, so the bytes are the same everywhere. An absent salt is 32 zero bytes, as the RFC says.
 */
internal object HkdfSha256 {
    private const val HASH_SIZE = 32

    /** `PRK = HMAC(salt, IKM)`; an empty salt means 32 zero bytes. */
    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray = hmac(if (salt.isEmpty()) ByteArray(HASH_SIZE) else salt, ikm)

    /** `T(1) = HMAC(PRK, info || 0x01)`, `T(n) = HMAC(PRK, T(n-1) || info || n)`, concatenated and cut to [length]. */
    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(prk.size == HASH_SIZE) { "An HKDF PRK from SHA-256 is 32 bytes." }
        require(length in 1..255 * HASH_SIZE) { "HKDF-SHA256 can give at most ${255 * HASH_SIZE} bytes." }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var written = 0
        var counter = 1
        while (written < length) {
            mac.update(previous)
            mac.update(info)
            previous = mac.doFinal(byteArrayOf(counter.toByte()))
            val take = minOf(HASH_SIZE, length - written)
            previous.copyInto(out, written, 0, take)
            written += take
            counter++
        }
        return out
    }

    /** Extract then expand: the one-step form the slot wrap uses. */
    fun derive(salt: ByteArray, ikm: ByteArray, info: ByteArray, length: Int = 32): ByteArray =
        expand(extract(salt, ikm), info, length)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}

/** AES-256-GCM for the envelope and the slots, with the header bytes as associated data, as in `BackupCrypto`. */
internal object Aes256Gcm {
    private const val TAG_BITS = 128

    fun crypt(mode: Int, key32: ByteArray, nonce12: ByteArray, aad: ByteArray, input: ByteArray, inputAt: Int = 0, inputSize: Int = input.size - inputAt): ByteArray {
        require(key32.size == 32) { "An AES-256 key is 32 bytes." }
        require(nonce12.size == 12) { "An AES-GCM nonce for sync is 12 bytes." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key32.copyOf(), "AES"), GCMParameterSpec(TAG_BITS, nonce12.copyOf()))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(input, inputAt, inputSize)
    }

    /** Encrypts [plain] and returns ciphertext plus the 16-byte tag. */
    fun seal(key32: ByteArray, nonce12: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray =
        crypt(Cipher.ENCRYPT_MODE, key32, nonce12, aad, plain)

    /** Decrypts [input] at [inputAt]; a tag failure is a [GeneralSecurityException] for the caller to refuse. */
    fun open(key32: ByteArray, nonce12: ByteArray, aad: ByteArray, input: ByteArray, inputAt: Int, inputSize: Int): ByteArray =
        crypt(Cipher.DECRYPT_MODE, key32, nonce12, aad, input, inputAt, inputSize)
}
