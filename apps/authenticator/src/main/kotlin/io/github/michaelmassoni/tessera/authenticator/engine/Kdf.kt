package io.github.michaelmassoni.tessera.authenticator.engine

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The key derivations encrypted exports use: PBKDF2-HMAC-SHA256 (2FAS) and scrypt (RFC 7914,
 * Aegis). Android has no scrypt, and a whole crypto library for one function isn't worth it.
 */
object Kdf {
    fun pbkdf2(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        length: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.takeIf { it.isNotEmpty() } ?: byteArrayOf(0), "HmacSHA256"))
        val out = ByteArray(length)
        var block = 1
        var offset = 0
        while (offset < length) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = mac.doFinal(u)
                for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
            }
            val n = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, n)
            offset += n
            block++
        }
        return out
    }

    fun scrypt(
        password: ByteArray,
        salt: ByteArray,
        n: Int,
        r: Int,
        p: Int,
        length: Int,
    ): ByteArray {
        require(n > 1 && n and (n - 1) == 0) { "N must be a power of 2" }
        val blockBytes = 128 * r
        val b = pbkdf2(password, salt, 1, p * blockBytes)
        val words = 32 * r
        val x = IntArray(words)
        val v = IntArray(words * n)
        val y = IntArray(words)
        for (i in 0 until p) {
            for (k in 0 until words) x[k] = le(b, i * blockBytes + k * 4)
            for (j in 0 until n) {
                System.arraycopy(x, 0, v, j * words, words)
                blockMix(x, y, r)
            }
            for (j in 0 until n) {
                val idx = (x[(2 * r - 1) * 16] and (n - 1))
                for (k in 0 until words) x[k] = x[k] xor v[idx * words + k]
                blockMix(x, y, r)
            }
            for (k in 0 until words) {
                val off = i * blockBytes + k * 4
                b[off] = x[k].toByte()
                b[off + 1] = (x[k] ushr 8).toByte()
                b[off + 2] = (x[k] ushr 16).toByte()
                b[off + 3] = (x[k] ushr 24).toByte()
            }
        }
        return pbkdf2(password, b, 1, length)
    }

    private fun le(
        bytes: ByteArray,
        off: Int,
    ): Int =
        (bytes[off].toInt() and 0xff) or ((bytes[off + 1].toInt() and 0xff) shl 8) or
            ((bytes[off + 2].toInt() and 0xff) shl 16) or ((bytes[off + 3].toInt() and 0xff) shl 24)

    /** scryptBlockMix in place on [b] (2r blocks of 16 words), [y] as scratch. */
    private fun blockMix(
        b: IntArray,
        y: IntArray,
        r: Int,
    ) {
        val x = IntArray(16)
        System.arraycopy(b, (2 * r - 1) * 16, x, 0, 16)
        for (i in 0 until 2 * r) {
            for (k in 0 until 16) x[k] = x[k] xor b[i * 16 + k]
            salsa8(x)
            // Even blocks to the first half, odd to the second.
            val dest = (i / 2 + (i % 2) * r) * 16
            System.arraycopy(x, 0, y, dest, 16)
        }
        System.arraycopy(y, 0, b, 0, 32 * r)
    }

    private fun salsa8(b: IntArray) {
        val x = b.copyOf()
        repeat(4) {
            x[4] = x[4] xor Integer.rotateLeft(x[0] + x[12], 7)
            x[8] = x[8] xor Integer.rotateLeft(x[4] + x[0], 9)
            x[12] = x[12] xor Integer.rotateLeft(x[8] + x[4], 13)
            x[0] = x[0] xor Integer.rotateLeft(x[12] + x[8], 18)
            x[9] = x[9] xor Integer.rotateLeft(x[5] + x[1], 7)
            x[13] = x[13] xor Integer.rotateLeft(x[9] + x[5], 9)
            x[1] = x[1] xor Integer.rotateLeft(x[13] + x[9], 13)
            x[5] = x[5] xor Integer.rotateLeft(x[1] + x[13], 18)
            x[14] = x[14] xor Integer.rotateLeft(x[10] + x[6], 7)
            x[2] = x[2] xor Integer.rotateLeft(x[14] + x[10], 9)
            x[6] = x[6] xor Integer.rotateLeft(x[2] + x[14], 13)
            x[10] = x[10] xor Integer.rotateLeft(x[6] + x[2], 18)
            x[3] = x[3] xor Integer.rotateLeft(x[15] + x[11], 7)
            x[7] = x[7] xor Integer.rotateLeft(x[3] + x[15], 9)
            x[11] = x[11] xor Integer.rotateLeft(x[7] + x[3], 13)
            x[15] = x[15] xor Integer.rotateLeft(x[11] + x[7], 18)
            x[1] = x[1] xor Integer.rotateLeft(x[0] + x[3], 7)
            x[2] = x[2] xor Integer.rotateLeft(x[1] + x[0], 9)
            x[3] = x[3] xor Integer.rotateLeft(x[2] + x[1], 13)
            x[0] = x[0] xor Integer.rotateLeft(x[3] + x[2], 18)
            x[6] = x[6] xor Integer.rotateLeft(x[5] + x[4], 7)
            x[7] = x[7] xor Integer.rotateLeft(x[6] + x[5], 9)
            x[4] = x[4] xor Integer.rotateLeft(x[7] + x[6], 13)
            x[5] = x[5] xor Integer.rotateLeft(x[4] + x[7], 18)
            x[11] = x[11] xor Integer.rotateLeft(x[10] + x[9], 7)
            x[8] = x[8] xor Integer.rotateLeft(x[11] + x[10], 9)
            x[9] = x[9] xor Integer.rotateLeft(x[8] + x[11], 13)
            x[10] = x[10] xor Integer.rotateLeft(x[9] + x[8], 18)
            x[12] = x[12] xor Integer.rotateLeft(x[15] + x[14], 7)
            x[13] = x[13] xor Integer.rotateLeft(x[12] + x[15], 9)
            x[14] = x[14] xor Integer.rotateLeft(x[13] + x[12], 13)
            x[15] = x[15] xor Integer.rotateLeft(x[14] + x[13], 18)
        }
        for (i in 0 until 16) b[i] += x[i]
    }
}
