package io.github.michaelmassoni.tessera.wallet.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.michaelmassoni.tessera.core.barcode.BarcodeImage
import io.github.michaelmassoni.tessera.core.barcode.Barcodes
import io.github.michaelmassoni.tessera.core.barcode.barcodeColors
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A card as it's shown at the till (docs/wallet.md, Card): the barcode on its light ground, the
 * number under it, then expiry, note and details. [brighten] turns the screen to full brightness
 * and keeps it on while this is shown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardScreen(
    card: Card,
    brighten: Boolean,
    onBack: (() -> Unit)?,
    onEdit: () -> Unit,
    onStar: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    if (brighten) Brighten()
    val colors = cardColors(card)
    StatusBarIcons(light = colors.container.luminance() > 0.5f)

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        rememberPicture(card.logo)?.let { LogoBadge(it, Modifier.padding(end = 12.dp), size = 36.dp) }
                        Text(card.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.container,
                        titleContentColor = colors.content,
                        navigationIconContentColor = colors.content,
                        actionIconContentColor = colors.content,
                    ),
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    IconToggleButton(
                        checked = card.starred,
                        onCheckedChange = onStar,
                        colors =
                            IconButtonDefaults.iconToggleButtonColors(
                                contentColor = colors.content,
                                checkedContentColor = colors.content,
                            ),
                    ) {
                        Icon(
                            painterResource(if (card.starred) DesignR.drawable.ic_star_filled else DesignR.drawable.ic_star),
                            stringResource(if (card.starred) R.string.unstar else R.string.star),
                        )
                    }
                    IconButton(onClick = onEdit) {
                        Icon(painterResource(DesignR.drawable.ic_edit), stringResource(R.string.edit))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete)) },
                                leadingIcon = { Icon(painterResource(DesignR.drawable.ic_delete), null) },
                                onClick = {
                                    menu = false
                                    deleting = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CardCode(card, onCopy)
            }
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 16.dp)) {
                card.expiry?.let { day ->
                    ListItem(
                        overlineContent = { Text(stringResource(R.string.expiry)) },
                    ) { Text(formatDate(day)) }
                }
                if (card.note.isNotBlank()) {
                    ListItem(
                        overlineContent = { Text(stringResource(R.string.note)) },
                    ) { Text(card.note) }
                }
                for (detail in card.details) {
                    val label = detailLabel(detail)
                    ListItem(
                        overlineContent = if (label.isNotBlank()) ({ Text(label) }) else null,
                    ) { Text(detail.value) }
                }
                CardPhoto(card.front, stringResource(R.string.photo_front, card.name))
                CardPhoto(card.back, stringResource(R.string.photo_back, card.name))
            }
        }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_title, card.name)) },
            text = { Text(stringResource(R.string.delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    onDelete()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The barcode (or, for No barcode, the number large on the light ground) and the number to copy. */
@Composable
internal fun CardCode(
    card: Card,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(card.number, card.format) { card.format?.let { Barcodes.encode(card.number, it) } }
    val spoken =
        card.displayNumber
            .toCharArray()
            .filterNot { it.isWhitespace() }
            .joinToString(" ")
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (matrix != null) {
            BarcodeImage(
                matrix,
                stringResource(R.string.barcode_of, card.name, formatName(card.format)),
                Modifier.fillMaxWidth(),
            )
        }
        val copyLabel = stringResource(R.string.copy_number)
        val number = @Composable { style: androidx.compose.ui.text.TextStyle ->
            Text(
                card.displayNumber,
                style = style.copy(fontFamily = FontFamily.Monospace),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (matrix == null) {
            // No barcode: the number is what's shown, as large as it'll go, on the same light ground.
            val ground = barcodeColors()
            Surface(
                onClick = { onCopy(card.displayNumber) },
                shape = MaterialTheme.shapes.large,
                color = ground.ground,
                contentColor = ground.ink,
                modifier =
                    Modifier.fillMaxWidth().semantics {
                        contentDescription = spoken
                        onClick(copyLabel) {
                            onCopy(card.displayNumber)
                            true
                        }
                    },
            ) {
                Box(Modifier.padding(24.dp)) { number(MaterialTheme.typography.displaySmall) }
            }
        } else {
            Surface(
                onClick = { onCopy(card.displayNumber) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier =
                    Modifier.fillMaxWidth().semantics {
                        contentDescription = spoken
                        onClick(copyLabel) {
                            onCopy(card.displayNumber)
                            true
                        }
                    },
            ) {
                Box(Modifier.padding(8.dp)) { number(MaterialTheme.typography.headlineSmall) }
            }
        }
    }
}

/** Status bar icons dark on a [light] top bar, light on a dark one (the card's colour), until this leaves. */
@Composable
private fun StatusBarIcons(light: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, light) {
        val controller = WindowCompat.getInsetsController(window, view)
        val before = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = light
        onDispose { controller.isAppearanceLightStatusBars = before }
    }
}

/** Full brightness and the screen kept on, until this leaves the composition. */
@Composable
private fun Brighten() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = before }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** A photo of the card's front or back, as wide as the column, in its own shape. */
@Composable
private fun CardPhoto(
    name: String?,
    description: String,
) {
    val picture = rememberPicture(name) ?: return
    Image(
        picture,
        contentDescription = description,
        contentScale = ContentScale.FillWidth,
        modifier =
            Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .aspectRatio(picture.width.toFloat() / picture.height)
                .clip(MaterialTheme.shapes.large),
    )
}
