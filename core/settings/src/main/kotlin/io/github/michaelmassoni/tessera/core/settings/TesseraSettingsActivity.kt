package io.github.michaelmassoni.tessera.core.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The settings activity of a Tessera app. An app subclasses it, says what its launcher icon looks
 * like, and lists its own categories of settings, which come before the shared ones (Appearance,
 * Backup, About):
 *
 * ```
 * class SettingsActivity : TesseraSettingsActivity() {
 *     override val launcherIcon = LauncherIcon.of(R.drawable.ic_launcher_foreground, ...)
 *     @Composable override fun categories() = listOf(
 *         SettingsCategory("sync", stringResource(R.string.sync), DesignR.drawable.ic_sync, summary) { ... },
 *     )
 * }
 * ```
 *
 * Start it with [SettingsCategory.intent] to open one category directly; back then leaves.
 *
 * Declare it in the manifest with an `android.intent.action.APPLICATION_PREFERENCES` filter so
 * system Settings > Apps links to it.
 */
abstract class TesseraSettingsActivity : ComponentActivity() {
    protected abstract val launcherIcon: LauncherIcon

    // ---- Backup ----

    private val backups by lazy { BackupFlows(this) }
    private var pendingRestore by mutableStateOf<PendingRestore?>(null)
    private var backupResults by mutableStateOf<List<AppResult>?>(null)

    /** The apps "Back up all Tessera apps" found, and those turned off for this backup. */
    private var backupApps by mutableStateOf<List<BackupCandidate>?>(null)
    private var backupOff by mutableStateOf(emptySet<String>())
    private var working by mutableStateOf(false)
    private val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun busy(block: suspend () -> Unit) {
        working = true
        lifecycleScope.launch {
            try {
                block()
            } finally {
                working = false
            }
        }
    }

