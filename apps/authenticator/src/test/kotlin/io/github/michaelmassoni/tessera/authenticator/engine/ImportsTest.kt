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

    /** Everything but the id and the time it was added, which every import makes fresh. */
    private fun Account.fields() = copy(id = "", addedAt = 0)

    /** The seven sample accounts, from the plain list of links every app's sample was made from. */
    private val canonical by lazy { accounts("plain.txt").accounts.associateBy { it.issuer } }

    /**
     * Each sample's codes at 2009-02-13 23:31:30 UTC (1234567890 s), worked out with openssl's
     * HMAC rather than this app's code. HOTP accounts give the code of their stored counter.
     */
    private val codes =
        mapOf(
            "Deno" to "001580",
            "SPDX" to "8650438",
            "Airbnb" to "21994524",
            "Issuu" to "253717",
            "Air Canada" to "4444976",
            "WWE" to "24622277",
            "Boeing" to "WR5P6",
        )

    @Test fun `the canonical accounts give the reference codes`() {
        assertEquals(codes.keys, canonical.keys)
        for ((issuer, code) in codes) assertEquals(issuer, code, Otp.code(canonical.getValue(issuer), 1_234_567_890_000))
    }

    @Test fun `every importer reads every field of every account`() {
        // Which samples hold which accounts (2FAS can't do SHA-256/512 TOTP, FreeOTP+ has no
        // Steam, Bitwarden and Proton hold only TOTP).
        val all = codes.keys
        val totp = setOf("Deno", "SPDX", "Airbnb")
        val expected =
            mapOf(
                "aegis_plain.json" to all,
                "aegis_encrypted.json" to all,
                "2fas_authenticator_plain_v4.2fas" to all - setOf("SPDX", "Airbnb"),
                "2fas_authenticator_encrypted_v4.2fas" to all - setOf("SPDX", "Airbnb"),
                "andotp_plain.json" to all,
                "freeotp_plus.json" to all - "Boeing",
                "ente_auth.txt" to all,
                "proton_authenticator.json" to totp,
                "bitwarden.json" to totp,
                "bitwarden.csv" to totp,
            )
        for ((name, issuers) in expected) {
            val imported = accounts(name, password = "test").accounts.filter { it.issuer in canonical }
            assertEquals(name, issuers, imported.map { it.issuer }.toSet())
            for (a in imported) {
                assertEquals("$name ${a.issuer}", canonical.getValue(a.issuer).fields(), a.fields())
                assertEquals("$name ${a.issuer}", codes.getValue(a.issuer), Otp.code(a, 1_234_567_890_000))
            }
        }
        // Bitwarden's Steam entry has no issuer of its own: the item's name stands in.
        for (name in listOf("bitwarden.json", "bitwarden.csv")) {
            val steam = accounts(name).accounts.single { it.type == OtpType.Steam }
            assertEquals(name, canonical.getValue("Boeing").secret.toList(), steam.secret.toList())
            assertEquals(name, "WR5P6", Otp.code(steam, 1_234_567_890_000))
        }
    }

    @Test fun `an export reads back as the same accounts`() {
        // Export accounts writes one otpauth:// link per line; importing that file must give
        // back every account unchanged, whichever app it first came from.
        for (name in listOf(
            "aegis_plain.json",
            "andotp_plain.json",
            "freeotp_plus.json",
            "bitwarden.json",
            "2fas_authenticator_plain_v4.2fas",
        )) {
            val original = accounts(name).accounts
            val export = original.joinToString("\n") { OtpUri.format(it) }
            val back = Imports.read(export) as Imported.Accounts
            assertEquals(name, Source.Links, back.source)
            assertEquals(name, original.map { it.fields() }, back.accounts.map { it.fields() })
        }
    }

    @Test fun `bitwarden steam keys in any case`() {
        for (prefix in listOf("steam://", "STEAM://", "Steam://")) {
            val csv = "name,login_username,login_totp\nGame,me,${prefix}JRZCL47CMXVOQMNPZR2F7J4RGI\n"
            val steam = (Imports.read(csv) as Imported.Accounts).accounts
            assertEquals(prefix, listOf(OtpType.Steam), steam.map { it.type })
        }
    }

    @Test fun `pbkdf2 matches RFC 7914`() {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        // RFC 7914 section 11, PBKDF2-HMAC-SHA256 (the KDF 2FAS uses, and scrypt's first step).
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            hex(Kdf.pbkdf2("passwd".toByteArray(), "salt".toByteArray(), 1, 64)),
        )
        assertEquals(
            "4ddcd8f60b98be21830cee5ef22701f9641a4418d04c0414aeff08876b34ab56a1d425a1225833549adb841b51c9b3176a272bdebba1d078478f62b397f33c8d",
            hex(Kdf.pbkdf2("Password".toByteArray(), "NaCl".toByteArray(), 80_000, 64)),
        )
        // 2FAS's own parameters (10 000 rounds, 32 bytes), checked with openssl kdf.
        assertEquals(
            "d1605387b718397374bcfd7d87ef90b12c8ed1dc2ea2180f92bbc7810d5b9f17",
            hex(Kdf.pbkdf2("test".toByteArray(), "salt".toByteArray(), 10_000, 32)),
        )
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
