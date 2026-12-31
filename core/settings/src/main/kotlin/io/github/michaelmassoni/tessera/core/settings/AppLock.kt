package io.github.michaelmassoni.tessera.core.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** How long the app may be away before it locks again. */
enum class LockAfter(
    val millis: Long,
) {
    Immediately(0),
    OneMinute(60_000),
    FiveMinutes(300_000),
}

/** The Security settings of an app that locks (Authenticator, Journal). */
class Security(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Locked with fingerprint, face or the screen lock; never on without a screen lock to unlock with. */
    var lock: Boolean
        get() = prefs.getBoolean(LOCK, false) && canLock()
        set(value) = prefs.edit { putBoolean(LOCK, value) }

    var lockAfter: LockAfter
        get() = LockAfter.entries.firstOrNull { it.name == prefs.getString(LOCK_AFTER, null) } ?: LockAfter.OneMinute
        set(value) = prefs.edit { putString(LOCK_AFTER, value.name) }

    var allowScreenshots: Boolean
        get() = prefs.getBoolean(SCREENSHOTS, false)
        set(value) = prefs.edit { putBoolean(SCREENSHOTS, value) }

    fun canLock(): Boolean = app.getSystemService(KeyguardManager::class.java).isDeviceSecure

    private companion object {
        const val LOCK = "lock"
        const val LOCK_AFTER = "lock_after"
        const val SCREENSHOTS = "allow_screenshots"
    }
}

/**
 * Android's own unlock prompt: fingerprint, face (strong) or the screen lock. The framework
 * prompt (API 30+) needs no library. The app declares `USE_BIOMETRIC`.
 */
object Unlock {
    // Not declared here: every Tessera app would get it. An app that locks declares it itself.
    @SuppressLint("MissingPermission")
    fun prompt(
        activity: Activity,
        onUnlocked: () -> Unit,
        onCancelled: () -> Unit = {},
    ) {
        BiometricPrompt
            .Builder(activity)
            .setTitle(activity.getString(R.string.lock_unlock))
            .setSubtitle(activity.getString(R.string.lock_unlock_subtitle))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
            .authenticate(
                CancellationSignal(),
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlocked()

                    override fun onAuthenticationError(
                        errorCode: Int,
                        errString: CharSequence,
                    ) = onCancelled()
                },
            )
    }

    /** Runs [action] at once when the lock is off, else after the person unlocks. */
    fun thenRun(
        activity: Activity,
        action: () -> Unit,
    ) {
        if (Security(activity).lock) prompt(activity, action) else action()
    }
}

/** When a lock closes again. Pure, so it is unit tested. Times are since the phone started. */
object LockRules {
    /** How long the app's own picker, share sheet or settings may be in front before it locks. */
    const val AWAY_MS = 5 * 60_000L

    /**
     * Whether an app left at [leftAt] (null: it wasn't left, only turned round) locks when it's back
     * at [now]. [away]: it opened something of its own, such as the photo picker.
     */
    fun locks(
        leftAt: Long?,
        now: Long,
        after: LockAfter,
        away: Boolean,
    ): Boolean =
        when {
            leftAt == null -> false

            // The phone restarted in between, so there's no telling how long it was.
            now < leftAt -> true

            else -> now - leftAt >= if (away) maxOf(after.millis, AWAY_MS) else after.millis
        }
}

/**
 * Locks an activity: opening it asks to unlock, and so does coming back to it after a while
 * ([LockRules]). It also keeps screenshots out unless they're allowed. Create it in the activity's
 * `onCreate`, before the content, and wrap the content in [Gate].
 */