    private val createBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument(ZIP)) { uri ->
            uri ?: return@registerForActivityResult
            busy { messages.emit(getString(if (backups.backUp(uri)) R.string.backup_done else R.string.backup_failed)) }
        }

    private val createSuiteBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument(ZIP)) { uri ->
            uri ?: return@registerForActivityResult
            busy {
                val results = backups.backUpAll(uri, backupOff)
                if (results == null) {
                    messages.emit(getString(R.string.backup_failed))
                } else {
                    backupResults = results
                }
            }
        }

    private val openBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) inspect(uri) }

    /** An encrypted backup waiting for its password, and whether the last one was wrong. */
    private var locked by mutableStateOf<Pair<Uri, Boolean>?>(null)

    private fun inspect(
        uri: Uri,
        password: String? = null,
    ) = busy {
        runCatching { backups.inspect(uri, password) }
            .onSuccess {
                locked = null
                pendingRestore = it
            }.onFailure {
                when (it) {
                    is PasswordNeededException -> {
                        locked = uri to false
                    }

                    is WrongPasswordException -> {
                        locked = uri to true
                    }

                    else -> {
                        locked = null
                        messages.emit(backups.message(it))
                    }
                }
            }
    }

    // ---- Automatic backups ----

    private val auto by lazy { AutoBackup.get(this) }
    private var elsewhere by mutableStateOf<AutoBackupElsewhere?>(null)

    private val chooseFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            tree ?: return@registerForActivityResult
            busy {
                if (runCatching { withContext(Dispatchers.IO) { auto.useFolder(tree) } }.isFailure) {
                    messages.emit(getString(R.string.auto_backup_folder_failed))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    // To say when a backup fails. Refusing is fine: the page says it too.
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val autoActions =
        AutoBackupActions(
            chooseFolder = { chooseFolder.launch(null) },
            turnOff = { background { auto.turnOff() } },
            setInterval = { background { auto.setInterval(it) } },
            setPassword = { password ->
                busy {
                    if (runCatching { withContext(Dispatchers.IO) { auto.setPassword(password) } }.isFailure) {
                        messages.emit(getString(R.string.auto_backup_password_failed))
                    }
                }
            },
            backUpNow = {
                busy {
                    if (withContext(Dispatchers.IO) { auto.run() }) messages.emit(getString(R.string.backup_done))
                }
            },
            openOther = { other ->
                AutoBackup.settingsIntent(this, other.packageName)?.let {
                    try {
                        startActivity(it)
                    } catch (_: ActivityNotFoundException) {
                        // Uninstalled since the page looked.
                        elsewhere = null
                    }
                }
            },
        )

    private fun background(block: () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) { block() }
    }

    private fun confirmRestore(pending: PendingRestore) {
        pendingRestore = null
        busy {
            when (pending) {
                is PendingRestore.One -> {
                    runCatching { backups.restore(pending) }
                        .onSuccess { AppBackup.relaunch(applicationContext) }
                        .onFailure { messages.emit(backups.message(it)) }
                }

                is PendingRestore.All -> {
                    runCatching { backups.restoreAll(pending) }
                        .onSuccess { (count, self) ->
                            if (self) {
                                AppBackup.relaunch(applicationContext)
                            } else {
                                messages.emit(resources.getQuantityString(R.plurals.restore_all_done, count, count))
                            }
                        }.onFailure { messages.emit(backups.message(it)) }
                }
            }
        }
    }

    /** The app's own categories, listed before Appearance, Backup and About. */
    @Composable
    protected open fun categories(): List<SettingsCategory> = emptyList()

    /**
     * Import and export in the app's own formats (OPML, JSON…), shown on the Backup page under
     * "Import & export". Null when the app has none.
     */
    protected open val importExport: (@Composable ColumnScope.() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Kept while the file picker is open: an app turned off must not slip back in.
        savedInstanceState?.getStringArray(BACKUP_OFF)?.let { backupOff = it.toSet() }
        val settings = TesseraSettings.get(this)
        val about = AboutInfo(versionName = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty())
        val start = intent.getStringExtra(SettingsCategory.EXTRA)
        setTesseraContent {
            val shared by settings.shared.collectAsStateWithLifecycle()
            val icon by settings.icon.collectAsStateWithLifecycle()
            var category by rememberSaveable { mutableStateOf(start) }
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(Unit) { messages.collect { snackbar.showSnackbar(it) } }
            pendingRestore?.let { pending ->
                RestoreDialog(pending, applicationInfo.loadLabel(packageManager).toString(), { confirmRestore(pending) }, {
                    pendingRestore =
                        null
                })
            }
            locked?.let { (uri, wrong) ->
                if (!working) BackupPasswordDialog(wrong, onOpen = { inspect(uri, it) }, onDismiss = { locked = null })
            }
            val autoState by auto.state.collectAsStateWithLifecycle()
            backupResults?.let { results -> BackupResultDialog(results) { backupResults = null } }
            if (working) WorkingDialog()
            // On every return, too: an app may have been updated or installed meanwhile.
            LifecycleResumeEffect(category) {
                val search =
                    if (category ==
                        SettingsCategory.BACKUP_APPS
                    ) {
                        lifecycleScope.launch { backupApps = backups.candidates() }
                    } else if (category == SettingsCategory.BACKUP || category == SettingsCategory.AUTO_BACKUP) {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { auto.load() }
                            elsewhere = withContext(Dispatchers.IO) { AutoBackupElsewhere.find(this@TesseraSettingsActivity) }
                        }
                    } else {
                        null
                    }
                onPauseOrDispose { search?.cancel() }
            }
            val actions = remember { Actions(settings) }
            SettingsScreen(
                shared = shared,
                icon = icon,
                launcherIcon = launcherIcon,
                about = about,
                actions = actions,
                category = category,
                onOpen = {
                    if (it == SettingsCategory.BACKUP_APPS) {
                        // Every backup starts with all the apps on.
                        backupApps = null
                        backupOff = emptySet()
                    }
                    category = it
                },
                onClose = {
                    when {
                        category == SettingsCategory.BACKUP_APPS -> {
                            category = SettingsCategory.BACKUP
                        }

                        category == SettingsCategory.AUTO_BACKUP && start != SettingsCategory.AUTO_BACKUP -> {
                            category =
                                SettingsCategory.BACKUP
                        }

                        // Opened on one category from elsewhere: back returns there.
                        start != null -> {
                            finish()
                        }

                        else -> {
                            category = null
                        }
                    }
                },
                onBack = ::finish,
                snackbar = snackbar,
                categories = categories(),
                importExport = importExport,
                backupChoice = backupApps?.let { BackupChoice.of(it, backupOff) },
                autoBackup = AutoBackupPage(applicationInfo.loadLabel(packageManager).toString(), autoState, elsewhere),
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray(BACKUP_OFF, backupOff.toTypedArray())
    }

    private inner class Actions(
        private val settings: TesseraSettings,
    ) : SettingsActions {
        override fun setTheme(theme: ThemeSettings) = settings.setTheme(theme)

        override fun setSyncAll(enabled: Boolean) = settings.setSyncAll(enabled)

        override fun setIconStyle(style: IconStyle) {
            // The launcher alias switches when the app goes to the background; see setTesseraContent.
            settings.setIcon(settings.icon.value.copy(style = style))
        }

        override fun backUp() = createBackup.launch(backups.fileName(all = false))

        override fun restore() = openBackup.launch(arrayOf(ZIP, "application/octet-stream"))

        override fun setBackedUp(
            packageName: String,
            on: Boolean,
        ) {
            backupOff = if (on) backupOff - packageName else backupOff + packageName
        }

        override fun backUpAll() = createSuiteBackup.launch(backups.fileName(all = true))

        override fun restoreAll() = openBackup.launch(arrayOf(ZIP, "application/octet-stream"))

        override val autoBackup = autoActions

        override fun openSource() {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, SOURCE_URL.toUri()))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@TesseraSettingsActivity, R.string.settings_no_browser, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private companion object {
        const val SOURCE_URL = "https://github.com/michaelmassoni/tessera"
        const val ZIP = "application/zip"
        const val BACKUP_OFF = "backup_off"
    }
}
