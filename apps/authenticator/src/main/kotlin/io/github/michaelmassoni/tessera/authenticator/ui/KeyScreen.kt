package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.Algorithm
import io.github.michaelmassoni.tessera.authenticator.engine.Base32
import io.github.michaelmassoni.tessera.authenticator.engine.OtpType
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import java.util.UUID
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Enter key (a new account from a typed key) or Edit (an account's names only: its key and
 * settings are what the site agreed to).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KeyScreen(
    editing: Account?,
    onSave: (Account) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    advancedOpen: Boolean = false,
) {
    var issuer by rememberSaveable { mutableStateOf(editing?.issuer.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var key by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(advancedOpen) }
    var type by rememberSaveable { mutableStateOf(OtpType.Totp) }
    var algorithm by rememberSaveable { mutableStateOf(Algorithm.Sha1) }
    var digits by rememberSaveable { mutableStateOf(6) }
    var period by rememberSaveable { mutableStateOf("30") }
    var counter by rememberSaveable { mutableStateOf("0") }

    // Add stays enabled; tapped too early, it shows what's missing.
    var tried by rememberSaveable { mutableStateOf(false) }

    val secret = Base32.decode(key)
    val keyError = (key.isNotBlank() || tried) && secret == null
    val periodValue = period.toIntOrNull()?.takeIf { it > 0 }
    val counterValue = counter.toLongOrNull()?.takeIf { it >= 0 }
    val named = issuer.isNotBlank() || name.isNotBlank()
    val valid =
        if (editing != null) {
            named
        } else {
            named && secret != null && (type != OtpType.Totp || periodValue != null) && (type != OtpType.Hotp || counterValue != null)
        }

    fun save() {
        if (!valid) {
            tried = true
            return
        }
        onSave(
            editing?.copy(issuer = issuer.trim(), name = name.trim())
                ?: Account(
                    id = UUID.randomUUID().toString(),
                    issuer = issuer.trim(),
                    name = name.trim(),
                    secret = secret!!,
                    type = type,
                    algorithm = if (type == OtpType.Steam) Algorithm.Sha1 else algorithm,
                    digits = if (type == OtpType.Steam) 5 else digits,
                    period = if (type == OtpType.Totp) periodValue ?: 30 else 30,
                    counter = if (type == OtpType.Hotp) counterValue ?: 0 else 0,
                    addedAt = System.currentTimeMillis(),
                ),
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (editing == null) R.string.enter_title else R.string.edit_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TesseraTextField(
                    value = issuer,
                    onValueChange = { issuer = it },
                    label = { Text(stringResource(R.string.issuer)) },
                    placeholder = { Text(stringResource(R.string.issuer_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                TesseraTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.account_name)) },
                    placeholder = { Text(stringResource(R.string.account_hint)) },
                    isError = tried && !named,
                    supportingText = if (tried && !named) ({ Text(stringResource(R.string.name_missing)) }) else null,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction =
                                if (editing ==
                                    null
                                ) {
                                    ImeAction.Next
                                } else {
                                    ImeAction.Done
                                },
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (editing == null) {
                    TesseraTextField(
                        value = key,
                        onValueChange = { text ->
                            // A pasted otpauth:// link fills the whole form, not just the key.
                            val link = OtpUri.parse(text).getOrNull()
                            if (link == null) {
                                key = text
                            } else {
                                if (link.issuer.isNotBlank()) issuer = link.issuer
                                if (link.name.isNotBlank()) name = link.name
                                key = Base32.encode(link.secret)
                                type = link.type
                                algorithm = link.algorithm
                                digits = link.digits
                                period = link.period.toString()
                                counter = link.counter.toString()
                            }
                        },
                        label = { Text(stringResource(R.string.key)) },
                        isError = keyError,
                        supportingText = if (keyError) ({ Text(stringResource(R.string.key_invalid)) }) else null,
                        singleLine = true,
                        keyboardOptions =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { advanced = !advanced }) {
                        Text(stringResource(R.string.advanced))
                        Icon(painterResource(if (advanced) DesignR.drawable.ic_expand_less else DesignR.drawable.ic_expand_more), null)
                    }
                    if (advanced) {
                        Advanced(
                            type = type,
                            onType = { type = it },
                            algorithm = algorithm,
                            onAlgorithm = { algorithm = it },
                            digits = digits,
                            onDigits = { digits = it },
                            period = period,
                            onPeriod = { period = it.filter(Char::isDigit) },
                            counter = counter,
                            onCounter = { counter = it.filter(Char::isDigit) },
                        )
                    }
                } else {
                    Text(
                        stringResource(R.string.edit_key_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = ::save, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(if (editing == null) R.string.add else R.string.save))
                }
            }
        }
    }
}

@Composable
private fun Advanced(
    type: OtpType,
    onType: (OtpType) -> Unit,
    algorithm: Algorithm,
    onAlgorithm: (Algorithm) -> Unit,
    digits: Int,
    onDigits: (Int) -> Unit,
    period: String,
    onPeriod: (String) -> Unit,
    counter: String,
    onCounter: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Choice(
            stringResource(R.string.type),
            OtpType.entries,
            type,
            {
                stringResource(
                    when (it) {
                        OtpType.Totp -> R.string.type_totp
                        OtpType.Hotp -> R.string.type_hotp
                        OtpType.Steam -> R.string.type_steam
                    },
                )
            },
            onType,
        )
        if (type != OtpType.Steam) {
            Choice(
                stringResource(R.string.algorithm),
                Algorithm.entries,
                algorithm,
                {
                    when (it) {
                        Algorithm.Sha1 -> "SHA-1"
                        Algorithm.Sha256 -> "SHA-256"
                        Algorithm.Sha512 -> "SHA-512"
                    }
                },
                onAlgorithm,
            )
            Choice(stringResource(R.string.digits), listOf(6, 7, 8), digits, { it.toString() }, onDigits)
        }
        if (type == OtpType.Totp) {
            TesseraTextField(
                value = period,
                onValueChange = onPeriod,
                isError = period.toIntOrNull()?.takeIf { it > 0 } == null,
                label = { Text(stringResource(R.string.period)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (type == OtpType.Hotp) {
            TesseraTextField(
                value = counter,
                onValueChange = onCounter,
                isError = counter.toLongOrNull() == null,
                label = { Text(stringResource(R.string.counter)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label(option), maxLines = 1) }
            }
        }
    }
}
