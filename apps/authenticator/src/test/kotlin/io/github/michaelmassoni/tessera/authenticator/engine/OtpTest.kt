package io.github.michaelmassoni.tessera.authenticator.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpTest {
    private val rfcKey = "12345678901234567890".toByteArray()

    @Test fun `base32 round trips and reads keys as people type them`() {
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Base32.encode(rfcKey))
        assertArrayEquals(rfcKey, Base32.decode("gezd gnbv-gy3t qojq gezd gnbv gy3t qojq"))
        assertArrayEquals("foobar".toByteArray(), Base32.decode("MZXW6YTBOI======"))
        assertArrayEquals("f".toByteArray(), Base32.decode("MY"))
        assertNull(Base32.decode("not base32!"))
        assertNull(Base32.decode(""))
        assertNull(Base32.decode("A"))
    }

    @Test fun `hotp matches RFC 4226`() {
        val expected = listOf("755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489")
        expected.forEachIndexed { i, code -> assertEquals(code, Otp.hotp(rfcKey, i.toLong())) }
    }

    @Test fun `totp matches RFC 6238`() {
        val sha256 = "12345678901234567890123456789012".toByteArray()
        val sha512 = "1234567890123456789012345678901234567890123456789012345678901234".toByteArray()
        val cases =
            listOf(
                59L to listOf("94287082", "46119246", "90693936"),
                1111111109L to listOf("07081804", "68084774", "25091201"),
                1234567890L to listOf("89005924", "91819424", "93441116"),
                20000000000L to listOf("65353130", "77737706", "47863826"),
            )
        for ((seconds, codes) in cases) {
            val step = Otp.step(seconds * 1000, 30)
            assertEquals(codes[0], Otp.hotp(rfcKey, step, 8, Algorithm.Sha1))
            assertEquals(codes[1], Otp.hotp(sha256, step, 8, Algorithm.Sha256))
            assertEquals(codes[2], Otp.hotp(sha512, step, 8, Algorithm.Sha512))
        }
        assertEquals(1, Otp.secondsLeft(59_000, 30))
        assertEquals(30, Otp.secondsLeft(60_000, 30))
    }

    @Test fun `codes for each type, grouped for reading`() {
        val totp = Account("1", "GitHub", "me", rfcKey)
        assertEquals("287082", Otp.code(totp, 59_000))
        assertEquals("359152", Otp.code(totp.copy(type = OtpType.Hotp, counter = 2), 0))
        val steam = Otp.code(totp.copy(type = OtpType.Steam), 59_000)
        assertEquals(5, steam.length)
        assertTrue(steam.all { it in "23456789BCDFGHJKMNPQRTVWXY" })
        assertEquals("123 456", Otp.grouped("123456"))
        assertEquals("1234 5678", Otp.grouped("12345678"))
        assertEquals("1234 567", Otp.grouped("1234567"))
        assertEquals("R7VGX", Otp.grouped("R7VGX"))
    }

    @Test fun `accounts sort by issuer and search ignores case and accents`() {
        val a = Account("a", "Zoom", "z@x", rfcKey)
        val b = Account("b", "", "Ético", rfcKey)
        val c = Account("c", "amazon", "me", rfcKey)
        assertEquals(listOf("c", "b", "a"), Accounts.sorted(listOf(a, b, c)).map { it.id })
        assertEquals(listOf("b"), Accounts.search(listOf(a, b, c), "etico").map { it.id })
        assertEquals(listOf("a"), Accounts.search(listOf(a, b, c), "ZOOM z@").map { it.id })
        assertEquals(3, Accounts.search(listOf(a, b, c), " ").size)
        val (merged, skipped) = Accounts.merge(listOf(a), listOf(a.copy(id = "x", issuer = "zoom "), c, c.copy(id = "y")))
        assertEquals(listOf("a", "c"), merged.map { it.id })
        assertEquals(2, skipped)
    }
}
