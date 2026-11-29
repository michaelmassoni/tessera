package io.github.michaelmassoni.tessera.authenticator.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where an import came from, for the messages. */
enum class Source { Aegis, TwoFas, AndOtp, Bitwarden, FreeOtp, Links }

sealed interface Imported {
    data class Accounts(
        val source: Source,
        val accounts: List<Account>,
        /** Entries of a kind this app doesn't do (Aegis's mOTP, Yandex). */
        val skipped: Int = 0,
    ) : Imported

    /** Encrypted: ask for the password and read it again. */
    data class NeedsPassword(
        val source: Source,
    ) : Imported

    data class WrongPassword(
        val source: Source,
    ) : Imported

    /** A kind of export that can't be read: say what to export instead. */
    enum class Unreadable : Imported {
        /** Bitwarden's password-protected export. */
        BitwardenEncrypted,

        /** Aegis encrypted only for fingerprint unlock (no password slot). */
        AegisNoPassword,
    }

    /** Nothing usable in the file. */
    data object Nothing : Imported
}

/**
 * Reads exports of other authenticators (docs/authenticator.md has the list). Pure Kotlin: each
 * format is unit tested with files in that app's format.
 */
object Imports {
    private val json = Json { ignoreUnknownKeys = true }
    private val LINK = Regex("otpauth(?:-migration)?://[^\\s\"'<>,]+", RegexOption.IGNORE_CASE)

