package io.github.michaelmassoni.tessera.music.server

import io.github.michaelmassoni.tessera.music.engine.ConnectionCheck
import io.github.michaelmassoni.tessera.music.engine.ConnectionResult
import io.github.michaelmassoni.tessera.music.engine.ServerProblem
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket

/** The HTTP side of Test connection: what real answers (and silences) turn into. */
class SubsonicClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() = server.close()

    private fun reply(
        code: Int = 200,
        body: String = "",
    ) = MockResponse
        .Builder()
        .code(code)
        .body(body)
        .build()

    private fun test(
        address: String = "http://127.0.0.1:${server.port}",
        timeoutMs: Int = 10_000,
    ) = ConnectionCheck { account, password -> SubsonicClient(account, password, timeoutMs).ping() }.run(address, "michael", "secret")

    @Test
    fun `a ping with token auth`() {
        server.enqueue(
            reply(
                body = """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.53.3 (1a2b)"}}""",
            ),
        )
        assertEquals(ConnectionResult.Connected("Navidrome", "0.53.3", "1.16.1"), test())
        val url = server.takeRequest().url
        assertEquals("/rest/ping", url.encodedPath)
        assertEquals("michael", url.queryParameter("u"))
        assertEquals("json", url.queryParameter("f"))
        assertTrue(url.queryParameter("t")!!.length == 32 && url.queryParameter("s") != null)
        assertEquals(null, url.queryParameter("p"))
    }

    @Test
    fun `wrong login in a Subsonic reply`() {
        server.enqueue(
            reply(body = """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}"""),
        )
        assertEquals(ConnectionResult.Failed(ServerProblem.WrongLogin), test())
    }

    @Test
    fun `a Subsonic error in an HTTP error is still the Subsonic error`() {
        server.enqueue(reply(401, """{"subsonic-response":{"status":"failed","error":{"code":40}}}"""))
        assertEquals(ConnectionResult.Failed(ServerProblem.WrongLogin), test())
    }

    @Test
    fun `a web page is not Subsonic`() {
        server.enqueue(reply(body = "<html>Welcome to nginx!</html>"))
        assertEquals(ConnectionResult.Failed(ServerProblem.NotSubsonic), test())
        server.enqueue(reply(404, "404 page not found"))
        assertEquals(ConnectionResult.Failed(ServerProblem.NotSubsonic), test())
    }

    @Test
    fun `HTTP errors by code`() {
        server.enqueue(reply(502, "Bad Gateway"))
        assertEquals(ConnectionResult.HttpError(502), test())
        server.enqueue(reply(401))
        assertEquals(ConnectionResult.HttpError(401), test())
    }

    @Test
    fun `https to a plain http server is a TLS problem`() {
        // A plain server that answers at once. MockWebServer only answers once it has read a request
        // line out of the TLS handshake's random bytes, so it sometimes never did and the check timed out.
        ServerSocket(0).use { plain ->
            val answer =
                Thread {
                    val _ =
                        runCatching {
                            plain.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) }
                        }
                }.apply { start() }
            assertEquals(ConnectionResult.Tls, test("https://127.0.0.1:${plain.localPort}"))
            answer.join()
        }
    }

    @Test
    fun `a server that never answers times out`() {
        // The kernel accepts the connection; nobody reads it.
        ServerSocket(0).use { silent ->
            assertEquals(ConnectionResult.TimedOut, test("http://127.0.0.1:${silent.localPort}", timeoutMs = 300))
        }
    }

    @Test
    fun `nothing listening is unreachable`() {
        val port = ServerSocket(0).use { it.localPort }
        assertEquals(ConnectionResult.Failed(ServerProblem.Unreachable), test("http://127.0.0.1:$port"))
    }
}
