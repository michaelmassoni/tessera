package io.github.michaelmassoni.tessera.authenticator.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpUriTest {
    private var n = 0
    private val ids = { "id${n++}" }

    private fun one(text: String): Account = (OtpUri.parseScan(text, 5, ids) as Scanned.Accounts).accounts.single()

    @Test fun `reads Google's key URI format`() {
        val a = one("otpauth://totp/Example:alice%40google.com?secret=JBSWY3DPEHPK3PXP&issuer=Example")
        assertEquals("Example", a.issuer)
        assertEquals("alice@google.com", a.name)
        assertEquals("JBSWY3DPEHPK3PXP", Base32.encode(a.secret))
        assertEquals(OtpType.Totp, a.type)
        assertEquals(6, a.digits)
        assertEquals(30, a.period)
        assertEquals(5L, a.addedAt)

        val h = one("otpauth://hotp/me+2fa@example.com?secret=jbswy3dpehpk3pxp&counter=7&digits=8&algorithm=SHA256")
        assertEquals("", h.issuer)
        assertEquals("me+2fa@example.com", h.name)
        assertEquals(OtpType.Hotp, h.type)
        assertEquals(7L, h.counter)
        assertEquals(8, h.digits)
        assertEquals(Algorithm.Sha256, h.algorithm)

        // issuer= wins over the label's; spaces in labels.
        val s = one("otpauth://totp/Old%20Name:Bob%20Smith?secret=JBSWY3DPEHPK3PXP&issuer=New%20Name&period=60")
        assertEquals("New Name", s.issuer)
        assertEquals("Bob Smith", s.name)
        assertEquals(60, s.period)
    }

    @Test fun `steam, unusable links and other QR codes`() {
        assertEquals(OtpType.Steam, one("otpauth://totp/Steam:me?secret=JBSWY3DPEHPK3PXP&issuer=Steam&encoder=steam").type)
        assertEquals(OtpType.Steam, one("otpauth://steam/Steam:me?secret=JBSWY3DPEHPK3PXP").type)
        assertTrue(OtpUri.parseScan("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&algorithm=MD5") is Scanned.Unusable)
        assertTrue(OtpUri.parseScan("otpauth://totp/x?secret=") is Scanned.Unusable)
        assertTrue(OtpUri.parseScan("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&digits=4") is Scanned.Unusable)
        assertTrue(OtpUri.parseScan("otpauth://motp/x?secret=JBSWY3DPEHPK3PXP") is Scanned.Unusable)
        assertEquals(
            Scanned.MicrosoftPush,
            OtpUri.parseScan(
                "phonefactor://activate_account?code=123456789&url=https%3a%2f%2fmobileappcommunicator.auth.microsoft.com%2factivate%2f123",
            ),
        )
        assertEquals(Scanned.NotOtp, OtpUri.parseScan("https://example.com"))
        assertEquals(Scanned.NotOtp, OtpUri.parseScan("WIFI:S:home;T:WPA;P:secret;;"))
    }

    @Test fun `formatting round trips`() {
        val accounts =
            listOf(
                one("otpauth://totp/Example:alice%40google.com?secret=JBSWY3DPEHPK3PXP&issuer=Example"),
                one("otpauth://hotp/A%20B?secret=JBSWY3DPEHPK3PXP&counter=3&digits=8&algorithm=SHA512"),
                one("otpauth://totp/Steam:me?secret=JBSWY3DPEHPK3PXP&issuer=Steam&encoder=steam"),
            )
        for (a in accounts) {
            val back = one(OtpUri.format(a))
            assertTrue("${OtpUri.format(a)} → $back", a.copy(id = back.id) == back)
        }
    }

    @Test fun `formatting round trips names with colons, plus signs and accents`() {
        val key = Base32.decode("JBSWY3DPEHPK3PXP")!!
        val accounts =
            listOf(
                Account("x", "Foo:Bar", "me", key),
                Account("x", "Acme", "team:ops", key),
                Account("x", "", "host:22", key),
                Account("x", "Bank & Co", "me+2fa@example.com", key),
                Account("x", "Société Générale", "Zoë 李", key, type = OtpType.Hotp, counter = 9),
                Account("x", " ", "only a name", key),
            )
        for (a in accounts) {
            val link = OtpUri.format(a)
            val back = one(link)
            assertEquals(link, a.issuer.trim(), back.issuer)
            assertEquals(link, a.name, back.name)
        }
    }

    @Test fun `google authenticator transfers, single and in parts`() {
        val a = one("otpauth://totp/GitHub:me?secret=JBSWY3DPEHPK3PXP&issuer=GitHub")
        val b = one("otpauth://hotp/me@x?secret=GEZDGNBVGY3TQOJQ&counter=4&digits=8&algorithm=SHA256")
        val single = OtpUri.parseScan(Migration.encode(listOf(a, b)), 5, ids) as Scanned.Accounts
        assertEquals(listOf("GitHub", ""), single.accounts.map { it.issuer })
        assertEquals(listOf("me", "me@x"), single.accounts.map { it.name })
        assertEquals(listOf(OtpType.Totp, OtpType.Hotp), single.accounts.map { it.type })
        assertEquals(4L, single.accounts[1].counter)
        assertEquals(8, single.accounts[1].digits)
        assertEquals(Algorithm.Sha256, single.accounts[1].algorithm)
        assertTrue(single.accounts[0].secret.contentEquals(a.secret))

        val part = OtpUri.parseScan(Migration.encode(listOf(a), size = 3, index = 1, batchId = 42), 5, ids) as Scanned.TransferPart
        assertEquals(1, part.index)
        assertEquals(3, part.size)
        assertEquals(42, part.batchId)
        assertEquals(1, part.accounts.size)

        assertTrue(OtpUri.parseScan("otpauth-migration://offline?data=%%%") is Scanned.Unusable)
    }

    @Test fun `a real google authenticator export`() {
        // The example transfer in extract_otp_secrets' documentation: "Example:alice@google.com", key JBSWY3DPEHPK3PXP.
        val uri =
            "otpauth-migration://offline?data=" +
                "CjEKCkhlbGxvId6tvu8SGEV4YW1wbGU6YWxpY2VAZ29vZ2xlLmNvbRoHRXhhbXBsZSABKAEwAhABGAEgACjr4JL2Ag%3D%3D"
        val a = (OtpUri.parseScan(uri, 5, ids) as Scanned.Accounts).accounts.single()
        assertEquals("Example", a.issuer)
        assertEquals("alice@google.com", a.name)
        assertEquals("JBSWY3DPEHPK3PXP", Base32.encode(a.secret))
        assertEquals(OtpType.Totp, a.type)
    }
}

