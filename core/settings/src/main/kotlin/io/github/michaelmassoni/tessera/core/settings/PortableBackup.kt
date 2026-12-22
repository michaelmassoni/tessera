package io.github.michaelmassoni.tessera.core.settings

import java.io.File

/**
 * For an app whose data can't go into a backup as it is: Authenticator and Journal seal theirs with a
 * Keystore key that never leaves the phone, so a copy of the sealed file couldn't be read anywhere
 * else. Its `Application` implements this; [AppBackup] then asks it for a portable copy to put in
 * the backup (under `portable/`) and hands that copy back after a restore.
 */
interface PortableBackup {
    /** Writes this app's portable copy of its data into [dir] (empty). */
    fun exportPortable(dir: File)

    /** Takes back what [exportPortable] wrote, from [dir], replacing the app's data. */
    fun importPortable(dir: File)
}
