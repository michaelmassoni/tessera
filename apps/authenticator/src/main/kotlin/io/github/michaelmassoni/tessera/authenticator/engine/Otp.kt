package io.github.michaelmassoni.tessera.authenticator.engine

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** One-time codes: HOTP (RFC 4226), TOTP (RFC 6238) and Steam's variant. */
object Otp {
    private const val STEAM_ALPHABET = "23456789BCDFGHJKMNPQRTVWXY"
    private val POWERS = intArrayOf(1, 10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000)

    /** The HOTP code for [counter]. */
    fun hotp(
        secret: ByteArray,
        counter: Long,
        digits: Int = 6,
        algorithm: Algorithm = Algorithm.Sha1,
    ): String {
        val binary = truncate(secret, counter, algorithm)
        return (binary % POWERS[digits]).toString().padStart(digits, '0')
    }

    /** The TOTP counter (time step) at [nowMillis]. */
    fun step(
        nowMillis: Long,
        period: Int,
    ): Long = Math.floorDiv(nowMillis / 1000, period.toLong())

    /** Seconds until the code at [nowMillis] changes (period … 1). */
    fun secondsLeft(
        nowMillis: Long,
        period: Int,
    ): Int = period - Math.floorMod(nowMillis / 1000, period.toLong()).toInt()

    /** The code [account] shows at [nowMillis] (for HOTP, the code of its current counter). */
    fun code(
        account: Account,
        nowMillis: Long,
    ): String =
        when (account.type) {
            OtpType.Hotp -> hotp(account.secret, account.counter, account.digits, account.algorithm)
            OtpType.Totp -> hotp(account.secret, step(nowMillis, account.period), account.digits, account.algorithm)
            OtpType.Steam -> steam(account.secret, step(nowMillis, account.period))
        }

    /** Steam Guard: five characters from Steam's alphabet, HMAC-SHA1. */
    fun steam(
        secret: ByteArray,
        counter: Long,
    ): String {
        var value = truncate(secret, counter, Algorithm.Sha1)
        return buildString {
            repeat(5) {
                append(STEAM_ALPHABET[value % STEAM_ALPHABET.length])
                value /= STEAM_ALPHABET.length
            }
        }
    }

    /** "123 456", "1234 5678", "1234 567"; Steam codes as they are. */
    fun grouped(code: String): String =
        when (code.length) {
            6 -> "${code.take(3)} ${code.drop(3)}"
            7, 8 -> "${code.take(4)} ${code.drop(4)}"
            else -> code
        }

    private fun truncate(
        secret: ByteArray,
        counter: Long,
        algorithm: Algorithm,
    ): Int {
        val mac = Mac.getInstance(algorithm.mac)
        // An empty key can't make a JCA key spec; such accounts are refused when added anyway.
        mac.init(SecretKeySpec(secret.takeIf { it.isNotEmpty() } ?: byteArrayOf(0), algorithm.mac))
        val message = ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() }
        val hash = mac.doFinal(message)
        val offset = hash.last().toInt() and 0x0f
        return ((hash[offset].toInt() and 0x7f) shl 24) or
            ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or
            (hash[offset + 3].toInt() and 0xff)
    }
}
