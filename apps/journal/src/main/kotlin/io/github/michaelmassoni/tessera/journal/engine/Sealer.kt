package io.github.michaelmassoni.tessera.journal.engine

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts pages and photos with AES-256-GCM under one [key] (docs/journal.md, Privacy). Each result
 * is a random IV, then the ciphertext. The name something is sealed under has to be given to open it,
 * so one page's file can't stand in for another's.
 */
class Sealer(
    key: ByteArray,
) {
    private val key = SecretKeySpec(key, "AES")

    fun seal(
        name: String,
        plain: ByteArray,
    ): ByteArray {
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(name.toByteArray())
        return iv + cipher.doFinal(plain)
    }

    /** @throws IllegalArgumentException if [sealed] is damaged, or was sealed under another name or key. */
    fun open(
        name: String,
        sealed: ByteArray,
    ): ByteArray {
        require(sealed.size > IV_SIZE) { "Too short to be sealed" }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_SIZE))
            cipher.updateAAD(name.toByteArray())
            cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
        } catch (e: GeneralSecurityException) {
            throw IllegalArgumentException("Couldn't open $name", e)
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
        const val KEY_SIZE = 32
        private val random = SecureRandom()

        fun newKey(): ByteArray = ByteArray(KEY_SIZE).also(random::nextBytes)
    }
}
