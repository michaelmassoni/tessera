package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.barcode.Barcode
import io.github.michaelmassoni.tessera.core.barcode.DrawableFormats
import io.github.michaelmassoni.tessera.core.barcode.ScannerScreen
import io.github.michaelmassoni.tessera.core.barcode.ScannerSlot
import io.github.michaelmassoni.tessera.core.barcode.rememberCameraPermission
import io.github.michaelmassoni.tessera.wallet.R

/** What the scanner reads: every type a card can be drawn as, and the two ZXing reads but can't draw. */
val ScanFormats: Set<BarcodeFormat> = DrawableFormats + setOf(BarcodeFormat.RSS_14, BarcodeFormat.RSS_EXPANDED)

/** Scan barcode: the first code read goes to [onCode] (docs/wallet.md, Adding cards). */
@Composable
internal fun ScanRoute(
    scanner: @Composable (ScannerSlot) -> Unit,
    onCode: (Barcode) -> Unit,
    onPicture: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    val permission = rememberCameraPermission()
    ScanScreen(
        granted = permission.granted,
        deniedOnce = permission.deniedOnce,
        onAllow = permission.request,
        onCode = onCode,
        onPicture = onPicture,
        onManual = onManual,
        onBack = onBack,
        viewfinder = scanner,
    )
}

@Composable
internal fun ScanScreen(
    granted: Boolean,
    onAllow: () -> Unit,
    onCode: (Barcode) -> Unit,
    onPicture: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
    viewfinder: @Composable (ScannerSlot) -> Unit,
    modifier: Modifier = Modifier,
    deniedOnce: Boolean = false,
) {
    ScannerScreen(
        title = stringResource(R.string.scan_barcode),
        status = stringResource(R.string.scan_hint),
        granted = granted,
        deniedOnce = deniedOnce,
        cameraNeededText = stringResource(R.string.camera_needed_text),
        onAllow = onAllow,
        onBack = onBack,
        onCode = onCode,
        viewfinder = viewfinder,
        modifier = modifier,
    ) {
        FilledTonalButton(onClick = onPicture, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(addWayIcon(AddWay.Picture)), null)
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(addWayLabel(AddWay.Picture))
        }
        OutlinedButton(onClick = onManual, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(addWayIcon(AddWay.Manual)), null)
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(addWayLabel(AddWay.Manual))
        }
    }
}
