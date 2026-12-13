package io.github.michaelmassoni.tessera.music.engine

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** What testing a server's address and login found. */
sealed interface ConnectionResult {
    /**
     * It works. [name] and [version] are the server's own (OpenSubsonic `type` and
     * `serverVersion`, for example Navidrome 0.53.3); [api] is the Subsonic API version.
     */
    data class Connected(
        val name: String?,
        val version: String?,
        val api: String?,
    ) : ConnectionResult

    /** A problem sign-in reports the same way (wrong login, not Subsonic, unreachable…). */
    data class Failed(
        val problem: ServerProblem,
    ) : ConnectionResult

    /** Connected, but no answer in time. */
    data object TimedOut : ConnectionResult

    /** The secure connection failed: an untrusted or expired certificate, or no TLS there at all. */
    data object Tls : ConnectionResult

    /** It answered with an HTTP error and no Subsonic reply (a proxy, a stopped backend). */
    data class HttpError(
        val code: Int,
    ) : ConnectionResult
}

/**
 * Tests an address and login without saving anything: one `ping` (done by [ping], which gets the
 * tidied account and the password) and what came of it. Pure, so it's unit tested.
 */
class ConnectionCheck(
    private val ping: (ServerAccount, String) -> JsonObject,
) {
    fun run(
        address: String,
        username: String,
        password: String,
    ): ConnectionResult =
        try {
            connected(ping(ServerAccount(Subsonic.normalizeAddress(address), username.trim()), password))
        } catch (e: ServerException) {
            failed(e)
        }

    companion object {
        /** The server's name and version from a `ping` reply, where it gives them. */
        fun connected(response: JsonObject): ConnectionResult.Connected {
            fun string(key: String) = (response[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            return ConnectionResult.Connected(
                name = string("type")?.replaceFirstChar { it.uppercaseChar() },
                // Navidrome adds the commit: "0.53.3 (13af8ed4)".
                version = string("serverVersion")?.substringBefore(" (")?.trim(),
                api = string("version"),
            )
        }

        fun failed(e: ServerException): ConnectionResult {
            val code = e.httpCode
            return when {
                e.problem == ServerProblem.Unreachable -> network(e.cause)

                // Subsonic's own error 40 comes in a 200; a bare 401 or 403 is something in front of it.
                code != null && code !in 200..299 && code != 404 -> ConnectionResult.HttpError(code)

                else -> ConnectionResult.Failed(e.problem)
            }
        }

        private fun network(cause: Throwable?): ConnectionResult {
            val chain = generateSequence(cause) { it.cause }.toList()
            return when {
                chain.any { it is SocketTimeoutException } -> ConnectionResult.TimedOut
                chain.any { it is SSLException || it is CertificateException } -> ConnectionResult.Tls
                else -> ConnectionResult.Failed(ServerProblem.Unreachable)
            }
        }
    }
}
