package io.github.michaelmassoni.tessera.authenticator.data

import android.content.Context
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.core.settings.NewerDataException
import io.github.michaelmassoni.tessera.core.settings.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** What the vault holds, once read. */
sealed interface VaultState {
    data object Loading : VaultState

    data class Ready(
        val accounts: List<Account>,
    ) : VaultState

    /** The file is there but won't open (its Keystore key is gone, or a newer version wrote it): it's kept, and nothing is written over it. */
    data object Unreadable : VaultState
}

/**
 * The accounts: one JSON file sealed with a Keystore key ([SecretBox]), in `no_backup/` because a
 * copy couldn't be opened anywhere else. Backups carry a portable copy instead
 * ([exportTo]/[importFrom], docs/authenticator.md). Reads and writes are blocking: call them off
 * the main thread.
 */
class Vault(
    context: Context,
) {
    private val dir = context.noBackupFilesDir
    private val file = File(dir, FILE)
    private val box = SecretBox(KEY_ALIAS)
    private val _state = MutableStateFlow<VaultState>(VaultState.Loading)
    val state: StateFlow<VaultState> = _state.asStateFlow()

    @Synchronized
    fun load() {
        _state.value =
            if (!file.exists()) {
                VaultState.Ready(emptyList())
            } else {
                box.open(file.readText())?.let { plain -> runCatching { VaultState.Ready(decode(plain)) }.getOrNull() }
                    ?: VaultState.Unreadable
            }
    }

    /** Applies [change] to the accounts and saves them. @return false if the vault can't be written. */
    @Synchronized
    fun update(change: (List<Account>) -> List<Account>): Boolean {
        if (_state.value == VaultState.Loading) load()
        val current = (_state.value as? VaultState.Ready)?.accounts ?: return false
        val next = change(current)
        save(next)
        _state.value = VaultState.Ready(next)
        return true
    }

    fun accounts(): List<Account> {
        if (_state.value == VaultState.Loading) load()
        return (_state.value as? VaultState.Ready)?.accounts.orEmpty()
    }

    /** The accounts unsealed, for a Tessera backup. */
    @Synchronized
    fun exportTo(dir: File) {
        if (_state.value == VaultState.Loading) load()
        val accounts = (_state.value as? VaultState.Ready)?.accounts ?: throw IOException("Vault unreadable")
        File(dir, PORTABLE).writeText(encode(accounts))
    }

    /** Replaces the accounts with a backup's (a backup without them leaves the vault as it is). */
    @Synchronized
    fun importFrom(dir: File) {
        val portable = File(dir, PORTABLE).takeIf { it.isFile } ?: return
        val accounts = decode(portable.readText())
        save(accounts)
        _state.value = VaultState.Ready(accounts)
    }

    private fun save(accounts: List<Account>) {
        // Only written through [DataFile]: a vault that won't open is [VaultState.Unreadable], not set aside.
        DataFile(file).write(box.seal(encode(accounts)))
    }

    private fun encode(accounts: List<Account>) = json.encodeToString(VaultFile(VERSION, accounts))

    private fun decode(text: String): List<Account> {
        val vault = json.decodeFromString<VaultFile>(text)
        if (vault.version > VERSION) throw NewerDataException(FILE)
        return vault.accounts
    }

    @kotlinx.serialization.Serializable
    private data class VaultFile(
        val version: Int,
        val accounts: List<Account>,
    )

    private companion object {
        const val FILE = "vault.bin"
        const val PORTABLE = "accounts.json"
        const val KEY_ALIAS = "tessera-authenticator-vault"
        const val VERSION = 1
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
