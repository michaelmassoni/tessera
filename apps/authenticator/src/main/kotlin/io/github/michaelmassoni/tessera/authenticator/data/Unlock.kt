package io.github.michaelmassoni.tessera.authenticator.data

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import io.github.michaelmassoni.tessera.authenticator.R

/**
 * Android's own unlock prompt: fingerprint, face (strong) or the screen lock. The framework
 * prompt (API 30+) needs no library.
 */
object Unlock {
    fun prompt(
        activity: Activity,
        onUnlocked: () -> Unit,
        onCancelled: () -> Unit = {},
    ) {
        BiometricPrompt
            .Builder(activity)
            .setTitle(activity.getString(R.string.unlock))
            .setSubtitle(activity.getString(R.string.unlock_subtitle))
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