class TransfersTest {
    private val a = Account("a", "A", "a", byteArrayOf(1))
    private val b = Account("b", "B", "b", byteArrayOf(2))

    @Test fun `a transfer completes once every part is in, in any order`() {
        val c = TransferCollector()
        assertEquals(null, c.offer(Scanned.TransferPart(listOf(b), 1, 2, 7)))
        assertEquals(1, c.scanned)
        // The same part again doesn't count twice.
        assertEquals(null, c.offer(Scanned.TransferPart(listOf(b), 1, 2, 7)))
        assertEquals(listOf(a, b), c.offer(Scanned.TransferPart(listOf(a), 0, 2, 7)))
        // Another transfer starts over.
        assertEquals(null, c.offer(Scanned.TransferPart(listOf(a), 0, 3, 8)))
        assertEquals(1, c.scanned)
        assertEquals(3, c.size)
    }

    @Test fun `a screenshot's codes resolve together`() {
        val r =
            Scans.resolve(
                listOf(
                    Scanned.Accounts(listOf(a)),
                    Scanned.TransferPart(listOf(b), 0, 3, 1),
                    Scanned.MicrosoftPush,
                    Scanned.Unusable("x"),
                    Scanned.NotOtp,
                ),
            )
        assertEquals(listOf(a, b), r.accounts)
        assertTrue(r.microsoft)
        assertEquals(1, r.unusable)
        assertEquals(2, r.missingParts)
    }
}
