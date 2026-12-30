package io.github.michaelmassoni.tessera.journal

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import io.github.michaelmassoni.tessera.journal.data.JournalPhotos
import io.github.michaelmassoni.tessera.journal.data.JournalState
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.reminders.DailyReminder
import io.github.michaelmassoni.tessera.journal.ui.Page
import io.github.michaelmassoni.tessera.journal.ui.PageDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Something to say in a snackbar. */
sealed interface Message {
    data object SaveFailed : Message

    data object PhotosFailed : Message

    /** Undo puts [entry] back. */
    data class Deleted(
        val entry: Entry,
    ) : Message
}

/** Which page is open, and the text being written, which saves itself. */
class JournalViewModel(
    application: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(application) {
    private val app = application.journal
    private val store = app.store
    private val photos = JournalPhotos(application, store)
    private val channel = Channel<Message>(Channel.BUFFERED)

    val state: StateFlow<JournalState> = store.state
    val messages: Flow<Message> = channel.receiveAsFlow()
    var query by mutableStateOf("")

    /** The open pages, the one on top last. */
    var stack by mutableStateOf(saved.get<ArrayList<String>>(STACK)?.map(Page::decode) ?: listOf(Page.Timeline))
        private set

    private var draft: Draft? = null

    init {
        app.scope.launch(app.writes) { store.load() }
    }

    // ---- Pages ----

    fun open(page: Page) {
        flush()
        go(Page.open(stack, page))
    }

    fun back() {
        flush()
        if (stack.size > 1) go(stack.dropLast(1))
    }

    private fun go(next: List<Page>) {
        stack = next
        saved[STACK] = ArrayList(next.map { it.encode() })
    }

    // ---- The text ----

    /**
     * What's being written on [date]'s page. The same one until another day is opened: a page already on
     * screen keeps the text it was given, so opening it again must not start a new draft.
     */
    fun draft(date: LocalDate): PageDraft {
        draft?.takeIf { it.date == date }?.let { return it.page }
        flush()
        close()
        return Draft(date).also { draft = it }.page
    }

    /** Saves what was typed, now. */
    fun flush() {
        draft?.save()
    }

    private fun close() {
        draft?.job?.cancel()
        draft = null
    }

    private data class Written(
        val text: String,
        val question: String?,
        val highlight: String,
    )

    private inner class Draft(
        val date: LocalDate,
    ) {
        private fun entry() = (store.state.value as? JournalState.Ready)?.entries?.get(date)

        val page = PageDraft(TextFieldState(entry()?.text.orEmpty()), entry()?.question, TextFieldState(entry()?.highlight.orEmpty()))
        private val text get() = page.text

        /** What the draft holds, as saved. With no page yet, a question chosen here stays. */
        private fun stored() =
            entry().let {
                if (it ==
                    null
                ) {
                    Written("", page.question, "")
                } else {
                    Written(it.text, it.question, it.highlight)
                }
            }

        private fun typed() = Written(text.text.toString(), page.question, page.highlight.text.toString())

        /** What [typed] was when last saved or read; null after a save that failed. */
        private var last: Written? = stored()
        private var saving = 0

        @OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
        val job: Job =
            app.scope.launch {
                launch { snapshotFlow { typed() }.debounce(SAVE_DELAY_MS).collect { save() } }
                // Changed from elsewhere (an import, Undo) with nothing typed since: show that.
                store.state.collect {
                    val now = stored()
                    if (saving == 0 && now != last && typed() == last) {
                        last = now
                        page.question = now.question
                        page.highlight.setTextAndPlaceCursorAtEnd(now.highlight)
                        if (now.text != text.text.toString()) {
                            text.setTextAndPlaceCursorAtEnd(now.text)
                            text.undoState.clearHistory()
                        }
                    }
                }
            }

        fun save() {
            val typed = typed()
            if (typed == last) return
            last = typed
            saving++
            app.scope.launch {
                val ok =
                    withContext(
                        app.writes,
                    ) { store.update(date) { it.copy(text = typed.text, question = typed.question, highlight = typed.highlight) } }
                saving--
                if (ok) {
                    if (date == LocalDate.now()) DailyReminder.clear(app)
                } else {
                    // Still counts as not saved, so the next try includes it.
                    last = null
                    channel.trySend(Message.SaveFailed)
                }
            }
        }
    }

    // ---- The rest of a page ----

    fun change(
        date: LocalDate,
        change: (Entry) -> Entry,
    ) {
        app.scope.launch {
            if (withContext(app.writes) { store.update(date, change) }) {
                if (date == LocalDate.now()) DailyReminder.clear(app)
            } else {
                channel.trySend(Message.SaveFailed)
            }
        }
    }

    fun addPhotos(
        date: LocalDate,
        uris: List<Uri>,
    ) {
        app.scope.launch {
            val names = withContext(Dispatchers.IO) { uris.mapNotNull(photos::add) }
            // A question chosen on a page that wasn't kept until now goes with them.
            val question = draft?.takeIf { it.date == date }?.page?.question
            if (names.isNotEmpty()) change(date) { it.copy(photos = it.photos + names, question = question ?: it.question) }
            if (names.size < uris.size) channel.trySend(Message.PhotosFailed)
        }
    }

    fun delete(date: LocalDate) {
        flush()
        close()
        go(stack.filter { it.depth < Page.Day(date).depth })
        app.scope.launch {
            // After what was typed last is saved, so Undo has it.
            val entry =
                withContext(app.writes) {
                    val before = (store.state.value as? JournalState.Ready)?.entries?.get(date)
                    if (before != null && store.update(date) { Entry(date) }) before else null
                }
            if (entry != null) channel.trySend(Message.Deleted(entry))
        }
    }

    /** Puts a deleted page back, unless the day has been written again since. */
    fun restore(entry: Entry) = change(entry.date) { now -> if (now.isEmpty) entry else now }

    suspend fun photo(
        name: String,
        width: Int,
    ): ImageBitmap? = withContext(Dispatchers.IO) { photos.load(name, width) }

    override fun onCleared() {
        flush()
        close()
    }

    private companion object {
        const val STACK = "stack"
        const val SAVE_DELAY_MS = 600L
    }
}
