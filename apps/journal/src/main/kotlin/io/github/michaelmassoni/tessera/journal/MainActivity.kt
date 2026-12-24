package io.github.michaelmassoni.tessera.journal

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringArrayResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.AppLock
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.SetupSpec
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Mood
import io.github.michaelmassoni.tessera.journal.engine.Photos
import io.github.michaelmassoni.tessera.journal.reminders.DailyReminder
import io.github.michaelmassoni.tessera.journal.ui.JournalActions
import io.github.michaelmassoni.tessera.journal.ui.JournalApp
import io.github.michaelmassoni.tessera.journal.ui.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model: JournalViewModel by viewModels()
    private lateinit var lock: AppLock
    private var today by mutableStateOf(LocalDate.now())
    private var questions by mutableStateOf(true)
    private var streaks by mutableStateOf(true)

    /** The time to offer the daily reminder at, until it has been answered. */
    private var reminderOffer by mutableStateOf<String?>(null)

    /** The day the photo picker was opened from. In the saved state: the picker may outlive this activity. */
    private var picking: LocalDate? = null

    private val pickPhotos =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Photos.PICK_LIMIT)) { uris ->
            picking?.let { if (uris.isNotEmpty()) model.addPhotos(it, uris) }
            picking = null
        }

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                turnOnReminder()
            } else {
                Toast.makeText(this, R.string.notifications_blocked, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lock = AppLock(this)
        picking = savedInstanceState?.getString(PICKING)?.let(LocalDate::parse)
        if (savedInstanceState == null) handle(intent)
        // Alarms are lost when an app is force-stopped or its data restored on another phone.
        lifecycleScope.launch(Dispatchers.IO) { DailyReminder.schedule(applicationContext) }
        val actions = Actions()
        setTesseraContent {
            SetupGate(SetupSpec(offerRestore = true)) {
                lock.Gate {
                    val state by model.state.collectAsStateWithLifecycle()
                    val all = stringArrayResource(R.array.questions)
                    JournalApp(
                        state = state,
                        stack = model.stack,
                        query = model.query,
                        today = today,
                        questions = remember(all, questions) { if (questions) all.toList() else emptyList() },
                        streaks = streaks,
                        reminderOffer = reminderOffer,
                        messages = model.messages,
                        actions = actions,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        today = LocalDate.now()
        val settings = JournalSettings(this)
        questions = settings.questions
        streaks = settings.streaks
        reminderOffer = if (settings.reminderOffered) null else DailyReminder.clock(this, settings.reminderTime)
    }

    override fun onStop() {
        super.onStop()
        model.flush()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        picking?.let { outState.putString(PICKING, it.toString()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_TODAY) model.open(Page.Day(LocalDate.now()))
    }

    private fun turnOnReminder() {
        JournalSettings(this).reminder = true
        DailyReminder.schedule(this)
    }

    private inner class Actions : JournalActions {
        override fun open(page: Page) = model.open(page)

        override fun writeToday() {
            today = LocalDate.now()
            model.open(Page.Day(today))
        }

        override fun back() = model.back()

        override fun search(query: String) {
            model.query = query
        }

        override fun draft(date: LocalDate): TextFieldState = model.draft(date)

        override fun setMood(
            date: LocalDate,
            mood: Mood?,
        ) = model.change(date) { it.copy(mood = mood) }

        override fun addPhotos(date: LocalDate) {
            picking = date
            lock.leaveOpen()
            pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        override fun removePhoto(
            date: LocalDate,
            name: String,
        ) = model.change(date) { it.copy(photos = it.photos - name) }

        override fun delete(date: LocalDate) = model.delete(date)

        override fun restore(entry: Entry) = model.restore(entry)

        override fun share(text: String) {
            lock.leaveOpen()
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, null))
        }

        override fun openSettings() {
            lock.leaveOpen()
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        }

        override fun answerReminder(yes: Boolean) {
            JournalSettings(this@MainActivity).reminderOffered = true
            reminderOffer = null
            when {
                !yes -> Unit
                DailyReminder.allowed(this@MainActivity) -> turnOnReminder()
                else -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        override suspend fun photo(
            name: String,
            width: Int,
        ): ImageBitmap? = model.photo(name, width)
    }

    companion object {
        /** From the launcher shortcut and the reminder: open today's page. */
        const val ACTION_TODAY = "io.github.michaelmassoni.tessera.journal.TODAY"
        private const val PICKING = "picking"
    }
}
