package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.core.barcode.BarcodeImage
import io.github.michaelmassoni.tessera.core.barcode.Barcodes

/** An account as a QR code, to scan into another authenticator. */
@Composable
internal fun QrCodeDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit,
) {
    val matrix = remember(text) { Barcodes.encode(text, BarcodeFormat.QR_CODE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.qr_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                if (matrix != null) {
                    BarcodeImage(matrix, stringResource(R.string.qr_of, title), Modifier.widthIn(max = 320.dp).fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