    fun read(
        text: String,
        password: String? = null,
        now: Long = System.currentTimeMillis(),
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Imported {
        val ctx = Ctx(now, newId)
        val root = runCatching { json.parseToJsonElement(text.trim().removePrefix("")) }.getOrNull()
        val result =
            when {
                root is JsonObject && "db" in root && "header" in root -> aegis(root, password, ctx)
                root is JsonObject && ("services" in root || "servicesEncrypted" in root) -> twoFas(root, password, ctx)
                root is JsonObject && "items" in root -> bitwarden(root, ctx)
                root is JsonObject && "tokens" in root -> freeOtp(root, ctx)
                root is JsonArray && root.firstOrNull().obj?.containsKey("secret") == true -> andOtp(root, ctx)
                root == null -> bitwardenCsv(text, ctx)
                else -> null
            }
        return result ?: links(text, ctx)
    }

    private class Ctx(
        val now: Long,
        val newId: () -> String,
    )

    // ---- Aegis ----

    private fun aegis(
        root: JsonObject,
        password: String?,
        ctx: Ctx,
    ): Imported {
        val db =
            when (val db = root["db"]) {
                is JsonObject -> {
                    db
                }

                is JsonPrimitive -> {
                    val header = root["header"].obj ?: return Imported.Nothing
                    val slots =
                        header["slots"]
                            .arr
                            .orEmpty()
                            .mapNotNull { it.obj }
                            .filter { it["type"].int == 1 }
                    if (slots.isEmpty()) return Imported.Unreadable.AegisNoPassword
                    if (password == null) return Imported.NeedsPassword(Source.Aegis)
                    val master =
                        slots.firstNotNullOfOrNull { slot ->
                            val params = slot["key_params"].obj ?: return@firstNotNullOfOrNull null
                            val key =
                                Kdf.scrypt(
                                    password.toByteArray(),
                                    hex(slot["salt"].str),
                                    slot["n"].int ?: 32768,
                                    slot["r"].int ?: 8,
                                    slot["p"].int ?: 1,
                                    32,
                                )
                            gcm(key, hex(params["nonce"].str), hex(slot["key"].str) + hex(params["tag"].str))
                        } ?: return Imported.WrongPassword(Source.Aegis)
                    val params = header["params"].obj ?: return Imported.Nothing
                    val plain =
                        gcm(master, hex(params["nonce"].str), Base64.getMimeDecoder().decode(db.content) + hex(params["tag"].str))
                            ?: return Imported.WrongPassword(Source.Aegis)
                    json.parseToJsonElement(String(plain)).obj ?: return Imported.Nothing
                }

                else -> {
                    return Imported.Nothing
                }
            }
        var skipped = 0
        val accounts =
            db["entries"].arr.orEmpty().mapNotNull { it.obj }.mapNotNull { e ->
                val info = e["info"].obj ?: return@mapNotNull null
                val type =
                    when (e["type"].str.lowercase()) {
                        "totp" -> OtpType.Totp
                        "hotp" -> OtpType.Hotp
                        "steam" -> OtpType.Steam
                        else -> null
                    }
                if (type == null) {
                    skipped++
                    return@mapNotNull null
                }
                account(
                    ctx,
                    issuer = e["issuer"].str,
                    name = e["name"].str,
                    secret = info["secret"].str,
                    type = type,
                    algorithm = info["algo"].str,
                    digits = info["digits"].int,
                    period = info["period"].int,
                    counter = info["counter"].long,
                )
            }
        return Imported.Accounts(Source.Aegis, accounts, skipped)
    }

    // ---- 2FAS ----

    private fun twoFas(
        root: JsonObject,
        password: String?,
        ctx: Ctx,
    ): Imported {
        val encrypted = root["servicesEncrypted"].str
        val services =
            if (encrypted.isNotEmpty() && root["services"].arr.isNullOrEmpty()) {
                if (password == null) return Imported.NeedsPassword(Source.TwoFas)
                // "ciphertext+tag:salt:iv", each Base64; the key PBKDF2-SHA256 × 10 000.
                val parts = encrypted.split(':')
                if (parts.size < 3) return Imported.Nothing
                val (data, salt, iv) = parts.take(3).map { Base64.getMimeDecoder().decode(it) }
                val key = Kdf.pbkdf2(password.toByteArray(), salt, 10_000, 32)
                val plain = gcm(key, iv, data) ?: return Imported.WrongPassword(Source.TwoFas)
                json.parseToJsonElement(String(plain)).arr.orEmpty()
            } else {
                root["services"].arr.orEmpty()
            }
        val accounts =
            services.mapNotNull { it.obj }.mapNotNull { s ->
                val otp = s["otp"].obj ?: JsonObject(emptyMap())
                account(
                    ctx,
                    issuer = otp["issuer"].str.ifBlank { s["name"].str },
                    name = otp["account"].str.ifBlank { otp["label"].str },
                    secret = s["secret"].str,
                    type = otpType(otp["tokenType"].str),
                    algorithm = otp["algorithm"].str,
                    digits = otp["digits"].int,
                    period = otp["period"].int,
                    counter = otp["counter"].long,
                )
            }
        return Imported.Accounts(Source.TwoFas, accounts)
    }

    // ---- andOTP ----

    private fun andOtp(
        root: JsonArray,
        ctx: Ctx,
    ): Imported {
        val accounts =
            root.mapNotNull { it.obj }.mapNotNull { e ->
                val label = e["label"].str
                val issuer = e["issuer"].str
                account(
                    ctx,
                    issuer = issuer.ifBlank { label.substringBefore(" - ", "") },
                    name = if (issuer.isBlank() && " - " in label) label.substringAfter(" - ") else label,
                    secret = e["secret"].str,
                    type = otpType(e["type"].str),
                    algorithm = e["algorithm"].str,
                    digits = e["digits"].int,
                    period = e["period"].int,
                    counter = e["counter"].long,
                )
            }
        return Imported.Accounts(Source.AndOtp, accounts)
    }

    // ---- FreeOTP+ (keys as signed byte arrays) ----

    private fun freeOtp(
        root: JsonObject,
        ctx: Ctx,
    ): Imported {
        val accounts =
            root["tokens"].arr.orEmpty().mapNotNull { it.obj }.mapNotNull { t ->
                val bytes = t["secret"].arr?.mapNotNull { it.int?.toByte() }?.toByteArray() ?: return@mapNotNull null
                account(
                    ctx,
                    issuer = t["issuerExt"].str.ifBlank { t["issuerInt"].str },
                    name = t["label"].str,
                    secret = Base32.encode(bytes),
                    type = otpType(t["type"].str),
                    algorithm = t["algo"].str,
                    digits = t["digits"].int,
                    period = t["period"].int,
                    counter = t["counter"].long,
                )
            }
        return Imported.Accounts(Source.FreeOtp, accounts)
    }

    // ---- Bitwarden (the password manager and Bitwarden Authenticator) ----

    private fun bitwarden(
        root: JsonObject,
        ctx: Ctx,
    ): Imported {
        if (root["encrypted"].bool == true || root["passwordProtected"].bool == true) return Imported.Unreadable.BitwardenEncrypted
        val accounts =
            root["items"].arr.orEmpty().mapNotNull { it.obj }.mapNotNull { item ->
                val login = item["login"].obj ?: return@mapNotNull null
                bitwardenTotp(login["totp"].str, item["name"].str, login["username"].str, ctx)
            }
        return Imported.Accounts(Source.Bitwarden, accounts)
    }

    private fun bitwardenCsv(
        text: String,
        ctx: Ctx,
    ): Imported? {
        val rows = Csv.parse(text)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        val totp = header.indexOf("login_totp").takeIf { it >= 0 } ?: return null
        val name = header.indexOf("name")
        val user = header.indexOf("login_username")
        val accounts =
            rows.drop(1).mapNotNull { row ->
                bitwardenTotp(row.getOrNull(totp).orEmpty(), row.getOrNull(name).orEmpty(), row.getOrNull(user).orEmpty(), ctx)
            }
        return Imported.Accounts(Source.Bitwarden, accounts)
    }

    /** A Bitwarden TOTP field: an `otpauth://` link, `steam://KEY`, or a bare key. */
    private fun bitwardenTotp(
        totp: String,
        name: String,
        username: String,
        ctx: Ctx,
    ): Account? {
        val value = totp.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("otpauth://", ignoreCase = true)) {
            return OtpUri.parse(value, ctx.now, ctx.newId).getOrNull()?.let { a ->
                a.copy(issuer = a.issuer.ifBlank { name }, name = a.name.ifBlank { username })
            }
        }
        val steam = value.startsWith("steam://", ignoreCase = true)
        return account(
            ctx,
            issuer = name,
            name = username,
            secret = value.removePrefix("steam://").removePrefix("STEAM://"),
            type = if (steam) OtpType.Steam else OtpType.Totp,
        )
    }

