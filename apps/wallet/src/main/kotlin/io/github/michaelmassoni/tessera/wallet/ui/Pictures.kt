package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.barcode.barcodeColors
import io.github.michaelmassoni.tessera.wallet.data.CardImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A saved card picture ([io.github.michaelmassoni.tessera.wallet.engine.Card.logo] and the like), read off the main thread; null while it loads or if it's gone. */
@Composable
internal fun rememberPicture(name: String?): ImageBitmap? {
    val context = LocalContext.current
    // Previews have no files.
    val preview = LocalInspectionMode.current
    val picture by produceState<ImageBitmap?>(null, name) {
        value =
            if (name == null || preview) {
                null
            } else {
                withContext(Dispatchers.IO) { CardImages(context).decode(name)?.asImageBitmap() }
            }
    }
    return picture
}

/**
 * A shop's logo on a light ground, whatever the card's colour: logos are drawn for white paper, and
 * a dark one would vanish on a dark card. Decorative: the card's name says the same.
 */
@Composable
internal fun LogoBadge(
    picture: ImageBitmap,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val ground = barcodeColors().ground
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size / 4))
            .background(ground)
            .padding(size / 10),
        contentAlignment = Alignment.Center,
    ) {
        Image(picture, contentDescription = null, contentScale = ContentScale.Fit)
    }
}
