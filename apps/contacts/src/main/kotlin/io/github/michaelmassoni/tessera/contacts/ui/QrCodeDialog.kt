package io.github.michaelmassoni.tessera.contacts.ui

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
import io.github.michaelmassoni.tessera.contacts.R
import io.github.michaelmassoni.tessera.core.barcode.BarcodeImage
import io.github.michaelmassoni.tessera.core.barcode.Barcodes

/**
 * A contact as a QR code for another phone's camera to add (docs/contacts.md, Share as QR code).
 * Dark squares on a light ground whatever the theme (core:barcode).
 */
@Composable
internal fun QrCodeDialog(
    name: String,
    vcard: String,
    onDismiss: () -> Unit,
) {
    val matrix = remember(vcard) { Barcodes.encode(vcard, BarcodeFormat.QR_CODE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (matrix == null) {
                    Text(stringResource(R.string.qr_too_long))
                } else {
                    Text(
                        stringResource(R.string.qr_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                    BarcodeImage(matrix, stringResource(R.string.qr_code_of, name), Modifier.widthIn(max = 320.dp).fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
    )
}
