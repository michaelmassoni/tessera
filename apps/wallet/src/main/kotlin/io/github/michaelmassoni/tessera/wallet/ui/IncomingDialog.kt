package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Pictures

/** Passes from a link or file, waiting to be added; [onServer] more it only named. */
data class Incoming(
    val cards: List<Card>,
    val onServer: Int = 0,
    /** Logos that came with the passes, by card id. */
    val pictures: Map<String, Pictures> = emptyMap(),
)

/** "Add 2 passes?" with their names; or, when the link only named passes, why nothing can be added. */
@Composable
internal fun IncomingDialog(
    incoming: Incoming,
    onAdd: (List<Card>) -> Unit,
    onDismiss: () -> Unit,
) {
    val (cards, onServer) = incoming
    if (cards.isEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.on_server_title)) },
            text = { Text(stringResource(R.string.on_server_text)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.add_passes_title, cards.size, cards.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (card in cards) {
                    Column {
                        Text(card.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${formatName(card.format)} · ${card.displayNumber}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (onServer > 0) {
                    Text(
                        pluralStringResource(R.plurals.some_on_server, onServer, onServer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(cards) }) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
