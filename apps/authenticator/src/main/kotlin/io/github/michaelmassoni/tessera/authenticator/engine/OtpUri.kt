package io.github.michaelmassoni.tessera.authenticator.engine

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/** What a scanned QR code (or an opened link) turned out to be. */
sealed interface Scanned {
    /** Ready to add. */
    data class Accounts(
        val accounts: List<Account>,
    ) : Scanned

    /** One QR code of a Google Authenticator transfer that spans several. */
    data class TransferPart(
        val accounts: List<Account>,
        /** 0-based. */
        val index: Int,
        val size: Int,
        val batchId: Int,
    ) : Scanned

    /** A Microsoft work or school account's push activation: no key in it (docs/authenticator.md). */
    data object MicrosoftPush : Scanned

    /** An `otpauth://` link this app can't use (an unknown algorithm, no key…). */
    data class Unusable(
        val reason: String,
    ) : Scanned

    /** Not for an authenticator at all. */
    data object NotOtp : Scanned
}

/** Google's Key URI format (`otpauth://totp/Issuer:account?secret=…`), read and written. */
object OtpUri {
    fun parseScan(
        text: String,
        now: Long = System.currentTimeMillis(),
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Scanned {
        val trimmed = text.trim()
        val scheme = trimmed.substringBefore(':').lowercase()
        return when (scheme) {
            "otpauth" -> parse(trimmed, now, newId).fold({ Scanned.Accounts(listOf(it)) }, { Scanned.Unusable(it.message.orEmpty()) })
            "otpauth-migration" -> Migration.parse(trimmed, now, newId) ?: Scanned.Unusable("transfer")
            "phonefactor" -> Scanned.MicrosoftPush
            else -> Scanned.NotOtp
        }
    }

    /** One `otpauth://` link as an account. */
    fun parse(
        uri: String,
        now: Long = System.currentTimeMillis(),
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Result<Account> =
        runCatching {
            val rest = uri.trim().substringAfter("://", "")
            require(uri.trim().startsWith("otpauth://", ignoreCase = true) && rest.isNotEmpty()) { "not otpauth" }
            val typeName = rest.substringBefore('/').lowercase()
            val path = rest.substringAfter('/', "").substringBefore('?')
            val params =
                rest
                    .substringAfter('?', "")
                    .split('&')
                    .filter { it.isNotEmpty() }
                    .associate { p -> query(p.substringBefore('=')).lowercase() to query(p.substringAfter('=', "")) }
            val label = decode(path).trim()
            val paramIssuer = params["issuer"]?.trim()?.takeIf { it.isNotEmpty() }
            val (labelIssuer, name) =
                when {
                    // An issuer with a colon of its own ("Foo:Bar:me" with issuer=Foo:Bar).
                    paramIssuer != null && label.startsWith("$paramIssuer:", ignoreCase = true) -> {
                        paramIssuer to label.substring(paramIssuer.length + 1).trim()
                    }

                    ':' in label -> {
                        label.substringBefore(':').trim() to label.substringAfter(':').trim()
                    }

                    else -> {
                        "" to label
                    }
                }
            val issuer = paramIssuer ?: labelIssuer
            val steam = typeName == "steam" || params["encoder"].equals("steam", ignoreCase = true)
            val type =
                when {
                    steam -> OtpType.Steam
                    typeName == "totp" -> OtpType.Totp
                    typeName == "hotp" -> OtpType.Hotp
                    else -> error("type $typeName")
                }
            val secret = Base32.decode(params["secret"].orEmpty()) ?: error("secret")
            val algorithm = Algorithm.parse(params["algorithm"]) ?: error("algorithm ${params["algorithm"]}")
            val digits = if (steam) 5 else params["digits"]?.toIntOrNull() ?: 6
            val period = params["period"]?.toIntOrNull() ?: 30
            Account.problem(secret, type, digits, period)?.let { error(it) }
            Account(
                id = newId(),
                issuer = issuer,
                name = name,
                secret = secret,
                type = type,
                algorithm = if (steam) Algorithm.Sha1 else algorithm,
                digits = digits,
                period = period,
                counter = params["counter"]?.toLongOrNull() ?: 0,
                addedAt = now,
            )
        }

    /** The account as a link other authenticators read (Steam as Aegis writes it). */
    fun format(account: Account): String {
        // A name with a colon and no issuer gets an empty issuer (":host:22"), or it would read back
        // as issuer "host", account "22".
        val label =
            when {
                account.issuer.isNotBlank() -> "${encode(account.issuer)}:${encode(account.name)}"
                ':' in account.name -> ":${encode(account.name)}"
                else -> encode(account.name)
            }
        val type =
            when (account.type) {
                OtpType.Totp -> "totp"
                OtpType.Hotp -> "hotp"
                OtpType.Steam -> "steam"
            }
        val params =
            buildList {
                add("secret=${Base32.encode(account.secret)}")
                if (account.issuer.isNotBlank()) add("issuer=${encode(account.issuer)}")
                if (account.type != OtpType.Steam) {
                    add("algorithm=${account.algorithm.name.uppercase()}")
                    add("digits=${account.digits}")
                }
                if (account.type == OtpType.Hotp) add("counter=${account.counter}") else add("period=${account.period}")
            }
        return "otpauth://$type/$label?${params.joinToString("&")}"
    }

    // In the label "+" is itself ("me+2fa@example.com"); in the query it's a space, as Aegis writes "issuer=Air+Canada".
    private fun query(text: String): String = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)

    private fun decode(text: String): String = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
