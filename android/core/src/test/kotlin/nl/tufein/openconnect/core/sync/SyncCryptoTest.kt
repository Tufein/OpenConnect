// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.sync

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M2 PR-A: the curve seam and the hand-rolled HKDF, checked against the published RFC answers before any
 * envelope is trusted: HKDF-SHA256 (RFC 5869 appendix A), X25519 (RFC 7748 sections 5.2 and 6.1) and
 * Ed25519 (RFC 8032 section 7.1). If BouncyCastle's lightweight API did not mean what the RFCs mean, this
 * is where it would show.
 */
class SyncCryptoTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun range(from: Int, size: Int) = ByteArray(size) { (from + it).toByte() }

    @Test
    fun `hkdf sha256 gives the rfc 5869 case 1 answer`() {
        // RFC 5869 A.1: IKM 22 x 0x0b, salt 00..0c, info f0..f9, L = 42.
        val ikm = ByteArray(22) { 0x0b }
        val salt = range(0x00, 13)
        val info = range(0xf0, 10)
        assertContentEquals(hex("077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5"), HkdfSha256.extract(salt, ikm), "PRK")
        assertContentEquals(
            hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            HkdfSha256.derive(salt, ikm, info, 42),
            "OKM",
        )
    }

    @Test
    fun `hkdf sha256 gives the rfc 5869 case 2 answer`() {
        // RFC 5869 A.2: IKM 00..4f, salt 60..af, info b0..ff (80 octets each), L = 82.
        val ikm = range(0x00, 80)
        val salt = range(0x60, 80)
        val info = range(0xb0, 80)
        assertContentEquals(hex("06a6b88c5853361a06104c9ceb35b45cef760014904671014a193f40c15fc244"), HkdfSha256.extract(salt, ikm), "PRK")
        assertContentEquals(
            hex(
                "b11e398dc80327a1c8e7f78c596a49344f012eda2d4efad8a050cc4c19afa97c" +
                    "59045a99cac7827271cb41c65e590e09da3275600c2f09b8367793a9aca3db71" +
                    "cc30c58179ec3e87c14c01d5c1f3434f1d87",
            ),
            HkdfSha256.derive(salt, ikm, info, 82),
            "OKM",
        )
    }

    @Test
    fun `hkdf sha256 gives the rfc 5869 case 3 answer with an empty salt`() {
        // RFC 5869 A.3: IKM 22 x 0x0b, no salt (32 zero bytes), no info, L = 42.
        val ikm = ByteArray(22) { 0x0b }
        assertContentEquals(
            hex("19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04"),
            HkdfSha256.extract(ByteArray(0), ikm),
            "PRK of the empty salt",
        )
        assertContentEquals(
            hex("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"),
            HkdfSha256.derive(ByteArray(0), ikm, ByteArray(0), 42),
            "OKM",
        )
    }

    @Test
    fun `x25519 gives the rfc 7748 section 5_2 answers`() {
        // RFC 7748 5.2, X25519(scalar, u-coordinate) -> output u-coordinate, both published vectors.
        val cases = listOf(
            Triple(
                "a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4",
                "e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c",
                "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            ),
            Triple(
                "4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d",
                "e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493",
                "95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957",
            ),
        )
        for ((scalar, u, expected) in cases) {
            assertContentEquals(hex(expected), BcCurveOps.xAgreement(hex(scalar), hex(u)), "X25519($scalar, $u)")
        }
    }

    @Test
    fun `x25519 public keys and the shared secret are the rfc 7748 section 6_1 ones`() {
        // RFC 7748 6.1: Alice and Bob, their public keys from their scalars, and their shared secret both ways.
        val alicePriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val alicePub = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bobPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bobPub = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
        assertContentEquals(alicePub, BcCurveOps.xPublicKey(alicePriv), "Alice's public key")
        assertContentEquals(bobPub, BcCurveOps.xPublicKey(bobPriv), "Bob's public key")
        assertContentEquals(shared, BcCurveOps.xAgreement(alicePriv, bobPub), "Alice's side of the shared secret")
        assertContentEquals(shared, BcCurveOps.xAgreement(bobPriv, alicePub), "Bob's side of the shared secret")
    }

    @Test
    fun `ed25519 gives the rfc 8032 test 1 answer`() {
        // RFC 8032 7.1 TEST 1: seed -> public key, signature of the empty message, and verification.
        val seed = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val pub = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val signature = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        assertContentEquals(pub, BcCurveOps.edPublicKey(seed), "public key from the seed")
        assertContentEquals(signature, BcCurveOps.edSign(seed, ByteArray(0)), "signature of the empty message")
        assertTrue(BcCurveOps.edVerify(pub, ByteArray(0), signature), "the published signature verifies")
        assertFalse(BcCurveOps.edVerify(pub, byteArrayOf(0x72), signature), "a different message does not")
    }

    @Test
    fun `ed25519 gives the rfc 8032 test 2 answer`() {
        // RFC 8032 7.1 TEST 2: the one-byte message 0x72.
        val seed = hex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
        val pub = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val message = byteArrayOf(0x72)
        val signature = hex(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
        )
        assertContentEquals(pub, BcCurveOps.edPublicKey(seed), "public key from the seed")
        assertContentEquals(signature, BcCurveOps.edSign(seed, message), "signature of the 0x72 message")
        assertTrue(BcCurveOps.edVerify(pub, message, signature), "the published signature verifies")
        val flipped = signature.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertFalse(BcCurveOps.edVerify(pub, message, flipped), "a flipped signature byte does not verify")
    }

    @Test
    fun `sender id is the first sixteen bytes of the public key hash`() {
        // SHA-256 of TEST 1's public key, first 16 bytes; the same helper names slot recipients and senders.
        val pub = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        assertEquals(16, SyncEnvelope.senderId(pub).size)
        assertContentEquals(hex("21fe31dfa154a261626bf854046fd227"), SyncEnvelope.senderId(pub))
    }
}
