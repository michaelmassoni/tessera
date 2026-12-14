package io.github.michaelmassoni.tessera.feeds.sync

import io.github.michaelmassoni.tessera.core.dav.SignInProblem
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.settings.NetworkFailure
import io.github.michaelmassoni.tessera.core.settings.ServerAddress
import okhttp3.OkHttpClient

/** What testing a yarr address and login found. */
sealed interface YarrTestResult {
    /** It works, and the server has [feeds] feeds. */
    data class Connected(
        val feeds: Int,
    ) : YarrTestResult

    /** A problem Connect reports the same way (bad address, wrong login, not yarr…). */
    data class Failed(
        val problem: SignInProblem,
    ) : YarrTestResult

    /** Connected, but no answer in time. */
    data object TimedOut : YarrTestResult

    /** The secure connection failed (the certificate, or no https there). */
    data object Tls : YarrTestResult

    /** It answered with an HTTP error, not yarr's (a proxy, a stopped backend). */
    data class HttpError(
        val code: Int,
    ) : YarrTestResult
}

/**
 * Tests an address and login without saving anything or touching the feeds on this phone:
 * yarr's status, then its feed list. Blocking: call off the main thread.
 */
object YarrConnectionCheck {
    fun run(
        address: String,
        username: String,
        password: String,
        http: OkHttpClient = YarrClient.shared,
    ): YarrTestResult {
        val base =
            try {
                ServerAddress.normalize(address)
            } catch (e: ServerAddress.Invalid) {
                return YarrTestResult.Failed(
                    if (e.problem == ServerAddress.Problem.Insecure) SignInProblem.Insecure else SignInProblem.BadAddress,
                )
            }
        val user = username.trim().ifEmpty { null }
        return try {
            val client = YarrClient(base, user, password.takeIf { user != null }, http)
            client.check()
            YarrTestResult.Connected(client.feeds().size)
        } catch (e: SyncException) {
            failed(e)
        }
    }

    fun failed(e: SyncException): YarrTestResult =
        when (e.problem) {
            SyncProblem.Unreachable -> {
                when (NetworkFailure.of(e.cause)) {
                    NetworkFailure.TimedOut -> YarrTestResult.TimedOut
                    NetworkFailure.Tls -> YarrTestResult.Tls
                    NetworkFailure.Unreachable -> YarrTestResult.Failed(SignInProblem.Unreachable)
                }
            }

            SyncProblem.WrongLogin -> {
                YarrTestResult.Failed(SignInProblem.WrongLogin)
            }

            SyncProblem.NotCalDav -> {
                YarrTestResult.Failed(SignInProblem.NotCalDav)
            }

            SyncProblem.Other -> {
                e.httpCode?.let { YarrTestResult.HttpError(it) } ?: YarrTestResult.Failed(SignInProblem.Other)
            }
        }
}
