package io.github.michaelmassoni.tessera.core.settings

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The password is wrong, or the file's beginning is damaged: they can't be told apart. */
class WrongPasswordException : IOException("Wrong password")

/** A key made from a password. Making one is slow on purpose, so it's kept (sealed) between backups. */
class BackupKey(
    val salt: ByteArray,
    val iterations: Int,
    val key: ByteArray,
) {
    companion object {
        /** OWASP's figure for PBKDF2 with HMAC-SHA256 (2023). */
        const val ITERATIONS = 600_000
        private const val KEY_BITS = 256

        fun of(
            password: String,
            salt: ByteArray = ByteArray(EncryptedBackup.SALT).also(SecureRandom()::nextBytes),
            iterations: Int = ITERATIONS,
        ): BackupKey {
            val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
            try {
                return BackupKey(salt, iterations, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
            } finally {
                spec.clearPassword()
            }
        }
    }
}

/**
 * A backup encrypted with a password (docs/backup.md, Encrypted backups), in plain Kotlin so it's
 * unit tested. The header names the format, the password's salt and iterations, and a random value
 * from which, with the password's key, comes the key for this one file. The backup follows in
 * chunks of 64 KB, each sealed with AES-256-GCM. A chunk's nonce is its number and whether it's the
 * last, so chunks can't be changed, moved or left out, and a file that was cut off is noticed.
 */
object EncryptedBackup {
    internal const val SALT = 16
    private val MAGIC = "TESSERA1".toByteArray()
    private const val FILE_SALT = 32
    private const val HEADER = 8 + 4 + SALT + FILE_SALT
    private const val CHUNK = 64 * 1024
    private const val TAG = 16

    /** More than any version writes: a made-up file can't keep the phone busy for hours. */
    private const val MAX_ITERATIONS = 10_000_000

    /** Whether a file starting with [start] (8 bytes or more) is one. */
    fun isEncrypted(start: ByteArray): Boolean = start.size >= MAGIC.size && start.copyOf(MAGIC.size).contentEquals(MAGIC)

    /** Whether [input] is one; reads its beginning. */
    fun isEncrypted(input: InputStream): Boolean = isEncrypted(input.readUpTo(MAGIC.size))

    /** Encrypts what's written to it into [out]. The file is only whole once it's closed, which closes [out] too. */
    fun output(
        out: OutputStream,
        key: BackupKey,
    ): OutputStream {
        val header =
            ByteBuffer
                .allocate(HEADER)
                .put(MAGIC)
                .putInt(key.iterations)
                .put(key.salt)
                .put(ByteArray(FILE_SALT).also(SecureRandom()::nextBytes))
                .array()
        out.write(header)
        return Sealing(out, fileKey(key.key, header), header)
    }

    /**
     * What [input] holds, decrypted with [password]. Nothing is given out that wasn't checked.
     * @throws WrongPasswordException if it doesn't open. Reading throws [RestoreRefused] (Incomplete) if it's damaged or cut off.
     */
    fun input(
        input: InputStream,
        password: String,
    ): InputStream {
        val header = input.readUpTo(HEADER)
        if (header.size < HEADER || !isEncrypted(header)) throw IOException("Not an encrypted backup")
        val fields = ByteBuffer.wrap(header, MAGIC.size, HEADER - MAGIC.size)
        val iterations = fields.getInt()
        if (iterations !in 1..MAX_ITERATIONS) throw IOException("Unreadable header")
        val salt = ByteArray(SALT).also(fields::get)
        return Opening(input, fileKey(BackupKey.of(password, salt, iterations).key, header), header).also { it.open() }
    }

    private fun fileKey(
        key: ByteArray,
        header: ByteArray,
    ): SecretKeySpec {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        return SecretKeySpec(mac.doFinal(header), "AES")
    }

    private fun cipher(
        mode: Int,
        key: SecretKeySpec,
        header: ByteArray,
        number: Long,
        last: Boolean,
    ): Cipher {
        // The key is this file's alone, so counting never repeats a nonce.
        val nonce =
            ByteBuffer
                .allocate(12)
                .putLong(number)
                .putInt(if (last) 1 else 0)
                .array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG * 8, nonce))
            updateAAD(header)
        }
    }

    private class Sealing(
        private val out: OutputStream,
        private val key: SecretKeySpec,
        private val header: ByteArray,
    ) : OutputStream() {
        private val buffer = ByteArray(CHUNK)
        private var filled = 0
        private var number = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            var from = off
            while (from < off + len) {
                // Only written once more comes, so the last chunk is known when closing.
                if (filled == CHUNK) seal(last = false)
                val n = minOf(CHUNK - filled, off + len - from)
                b.copyInto(buffer, filled, from, from + n)
                filled += n
                from += n
            }
        }

        private fun seal(last: Boolean) {
            out.write(cipher(Cipher.ENCRYPT_MODE, key, header, number++, last).doFinal(buffer, 0, filled))
            filled = 0
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            out.use { seal(last = true) }
        }
    }

    private class Opening(
        input: InputStream,
        private val key: SecretKeySpec,
        private val header: ByteArray,
    ) : InputStream() {
        private val input = DataInputStream(input)
        private var next = this.input.readUpTo(CHUNK + TAG)
        private var plain = ByteArray(0)
        private var at = 0
        private var number = 0L
        private var last = false

        /** Decrypts the next chunk. Which one is last shows only by nothing following it. */
        fun open() {
            val chunk = next
            next = if (chunk.size == CHUNK + TAG) input.readUpTo(CHUNK + TAG) else ByteArray(0)
            last = next.isEmpty()
            try {
                plain = cipher(Cipher.DECRYPT_MODE, key, header, number, last).doFinal(chunk)
            } catch (e: GeneralSecurityException) {
                // A first chunk that isn't last but has lost what follows can't open as the last one either.
                if (number == 0L && !cutOffAfter(chunk)) throw WrongPasswordException()
                throw RestoreRefused(RestoreRefused.Reason.Incomplete).apply { initCause(e) }
            }
            at = 0
            number++
        }

        /** Whether the first chunk opens as one with more after it: the password is right, and the rest is missing. */
        private fun cutOffAfter(chunk: ByteArray): Boolean =
            last &&
                try {
                    cipher(Cipher.DECRYPT_MODE, key, header, 0, last = false).doFinal(chunk)
                    true
                } catch (_: GeneralSecurityException) {
                    false
                }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (len == 0) return 0
            while (at == plain.size) {
                if (last) return -1
                open()
            }
            val n = minOf(len, plain.size - at)
            plain.copyInto(b, off, at, at + n)
            at += n
            return n
        }

        override fun close() = input.close()
    }

    /** Up to [count] bytes: fewer only at the end. */
    private fun InputStream.readUpTo(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var n = 0
        while (n < count) {
            val read = read(bytes, n, count - n)
            if (read < 0) break
            n += read
        }
        return if (n == count) bytes else bytes.copyOf(n)
    }
}