class AppLock(
    private val activity: ComponentActivity,
) : DefaultLifecycleObserver {
    val security = Security(activity)
    var locked by mutableStateOf(false)
        private set

    /** Bumped to raise the unlock prompt (on opening locked; not again after a cancel). */
    private var promptRequests by mutableIntStateOf(0)
    private var leftAt: Long? = null
    private var away = false

    init {
        val saved = activity.savedStateRegistry.consumeRestoredStateForKey(STATE)
        if (saved == null) {
            if (security.lock) lock()
        } else {
            // Android may have ended the app long ago, so when it was left counts, not only that it was open.
            locked = saved.getBoolean(LOCKED, true) && security.lock
            leftAt = saved.getLong(LEFT_AT, NONE).takeIf { it != NONE }
            away = saved.getBoolean(AWAY)
        }
        activity.savedStateRegistry.registerSavedStateProvider(STATE) {
            Bundle().apply {
                putBoolean(LOCKED, locked)
                putLong(LEFT_AT, leftAt ?: NONE)
                putBoolean(AWAY, away)
            }
        }
        activity.lifecycle.addObserver(this)
    }

    /** Call before opening a picker, a share sheet or the app's settings, so coming back doesn't lock. */
    fun leaveOpen() {
        away = true
    }

    override fun onStart(owner: LifecycleOwner) {
        if (!locked && security.lock && LockRules.locks(leftAt, SystemClock.elapsedRealtime(), security.lockAfter, away)) lock()
        leftAt = null
        away = false
    }

    override fun onResume(owner: LifecycleOwner) {
        // Screenshots and the recents thumbnail are blank unless allowed (Settings may have changed it).
        if (security.allowScreenshots) {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        // Not while locked: the unlock prompt can be a screen of its own, and coming back from it unlocks.
        if (!activity.isChangingConfigurations && !locked) leftAt = SystemClock.elapsedRealtime()
    }

    private fun lock() {
        locked = true
        promptRequests++
    }

    private fun unlock() {
        if (security.lock) Unlock.prompt(activity, onUnlocked = { locked = false }) else locked = false
    }

    /** [content] when unlocked, else the lock screen. */
    @Composable
    fun Gate(content: @Composable () -> Unit) {
        if (locked) {
            LockScreen(appName = activity.applicationInfo.loadLabel(activity.packageManager).toString(), onUnlock = ::unlock)
            LaunchedEffect(promptRequests) { if (promptRequests > 0) unlock() }
        } else {
            content()
        }
    }

    private companion object {
        const val STATE = "tessera_app_lock"
        const val LOCKED = "locked"
        const val LEFT_AT = "left_at"
        const val AWAY = "away"
        const val NONE = -1L
    }
}

/** Shown while the app is locked; Unlock raises Android's prompt. */
@Composable
fun LockScreen(
    appName: String,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painterResource(DesignR.drawable.ic_lock),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.lock_locked, appName),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onUnlock) { Text(stringResource(R.string.lock_unlock)) }
        }
    }
}

/** The Security category of an app that locks. [screenshotsSummary] says what a blocked screenshot hides. */
@Composable
fun securityCategory(
    activity: Activity,
    screenshotsSummary: String,
): SettingsCategory {
    val context = LocalContext.current
    val security = remember { Security(context) }
    var lock by remember { mutableStateOf(security.lock) }
    var lockAfter by remember { mutableStateOf(security.lockAfter) }
    var screenshots by remember { mutableStateOf(security.allowScreenshots) }
    val canLock = remember { security.canLock() }
    return SettingsCategory(
        key = "security",
        title = stringResource(R.string.lock_settings),
        icon = DesignR.drawable.ic_lock,
        summary =
            stringResource(
                when {
                    !lock -> R.string.lock_settings_off
                    screenshots -> R.string.lock_settings_on_screenshots
                    else -> R.string.lock_settings_on
                },
            ),
    ) {
        SettingsGroup {
            SwitchSetting(
                title = stringResource(R.string.lock_switch),
                summary = stringResource(if (canLock) R.string.lock_switch_summary else R.string.lock_unavailable),
                checked = lock,
                onCheckedChange = { on ->
                    // Turning it on proves the prompt works; turning it off needs the unlock too.
                    if (canLock) {
                        Unlock.prompt(activity, onUnlocked = {
                            lock = on
                            security.lock = on
                        })
                    }
                },
            )
            if (lock) {
                ChoiceSetting(
                    title = stringResource(R.string.lock_after),
                    options = LockAfter.entries,
                    selected = lockAfter,
                    label = {
                        stringResource(
                            when (it) {
                                LockAfter.Immediately -> R.string.lock_immediately
                                LockAfter.OneMinute -> R.string.lock_one_minute
                                LockAfter.FiveMinutes -> R.string.lock_five_minutes
                            },
                        )
                    },
                    onSelect = {
                        lockAfter = it
                        security.lockAfter = it
                    },
                )
            }
            SwitchSetting(
                title = stringResource(R.string.lock_screenshots),
                summary = screenshotsSummary,
                checked = screenshots,
                onCheckedChange = {
                    screenshots = it
                    security.allowScreenshots = it
                },
            )
        }
    }
}
