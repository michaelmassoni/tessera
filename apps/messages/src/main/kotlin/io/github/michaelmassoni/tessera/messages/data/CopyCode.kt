package io.github.michaelmassoni.tessera.messages.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import io.github.michaelmassoni.tessera.messages.R

/**
 * Copies a one-time [code], marked sensitive so Android keeps it out of the clipboard preview.
 * Android 13 and later confirm the copy themselves; before that, a toast does.
 */
fun copyCode(
    context: Context,
    code: String,
) {
    val clip = ClipData.newPlainText(context.getString(R.string.code), code)
    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, context.getString(R.string.code_copied), Toast.LENGTH_SHORT).show()
    }
}

// ClipDescription.EXTRA_IS_SENSITIVE, which is API 33 (older versions ignore it).
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
