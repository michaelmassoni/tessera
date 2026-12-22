package io.github.michaelmassoni.tessera.core.settings

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How often automatic backups are made. */
enum class BackupInterval(
    val days: Int,
) {
    Daily(1),
    Weekly(7),
    Monthly(30),
}

/** Why the last automatic backup didn't work. */
enum class AutoBackupProblem {
    /** The folder was deleted, or this app may no longer write there. */
    Folder,

    /** The sealed key won't open (Android lost its Keystore key): the password has to be set again. */
    Password,

    /** No app could go in: only Authenticator or Journal is installed, and there's no password. */
    Nothing,

    /** The file couldn't be written, or an app failed. */
    Failed,
}

/** A backup in the folder. [complete] is false if an app that should be in it failed. */
data class MadeBackup(
    val uri: String,
    val complete: Boolean,
)

/** The rules of automatic backups (docs/backup.md), without Android so they're unit tested. */
object AutoBackupRules {
    /** Automatic backups kept in the folder; older ones made by this app are deleted. */
    const val KEEP = 5

    /** A backup within this much of being due is made: the system runs jobs when it suits the phone. */
    private const val EARLY_MS = 3 * 3_600_000L
    private const val DAY_MS = 86_400_000L

    /** How many failures in a row are left alone when trying again may help. */
    private const val QUIET_FAILURES = 1

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm")

    fun due(
        interval: BackupInterval,
        lastGood: Long?,
        now: Long,
    ): Boolean {
        if (lastGood == null || lastGood > now) return true
        return now - lastGood >= interval.days * DAY_MS - EARLY_MS
    }

    /** "Tessera automatic 2026-12-22 0315.zip", or ".tessera" when it's encrypted, as that isn't a zip. */
    fun fileName(
        now: Long,
        zone: ZoneId,
        encrypted: Boolean,
    ): String =
        "Tessera automatic ${stamp.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone))}" +
            if (encrypted) ".tessera" else ".zip"

    /**
     * Which of [made] (oldest first) to delete: complete backups beyond the newest [KEEP], and ones that
     * missed an app once there is a newer backup. So a run that failed for one app never pushes out a
     * complete backup. Only files this app made are ever in [made].
     */
    fun outdated(made: List<MadeBackup>): List<MadeBackup> {
        val complete = made.filter { it.complete }
        val extra = complete.dropLast(KEEP) + made.dropLast(1).filterNot { it.complete }
        return made.filter { it in extra }
    }

    /** Whether to notify: at once when only the person can fix it, otherwise from the second failure in a row, once. */
    fun shouldNotify(
        problem: AutoBackupProblem,
        failuresInARow: Int,
        alreadyTold: Boolean,
    ): Boolean = !alreadyTold && (problem != AutoBackupProblem.Failed || failuresInARow > QUIET_FAILURES)
}
