package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.core.settings.ColorDialog
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Check
import io.github.michaelmassoni.tessera.wallet.engine.Problem
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A new card (from a scan, a picture or typed) or an edited one (docs/wallet.md, Edit card). The
 * barcode shows as it's typed; Save stays enabled and says what's missing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditScreen(
    initial: Card,
    isNew: Boolean,
    onSave: (Card) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var number by rememberSaveable { mutableStateOf(initial.number) }
    var formatKey by rememberSaveable { mutableStateOf(initial.format?.name) }
    var shown by rememberSaveable { mutableStateOf(initial.shown) }
    var note by rememberSaveable { mutableStateOf(initial.note) }
    var color by rememberSaveable { mutableStateOf(initial.color) }
    var expiry by rememberSaveable { mutableStateOf(initial.expiry) }
    var logo by rememberSaveable { mutableStateOf(initial.logo) }
    var front by rememberSaveable { mutableStateOf(initial.front) }
    var back by rememberSaveable { mutableStateOf(initial.back) }
    // After a scan or picture only the name is left to type.
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isNew && initial.number.isNotEmpty() && name.isEmpty()) nameFocus.requestFocus() }
    var tried by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var dating by rememberSaveable { mutableStateOf(false) }
    val format = formatKey?.let { BarcodeFormat.valueOf(it) }

    val card =
        initial.copy(
            name = name.trim(),
            number = Check.complete(number.trim(), format),
            format = format,
            shown = shown.trim(),
            note = note.trim(),
            color = color,
            expiry = expiry,
            logo = logo,
            front = front,
            back = back,
        )
    val barcodeProblem = Check.barcode(card.number, format)
    val nameMissing = name.isBlank()

    fun save() {
        if (Check.card(card) != null) {
            tried = true
            return
        }
        onSave(card)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.new_card else R.string.edit_card)) },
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
                if (barcodeProblem == null) {
                    Column(Modifier.widthIn(max = 280.dp).align(Alignment.CenterHorizontally)) {
                        CardCode(card.copy(name = card.name.ifEmpty { stringResource(R.string.new_card) }), onCopy = {})
                    }
                }
                TesseraTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.card_name)) },
                    placeholder = { Text(stringResource(R.string.card_name_hint)) },
                    isError = tried && nameMissing,
                    supportingText = if (tried && nameMissing) ({ Text(stringResource(R.string.problem_no_name)) }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                )
                val showNumberError = barcodeProblem != null && (tried || (number.isNotEmpty() && barcodeProblem != Problem.NoNumber))
                TesseraTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text(stringResource(R.string.card_number)) },
                    isError = showNumberError,
                    supportingText = if (showNumberError) ({ Text(problemText(barcodeProblem, format)) }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(stringResource(R.string.barcode_type), formatName(format)) { choosing = true }
                TesseraTextField(
                    value = shown,
                    onValueChange = { shown = it },
                    label = { Text(stringResource(R.string.number_shown)) },
                    supportingText = { Text(stringResource(R.string.number_shown_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    stringResource(R.string.colour),
                    if (color == null) stringResource(R.string.colour_theme) else stringResource(R.string.colour_own),
                    trailing = {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(cardColors(card).container)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    },
                ) { picking = true }
                PictureFields(
                    cardName = name,
                    logo = logo,
                    onLogo = { logo = it },
                    front = front,
                    onFront = { front = it },
                    back = back,
                    onBack = { back = it },
                )
                Row(
                    stringResource(R.string.expiry),
                    expiry?.let { formatDate(it) } ?: stringResource(R.string.expiry_none),
                ) { dating = true }
                TesseraTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.note)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = ::save, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(if (isNew) R.string.add else R.string.save))
                }
            }
        }
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.barcode_type)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    for (option in FormatChoices) {
                        ListItem(
                            leadingContent = { RadioButton(selected = option == format, onClick = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier =
                                Modifier.selectable(selected = option == format, role = Role.RadioButton) {
                                    formatKey = option?.name
                                    choosing = false
                                },
                        ) { Text(formatName(option)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (picking) {
        ColorDialog(
            title = stringResource(R.string.colour),
            initial = color ?: cardColors(card.copy(color = null)).container.toArgb(),
            onApply = {
                color = it
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
    if (dating) {
        val state = rememberDatePickerState(initialSelectedDateMillis = expiry?.let { it * DAY_MILLIS })
        DatePickerDialog(
            onDismissRequest = { dating = false },
            confirmButton = {
                TextButton(onClick = {
                    expiry = state.selectedDateMillis?.let { Math.floorDiv(it, DAY_MILLIS) }
                    dating = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    expiry = null
                    dating = false
                }) { Text(stringResource(R.string.clear)) }
            },
        ) { DatePicker(state) }
    }
}

/** A setting-like row that opens a choice: its [title], the current [value], and [trailing]. */
@Composable
private fun Row(
    title: String,
    value: String,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    ListItem(
        onClick = onClick,
        supportingContent = { Text(value) },
        trailingContent = trailing,
        modifier = Modifier.clip(MaterialTheme.shapes.large).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large),
    ) { Text(title) }
}

private const val DAY_MILLIS = 86_400_000L
