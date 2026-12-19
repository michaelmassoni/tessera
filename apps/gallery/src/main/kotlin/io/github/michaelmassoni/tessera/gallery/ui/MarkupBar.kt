package io.github.michaelmassoni.tessera.gallery.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.gallery.R
import io.github.michaelmassoni.tessera.gallery.engine.Ink
import io.github.michaelmassoni.tessera.gallery.engine.InkSize
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Markup's tools (docs/gallery.md, Markup). */
enum class MarkupTool(
    val label: Int,
    val icon: Int,
) {
    Pen(R.string.markup_pen, DesignR.drawable.ic_draw),
    Highlighter(R.string.markup_highlighter, DesignR.drawable.ic_ink_highlighter),
    Arrow(R.string.markup_arrow, DesignR.drawable.ic_arrow_forward),
    Box(R.string.markup_box, DesignR.drawable.ic_check_box_outline_blank),
    Text(R.string.markup_text, DesignR.drawable.ic_title),
    Redact(R.string.markup_redact, DesignR.drawable.ic_visibility_off),
    Eraser(R.string.markup_eraser, DesignR.drawable.ic_ink_eraser),
    ;

    /** The options the tool shows under the tools. */
    val options
        get() =
            when (this) {
                Redact -> MarkupOptions.Redact
                Eraser -> MarkupOptions.None
                else -> MarkupOptions.Ink
            }
}

/** What the second row of Markup's controls offers. */
enum class MarkupOptions { Ink, Redact, None }

private fun Ink.label() =
    when (this) {
        Ink.Black -> R.string.ink_black
        Ink.White -> R.string.ink_white
        Ink.Red -> R.string.ink_red
        Ink.Yellow -> R.string.ink_yellow
        Ink.Green -> R.string.ink_green
        Ink.Blue -> R.string.ink_blue
    }

private fun InkSize.label() =
    when (this) {
        InkSize.Small -> R.string.ink_small
        InkSize.Medium -> R.string.ink_medium
        InkSize.Large -> R.string.ink_large
    }

/**
 * Markup's controls: the tools, then the [options] for the tool or the selected mark (ink and
 * size, or a solid or pixelated redaction). While a mark is [selecting], they change that mark,
 * and Delete removes it.
 */
@Composable
fun MarkupBar(
    tool: MarkupTool,
    ink: Ink,
    size: InkSize,
    pixelate: Boolean,
    options: MarkupOptions,
    selecting: Boolean,
    onTool: (MarkupTool) -> Unit,
    onInk: (Ink) -> Unit,
    onSize: (InkSize) -> Unit,
    onPixelate: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceBetween) {
            MarkupTool.entries.forEach { t ->
                FilledIconToggleButton(checked = tool == t, onCheckedChange = { onTool(t) }) {
                    Icon(painterResource(t.icon), contentDescription = stringResource(t.label))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (options) {
                MarkupOptions.Ink -> {
                    Ink.entries.forEach { i -> Swatch(i, selected = ink == i, onClick = { onInk(i) }) }
                    // One button for the size: each tap goes to the next.
                    val label = stringResource(R.string.ink_size, stringResource(size.label()))
                    IconButton(
                        onClick = { onSize(InkSize.entries[(size.ordinal + 1) % InkSize.entries.size]) },
                        modifier = Modifier.semantics { contentDescription = label },
                    ) {
                        Box(
                            Modifier
                                .size((8 + 6 * size.ordinal).dp)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                        )
                    }
                }

                MarkupOptions.Redact -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !pixelate,
                            onClick = { onPixelate(false) },
                            label = { Text(stringResource(R.string.markup_solid)) },
                        )
                        FilterChip(
                            selected = pixelate,
                            onClick = { onPixelate(true) },
                            label = { Text(stringResource(R.string.markup_pixelate)) },
                        )
                    }
                }

                MarkupOptions.None -> {
                    Spacer(Modifier.size(48.dp))
                }
            }
            if (selecting) {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = stringResource(R.string.markup_delete))
                }
            }
        }
    }
}

/** One ink colour: the drawing's own colour, ringed in the theme's colours when chosen. */
@Composable
private fun Swatch(
    ink: Ink,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(ink.label())
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier =
            Modifier.size(48.dp).semantics {
                contentDescription = label
                this.selected = selected
                role = Role.RadioButton
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(if (selected) 34.dp else 28.dp)
                    .border(
                        if (selected) {
                            BorderStroke(
                                3.dp,
                                MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        },
                        CircleShape,
                    ).padding(if (selected) 5.dp else 1.dp)
                    .background(Color(ink.argb), CircleShape),
            )
        }
    }
}

/** Asks for a text mark's words; an empty answer removes the mark. */
@Composable
fun MarkupTextDialog(
    initial: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        state.setTextAndPlaceCursorAtEnd(initial)
        focus.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.markup_text)) },
        text = { TesseraTextField(state = state, modifier = Modifier.fillMaxWidth().focusRequester(focus)) },
        confirmButton = {
            TextButton(
                onClick = { onDone(state.text.toString().trimEnd()) },
            ) { Text(stringResource(R.string.markup_text_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.markup_text_cancel)) } },
    )
}

@Preview(widthDp = 411)
@Composable
private fun MarkupBarPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface {
            MarkupBar(
                tool = MarkupTool.Pen,
                ink = Ink.Red,
                size = InkSize.Medium,
                pixelate = false,
                options = MarkupOptions.Ink,
                selecting = false,
                onTool = {},
                onInk = {},
                onSize = {},
                onPixelate = {},
                onDelete = {},
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
            )
        }
    }
}

@Preview(widthDp = 411)
@Composable
private fun MarkupBarSelectedPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface {
            MarkupBar(
                tool = MarkupTool.Redact,
                ink = Ink.Blue,
                size = InkSize.Large,
                pixelate = true,
                options = MarkupOptions.Redact,
                selecting = true,
                onTool = {},
                onInk = {},
                onSize = {},
                onPixelate = {},
                onDelete = {},
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
            )
        }
    }
}
