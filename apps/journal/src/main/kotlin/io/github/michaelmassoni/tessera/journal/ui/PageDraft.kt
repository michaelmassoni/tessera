package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What's being written on a page: the text, the question it answers and the day's highlight. */
@Stable
class PageDraft(
    val text: TextFieldState,
    question: String? = null,
    val highlight: TextFieldState = TextFieldState(),
) {
    var question by mutableStateOf(question)
}
