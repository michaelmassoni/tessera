package io.github.michaelmassoni.tessera.wallet.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.data.CardImages
import io.github.michaelmassoni.tessera.wallet.data.LogoSearch
import io.github.michaelmassoni.tessera.wallet.data.PictureKind
import io.github.michaelmassoni.tessera.wallet.engine.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Which picture a menu is changing. */
private enum class Slot { Logo, Front, Back }

/** One action in a picture's sheet. */
private class Choice(
    val label: Int,
    val icon: Int,
    val run: () -> Unit,
)

/**
 * The editor's pictures (docs/wallet.md, Pictures): the shop's logo (found online by name, or a
 * picture) and photos of the card's front and back (the camera, or a picture). Each is a row that
 * opens its choices; the files are saved as soon as they're chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PictureFields(
    cardName: String,
    logo: String?,
    onLogo: (String?) -> Unit,
    front: String?,
    onFront: (String?) -> Unit,
    back: String?,
    onBack: (String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by rememberSaveable { mutableStateOf<Slot?>(null) }
    var finding by rememberSaveable { mutableStateOf(false) }
    // The slot the picker or camera is filling, kept across the trip to the other app.
    var target by rememberSaveable { mutableStateOf<Slot?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun set(
        slot: Slot,
        name: String?,
    ) = when (slot) {
        Slot.Logo -> onLogo(name)
        Slot.Front -> onFront(name)
        Slot.Back -> onBack(name)
    }

    fun keep(uri: Uri) {
        val slot = target ?: return
        scope.launch {
            val kind = if (slot == Slot.Logo) PictureKind.Logo else PictureKind.Photo
            val name = withContext(Dispatchers.IO) { CardImages(context).save(uri, kind) }
            if (name == null) failed = true else set(slot, name)
        }
    }

    // Where the camera app writes the photo; made when needed (the same file each time).
    fun photoUri(): Uri {
        val file = File(context.cacheDir, "photos/capture.jpg").also { it.parentFile?.mkdirs() }
        return FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::keep) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) keep(photoUri()) }
    // The camera app may only be started once Wallet holds the camera permission it declares.
    val askCamera =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) take.launch(photoUri()) }

    fun takePhoto() {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            take.launch(photoUri())
        } else {
            askCamera.launch(Manifest.permission.CAMERA)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PictureRow(stringResource(R.string.logo), logo, logo = true) { menu = Slot.Logo }
        PictureRow(stringResource(R.string.card_front), front, logo = false) { menu = Slot.Front }
        PictureRow(stringResource(R.string.card_back), back, logo = false) { menu = Slot.Back }
    }

    menu?.let { slot ->
        val current =
            when (slot) {
                Slot.Logo -> logo
                Slot.Front -> front
                Slot.Back -> back
            }
        val choices =
            buildList {
                if (slot == Slot.Logo) add(Choice(R.string.find_logo, DesignR.drawable.ic_search) { finding = true })
                if (slot != Slot.Logo) {
                    add(
                        Choice(R.string.take_photo, DesignR.drawable.ic_photo_camera) {
                            target = slot
                            takePhoto()
                        },
                    )
                }
                add(
                    Choice(R.string.choose_picture, DesignR.drawable.ic_image) {
                        target = slot
                        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                )
                if (current != null) add(Choice(R.string.remove_picture, DesignR.drawable.ic_delete) { set(slot, null) })
            }
        // A sheet of actions with their icons, as elsewhere in the suite (Authenticator's account sheet).
        ModalBottomSheet(onDismissRequest = { menu = null }) {
            Text(
                stringResource(
                    when (slot) {
                        Slot.Logo -> R.string.logo
                        Slot.Front -> R.string.card_front
                        Slot.Back -> R.string.card_back
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            for (choice in choices) {
                ListItem(
                    onClick = {
                        menu = null
                        choice.run()
                    },
                    leadingContent = { Icon(painterResource(choice.icon), null) },
                    // On the sheet's own colour, not a list item's surface.
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                ) { Text(stringResource(choice.label)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (finding) {
        FindLogoDialog(
            initialQuery = cardName,
            onPicked = {
                onLogo(it)
                finding = false
            },
            onDismiss = { finding = false },
        )
    }

    if (failed) {
        AlertDialog(
            onDismissRequest = { failed = false },
            text = { Text(stringResource(R.string.picture_unreadable)) },
            confirmButton = { TextButton(onClick = { failed = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** A setting-like row: the picture's name, "None" or a small preview, opening its choices. */