    // ---- Anything holding otpauth:// links ----

    private fun links(
        text: String,
        ctx: Ctx,
    ): Imported {
        val accounts =
            LINK
                .findAll(text)
                .flatMap { m ->
                    when (val s = OtpUri.parseScan(m.value.replace("\\/", "/"), ctx.now, ctx.newId)) {
                        is Scanned.Accounts -> s.accounts
                        is Scanned.TransferPart -> s.accounts
                        else -> emptyList()
                    }
                }.toList()
        return if (accounts.isEmpty()) Imported.Nothing else Imported.Accounts(Source.Links, accounts)
    }

    // ---- Helpers ----

    private fun account(
        ctx: Ctx,
        issuer: String,
        name: String,
        secret: String,
        type: OtpType,
        algorithm: String? = null,
        digits: Int? = null,
        period: Int? = null,
        counter: Long? = null,
    ): Account? {
        val key = Base32.decode(secret) ?: return null
        val algo = Algorithm.parse(algorithm) ?: return null
        val d = if (type == OtpType.Steam) 5 else digits ?: 6
        val p = period?.takeIf { it > 0 } ?: 30
        if (Account.problem(key, type, d, p) != null) return null
        return Account(
            ctx.newId(),
            issuer.trim(),
            name.trim(),
            key,
            type,
            if (type ==
                OtpType.Steam
            ) {
                Algorithm.Sha1
            } else {
                algo
            },
            d,
            p,
            counter ?: 0,
            ctx.now,
        )
    }

    private fun otpType(name: String): OtpType =
        when (name.uppercase()) {
            "HOTP" -> OtpType.Hotp
            "STEAM" -> OtpType.Steam
            else -> OtpType.Totp
        }

    /** AES-GCM decrypt ([data] is ciphertext then the 16-byte tag); null on a wrong key. */
    private fun gcm(
        key: ByteArray,
        iv: ByteArray,
        data: ByteArray,
    ): ByteArray? =
        try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                doFinal(data)
            }
        } catch (_: AEADBadTagException) {
            null
        } catch (_: java.security.GeneralSecurityException) {
            null
        }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { i -> text.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    private val JsonElement?.obj get() = this as? JsonObject
    private val JsonElement?.arr get() = this as? JsonArray
    private val JsonElement?.str get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
    private val JsonElement?.int get() = (this as? JsonPrimitive)?.intOrNull
    private val JsonElement?.long get() = (this as? JsonPrimitive)?.longOrNull
    private val JsonElement?.bool get() = (this as? JsonPrimitive)?.booleanOrNull
}

/** Enough CSV for exports: quoted fields, doubled quotes, commas and newlines inside quotes. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }

                c == '"' -> {
                    quoted = !quoted
                }

                !quoted && c == ',' -> {
                    row += field.toString()
                    field.clear()
                }

                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += field.toString()
                    field.clear()
                    if (row.any { it.isNotEmpty() }) rows += row
                    row = mutableListOf()
                }

                else -> {
                    field.append(c)
                }
            }
            i++
        }
        row += field.toString()
        if (row.any { it.isNotEmpty() }) rows += row
        return rows
    }
}
