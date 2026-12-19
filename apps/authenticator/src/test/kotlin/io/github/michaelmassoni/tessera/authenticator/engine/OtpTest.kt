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

    @Test fun `base32 matches RFC 4648`() {
        val vectors =
            listOf(
                "f" to "MY",
                "fo" to "MZXQ",
                "foo" to "MZXW6",
                "foob" to "MZXW6YQ",
                "fooba" to "MZXW6YTB",
                "foobar" to "MZXW6YTBOI",
            )
        for ((plain, encoded) in vectors) {
            assertEquals(encoded, Base32.encode(plain.toByteArray()))
            assertArrayEquals(plain, plain.toByteArray(), Base32.decode(encoded))
            // RFC 4648 pads to a multiple of eight; keys turn up both ways.
            assertArrayEquals(plain, plain.toByteArray(), Base32.decode(encoded.padEnd((encoded.length + 7) / 8 * 8, '=')))
        }
        // Lengths no byte count encodes to: 1, 3 and 6 characters (mod 8).
        assertNull(Base32.decode("MZX"))
        assertNull(Base32.decode("MZXW6Y"))
        // Letters outside the alphabet: 0, 1, 8 and 9 aren't Base32.
        assertNull(Base32.decode("MZXW0YTB"))
        assertNull(Base32.decode("MZXW8YTB"))
    }

    @Test fun `base32 keys with stray bits after the last byte`() {
        // A 26-character key is 130 bits: 16 bytes and 2 spare bits. Sites that pick random
        // Base32 letters instead of encoding random bytes leave those bits set ("…PEZ"), and
        // Google Authenticator ignores them, so they mustn't stop the key being added.
        val clean = Base32.decode("JBSWY3DPEHPK3PXPJBSWY3DPEA")!!
        assertEquals(16, clean.size)
        assertArrayEquals(clean, Base32.decode("JBSWY3DPEHPK3PXPJBSWY3DPEB"))
        assertArrayEquals(clean, Base32.decode("JBSWY3DPEHPK3PXPJBSWY3DPED"))
    }

    @Test fun `hotp matches RFC 4226`() {
        val expected = listOf("755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489")
        expected.forEachIndexed { i, code -> assertEquals(code, Otp.hotp(rfcKey, i.toLong())) }
        // The counter is all 8 bytes: 2^33 + 1 isn't counter 1 (checked against openssl's HMAC).
        assertEquals("612511", Otp.hotp(rfcKey, (1L shl 33) + 1))
    }

    @Test fun `totp matches RFC 6238`() {
        val sha256 = "12345678901234567890123456789012".toByteArray()
        val sha512 = "1234567890123456789012345678901234567890123456789012345678901234".toByteArray()
        val cases =
            listOf(
                59L to listOf("94287082", "46119246", "90693936"),
                1111111109L to listOf("07081804", "68084774", "25091201"),
                1111111111L to listOf("14050471", "67062674", "99943326"),
                1234567890L to listOf("89005924", "91819424", "93441116"),
                2000000000L to listOf("69279037", "90698825", "38618901"),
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
        // Steam Guard against a reference computed outside this code (openssl HMAC-SHA1, the
        // same truncation, then base 26 least significant first).
        val boeing = Base32.decode("JRZCL47CMXVOQMNPZR2F7J4RGI")!!
        assertEquals("C2F47", Otp.steam(boeing, 0))
        assertEquals("WR5P6", Otp.steam(boeing, 1234567890L / 30))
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
