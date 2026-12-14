package io.github.michaelmassoni.tessera.feeds.sync

import io.github.michaelmassoni.tessera.core.dav.SignInProblem
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class YarrConnectionCheckTest {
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

    private fun run(
        username: String = "",
        password: String = "",
    ) = YarrConnectionCheck.run("http://127.0.0.1:${server.port}/", username, password)

    @Test
    fun connectedCountsTheFeeds() {
        server.enqueue(reply(200, """{"running":0,"stats":[]}"""))
        server.enqueue(
            reply(200, """[{"id":2,"title":"A","feed_link":"https://a/feed"},{"id":3,"title":"B","feed_link":"https://b/feed"}]"""),
        )
        assertEquals(YarrTestResult.Connected(2), run())
        assertEquals("/api/status", server.takeRequest().url.encodedPath)
        assertEquals("/api/feeds", server.takeRequest().url.encodedPath)
    }

    @Test
    fun aRefusedLoginIsWrongLogin() {
        server.enqueue(reply(401))
        server.enqueue(reply(401))
        assertEquals(YarrTestResult.Failed(SignInProblem.WrongLogin), run("me", "wrong"))
    }

    @Test
    fun aPageThatIsNotYarr() {
        server.enqueue(reply(200, "<html>hello</html>"))
        assertEquals(YarrTestResult.Failed(SignInProblem.NotCalDav), run())
    }

    @Test
    fun anHttpErrorSaysItsCode() {
        server.enqueue(reply(502))
        assertEquals(YarrTestResult.HttpError(502), run())
    }

    @Test
    fun badAddressesNeverReachTheNetwork() {
        assertEquals(YarrTestResult.Failed(SignInProblem.BadAddress), YarrConnectionCheck.run("not a url", "", ""))
        assertEquals(YarrTestResult.Failed(SignInProblem.Insecure), YarrConnectionCheck.run("http://yarr.example.com", "", ""))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun networkFailuresAreTold() {
        fun offline(cause: IOException) = YarrConnectionCheck.failed(SyncException(SyncProblem.Unreachable, cause = cause))
        assertEquals(YarrTestResult.TimedOut, offline(SocketTimeoutException("Read timed out")))
        assertEquals(YarrTestResult.Tls, offline(SSLHandshakeException("bad certificate")))
        assertEquals(YarrTestResult.Failed(SignInProblem.Unreachable), offline(IOException("refused")))
    }
}
