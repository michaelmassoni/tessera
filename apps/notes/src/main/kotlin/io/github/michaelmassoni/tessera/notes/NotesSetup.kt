package io.github.michaelmassoni.tessera.notes

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.core.dav.DavSetupPage
import io.github.michaelmassoni.tessera.core.dav.DavSetupTexts
import io.github.michaelmassoni.tessera.core.settings.SetupCustom
import io.github.michaelmassoni.tessera.core.settings.SetupSpec
import io.github.michaelmassoni.tessera.notes.sync.NotesSync
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Notes's first-run setup (see core:settings Setup). */
internal val notesSetup = SetupSpec(custom = listOf(SetupCustom { next -> SyncPage(next) }), offerRestore = true)

/** "Sync with a server?": keep notes on the phone, or sign in to a file server. */
@Composable
private fun SyncPage(next: () -> Unit) {
    val context = LocalContext.current
    DavSetupPage(
        icon = DesignR.drawable.ic_sync,
        texts =
            DavSetupTexts(
                intro = stringResource(R.string.setup_sync_text),
                keepLocal = stringResource(R.string.sync_local),
                servers = stringResource(R.string.sync_server_text),
                notFound = stringResource(R.string.problem_no_files),
            ),
        signIn = { NotesSync.signIn(context, it.address, it.username, it.password).map { emptyList() } },
        onUse = { NotesSync.start(context) },
        next = next,
        pick = false,
    )
}
