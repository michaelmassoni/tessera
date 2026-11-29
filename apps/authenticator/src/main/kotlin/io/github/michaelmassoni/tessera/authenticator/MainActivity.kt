package io.github.michaelmassoni.tessera.authenticator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.authenticator.data.Security
import io.github.michaelmassoni.tessera.authenticator.data.Unlock
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.Accounts
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.authenticator.engine.Scans
import io.github.michaelmassoni.tessera.authenticator.ui.AuthActions
import io.github.michaelmassoni.tessera.authenticator.ui.AuthenticatorApp
import io.github.michaelmassoni.tessera.authenticator.ui.LockScreen
import io.github.michaelmassoni.tessera.core.barcode.BarcodeReader
import io.github.michaelmassoni.tessera.core.barcode.CameraScanner
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.SetupSpec
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val security by lazy { Security(this) }
    private val snackbar = SnackbarHostState()
    private var locked by mutableStateOf(false)

    /** Bumped to raise the unlock prompt (on opening locked; not again after a cancel). */
    private var promptRequests by mutableIntStateOf(0)
    private var microsoft by mutableStateOf(false)

    /** Bumped to open the Scan screen (the launcher shortcut). */
    private var scanRequests by mutableIntStateOf(0)
    private var leftAt = 0L

    /** Set while the app's own picker or settings are in front, so coming back doesn't lock. */
    private var away = false

    private val pickScreenshot =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::readImage) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            locked = security.lock
            if (locked) promptRequests++
        } else {
            locked = savedInstanceState.getBoolean(STATE_LOCKED, security.lock)
        }
        lifecycleScope.launch(Dispatchers.IO) { vault.load() }
        if (savedInstanceState == null) handle(intent)
        val actions = Actions()
        setTesseraContent {
            SetupGate(SetupSpec(offerRestore = true)) {
                if (locked) {
                    LockScreen(onUnlock = ::unlock)
                    LaunchedEffect(promptRequests) { if (promptRequests > 0) unlock() }
                } else {
                    val state by vault.state.collectAsStateWithLifecycle()
                    AuthenticatorApp(
                        state = state,
                        actions = actions,
                        snackbar = snackbar,
                        scanner = { CameraScanner(it, QR_ONLY) },
                        microsoft = microsoft,
                        onMicrosoftSeen = { microsoft = false },
                        scanRequests = scanRequests,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LOCKED, locked)
    }

    override fun onResume() {
        super.onResume()
        // Screenshots and the recents thumbnail hide the codes unless allowed (Settings may have changed it).
        if (security.allowScreenshots) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onStart() {
        super.onStart()
        val wasAway = away
        away = false
        if (leftAt > 0 && !wasAway && !locked && security.lock &&
            SystemClock.elapsedRealtime() - leftAt >= security.lockAfter.millis
        ) {
            locked = true
            promptRequests++
        }
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun unlock() {
        if (!security.lock) {
            locked = false
            return
        }
        Unlock.prompt(this, onUnlocked = { locked = false })
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                intent.dataString?.let { text -> lifecycleScope.launch { addScanned(listOf(text)) } }
            }

            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(::readImage)
            }

            ACTION_SCAN -> {
                scanRequests++
            }
        }
    }

    private fun readImage(uri: Uri) {
        lifecycleScope.launch {
            val texts = withContext(Dispatchers.Default) { BarcodeReader.fromImage(this@MainActivity, uri, QR_ONLY).map { it.text } }
            if (texts.isEmpty()) snackbar.showSnackbar(getString(R.string.no_qr_found)) else addScanned(texts)
        }
    }

    /** What a picture or link held: added, and explained when it can't be. */
    private suspend fun addScanned(texts: List<String>) {
        val resolved = Scans.resolve(texts.map { OtpUri.parseScan(it) })
        if (resolved.microsoft) microsoft = true
        if (resolved.accounts.isNotEmpty()) {
            add(resolved.accounts)
        } else if (!resolved.microsoft) {
            snackbar.showSnackbar(getString(if (resolved.unusable > 0) R.string.unusable else R.string.not_otp))
        }
        if (resolved.missingParts > 0) {
            snackbar.showSnackbar(resources.getQuantityString(R.plurals.transfer_missing, resolved.missingParts, resolved.missingParts))
        }
    }

    private suspend fun add(accounts: List<Account>) {
        var skipped = 0
        val ok =
            withContext(Dispatchers.IO) {
                vault.update { list ->
                    val (merged, dupes) = Accounts.merge(list, accounts)
                    skipped = dupes
                    merged
                }
            }
        val added = accounts.size - skipped
        val message =
            when {
                !ok -> getString(R.string.save_failed)
                added == 0 -> getString(R.string.already_added)
                added == 1 && skipped == 0 -> getString(R.string.added_account, accounts.single().title)
                skipped > 0 -> resources.getQuantityString(R.plurals.added_some_skipped, skipped, added, skipped)
                else -> resources.getQuantityString(R.plurals.added, added, added)
            }
        snackbar.showSnackbar(message)
    }

    private fun change(transform: (List<Account>) -> List<Account>) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { vault.update(transform) }
            if (!ok) snackbar.showSnackbar(getString(R.string.save_failed))
        }
    }

    private inner class Actions : AuthActions {
        override fun copy(code: String) {
            val clip = ClipData.newPlainText(getString(R.string.app_name), code)
            // Android 13+ keeps a sensitive clip out of its preview, and shows its own "Copied". The extra's
            // name (ClipDescription.EXTRA_IS_SENSITIVE, API 33) is spelt out: older versions ignore it.
            clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                lifecycleScope.launch { snackbar.showSnackbar(getString(R.string.copied)) }
            }
        }

        override fun nextCode(account: Account) =
            change { list ->
                list.map {
                    if (it.id ==
                        account.id
                    ) {
                        it.copy(counter = it.counter + 1)
                    } else {
                        it
                    }
                }
            }

        override fun add(accounts: List<Account>) {
            lifecycleScope.launch { this@MainActivity.add(accounts) }
        }

        override fun save(account: Account) = change { list -> list.map { if (it.id == account.id) account else it } }

        override fun delete(account: Account) = change { list -> list.filterNot { it.id == account.id } }

        override fun chooseScreenshot() {
            away = true
            pickScreenshot.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        override fun openSettings() {
            away = true
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        }
    }

    companion object {
        /** From the launcher shortcut: open the scanner. */
        const val ACTION_SCAN = "io.github.michaelmassoni.tessera.authenticator.SCAN"
        private val QR_ONLY = setOf(BarcodeFormat.QR_CODE)
        private const val STATE_LOCKED = "locked"
        private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
