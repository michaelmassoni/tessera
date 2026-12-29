package io.github.michaelmassoni.tessera.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.NeedsAccessScreen
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.phone.data.ContactNumber
import io.github.michaelmassoni.tessera.phone.data.PhoneRepository
import io.github.michaelmassoni.tessera.phone.data.SpamReports
import io.github.michaelmassoni.tessera.phone.engine.CallerLocation
import io.github.michaelmassoni.tessera.phone.engine.CallerNames
import io.github.michaelmassoni.tessera.phone.engine.RecentSection
import io.github.michaelmassoni.tessera.phone.engine.RecentSections
import io.github.michaelmassoni.tessera.phone.engine.SavedNumber
import io.github.michaelmassoni.tessera.phone.engine.SpamNumbers
import io.github.michaelmassoni.tessera.phone.engine.numberKey
import io.github.michaelmassoni.tessera.phone.ui.PhoneActions
import io.github.michaelmassoni.tessera.phone.ui.PhoneApp
import io.github.michaelmassoni.tessera.phone.ui.PhoneState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class MainActivity : ComponentActivity() {
    private var state by mutableStateOf(PhoneState())
    private var dialNumber by mutableStateOf<String?>(null)

    private val permissions =
        listOfNotNull(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_CONTACTS,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
        )

    private val request = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { load() }

    /** Calls waiting to be deleted while WRITE_CALL_LOG is asked for. */
    private var pendingDelete: List<Long> = emptyList()
    private val requestWriteLog =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) deleteCalls(pendingDelete)
            pendingDelete = emptyList()
        }

    private val requestRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { load() }

    // Favourites: Add picks a contact and opens it in the contacts app, where it can be starred.
    private val pickFavourite =
        registerForActivityResult(ActivityResultContracts.PickContact()) { uri ->
            if (uri != null) Actions().openContacts(Intent(Intent.ACTION_VIEW, uri))
        }

    // When Home was last seen: missed calls before it are no longer New.
    private val recentsPrefs by lazy { getSharedPreferences("recents", MODE_PRIVATE) }
    private val seenUpTo get() = recentsPrefs.getLong(SEEN_UP_TO, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dialNumber = numberFrom(intent)
        val actions = Actions()
        setTesseraContent {
            SetupGate(phoneSetup) {
                val number = dialNumber
                if (state.loaded && !state.hasPermissions) {
                    // Calls, recents and contacts all need these: nothing works without them.
                    NeedsAccessScreen(
                        DesignR.drawable.ic_contacts,
                        stringResource(R.string.setup_access_title),
                        stringResource(R.string.setup_access_text),
                        onAllow = actions::grant,
                    )
                } else {
                    // A dial request opens the keypad with the number filled in.
                    PhoneApp(state, actions, initialTab = if (number != null) 2 else 0, initialNumber = number.orEmpty())
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        numberFrom(intent)?.let { dialNumber = it }
    }

    private fun numberFrom(intent: Intent): String? {
        if (intent.action != Intent.ACTION_DIAL && intent.action != Intent.ACTION_VIEW) return null
        return intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart ?: ""
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasAll() =
        listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS).all(::granted)

    private fun load() {
        val isDefault = getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
        lifecycleScope.launch {
            val repo = PhoneRepository(contentResolver)
            // The call log and the contacts are read at the same time; this runs on every resume.
            val calls =
                async(Dispatchers.IO) {
                    if (granted(
                            Manifest.permission.READ_CALL_LOG,
                        )
                    ) {
                        runCatching { repo.callLog() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }
            val numbers =
                async(Dispatchers.IO) {
                    if (granted(
                            Manifest.permission.READ_CONTACTS,
                        )
                    ) {
                        runCatching { repo.numbers() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }
            val canBlock =
                isDefault && runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(this@MainActivity) }.getOrDefault(false)
            val blocked =
                async(Dispatchers.IO) { if (canBlock) runCatching { repo.blockedNumbers() }.getOrDefault(emptyList()) else emptyList() }
            val contactNumbers = numbers.await()
            // Calls the log kept without a name get their contact's.
            val log =
                withContext(Dispatchers.Default) {
                    val saved =
                        contactNumbers.associate { n ->
                            val (type, label) =
                                n.label.split("|", limit = 2).let {
                                    (it[0].toIntOrNull() ?: 0) to
                                        it.getOrNull(1)?.ifBlank { null }
                                }
                            numberKey(n.number) to SavedNumber(n.name, type, label)
                        }
                    CallerNames.fill(calls.await(), saved)
                }
            val sections = withContext(Dispatchers.Default) { RecentSections.of(log, seenUpTo) }
            // Where unknown callers are from, worked out on the phone (off the main thread: the data loads lazily).
            val locations =
                withContext(Dispatchers.Default) {
                    log
                        .filter { it.name == null && it.number.isNotBlank() }
                        .map { it.number }
                        .distinct()
                        .mapNotNull { n -> callerLocation.describe(n)?.let { n to it } }
                        .toMap()
                }
            state =
                PhoneState(
                    true,
                    sections,
                    contactNumbers,
                    isDefault,
                    hasAll(),
                    log,
                    blocked.await(),
                    canBlock,
                    locations = locations,
                    reported = spamReports.all(),
                    home = home,
                )
        }
    }

    private fun deleteCalls(ids: List<Long>) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { PhoneRepository(contentResolver).deleteCalls(ids) } }
            load()
        }
    }

    private val home by lazy {
        getSystemService(TelephonyManager::class.java)?.networkCountryIso?.uppercase()?.ifBlank { null }
            ?: resources.configuration.locales[0].country
    }
    private val callerLocation by lazy { CallerLocation(home) }
    private val spamReports by lazy { SpamReports(this) }

    private inner class Actions : PhoneActions {
        override fun markRecentsSeen() {
            // A rotation stops the activity too, but nothing has been left.
            if (isChangingConfigurations || state.recents.none { it.first == RecentSection.New }) return
            val latest = state.calls.maxOf { it.date }
            recentsPrefs.edit { putLong(SEEN_UP_TO, latest) }
            state = state.copy(recents = RecentSections.of(state.calls, latest))
            val isDefault = state.isDefault
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    if (granted(Manifest.permission.WRITE_CALL_LOG)) PhoneRepository(contentResolver).markMissedRead()
                    if (isDefault) clearMissedCallNotification()
                } catch (_: SecurityException) {
                    // The role or the permission went away since the last load.
                }
            }
        }

        // The default phone app may clear the system's missed-call notification without MODIFY_PHONE_STATE.
        @SuppressLint("MissingPermission")
        private fun clearMissedCallNotification() = getSystemService(TelecomManager::class.java).cancelMissedCallsNotification()

        override fun addFavourite() {
            try {
                pickFavourite.launch(null)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        }

        override fun reportSpam(
            number: String,
            spam: Boolean,
        ) {
            SpamNumbers.key(number, home)?.let { spamReports.set(it, spam) }
            state = state.copy(reported = spamReports.all())
        }

        override fun delete(ids: List<Long>) {
            if (granted(Manifest.permission.WRITE_CALL_LOG)) {
                deleteCalls(ids)
            } else {
                pendingDelete = ids
                requestWriteLog.launch(Manifest.permission.WRITE_CALL_LOG)
            }
        }

        override fun block(number: String) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { PhoneRepository(contentResolver).block(number) } }
                load()
            }
        }

        override fun unblock(number: String) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { BlockedNumberContract.unblock(this@MainActivity, number) } }
                load()
            }
        }

        override fun call(number: String) {
            val uri = Uri.fromParts("tel", number, null)
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                // Telecom routes the call: to our in-call screen when we're the default phone app, otherwise to the current one.
                runCatching { getSystemService(TelecomManager::class.java).placeCall(uri, Bundle()) }
                    .onFailure { startActivity(Intent(Intent.ACTION_DIAL, uri)) }
            } else {
                startActivity(Intent(Intent.ACTION_DIAL, uri))
            }
        }

        override fun callVoicemail() {
            val uri = Uri.fromParts("voicemail", "", null)
            val placed =
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED &&
                    runCatching { getSystemService(TelecomManager::class.java).placeCall(uri, Bundle()) }.isSuccess
            if (!placed) {
                runCatching { startActivity(Intent(Intent.ACTION_DIAL, uri)) }
                    .onFailure { Toast.makeText(this@MainActivity, R.string.no_voicemail, Toast.LENGTH_SHORT).show() }
            }
        }

        override fun copy(number: String) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(number, number))
            if (Build.VERSION.SDK_INT <
                Build.VERSION_CODES.TIRAMISU
            ) {
                Toast.makeText(this@MainActivity, R.string.copied, Toast.LENGTH_SHORT).show()
            }
        }

        override fun message(number: String) = open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

        override fun createContact(number: String) =
            openContacts(
                Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                    .apply { if (number.isNotBlank()) putExtra(ContactsContract.Intents.Insert.PHONE, number) },
            )

        override fun addToContact(number: String) =
            openContacts(
                Intent(Intent.ACTION_INSERT_OR_EDIT)
                    .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.PHONE, number),
            )

        override fun viewContact(contact: ContactNumber) =
            openContacts(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(contact.contactId, contact.lookupKey)))

        /** In the contacts app's own task: without this its screens stack up inside Phone. */
        fun openContacts(intent: Intent) = open(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        fun open(intent: Intent) {
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        }

        override fun makeDefault() {
            getSystemService(RoleManager::class.java)?.let { requestRole.launch(it.createRequestRoleIntent(RoleManager.ROLE_DIALER)) }
        }

        override fun grant() = request.launch(permissions.toTypedArray())

        override fun openSettings() = startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
    }
}

private const val SEEN_UP_TO = "seen_up_to"
