package io.github.michaelmassoni.tessera.gallery

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.gallery.data.EditorIO
import io.github.michaelmassoni.tessera.gallery.engine.EditState
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import io.github.michaelmassoni.tessera.gallery.ui.Editor
import io.github.michaelmassoni.tessera.gallery.ui.EditorActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Markup for other apps: `ACTION_EDIT` (a screenshot's Edit button, on most phones) and
 * `ACTION_SEND` (Share → Mark up) open the editor on one photo, without the library
 * (docs/gallery.md, Other apps).
 */
class MarkupActivity : ComponentActivity() {
    private val io by lazy { EditorIO(contentResolver) }
    private var item by mutableStateOf<MediaItem?>(null)

    private var pendingWrite: (() -> Unit)? = null
    private var pendingWriteCancelled: (() -> Unit)? = null
    private val writeRequest =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val run = pendingWrite
            val cancel = pendingWriteCancelled
            pendingWrite = null
            pendingWriteCancelled = null
            if (result.resultCode == Activity.RESULT_OK) run?.invoke() else cancel?.invoke()
        }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = photo(intent)
        if (uri == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            item = withContext(Dispatchers.IO) { describe(uri, intent.type) }
        }
        val actions = Actions()
        setTesseraContent {
            val photo = item
            if (photo == null) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
            } else {
                Editor(photo, actions, onClose = ::finish, startInMarkup = true)
            }
        }
    }

    /** The photo to mark up: Edit's data, or Share's stream. */
    private fun photo(intent: Intent): Uri? =
        when (intent.action) {
            Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }

    /**
     * What saving needs to know about [uri]. A MediaStore photo keeps its folder and date; any other
     * is saved as a new photo in Pictures/Screenshots (a PNG) or Pictures, dated now.
     */
    private fun describe(
        uri: Uri,
        type: String?,
    ): MediaItem {
        val mime = contentResolver.getType(uri) ?: type?.takeUnless { it.endsWith("*") } ?: "image/jpeg"
        var name = "Photo"
        var path: String? = null
        var date = System.currentTimeMillis()
        var id = -1L
        val inMediaStore = uri.authority == MediaStore.AUTHORITY
        runCatching {
            val columns =
                if (inMediaStore) {
                    arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.DATE_TAKEN,
                    )
                } else {
                    arrayOf(OpenableColumns.DISPLAY_NAME)
                }
            contentResolver.query(uri, columns, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(c.getColumnIndexOrThrow(columns[if (inMediaStore) 1 else 0]))?.let { name = it }
                    if (inMediaStore) {
                        id = c.getLong(0)
                        path = c.getString(2)
                        if (!c.isNull(3)) date = c.getLong(3)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Couldn't read the photo's details", it) }
        val png = mime.equals("image/png", ignoreCase = true)
        return MediaItem(
            id = id,
            uri = uri.toString(),
            isVideo = false,
            mimeType = mime,
            name = name,
            date = date,
            bucketId = 0,
            bucketName = "",
            relativePath = path ?: if (png) "Pictures/Screenshots/" else "Pictures/",
        )
    }

    private inner class Actions : EditorActions {
        override fun preview(item: MediaItem): Bitmap = io.preview(item.uri.toUri())

        override fun histogram(bitmap: Bitmap) = io.histogram(bitmap)

        override fun saveCopy(
            item: MediaItem,
            state: EditState,
            onDone: (Boolean) -> Unit,
        ) = save(onDone, R.string.edit_saved) { io.saveCopy(item, state) }

        override fun overwrite(
            item: MediaItem,
            state: EditState,
            onDone: (Boolean) -> Unit,
        ) {
            pendingWrite = {
                save(onDone, R.string.edit_saved_over) {
                    io.overwrite(item, state)
                    item.uri.toUri()
                }
            }
            pendingWriteCancelled = { onDone(false) }
            writeRequest.launch(
                IntentSenderRequest.Builder(MediaStore.createWriteRequest(contentResolver, listOf(item.uri.toUri())).intentSender).build(),
            )
        }

        override fun canOverwrite(item: MediaItem) = item.uri.toUri().authority == MediaStore.AUTHORITY

        override fun canEditElsewhere(item: MediaItem) = false

        override fun editElsewhere(item: MediaItem) = Unit

        /** Saves off the main thread; an app that asked for a result gets the saved photo. */
        private fun save(
            onDone: (Boolean) -> Unit,
            message: Int,
            block: () -> Uri,
        ) {
            lifecycleScope.launch {
                val saved =
                    withContext(Dispatchers.IO) {
                        runCatching(block).onFailure { Log.w(TAG, "Saving the markup failed", it) }.getOrNull()
                    }
                Toast.makeText(this@MarkupActivity, if (saved != null) message else R.string.edit_failed, Toast.LENGTH_SHORT).show()
                if (saved != null && callingActivity != null) {
                    setResult(Activity.RESULT_OK, Intent().setData(saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
                onDone(saved != null)
            }
        }
    }

    private companion object {
        const val TAG = "Gallery"
    }
}
