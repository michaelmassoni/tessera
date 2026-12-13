package io.github.michaelmassoni.tessera.music.engine

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class ConnectionCheckTest {
    private fun check(
        address: String = "music.example.com",
        ping: (ServerAccount, String) -> JsonObject,
    ) = ConnectionCheck(ping).run(address, " michael ", "secret")

    private fun replying(body: String) = check { _, _ -> Subsonic.response(body) }

    private fun failing(e: ServerException) = check { _, _ -> throw e }

    private fun offline(cause: Throwable) = failing(ServerException(ServerProblem.Unreachable, cause.message, cause = cause))

    private fun http(
        code: Int,
        problem: ServerProblem = ServerProblem.NotSubsonic,
    ) = failing(ServerException(problem, httpCode = code))

    @Test
    fun `pings the tidied address and login`() {
        var asked: Pair<ServerAccount, String>? = null
        check(" https://Music.Example.com/rest/ping.view ") { account, password ->
            asked = account to password
            Subsonic.response("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}""")
        }
        assertEquals(ServerAccount("https://music.example.com", "michael") to "secret", asked)
    }

    @Test
    fun `Navidrome says what it is`() {
        val result =
            replying(
                """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.53.3 (13af8ed4)","openSubsonic":true}}""",
            )
        assertEquals(ConnectionResult.Connected("Navidrome", "0.53.3", "1.16.1"), result)
    }

    @Test
    fun `a plain Subsonic server gives only its API version`() {
        assertEquals(
            ConnectionResult.Connected(null, null, "1.15.0"),
            replying("""{"subsonic-response":{"status":"ok","version":"1.15.0"}}"""),
        )
        assertEquals(ConnectionResult.Connected(null, null, null), replying("""{"subsonic-response":{"status":"ok"}}"""))
    }

    @Test
    fun `a type without a version`() {
        assertEquals(
            ConnectionResult.Connected("Gonic", null, "1.15.0"),
            replying("""{"subsonic-response":{"status":"ok","version":"1.15.0","type":"gonic","serverVersion":" "}}"""),
        )
    }

    @Test
    fun `error 40 is a wrong login`() {
        val body = """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}"""
        assertEquals(ConnectionResult.Failed(ServerProblem.WrongLogin), replying(body))
    }

    @Test
    fun `other Subsonic errors`() {
        assertEquals(
            ConnectionResult.Failed(ServerProblem.TooOld),
            replying("""{"subsonic-response":{"status":"failed","error":{"code":30}}}"""),
        )
        assertEquals(
            ConnectionResult.Failed(ServerProblem.Other),
            replying("""{"subsonic-response":{"status":"failed","error":{"code":0,"message":"boom"}}}"""),
        )
    }

    @Test
    fun `a page that isn't Subsonic`() {
        assertEquals(ConnectionResult.Failed(ServerProblem.NotSubsonic), replying("<html><body>Welcome to nginx!</body></html>"))
        assertEquals(ConnectionResult.Failed(ServerProblem.NotSubsonic), replying("""{"status":"ok"}"""))
    }

    @Test
    fun `a 404 for rest is not Subsonic, other HTTP errors are reported by code`() {
        assertEquals(ConnectionResult.Failed(ServerProblem.NotSubsonic), http(404))
        assertEquals(ConnectionResult.HttpError(502), http(502))
        assertEquals(ConnectionResult.HttpError(500), http(500))
        assertEquals(ConnectionResult.HttpError(401), http(401, ServerProblem.WrongLogin))
        assertEquals(ConnectionResult.HttpError(403), http(403, ServerProblem.WrongLogin))
    }

    @Test
    fun `no server at the address`() {
        assertEquals(ConnectionResult.Failed(ServerProblem.Unreachable), offline(ConnectException("Connection refused")))
        assertEquals(ConnectionResult.Failed(ServerProblem.Unreachable), offline(UnknownHostException("music.example.com")))
    }

    @Test
    fun `no answer in time`() {
        assertEquals(ConnectionResult.TimedOut, offline(SocketTimeoutException("Read timed out")))
    }

    @Test
    fun `TLS problems`() {
        assertEquals(ConnectionResult.Tls, offline(SSLHandshakeException("Unsupported or unrecognized SSL message")))
        val untrusted =
            SSLHandshakeException("Trust anchor for certification path not found.").apply {
                initCause(CertificateException("untrusted"))
            }
        assertEquals(ConnectionResult.Tls, offline(untrusted))
        assertEquals(ConnectionResult.Tls, offline(java.io.IOException("wrapped", CertificateException("expired"))))
    }

    @Test
    fun `bad addresses never reach the network`() {
        var pinged = false
        val ping = { _: ServerAccount, _: String ->
            pinged = true
            JsonObject(emptyMap())
        }
        assertEquals(ConnectionResult.Failed(ServerProblem.Insecure), check("http://music.example.com", ping))
        assertEquals(ConnectionResult.Failed(ServerProblem.BadAddress), check("ftp://music.example.com", ping))
        assertFalse(pinged)
    }
}
