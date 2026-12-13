package io.github.michaelmassoni.tessera.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPasswordField
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.settings.LocalNetworkDenied
import io.github.michaelmassoni.tessera.core.settings.rememberLocalNetworkAccess
import io.github.michaelmassoni.tessera.music.R
import io.github.michaelmassoni.tessera.music.engine.ConnectionResult
import io.github.michaelmassoni.tessera.music.engine.ServerProblem
import io.github.michaelmassoni.tessera.music.server.testConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the sign-in form holds. */
data class SignInFields(
    val address: String = "",
    val username: String = "",
    val password: String = "",
)

/** Test connection: whether one is running, and what the last one found. */
@Stable
class ConnectionTest(
    result: ConnectionResult? = null,
    running: Boolean = false,
) {
    var result by mutableStateOf(result)
        private set
    var running by mutableStateOf(running)
        private set
    private var job: Job? = null

    fun start(
        scope: CoroutineScope,
        test: suspend () -> ConnectionResult,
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

/**
 * Server address, username and password, a Test connection button, and what went wrong last
 * time underneath. The caller supplies the Connect button (setup page or dialog).
 */
@Composable
fun ServerSignInFields(
    fields: SignInFields,
    onChange: (SignInFields) -> Unit,
    problem: ServerProblem?,
    enabled: Boolean,
    test: ConnectionTest,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val network = rememberLocalNetworkAccess()
    val editable = enabled && !test.running
    val change = { new: SignInFields ->
        test.clear()
        onChange(new)
    }
    // A test's result replaces Connect's, and the fields it points at light up the same way.
    val shown = test.result.let { if (it == null) problem else (it as? ConnectionResult.Failed)?.problem }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TesseraTextField(
            value = fields.address,
            onValueChange = { change(fields.copy(address = it)) },
            label = { Text(stringResource(R.string.server_address)) },
            placeholder = { Text(stringResource(R.string.server_address_hint)) },
            singleLine = true,
            enabled = editable,
            isError = shown == ServerProblem.BadAddress || shown == ServerProblem.Insecure,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        TesseraTextField(
            value = fields.username,
            onValueChange = { change(fields.copy(username = it)) },
            label = { Text(stringResource(R.string.server_username)) },
            singleLine = true,
            enabled = editable,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        TesseraPasswordField(
            value = fields.password,
            onValueChange = { change(fields.copy(password = it)) },
            label = stringResource(R.string.server_password),
            enabled = editable,
            isError = shown == ServerProblem.WrongLogin,
            onDone = onDone,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = {
                test.start(scope) {
                    if (network.allow(fields.address)) {
                        testConnection(fields.address, fields.username, fields.password)
                    } else {
                        ConnectionResult.Failed(ServerProblem.LocalNetwork)
                    }
                }
            },
            enabled = editable && fields.address.isNotBlank() && fields.username.isNotBlank(),
        ) {
            if (test.running) {
                CircularProgressIndicator(Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp)
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.testing_connection))
            } else {
                Text(stringResource(R.string.test_connection))
            }
        }
        val result = test.result
        when {
            result != null -> {
                TestResult(result)
            }

            problem == ServerProblem.LocalNetwork -> {
                LocalNetworkDenied()
            }

            problem != null -> {
                Text(
                    stringResource(problem.message()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

/** A tick and what the server is, or a warning sign and what went wrong. Read out when it appears. */
@Composable
private fun TestResult(result: ConnectionResult) {
    if (result == ConnectionResult.Failed(ServerProblem.LocalNetwork)) {
        LocalNetworkDenied()
        return
    }
    val ok = result is ConnectionResult.Connected
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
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
            result.text(),
            color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ConnectionResult.text(): String =
    when (this) {
        is ConnectionResult.Connected -> {
            when {
                name != null && version != null -> stringResource(R.string.test_connected_version, name, version)
                name != null -> stringResource(R.string.test_connected_name, name)
                api != null -> stringResource(R.string.test_connected_api, api)
                else -> stringResource(R.string.test_connected)
            }
        }

        is ConnectionResult.Failed -> {
            stringResource(problem.message())
        }

        ConnectionResult.TimedOut -> {
            stringResource(R.string.test_timed_out)
        }

        ConnectionResult.Tls -> {
            stringResource(R.string.test_tls)
        }

        is ConnectionResult.HttpError -> {
            stringResource(R.string.test_http_error, code)
        }
    }

/** What to tell the person about a [ServerProblem]. */
fun ServerProblem.message(): Int =
    when (this) {
        ServerProblem.Unreachable -> R.string.problem_unreachable
        ServerProblem.LocalNetwork -> R.string.problem_unreachable
        ServerProblem.WrongLogin -> R.string.problem_wrong_login
        ServerProblem.NotSubsonic -> R.string.problem_not_subsonic
        ServerProblem.TooOld -> R.string.problem_too_old
        ServerProblem.Insecure -> R.string.problem_insecure
        ServerProblem.BadAddress -> R.string.problem_bad_address
        ServerProblem.Other -> R.string.problem_other
    }

@Composable
private fun TestPreview(test: ConnectionTest) {
    TesseraTheme(dynamicColor = false) {
        Surface {
            ServerSignInFields(
                fields = SignInFields("music.example.com", "michael", "secret"),
                onChange = {},
                problem = null,
                enabled = true,
                test = test,
                onDone = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview
@Composable
private fun TestConnectedPreview() = TestPreview(ConnectionTest(ConnectionResult.Connected("Navidrome", "0.53.3", "1.16.1")))

@Preview
@Composable
private fun TestTlsPreview() = TestPreview(ConnectionTest(ConnectionResult.Tls))
