package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Mood
import io.github.michaelmassoni.tessera.journal.engine.Questions
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** One day's page: read and written in the same place. [beside] is true next to the timeline on a wide window. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayScreen(
    entry: Entry,
    today: LocalDate,
    questions: List<String>,
    snackbar: SnackbarHostState,
    actions: JournalActions,
    modifier: Modifier = Modifier,
    beside: Boolean = false,
) {
    val date = entry.date
    // Kept while the page slides away, when another may already be open.
    val text = remember(date) { actions.draft(date) }
    val blank by remember(text) { derivedStateOf { text.text.isBlank() } }
    val focus = remember { FocusRequester() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { DayTitle(date, today) },
                navigationIcon = {
                    IconButton(onClick = actions::back) {
                        Icon(
                            painterResource(if (beside) DesignR.drawable.ic_close else DesignR.drawable.ic_arrow_back),
                            stringResource(if (beside) R.string.close else R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { actions.addPhotos(date) }) {
                        Icon(painterResource(DesignR.drawable.ic_add_photo_alternate), stringResource(R.string.add_photos))
                    }
                    UndoButtons(text)
                    if (!blank || !entry.isEmpty) DayMenu(text, blank, date, actions)
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MoodPicker(entry.mood, onPick = { actions.setMood(date, it) }, Modifier.padding(horizontal = 12.dp))
                if (entry.photos.isNotEmpty()) PhotoRow(entry, actions)
                if (blank && questions.isNotEmpty()) {
                    QuestionCard(date, questions, onAnswer = { question ->
                        text.edit {
                            replace(0, length, "$question\n")
                            placeCursorAtEnd()
                        }
                        focus.requestFocus()
                    })
                }
                PageField(text, blank, Modifier.focusRequester(focus))
            }
        }
    }
}

/** The date, in the longest form there's room for: Undo and Redo take some, and so does large text. */
@Composable
private fun DayTitle(
    date: LocalDate,
    today: LocalDate,
) {
    val forms = if (date.year == today.year) listOf("EEEEdMMMM", "EEEdMMM", "dMMM") else listOf("EEEdMMMyyyy", "dMMMyyyy", "yMd")
    val titles = forms.map { formatDate(date, it) }
    val full = fullDate(date)
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    BoxWithConstraints {
        val title = titles.firstOrNull { measurer.measure(it, style, maxLines = 1).size.width <= constraints.maxWidth } ?: titles.last()
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { contentDescription = full })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UndoButtons(text: TextFieldState) {
    // Only once there's something to undo, so the date keeps its room.
    if (!text.undoState.canUndo && !text.undoState.canRedo) return
    Row {
        IconButton(onClick = text.undoState::undo, enabled = text.undoState.canUndo) {
            Icon(painterResource(DesignR.drawable.ic_undo), stringResource(R.string.undo))
        }
        IconButton(onClick = text.undoState::redo, enabled = text.undoState.canRedo) {
            Icon(painterResource(DesignR.drawable.ic_redo), stringResource(R.string.redo))
        }
    }
}

@Composable
private fun DayMenu(
    text: TextFieldState,
    blank: Boolean,
    date: LocalDate,
    actions: JournalActions,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (!blank) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.share)) },
                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_share), contentDescription = null) },
                    onClick = {
                        open = false
                        actions.share(text.text.toString())
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                leadingIcon = { Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = null) },
                onClick = {
                    open = false
                    actions.delete(date)
                },
            )
        }
    }
}

/** Five faces, at most one chosen; choosing it again clears it. */
@Composable
internal fun MoodPicker(
    mood: Mood?,
    onPick: (Mood?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val group = stringResource(R.string.mood)
    Row(modifier.selectableGroup().semantics { contentDescription = group }) {
        Mood.entries.forEach { option ->
            val chosen = option == mood
            val (container, content) = option.colors(MaterialTheme.colorScheme)
            val label = stringResource(option.label)
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .selectable(chosen, role = Role.RadioButton) { onPick(if (chosen) null else option) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = if (chosen) container else Color.Transparent,
                    contentColor = if (chosen) content else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(painterResource(option.face), contentDescription = null, modifier = Modifier.padding(8.dp))
                }
            }
        }
    }
}

@Composable
private fun PhotoRow(
    entry: Entry,
    actions: JournalActions,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entry.photos.forEachIndexed { index, name ->
            val open = stringResource(R.string.open_photo, index + 1)
            Box(Modifier.size(184.dp).clip(MaterialTheme.shapes.large)) {
                JournalPhoto(
                    name,
                    actions,
                    description = null,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .clickable { actions.open(Page.Photo(entry.date, name)) }
                            .semantics { contentDescription = open },
                )
                FilledTonalIconButton(
                    onClick = { actions.removePhoto(entry.date, name) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                ) {
                    Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.remove_photo, index + 1))
                }
            }
        }
    }
}

@Composable
private fun QuestionCard(
    date: LocalDate,
    questions: List<String>,
    onAnswer: (String) -> Unit,
) {
    var turn by rememberSaveable(date) { mutableIntStateOf(0) }
    val question = questions[Questions.index(date, turn, questions.size)]
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(question, style = MaterialTheme.typography.titleMedium)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { turn++ }) { Text(stringResource(R.string.another_question)) }
                FilledTonalButton(onClick = { onAnswer(question) }) { Text(stringResource(R.string.answer)) }
            }
        }
    }
}

@Composable
private fun PageField(
    text: TextFieldState,
    blank: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    val hint = stringResource(R.string.page_hint)
    BasicTextField(
        state = text,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorator = { inner ->
            Box {
                if (blank && text.text.isEmpty()) Text(hint, style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                inner()
            }
        },
        // Tall when empty, so a tap below the first line starts writing too.
        modifier = modifier.fillMaxWidth().heightIn(min = 240.dp).padding(horizontal = 16.dp),
    )
}

/** The day's photos on the whole screen, swiped between. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoScreen(
    photos: List<String>,
    first: String,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val pager = rememberPagerState(initialPage = photos.indexOf(first).coerceAtLeast(0)) { photos.size }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { if (photos.size > 1) Text(stringResource(R.string.photo_of, pager.currentPage + 1, photos.size)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        HorizontalPager(pager, Modifier.fillMaxSize().padding(padding), pageSpacing = 16.dp) { page ->
            JournalPhoto(
                photos[page],
                actions,
                description = stringResource(R.string.photo_of, page + 1, photos.size),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
