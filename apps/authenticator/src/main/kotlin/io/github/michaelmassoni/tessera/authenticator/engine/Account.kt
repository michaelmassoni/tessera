package io.github.michaelmassoni.tessera.authenticator.engine

import kotlinx.serialization.Serializable

enum class OtpType { Totp, Hotp, Steam }

enum class Algorithm(
    /** The JCA MAC name. */
    val mac: String,
) {
    Sha1("HmacSHA1"),
    Sha256("HmacSHA256"),
    Sha512("HmacSHA512"),
    ;

    companion object {
        /** "SHA1", "sha-256", "SHA512"; null for anything else (MD5 isn't accepted). */
        fun parse(name: String?): Algorithm? =
            when (name?.uppercase()?.replace("-", "")?.trim()) {
                null, "", "SHA1" -> Sha1
                "SHA256" -> Sha256
                "SHA512" -> Sha512
                else -> null
            }
    }
}

/** One account's code settings. [secret] is the key's bytes. */
@Serializable
data class Account(
    val id: String,
    val issuer: String,
    val name: String,
    @Serializable(with = Base32Serializer::class) val secret: ByteArray,
    val type: OtpType = OtpType.Totp,
    val algorithm: Algorithm = Algorithm.Sha1,
    val digits: Int = 6,
    val period: Int = 30,
    /** HOTP: the counter of the next code. */
    val counter: Long = 0,
    val addedAt: Long = 0,
) {
    /** The same key, issuer and account: adding it again would make a duplicate. */
    fun sameAs(other: Account): Boolean =
        secret.contentEquals(other.secret) &&
            issuer.trim().equals(other.issuer.trim(), ignoreCase = true) &&
            name.trim().equals(other.name.trim(), ignoreCase = true)

    /** What the list shows as the title: the issuer, else the account name. */
    val title: String get() = issuer.ifBlank { name }

    /** The line below the title (blank when the title is already the account name). */
    val subtitle: String get() = if (issuer.isBlank()) "" else name

    override fun equals(other: Any?): Boolean =
        other is Account &&
            id == other.id &&
            issuer == other.issuer &&
            name == other.name &&
            secret.contentEquals(other.secret) &&
            type == other.type &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            period == other.period &&
            counter == other.counter &&
            addedAt == other.addedAt

    override fun hashCode(): Int = id.hashCode()

    companion object {
        /** Checks what a QR code or file asked for: a key, sane digits and period. Null if fine. */
        fun problem(
            secret: ByteArray,
            type: OtpType,
            digits: Int,
            period: Int,
        ): String? =
            when {
                secret.isEmpty() -> "empty key"
                type != OtpType.Steam && digits !in 6..8 -> "digits $digits"
                type != OtpType.Hotp && period <= 0 -> "period $period"
                else -> null
            }
    }
}

/** Search and order: the list is sorted by issuer, then account name. */
object Accounts {
    fun sorted(all: List<Account>): List<Account> = all.sortedWith(compareBy<Account> { key(it.title) }.thenBy { key(it.subtitle) })

    /** Accounts whose issuer or name holds every word of [query]; all of them for a blank query. */
    fun search(
        all: List<Account>,
        query: String,
    ): List<Account> {
        val terms = key(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return all
        return all.filter { a -> key("${a.issuer} ${a.name}").let { text -> terms.all { it in text } } }
    }

    /**
     * Adds [incoming] to [existing], skipping duplicates (of the list or of each other).
     * @return the new list and how many were skipped.
     */
    fun merge(
        existing: List<Account>,
        incoming: List<Account>,
    ): Pair<List<Account>, Int> {
        val out = existing.toMutableList()
        var skipped = 0
        for (a in incoming) {
            if (out.any { it.sameAs(a) }) skipped++ else out += a
        }
        return out to skipped
    }

    private fun key(text: String) =
        java.text.Normalizer
            .normalize(text, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .trim()
}