@Composable
private fun PictureRow(
    title: String,
    name: String?,
    logo: Boolean,
    onClick: () -> Unit,
) {
    val picture = rememberPicture(name)
    ListItem(
        onClick = onClick,
        supportingContent = { Text(stringResource(if (name == null) R.string.picture_none else R.string.picture_set)) },
        trailingContent = {
            when {
                picture == null -> {}

                logo -> {
                    LogoBadge(picture)
                }

                else -> {
                    Image(
                        picture,
                        null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(width = 64.dp, height = 40.dp).clip(MaterialTheme.shapes.small),
                    )
                }
            }
        },
        modifier = Modifier.clip(MaterialTheme.shapes.large).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large),
    ) { Text(title) }
}

/** Results of a logo search. */
private sealed interface Found {
    data object Searching : Found

    data class Brands(
        val brands: List<Pair<Brand, ImageBitmap?>>,
    ) : Found

    data object Offline : Found
}

/**
 * Find logo: searches Wikidata for [initialQuery] (editable) and lists the brands that have a logo,
 * each with a preview; choosing one saves its logo. The name goes to Wikimedia, nothing else.
 */
@Composable
private fun FindLogoDialog(
    initialQuery: String,
    onPicked: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val language = LocalConfiguration.current.locales[0].language
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var searched by rememberSaveable { mutableStateOf(initialQuery) }
    var found by remember { mutableStateOf<Found>(Found.Searching) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(searched) {
        if (searched.isBlank()) {
            found = Found.Brands(emptyList())
            return@LaunchedEffect
        }
        found = Found.Searching
        found =
            withContext(Dispatchers.IO) {
                runCatching {
                    val brands = LogoSearch.search(searched.trim(), language)
                    Found.Brands(
                        brands.map { b ->
                            b to
                                runCatching {
                                    val png = LogoSearch.logo(b, PREVIEW_PX)
                                    android.graphics.BitmapFactory
                                        .decodeByteArray(png, 0, png.size)
                                        ?.asImageBitmap()
                                }.getOrNull()
                        },
                    )
                }.getOrElse { Found.Offline }
            }
    }

    fun pick(brand: Brand) {
        if (saving) return
        saving = true
        scope.launch {
            val name =
                withContext(Dispatchers.IO) {
                    runCatching { CardImages(context).save(LogoSearch.logo(brand, LOGO_PX), PictureKind.Logo) }.getOrNull()
                }
            saving = false
            if (name == null) found = Found.Offline else onPicked(name)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.find_logo)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TesseraTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.find_logo_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searched = query }),
                    trailingIcon = {
                        androidx.compose.material3.IconButton(onClick = { searched = query }) {
                            Icon(painterResource(DesignR.drawable.ic_search), stringResource(R.string.search_logo))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp), contentAlignment = Alignment.Center) {
                    when (val f = found) {
                        Found.Searching -> {
                            CircularProgressIndicator()
                        }

                        Found.Offline -> {
                            Text(stringResource(R.string.find_logo_offline), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        is Found.Brands -> {
                            if (f.brands.isEmpty()) {
                                Text(stringResource(R.string.find_logo_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn {
                                    items(f.brands, key = { it.first.id }) { (brand, preview) ->
                                        ListItem(
                                            onClick = { pick(brand) },
                                            leadingContent = {
                                                if (preview != null) LogoBadge(preview) else Box(Modifier.size(40.dp))
                                            },
                                            supportingContent =
                                                if (brand.description.isNotBlank()) {
                                                    { Text(brand.description, maxLines = 2) }
                                                } else {
                                                    null
                                                },
                                            colors =
                                                ListItemDefaults.colors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ),
                                        ) { Text(brand.label.ifBlank { brand.id }) }
                                    }
                                }
                            }
                        }
                    }
                    if (saving) CircularProgressIndicator()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.find_logo_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val PREVIEW_PX = 120
private const val LOGO_PX = 256
