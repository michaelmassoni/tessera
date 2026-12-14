package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Test connection in a server sign-in: whether one is running, and what the last one found ([T]). */
@Stable
class ConnectionTest<T : Any>(
    result: T? = null,
    running: Boolean = false,
) {
    var result by mutableStateOf(result)
        private set
    var running by mutableStateOf(running)
        private set
    private var job: Job? = null

    fun start(
        scope: CoroutineScope,
        test: suspend () -> T,
    ) {
        if (running) return
        result = null
        running = true
        job =
            scope.launch {
                try {
                    result = test()
                } finally {
                    running = false
                }
            }
    }

    /** Forgets the result (the fields changed, or Connect is about to report instead). */
    fun clear() {
        job?.cancel()
        job = null
        running = false
        result = null
    }
}

/** Why a server couldn't be reached, from the exception behind it. Pure, so it's unit tested. */
enum class NetworkFailure {
    /** Connected, but no answer in time. */
    TimedOut,

    /** The secure connection failed: an untrusted or expired certificate, or no TLS there at all. */
    Tls,

    /** Anything else: no such host, refused, no network. */
    Unreachable,

    ;

    companion object {
        fun of(cause: Throwable?): NetworkFailure {
            val chain = generateSequence(cause) { it.cause }.toList()
            return when {
                chain.any { it is SocketTimeoutException } -> TimedOut
                chain.any { it is SSLException || it is CertificateException } -> Tls
                else -> Unreachable
            }
        }
    }
}

/** The outlined "Test connection" button, with a spinner while [running]. */
@Composable
fun TestConnectionButton(
    running: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        if (running) {
            CircularProgressIndicator(Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp)
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.testing_connection))
        } else {
            Text(stringResource(R.string.test_connection))
        }
    }
}

/** A tick and [text] when [ok], a warning sign and [text] in the error colour when not. Read out when it appears. */
@Composable
fun ConnectionTestResult(
    ok: Boolean,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painterResource(if (ok) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_warning),
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text,
            color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
