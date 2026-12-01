package nl.tufein.openconnect.data

/**
 * Encrypts and decrypts the secret vault's bytes. The real implementation uses the Android Keystore; tests use a
 * reversible fake so the vault's own bookkeeping can be checked on the JVM.
 */
internal interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray
}
