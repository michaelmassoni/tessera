package io.github.michaelmassoni.tessera.wallet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.barcode.Barcode
import io.github.michaelmassoni.tessera.core.barcode.BarcodeReader
import io.github.michaelmassoni.tessera.core.barcode.CameraScanner
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.SetupSpec
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.wallet.data.CardImages
import io.github.michaelmassoni.tessera.wallet.data.Display
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Cards
import io.github.michaelmassoni.tessera.wallet.engine.GoogleWallet
import io.github.michaelmassoni.tessera.wallet.engine.Linked
import io.github.michaelmassoni.tessera.wallet.engine.Pictures
import io.github.michaelmassoni.tessera.wallet.engine.PkPass
import io.github.michaelmassoni.tessera.wallet.ui.Incoming
import io.github.michaelmassoni.tessera.wallet.ui.ScanFormats
import io.github.michaelmassoni.tessera.wallet.ui.WalletActions
import io.github.michaelmassoni.tessera.wallet.ui.WalletApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val snackbar = SnackbarHostState()
    private val display by lazy { Display(this) }
    private val images by lazy { CardImages(this) }
    private var picked by mutableStateOf<Barcode?>(null)
    private var incoming by mutableStateOf<Incoming?>(null)
    private var brighten by mutableStateOf(true)

    /** Bumped to open the Scan screen (the launcher shortcut). */
    private var scanRequests by mutableIntStateOf(0)

    private val pickPicture =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::readPicture) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) {
            cards.load()
            // Cards that couldn't be read may still name pictures.
            if (cards.complete) images.cleanUp(cards.all())
        }
        if (savedInstanceState == null) handle(intent)
        val actions = Actions()
        setTesseraContent {
            SetupGate(SetupSpec(offerRestore = true)) {
                val list by cards.cards.collectAsStateWithLifecycle()
                WalletApp(
                    cards = list,
                    actions = actions,
                    snackbar = snackbar,
                    scanner = { CameraScanner(it, ScanFormats) },
                    brighten = brighten,
                    picked = picked,
                    onPickedSeen = { picked = null },
                    incoming = incoming,
                    onIncomingSeen = { incoming = null },
                    scanRequests = scanRequests,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Settings may have changed it.
        brighten = display.brighten
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        // Reopened from recents: the link or pass that first opened the app was handled then.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme == "content") readPass(data) else readLink(data.toString())
            }

            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val type = intent.type.orEmpty()
                when {
                    stream != null && type.startsWith("image/") -> readPicture(stream)
                    stream != null -> readPass(stream)
                    else -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::readSharedText)
                }
            }

            ACTION_SCAN -> {
                scanRequests++
            }
        }
    }

    /** Text shared from a browser or an email: the first save link in it. */
    private fun readSharedText(text: String) {
        val link = Regex("https://pay\\.google\\.com/gp/v/save/\\S+").find(text)?.value
        if (link == null) say(R.string.no_link) else readLink(link)
    }

    private fun readLink(url: String) {
        when (val result = GoogleWallet.read(url)) {
            is Linked.Passes -> incoming = Incoming(result.cards, result.onServer)
            Linked.NotALink -> say(R.string.no_link)
            Linked.Unreadable -> say(R.string.link_unreadable)
        }
    }

    private fun readPass(uri: Uri) {
        lifecycleScope.launch {
            val passes =
                withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver
                            .openInputStream(
                                uri,
                            )?.use { it.readBytes() }
                    }.getOrNull()?.let { PkPass.readWithPictures(it) }
                }
            if (passes == null || passes.cards.isEmpty()) {
                say(R.string.pass_unreadable)
            } else {
                incoming = Incoming(passes.cards, pictures = passes.pictures)
            }
        }
    }

    private fun readPicture(uri: Uri) {
        lifecycleScope.launch {
            val codes = withContext(Dispatchers.Default) { BarcodeReader.fromImage(this@MainActivity, uri, ScanFormats) }
            val first = codes.firstOrNull()
            if (first == null) say(R.string.no_barcode_found) else picked = first
        }
    }

    private fun say(message: Int) {
        lifecycleScope.launch { snackbar.showSnackbar(getString(message)) }
    }

    private fun change(transform: (List<Card>) -> List<Card>) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { cards.update(transform) }
            if (!ok) snackbar.showSnackbar(getString(R.string.save_failed))
        }
    }

    private inner class Actions : WalletActions {
        override fun save(card: Card) =
            change { list -> if (list.any { it.id == card.id }) list.map { if (it.id == card.id) card else it } else list + card }

        override fun delete(card: Card) {
            change { list -> list.filterNot { it.id == card.id } }
            lifecycleScope.launch(Dispatchers.IO) { listOfNotNull(card.logo, card.front, card.back).forEach { images.file(it).delete() } }
        }

        override fun opened(card: Card) {
            val now = System.currentTimeMillis()
            change { list -> list.map { if (it.id == card.id) it.copy(lastUsed = now) else it } }
        }

        override fun add(
            cards: List<Card>,
            pictures: Map<String, Pictures>,
        ) {
            lifecycleScope.launch {
                var added = emptyList<Card>()
                val ok =
                    withContext(Dispatchers.IO) {
                        this@MainActivity.cards.update { list ->
                            // Pictures saved only for the cards not already here.
                            val fresh = cards.filterNot { c -> list.any { it.sameAs(c) } }
                            val (merged, _) = Cards.merge(list, images.attach(fresh, pictures))
                            // New cards go on the end.
                            added = merged.drop(list.size)
                            merged
                        }
                    }
                snackbar.showSnackbar(
                    when {
                        !ok -> getString(R.string.save_failed)
                        added.isEmpty() -> getString(R.string.already_added)
                        added.size == 1 -> getString(R.string.added_card, added.single().name)
                        else -> resources.getQuantityString(R.plurals.added_cards, added.size, added.size)
                    },
                )
            }
        }

        override fun pasteLink() {
            // Read only when asked: a Google Wallet link copied from an email or a page that opens Google Wallet.
            val text =
                getSystemService(ClipboardManager::class.java)
                    .primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(this@MainActivity)
                    ?.toString()
            if (text.isNullOrBlank()) say(R.string.no_link_copied) else readSharedText(text)
        }

        override fun choosePicture() {
            pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        override fun openSettings() {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        }

        override fun copy(text: String) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.card_number), text))
            // Android 13+ shows its own "Copied".
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say(R.string.copied)
        }
    }

    companion object {
        /** From the launcher shortcut: open the scanner. */
        const val ACTION_SCAN = "io.github.michaelmassoni.tessera.wallet.SCAN"
    }
}
