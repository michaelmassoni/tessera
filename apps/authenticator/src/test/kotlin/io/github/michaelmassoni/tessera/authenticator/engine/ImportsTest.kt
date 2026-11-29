package io.github.michaelmassoni.tessera.authenticator.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportsTest {
    private fun file(name: String): String = javaClass.getResource("/imports/$name")!!.readText()

    private fun accounts(
        name: String,
        password: String? = null,
    ): Imported.Accounts = Imports.read(file(name), password) as Imported.Accounts

    /** Most samples hold these: Deno (TOTP SHA-1/6/30), SPDX (SHA-256/7/20), Airbnb (SHA-512/8/50)… */
    private fun checkCommon(
        list: List<Account>,
        all: Boolean = true,
    ) {
        val deno = list.first { it.issuer == "Deno" }
        assertEquals("Mason", deno.name)
        assertEquals("4SJHB4GSD43FZBAI7C2HLRJGPQ", Base32.encode(deno.secret))
        assertEquals(OtpType.Totp, deno.type)
        if (!all) return
        val spdx = list.first { it.issuer == "SPDX" }
        assertEquals(Algorithm.Sha256, spdx.algorithm)
        assertEquals(7, spdx.digits)
        assertEquals(20, spdx.period)
        val airbnb = list.first { it.issuer == "Airbnb" }
        assertEquals(Algorithm.Sha512, airbnb.algorithm)
        assertEquals(8, airbnb.digits)
        assertEquals(50, airbnb.period)
    }

    @Test fun `aegis plain and encrypted`() {
        val plain = accounts("aegis_plain.json")
        assertEquals(Source.Aegis, plain.source)
        assertEquals(7, plain.accounts.size)
        checkCommon(plain.accounts)
        assertEquals(OtpType.Steam, plain.accounts.first { it.issuer == "Boeing" }.type)
        assertEquals(10300L, plain.accounts.first { it.issuer == "WWE" }.counter)

        assertEquals(Imported.NeedsPassword(Source.Aegis), Imports.read(file("aegis_encrypted.json")))
        assertEquals(Imported.WrongPassword(Source.Aegis), Imports.read(file("aegis_encrypted.json"), "wrong"))
        val encrypted = accounts("aegis_encrypted.json", "test")
        assertEquals(7, encrypted.accounts.size)
        checkCommon(encrypted.accounts)
    }

    @Test fun `2fas plain and encrypted`() {
        val plain = accounts("2fas_authenticator_plain_v4.2fas")
        assertEquals(Source.TwoFas, plain.source)
        // 2FAS has no SHA-256 or SHA-512 TOTP, so its sample leaves SPDX and Airbnb out.
        assertEquals(5, plain.accounts.size)
        checkCommon(plain.accounts, all = false)
        assertEquals(OtpType.Steam, plain.accounts.first { it.issuer == "Boeing" }.type)
        assertEquals(Imported.NeedsPassword(Source.TwoFas), Imports.read(file("2fas_authenticator_encrypted_v4.2fas")))
        assertEquals(Imported.WrongPassword(Source.TwoFas), Imports.read(file("2fas_authenticator_encrypted_v4.2fas"), "nope"))
        val encrypted = accounts("2fas_authenticator_encrypted_v4.2fas", "test")
        assertEquals(plain.accounts.size, encrypted.accounts.size)
        checkCommon(encrypted.accounts, all = false)
    }

    @Test fun `andotp, freeotp and bitwarden`() {
        accounts("andotp_plain.json").also {
            assertEquals(Source.AndOtp, it.source)
            checkCommon(it.accounts)
        }
        accounts("freeotp_plus.json").also {
            assertEquals(Source.FreeOtp, it.source)
            assertEquals(6, it.accounts.size)
            checkCommon(it.accounts)
        }
        for (name in listOf("bitwarden.json", "bitwarden.csv")) {
            val bw = accounts(name)
            assertEquals(Source.Bitwarden, bw.source)
            checkCommon(bw.accounts)
            assertTrue(name, bw.accounts.any { it.type == OtpType.Steam })
        }
        assertEquals(Imported.Unreadable.BitwardenEncrypted, Imports.read("""{"encrypted": true, "items": []}"""))
    }

    @Test fun `files of otpauth links`() {
        for (name in listOf("plain.txt", "ente_auth.txt", "proton_authenticator.json")) {
            val links = accounts(name)
            assertEquals(name, Source.Links, links.source)
            checkCommon(links.accounts)
        }
        assertEquals("Air Canada", accounts("plain.txt").accounts.first { it.name == "Benjamin" }.issuer)
        assertEquals(Imported.Nothing, Imports.read("hello"))
        assertEquals(Imported.Nothing, Imports.read("""{"something": "else"}"""))
    }

    @Test fun `scrypt matches RFC 7914`() {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        assertEquals(
            "77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906",
            hex(Kdf.scrypt(ByteArray(0), ByteArray(0), 16, 1, 1, 64)),
        )
        assertEquals(
            "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b3731622eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
            hex(Kdf.scrypt("password".toByteArray(), "NaCl".toByteArray(), 1024, 8, 16, 64)),
        )
    }
}
