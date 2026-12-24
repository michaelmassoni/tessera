package io.github.michaelmassoni.tessera.core.dav

import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Answers one server's Digest challenge (RFC 7616), which Baïkal asks for unless it's set to Basic.
 * The nonce is good for many requests, each with the next count.
 */
internal class DigestLogin private constructor(
    private val username: String,
    private val password: String,
    private val challenge: Map<String, String>,
    private val cnonce: String,
) {
    private val count = AtomicInteger()
    private val algorithm = challenge["algorithm"]

    /** The Authorization header for a request to [uri], the path and query as sent. */
    fun header(
        method: String,
        uri: String,
    ): String {
        val nonce = challenge.getValue("nonce")
        val realm = challenge["realm"].orEmpty()
        val nc = "%08x".format(Locale.ROOT, count.incrementAndGet())
        val session = algorithm.orEmpty().endsWith("-sess", ignoreCase = true)
        val login = hash("$username:$realm:$password").let { if (session) hash("$it:$nonce:$cnonce") else it }
        val request = hash("$method:$uri")
        // Without qop the server is of the older kind (RFC 2069).
        val qop = "qop" in challenge
        val response = if (qop) hash("$login:$nonce:$nc:$cnonce:auth:$request") else hash("$login:$nonce:$request")
        return buildList {
            add("username=${quoted(username)}")
            add("realm=${quoted(realm)}")
            add("nonce=${quoted(nonce)}")
            add("uri=${quoted(uri)}")
            add("response=\"$response\"")
            algorithm?.let { add("algorithm=$it") }
            challenge["opaque"]?.let { add("opaque=${quoted(it)}") }
            if (qop) add("qop=auth, nc=$nc")
            if (qop || session) add("cnonce=\"$cnonce\"")
        }.joinToString(", ", prefix = "Digest ")
    }

    private fun hash(text: String): String =
        MessageDigest
            .getInstance(javaName(algorithm)!!)
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    companion object {
        /** An answer to the best of [challenges] (each a scheme and its parameters) this can do, or null. */
        fun of(
            challenges: List<Pair<String, Map<String, String>>>,
            username: String,
            password: String,
            cnonce: String,
        ): DigestLogin? =
            challenges
                .filter { (scheme, _) -> scheme.equals("Digest", ignoreCase = true) }
                .map { (_, parameters) -> parameters.mapKeys { it.key.lowercase(Locale.ROOT) } }
                .filter { "nonce" in it && javaName(it["algorithm"]) != null && canQop(it["qop"]) }
                .maxByOrNull { javaName(it["algorithm"]) == SHA256 }
                ?.let { DigestLogin(username, password, it, cnonce) }

        private fun canQop(qop: String?) = qop == null || qop.split(',').any { it.trim().equals("auth", ignoreCase = true) }

        private fun javaName(algorithm: String?) =
            when (algorithm?.uppercase(Locale.ROOT)?.removeSuffix("-SESS")) {
                null, "MD5" -> "MD5"
                "SHA-256" -> SHA256
                else -> null
            }

        private const val SHA256 = "SHA-256"
    }
}
