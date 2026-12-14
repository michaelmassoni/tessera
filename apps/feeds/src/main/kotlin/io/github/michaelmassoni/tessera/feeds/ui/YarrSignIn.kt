package io.github.michaelmassoni.tessera.feeds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.dav.SignInError
import io.github.michaelmassoni.tessera.core.dav.SignInProblem
import io.github.michaelmassoni.tessera.core.design.TesseraPasswordField
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.settings.ConnectionTest
import io.github.michaelmassoni.tessera.core.settings.ConnectionTestResult
import io.github.michaelmassoni.tessera.core.settings.LocalNetworkAccess
import io.github.michaelmassoni.tessera.core.settings.LocalNetworkDenied
import io.github.michaelmassoni.tessera.core.settings.TestConnectionButton
import io.github.michaelmassoni.tessera.core.settings.rememberLocalNetworkAccess
import io.github.michaelmassoni.tessera.feeds.R
import io.github.michaelmassoni.tessera.feeds.sync.YarrConnectionCheck
import io.github.michaelmassoni.tessera.feeds.sync.YarrTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.settings.R as SettingsR

/** What the yarr sign-in holds. */
data class YarrFields(
    val address: String = "",
    val username: String = "",
    val password: String = "",
)

/**
 * Address, then username and password (empty when the server has no login), a Test connection
 * button, and what the test or the last Connect found. The caller supplies Connect.
 */
@Composable
fun YarrSignInForm(
    fields: YarrFields,
    onChange: (YarrFields) -> Unit,
    problem: SignInProblem?,
    enabled: Boolean,
    test: ConnectionTest<YarrTestResult>,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val network = rememberLocalNetworkAccess()
    val editable = enabled && !test.running
    val change = { new: YarrFields ->
        test.clear()
        onChange(new)
    }
    // A test's result replaces Connect's, and the fields it points at light up the same way.
    val shown = test.result.let { if (it == null) problem else (it as? YarrTestResult.Failed)?.problem }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TesseraTextField(
            fields.address,
            { change(fields.copy(address = it)) },
            label = { Text(stringResource(R.string.server_address)) },
            placeholder = { Text(stringResource(R.string.server_address_hint)) },
            singleLine = true,
            enabled = editable,
            isError = shown == SignInProblem.BadAddress || shown == SignInProblem.Insecure,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        TesseraTextField(
            fields.username,
            { change(fields.copy(username = it)) },
            label = { Text(stringResource(R.string.username)) },
            supportingText = { Text(stringResource(R.string.username_hint)) },
            singleLine = true,
            enabled = editable,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        TesseraPasswordField(
            value = fields.password,
            onValueChange = { change(fields.copy(password = it)) },
            label = stringResource(R.string.password),
            enabled = editable && fields.username.isNotBlank(),
            isError = shown == SignInProblem.WrongLogin,
            onDone = onDone,
            modifier = Modifier.fillMaxWidth(),
        )
        TestConnectionButton(
            running = test.running,
            enabled = editable && fields.address.isNotBlank(),
            onClick = {
                test.start(scope) {
                    if (network.allow(fields.address)) {
                        withContext(Dispatchers.IO) { YarrConnectionCheck.run(fields.address, fields.username, fields.password) }
                    } else {
                        YarrTestResult.Failed(SignInProblem.LocalNetwork)
                    }
                }
            },
        )
        val result = test.result
        when {
            result == YarrTestResult.Failed(SignInProblem.LocalNetwork) || (result == null && problem == SignInProblem.LocalNetwork) -> {
                LocalNetworkDenied()
            }

            result != null -> {
                ConnectionTestResult(ok = result is YarrTestResult.Connected, text = result.text(fields))
            }

            problem != null -> {
                Text(
                    stringResource(problem.message(fields)),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun YarrTestResult.text(fields: YarrFields): String =
    when (this) {
        is YarrTestResult.Connected -> pluralStringResource(R.plurals.test_connected_yarr, feeds, feeds)
        is YarrTestResult.Failed -> stringResource(problem.message(fields))
        YarrTestResult.TimedOut -> stringResource(SettingsR.string.test_timed_out)
        YarrTestResult.Tls -> stringResource(SettingsR.string.test_tls)
        is YarrTestResult.HttpError -> stringResource(SettingsR.string.test_http_error, code)
    }

private fun SignInProblem.message(fields: YarrFields): Int =
    when (this) {
        SignInProblem.BadAddress -> R.string.problem_bad_address
        SignInProblem.Insecure -> R.string.problem_insecure
        SignInProblem.Unreachable -> R.string.problem_unreachable
        SignInProblem.WrongLogin -> if (fields.username.isBlank()) R.string.problem_needs_login else R.string.problem_wrong_login
        SignInProblem.NotCalDav -> R.string.problem_not_yarr
        SignInProblem.LocalNetwork, SignInProblem.Other -> R.string.problem_other
    }

/** Runs [signIn] for the form, tracking progress and the problem; owns the form's Test connection. */
class YarrSignInState(
    private val network: LocalNetworkAccess,
    private val signIn: suspend (YarrFields) -> Result<Unit>,
) {
    var working by mutableStateOf(false)
    var problem by mutableStateOf<SignInProblem?>(null)
    val test = ConnectionTest<YarrTestResult>()

    suspend fun connect(
        fields: YarrFields,
        onDone: () -> Unit,
    ) {
        if (working || test.running || fields.address.isBlank()) return
        working = true
        problem = null
        test.clear()
        if (!network.allow(fields.address)) {
            problem = SignInProblem.LocalNetwork
            working = false
            return
        }
        signIn(fields)
            .onSuccess { onDone() }
            .onFailure { problem = (it as? SignInError)?.problem ?: SignInProblem.Other }
        working = false
    }
}

val YarrFieldsSaver =
    androidx.compose.runtime.saveable.listSaver<YarrFields, String>(
        save = { listOf(it.address, it.username, it.password) },
        restore = { YarrFields(it[0], it[1], it[2]) },
    )

@Composable
private fun TestPreview(result: YarrTestResult) {
    TesseraTheme(dynamicColor = false) {
        Surface {
            YarrSignInForm(
                fields = YarrFields("yarr.example.com", "michael", "secret"),
                onChange = {},
                problem = null,
                enabled = true,
                test = ConnectionTest(result),
                onDone = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview
@Composable
private fun YarrTestConnectedPreview() = TestPreview(YarrTestResult.Connected(42))

@Preview
@Composable
private fun YarrTestHttpErrorPreview() = TestPreview(YarrTestResult.HttpError(502))
