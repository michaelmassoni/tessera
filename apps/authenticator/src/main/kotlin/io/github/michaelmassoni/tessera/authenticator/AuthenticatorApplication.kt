package io.github.michaelmassoni.tessera.authenticator

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.authenticator.data.Vault
import io.github.michaelmassoni.tessera.core.settings.PortableBackup
import java.io.File

/** Holds the one [Vault], and gives Tessera backups a portable copy of it. */
class AuthenticatorApplication :
    Application(),
    PortableBackup {
    val vault by lazy { Vault(this) }

    override fun exportPortable(dir: File) = vault.exportTo(dir)

    override fun importPortable(dir: File) = vault.importFrom(dir)
}

val Context.vault: Vault get() = (applicationContext as AuthenticatorApplication).vault
