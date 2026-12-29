package io.github.michaelmassoni.tessera.messages

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.NeedsAccessScreen
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.messages.data.Foreground
import io.github.michaelmassoni.tessera.messages.data.HeadlessSmsSendService
import io.github.michaelmassoni.tessera.messages.data.LocalThreads
import io.github.michaelmassoni.tessera.messages.data.MessageStore
import io.github.michaelmassoni.tessera.messages.data.MessagesRepository
import io.github.michaelmassoni.tessera.messages.data.Mms
import io.github.michaelmassoni.tessera.messages.data.Notifier
import io.github.michaelmassoni.tessera.messages.data.PhoneNumbers
import io.github.michaelmassoni.tessera.messages.data.ScheduledMessages
import io.github.michaelmassoni.tessera.messages.data.SimCards
import io.github.michaelmassoni.tessera.messages.data.TAG
import io.github.michaelmassoni.tessera.messages.data.UnreadablePictures
import io.github.michaelmassoni.tessera.messages.data.isDefaultSmsApp
import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.messages.engine.Conversation
import io.github.michaelmassoni.tessera.messages.engine.Message
import io.github.michaelmassoni.tessera.messages.engine.Sending
import io.github.michaelmassoni.tessera.messages.ui.MessagesActions
import io.github.michaelmassoni.tessera.messages.ui.MessagesApp
import io.github.michaelmassoni.tessera.messages.ui.MessagesState
import io.github.michaelmassoni.tessera.messages.ui.OpenThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class MainActivity : ComponentActivity() {
    private val repository by lazy { MessagesRepository(this) }
    private val phoneNumbers by lazy { PhoneNumbers(this) }
    private val scheduled by lazy { ScheduledMessages(this) }
    private val simCards by lazy { SimCards(this) }
    private val store by lazy { MessageStore(this) }
    private val local by lazy { LocalThreads(this) }
    private var state by mutableStateOf(MessagesState())
    private var open by mutableStateOf<OpenThread?>(null)

    /** Text and pictures shared from another app (or forwarded), waiting for a recipient. */
    private var pendingDraft = ""
    private var pendingAttachments = emptyList<String>()

    private var observing = false
    private var resumed = false

    private val permissions =
        listOfNotNull(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CONTACTS,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
        ).toTypedArray()

    private val handler = Handler(Looper.getMainLooper())
    private val reloadSoon = Runnable { reload() }

    /**
     * One incoming message notifies several of the URIs observed (and a sync can notify many
     * times), so changes are gathered into a single reload shortly after the last one.
     */
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(reloadSoon)
                handler.postDelayed(reloadSoon, RELOAD_DELAY_MS)
            }
        }

    /** A contact was added or renamed: names are read again, then the list reloads. */
    private val contactsObserver =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                repository.forgetContacts()
                observer.onChange(selfChange)
            }
        }
    private var observingContacts = false

    private val request = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { reload() }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { reload() }
    private val picker =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)) { uris ->
            open = open?.let { it.copy(attachments = (it.attachments + uris.map(Uri::toString)).distinct().take(MAX_PICTURES)) }
        }

    /** Where the camera app is writing the picture it's taking, until it returns. */
    private var cameraFile: Uri? = null
    private val camera =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
            val uri = cameraFile
            cameraFile = null
            if (taken && uri != null) {
                open = open?.let { it.copy(attachments = (it.attachments + uri.toString()).distinct().take(MAX_PICTURES)) }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        val actions = Actions()
        setTesseraContent {
            SetupGate(messagesSetup) {
                if (state.loaded && !state.hasPermissions) {
                    // Conversations and sending all need these: nothing works without them.
                    NeedsAccessScreen(
                        DesignR.drawable.ic_contacts,
                        stringResource(R.string.setup_access_title),
                        stringResource(R.string.setup_access_text),
                        onAllow = actions::grant,
                    )
                } else {
                    MessagesApp(state, open, actions)
                }
            }
        }
        // Alarms can be lost (exact-alarm access revoked, force stop): set them again, and send
        // anything overdue.
        lifecycleScope.launch(Dispatchers.IO) { val _ = runCatching { scheduled.rearm() } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        reload()
        markOpenRead()
    }

    // The provider observers run only while the app is visible: onResume reloads anyway, and in
    // the background every incoming message would otherwise wake a reload nobody sees.
    override fun onStop() {
        if (observing) contentResolver.unregisterContentObserver(observer)
        if (observingContacts) contentResolver.unregisterContentObserver(contactsObserver)
        observing = false
        observingContacts = false
        handler.removeCallbacks(reloadSoon)
        super.onStop()
    }

    override fun onPause() {
        resumed = false
        Foreground.openThread = null
        super.onPause()
    }

    override fun onDestroy() {
        if (observing) contentResolver.unregisterContentObserver(observer)
        if (observingContacts) contentResolver.unregisterContentObserver(contactsObserver)
        handler.removeCallbacks(reloadSoon)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasAll() = messagesRequired.all(::granted)

    private fun handleIntent(intent: Intent) {
        // From a notification: open that conversation.
        intent.getLongExtra(EXTRA_THREAD, -1).takeIf { it >= 0 }?.let { thread ->
            intent.removeExtra(EXTRA_THREAD)
            val known = intent.getStringArrayExtra(EXTRA_ADDRESSES)?.toList().orEmpty()
            lifecycleScope.launch {
                val (addresses, draft) =
                    withContext(Dispatchers.IO) { repository.addresses(thread).ifEmpty { known } to local.draft(thread) }
                showThread(OpenThread(thread, addresses, draft = draft))
            }
            return
        }
        when (intent.action) {
            // The launcher shortcut: straight to a new message.
            ACTION_NEW_MESSAGE -> {
                open = null
                state = state.copy(composing = true)
            }

            // sms:/smsto:/mms:/mmsto: links open (or start) the conversation, with any text as a draft.
            Intent.ACTION_SENDTO, Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme !in SCHEMES) return
                val addresses = HeadlessSmsSendService.recipients(data)
                if (addresses.isEmpty()) return
                pendingDraft = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                startThread(addresses)
            }

            // Shared text or pictures from another app: pick who to send them to.
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                pendingDraft = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val one = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val many = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                pendingAttachments =
                    (listOfNotNull(one) + many).filter { contentResolver.getType(it)?.startsWith("image/") == true }.map(Uri::toString)
                open = null
                state = state.copy(composing = true)
            }
        }
    }

    private fun scheduledFor(addresses: List<String>) = scheduled.waiting().filter { it.isFor(addresses) }

    private suspend fun refreshScheduled() {
        val addresses = open?.addresses ?: return
        val list = withContext(Dispatchers.IO) { scheduledFor(addresses) }
        if (open?.addresses == addresses) open = open?.copy(scheduled = list)
    }

    private fun showThread(thread: OpenThread) {
        open = thread
        state = state.copy(composing = false)
        loadOpen()
        markOpenRead()
    }

    private fun startThread(addresses: List<String>) {
        val draft = pendingDraft
        val attachments = pendingAttachments
        pendingDraft = ""
        pendingAttachments = emptyList()
        showThread(OpenThread(null, addresses, draft = draft, attachments = attachments))
        lifecycleScope.launch {
            val thread =
                withContext(Dispatchers.IO) { if (granted(Manifest.permission.READ_SMS)) repository.threadFor(addresses) else null }
            if (open?.addresses == addresses) {
                // A conversation that already exists brings back its draft; shared text is kept as one.
                val typed = open?.draft.orEmpty()
                val saved = if (thread == null) "" else withContext(Dispatchers.IO) { local.draft(thread) }
                open = open?.copy(threadId = thread, draft = typed.ifEmpty { saved })
                if (typed.isNotEmpty() && thread != null) saveDraft(thread, typed)
                loadOpen()
                markOpenRead()
            }
        }
    }

    /** The open conversation is read: clear its notification and, as default app, mark it read. */
    private fun markOpenRead() {
        val thread = open?.threadId
        Foreground.openThread = if (resumed) thread else null
        if (thread == null || !resumed) return
        lifecycleScope.launch(Dispatchers.IO) {
            Notifier(this@MainActivity).apply {
                cancel(thread)
                clearNotSent(thread)
            }
            if (isDefaultSmsApp()) {
                val _ = runCatching { store.markRead(listOf(thread)) }
            }
        }
    }

    private fun reload() {
        if (!granted(Manifest.permission.READ_SMS)) {
            state = state.copy(loaded = true, hasPermissions = false, isDefault = isDefaultSmsApp())
            return
        }
        if (!observing) {
            // Sent messages written by the system notify content://sms rather than the combined URI.
            listOf("content://mms-sms/", "content://sms", "content://mms").forEach {
                contentResolver.registerContentObserver(it.toUri(), true, observer)
            }
            observing = true
        }
        // Not observed while in the background, where Contacts may have saved the number just sent to it.
        val contactsMayHaveChanged = !observingContacts
        if (!observingContacts && granted(Manifest.permission.READ_CONTACTS)) {
            contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, contactsObserver)
            observingContacts = true
        }
        lifecycleScope.launch {
            val (conversations, contacts) =
                withContext(Dispatchers.IO) {
                    if (contactsMayHaveChanged) repository.forgetContacts()
                    val list = runCatching { repository.conversations() }.getOrDefault(emptyList())
                    val addresses = list.flatMap { it.addresses }.distinct()
                    if (granted(Manifest.permission.READ_CONTACTS)) {
                        list to
                            Triple(repository.names(addresses), repository.photos(addresses), repository.photos(addresses, large = true))
                    } else {
                        list to Triple(emptyMap(), emptyMap(), emptyMap())
                    }
                }
            val (names, photos, largePhotos) = contacts
            val sims = withContext(Dispatchers.IO) { simCards.current() }
            state =
                state.copy(
                    loaded = true,
                    conversations = conversations,
                    names = names,
                    photos = photos,
                    largePhotos = largePhotos,
                    hasPermissions = hasAll(),
                    isDefault = isDefaultSmsApp(),
                    pinned = local.pinned,
                    archived = local.archived,
                    drafts = local.drafts,
                    sims = sims,
                )
            loadOpen()
        }
    }

    /** The SIM [thread]'s next message goes out on, as its compose bar shows. */
    private fun simFor(thread: OpenThread) = state.sims.pickFor(thread.sim, thread.messages)

    private fun loadOpen() {
        val current = open ?: return
        val thread = current.threadId
        lifecycleScope.launch {
            suspend fun load(limit: Int?) =
                withContext(
                    Dispatchers.IO,
                ) { runCatching { repository.messages(thread, current.addresses, limit) }.getOrDefault(emptyList()) }

            fun stillOpen() = open?.threadId == thread && open?.addresses == current.addresses
            // Opening: show the newest messages straight away, then fill in the rest above them.
            // (Refreshes keep what's on screen and reload everything.)
            var first: List<Message>? = null
            if (open?.loaded != true) {
                first = load(FIRST_PAGE)
                if (!stillOpen()) return@launch
                open = open?.let { o -> o.copy(messages = Sending.merge(o.messages, first, System.currentTimeMillis()), loaded = true) }
            }
            // A thread shorter than the first page is already complete.
            val messages = if (first != null && first.size < FIRST_PAGE) first else load(null)
            if (stillOpen()) {
                open =
                    open?.let { o ->
                        o.copy(
                            messages = Sending.merge(o.messages, messages, System.currentTimeMillis()),
                            loaded = true,
                            scheduled = scheduledFor(current.addresses),
                        )
                    }
                val missing = current.addresses.filter { state.names[it] == null }
                if (missing.isNotEmpty() && granted(Manifest.permission.READ_CONTACTS)) {
                    val found = withContext(Dispatchers.IO) { repository.names(missing) }
                    if (found.isNotEmpty()) state = state.copy(names = state.names + found)
                }
            }
        }
    }

    /** Keeps [text] as [thread]'s draft, on disk and in the list. */
    private fun saveDraft(
        thread: Long,
        text: String,
    ) {
        if (state.drafts[thread].orEmpty() == text.takeIf { it.isNotBlank() }.orEmpty()) return
        local.saveDraft(thread, text)
        state = state.copy(drafts = if (text.isBlank()) state.drafts - thread else state.drafts + (thread to text))
    }

    /** Changes the open conversation's draft, and keeps it. */
    private fun setOpenDraft(text: String) {
        val current = open ?: return
        open = current.copy(draft = text)
        current.threadId?.let { saveDraft(it, text) }
    }

    /** Runs [block] off the main thread, then reloads. */
    private fun write(block: () -> Unit) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching(block).onFailure { Log.w(TAG, "Write failed", it) } }
            reload()
        }
    }

    /**
     * [text] and [sentFrom]'s pictures weren't sent, recorded or scheduled: they go back in the
     * composer, without any that can't be opened, before anything typed since. If another
     * conversation is open by now, the text becomes a draft.
     */
    private fun restoreUnsent(
        sentFrom: OpenThread,
        text: String,
        error: Throwable,
    ) {
        Log.w(TAG, "Not sent", error)
        val unreadable = (error as? UnreadablePictures)?.uris.orEmpty().map(Uri::toString)

        fun with(typed: String) = listOf(text, typed).filter(String::isNotBlank).joinToString("\n")
        val current = open
        if (current?.addresses == sentFrom.addresses) {
            setOpenDraft(with(current.draft))
            val pictures = (sentFrom.attachments - unreadable.toSet() + current.attachments).distinct().take(MAX_PICTURES)
            open = open?.copy(attachments = pictures)
        } else {
            sentFrom.threadId?.let { saveDraft(it, with(state.drafts[it].orEmpty())) }
        }
        if (unreadable.isEmpty()) {
            toast(R.string.send_failed)
        } else {
            val message = resources.getQuantityString(R.plurals.pictures_unreadable, unreadable.size, unreadable.size)
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private inner class Actions : MessagesActions {
        override fun open(conversation: Conversation) =
            showThread(OpenThread(conversation.threadId, conversation.addresses, draft = state.drafts[conversation.threadId].orEmpty()))

        override fun startNew(addresses: List<String>) = startThread(addresses)

        override fun close() {
            open = null
            Foreground.openThread = null
        }

        override fun compose(draft: String) {
            pendingDraft = draft
            pendingAttachments = emptyList()
            close()
            state = state.copy(composing = true)
        }

        override fun cancelCompose() {
            pendingDraft = ""
            pendingAttachments = emptyList()
            state = state.copy(composing = false)
        }

        override fun setDraft(text: String) = setOpenDraft(text)

        override fun send() {
            val current = open ?: return
            val text = current.draft.trim()
            if ((text.isEmpty() && current.attachments.isEmpty()) || !granted(Manifest.permission.SEND_SMS)) return
            val sim = simFor(current)
            // Show it straight away; the stored copy replaces it on the next reload.
            val shown = Sending.message(text, current.attachments.map { Attachment(it, "image/jpeg") }, System.currentTimeMillis(), sim)
            setOpenDraft("")
            // From here the message itself says which SIM the conversation uses, unless it's kept by
            // [SentLog], which doesn't.
            val picked = current.sim.takeUnless { state.isDefault }
            open = open?.copy(attachments = emptyList(), messages = current.messages + shown, sim = picked)
            lifecycleScope.launch {
                val result =
                    withContext(
                        Dispatchers.IO,
                    ) { runCatching { repository.send(current.addresses, text, current.attachments.map(String::toUri), sim) } }
                val error = result.exceptionOrNull()
                if (error != null) {
                    // Nothing was recorded: back into the composer it goes.
                    open = open?.let { o -> o.copy(messages = o.messages.filterNot { it.key == shown.key }, sim = o.sim ?: current.sim) }
                    restoreUnsent(current, text, error)
                    reload()
                } else if (current.threadId == null) {
                    startThread(current.addresses)
                    open = open?.copy(sim = picked)
                } else {
                    reload()
                }
            }
        }

        override fun pickSim(id: Int) {
            open = open?.copy(sim = id)
        }

        override fun attach() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

        // The camera app takes the picture into a file shared through our FileProvider: no camera permission.
        override fun takePhoto() {
            val dir = File(cacheDir, "mms/camera").apply { mkdirs() }
            val uri =
                FileProvider.getUriForFile(
                    this@MainActivity,
                    "$packageName.mms",
                    File(dir, "photo-${System.currentTimeMillis()}.jpg"),
                )
            cameraFile = uri
            try {
                camera.launch(uri)
            } catch (_: ActivityNotFoundException) {
                cameraFile = null
                toast(R.string.no_camera)
            }
        }

        override fun removeAttachment(uri: String) {
            open = open?.let { it.copy(attachments = it.attachments - uri) }
        }

        override fun formatNumber(dialable: String) = phoneNumbers.format(dialable)

        override fun isValidNumber(dialable: String) = phoneNumbers.isValid(dialable)

        override fun suggestions(query: String) =
            if (granted(Manifest.permission.READ_CONTACTS)) repository.suggestions(query) else emptyList()

        override fun searchMessages(query: String) = repository.searchMessages(query)

        override fun grant() = request.launch(permissions)

        override fun openSettings() = startActivity(Intent(this@MainActivity, SettingsActivity::class.java))

        override fun makeDefault() {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_SMS) &&
                !roles.isRoleHeld(RoleManager.ROLE_SMS)
            ) {
                role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_SMS))
            }
        }

        override fun pin(
            threads: Set<Long>,
            on: Boolean,
        ) = write { local.pin(threads, on) }

        override fun archive(
            threads: Set<Long>,
            on: Boolean,
        ) {
            write { local.archive(threads, on) }
            toast(if (on) R.string.archived_done else R.string.unarchived_done)
        }

        override fun markRead(threads: Set<Long>) =
            write {
                store.markRead(threads)
                threads.forEach(Notifier(this@MainActivity)::cancel)
            }

        override fun markUnread(threads: Set<Long>) = write { store.markUnread(threads) }

        override fun openBlockedNumbers() {
            val telecom = getSystemService(TelecomManager::class.java)
            try {
                startActivity(telecom.createManageBlockedNumbersIntent())
            } catch (_: ActivityNotFoundException) {
                toast(R.string.cant_open)
            }
        }

        override fun deleteThreads(threads: Set<Long>) {
            if (open?.threadId in threads) close()
            write {
                store.deleteThreads(threads)
                local.forget(threads)
                val notifier = Notifier(this@MainActivity)
                threads.forEach {
                    notifier.cancel(it)
                    notifier.clearNotSent(it)
                }
            }
        }

        override fun block(address: String) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { store.block(address) }.getOrDefault(false) }
                toast(if (ok) R.string.blocked else R.string.block_failed)
            }
        }

        override fun deleteMessages(ids: Set<String>) = write { store.deleteMessages(ids) }

        override fun retry(messageId: String) {
            lifecycleScope.launch {
                val error = withContext(Dispatchers.IO) { runCatching { repository.retry(messageId) } }.exceptionOrNull()
                if (error != null) {
                    // The failed copy is still there to try again.
                    Log.w(TAG, "Retry failed", error)
                    toast(if (error is UnreadablePictures) R.string.retry_unreadable else R.string.send_failed)
                }
                reload()
            }
        }

        override fun download(messageId: String) {
            val id = messageId.removePrefix("m").toLongOrNull() ?: return
            toast(R.string.downloading)
            write { Mms(this@MainActivity).retry(id) }
        }

        override fun openAttachment(attachment: Attachment) {
            lifecycleScope.launch {
                // Other apps can't read the message database, so hand them a private copy.
                val uri =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = File(cacheDir, "mms/open").apply { mkdirs() }
                            val file =
                                File(
                                    dir,
                                    attachment.uri.toUri().lastPathSegment + "." +
                                        (attachment.mime.substringAfter('/').substringBefore(';')),
                                )
                            contentResolver.openInputStream(attachment.uri.toUri())?.use { input ->
                                file.outputStream().use { input.copyTo(it) }
                            }
                            FileProvider.getUriForFile(this@MainActivity, "$packageName.mms", file)
                        }.getOrNull()
                    }
                if (uri == null) return@launch toast(R.string.cant_open)
                try {
                    startActivity(
                        Intent(Intent.ACTION_VIEW).setDataAndType(uri, attachment.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    )
                } catch (_: ActivityNotFoundException) {
                    toast(R.string.cant_open)
                }
            }
        }

        override fun share(text: String) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }

        override fun schedule(at: Long) {
            val current = open ?: return
            val text = current.draft.trim()
            if (text.isEmpty() && current.attachments.isEmpty()) return
            setOpenDraft("")
            open = open?.copy(attachments = emptyList())
            lifecycleScope.launch {
                val result =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            scheduled.schedule(
                                current.addresses,
                                text,
                                current.attachments.map(String::toUri),
                                at,
                                simFor(current),
                            )
                        }
                    }
                result.exceptionOrNull()?.let { restoreUnsent(current, text, it) }
                refreshScheduled()
            }
        }

        override fun cancelScheduled(id: Long) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { scheduled.cancel(id) }
                refreshScheduled()
            }
        }

        override fun sendScheduledNow(id: Long) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { scheduled.send(id, byUser = true) }
                refreshScheduled()
                reload()
            }
        }

        override fun scheduleIsExact() = scheduled.exact()

        override fun allowExactSchedule() {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null)))
        }

        override fun openContact(address: String) {
            lifecycleScope.launch {
                // The contact with this number, if there is one; otherwise offer to add the number.
                val contact =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                            val columns = arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY)
                            contentResolver.query(lookup, columns, null, null, null)?.use { c ->
                                if (c.moveToFirst()) ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1)) else null
                            }
                        }.getOrNull()
                    }
                val intent =
                    contact?.let { Intent(Intent.ACTION_VIEW, it) }
                        ?: Intent(Intent.ACTION_INSERT_OR_EDIT)
                            .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                            .putExtra(ContactsContract.Intents.Insert.PHONE, address)
                try {
                    // In the contacts app's own task: without this its screens stack up inside Messages.
                    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    toast(R.string.cant_open)
                }
            }
        }

        override fun notificationSettings(threadId: Long) {
            lifecycleScope.launch {
                // The conversation's own channel, made on first use, so its settings are its own.
                withContext(Dispatchers.IO) {
                    runCatching { Notifier(this@MainActivity).conversationChannel(threadId) }
                        .onFailure { Log.w("Messages", "No conversation channel for $threadId", it) }
                }
                val intent =
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, Notifier.CHANNEL)
                        .putExtra(Settings.EXTRA_CONVERSATION_ID, Notifier.shortcutId(threadId))
                try {
                    startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    toast(R.string.cant_open)
                }
            }
        }
    }

    companion object {
        const val EXTRA_THREAD = "io.github.michaelmassoni.tessera.messages.THREAD"

        /** Who the conversation is with, in case Android no longer lists it. */
        const val EXTRA_ADDRESSES = "io.github.michaelmassoni.tessera.messages.ADDRESSES"
        const val ACTION_NEW_MESSAGE = "io.github.michaelmassoni.tessera.messages.NEW_MESSAGE"
        private const val MAX_PICTURES = 5
        private const val RELOAD_DELAY_MS = 300L

        /** Messages shown first when a conversation opens; the rest load just after. */
        private const val FIRST_PAGE = 100
        private val SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
    }
}
