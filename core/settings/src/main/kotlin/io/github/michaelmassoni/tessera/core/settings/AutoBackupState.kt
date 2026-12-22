package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.runtime.Immutable
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

/**
 * What this app knows about its automatic backups. Kept in `no_backup/`: the folder's permission and
 * the sealed key only work on this phone, so a restored copy would be wrong.
 */
@Immutable
data class AutoBackupState(
    val on: Boolean = false,
    /** The folder's tree URI, and its name to show. */
    val folder: String? = null,
    val folderName: String = "",
    val interval: BackupInterval = BackupInterval.Weekly,
    /** The password's key, sealed with a Keystore key; null without a password. */
    val sealedKey: String? = null,
    val salt: String = "",
    val iterations: Int = 0,
    /** When the last complete backup was made. */
    val lastGood: Long? = null,
    /** What went wrong the last time, if anything did. */
    val problem: AutoBackupProblem? = null,
    /** The apps that failed the last time. */
    val missed: List<String> = emptyList(),
    /** The apps the last backup couldn't have: signed differently, too old, or Authenticator without a password. */
    val leftOut: List<String> = emptyList(),
    val failures: Int = 0,
    /** Whether this [problem] has been notified. */
    val told: Boolean = false,
    /** The backups in the folder, oldest first. */
    val made: List<MadeBackup> = emptyList(),
    /** Set while a backup runs. Still set when the next starts: that one was stopped halfway. */
    val running: Boolean = false,
    /** The file being written, to delete if it's never finished. */
    val writing: String? = null,
) {
    val encrypted: Boolean get() = sealedKey != null

    fun encode(): String {
        val p = Properties()
        p["on"] = on.toString()
        folder?.let { p["folder"] = it }
        p["folderName"] = folderName
        p["interval"] = interval.name
        sealedKey?.let { p["key"] = it }
        p["salt"] = salt
        p["iterations"] = iterations.toString()
        lastGood?.let { p["lastGood"] = it.toString() }
        problem?.let { p["problem"] = it.name }
        p["missed"] = missed.joinToString("\n")
        p["leftOut"] = leftOut.joinToString("\n")
        p["failures"] = failures.toString()
        p["told"] = told.toString()
        p["made"] = made.joinToString("\n") { (if (it.complete) "+" else "-") + it.uri }
        p["running"] = running.toString()
        writing?.let { p["writing"] = it }
        return StringWriter().also { p.store(it, null) }.toString()
    }

    companion object {
        fun decode(text: String): AutoBackupState {
            val p = Properties().apply { load(StringReader(text)) }

            fun lines(key: String) =
                p
                    .getProperty(key)
                    .orEmpty()
                    .lines()
                    .filter { it.isNotEmpty() }
            return AutoBackupState(
                on = p.getProperty("on").toBoolean(),
                folder = p.getProperty("folder"),
                folderName = p.getProperty("folderName").orEmpty(),
                interval = BackupInterval.entries.firstOrNull { it.name == p.getProperty("interval") } ?: BackupInterval.Weekly,
                sealedKey = p.getProperty("key"),
                salt = p.getProperty("salt").orEmpty(),
                iterations = p.getProperty("iterations")?.toIntOrNull() ?: 0,
                lastGood = p.getProperty("lastGood")?.toLongOrNull(),
                problem = AutoBackupProblem.entries.firstOrNull { it.name == p.getProperty("problem") },
                missed = lines("missed"),
                leftOut = lines("leftOut"),
                failures = p.getProperty("failures")?.toIntOrNull() ?: 0,
                told = p.getProperty("told").toBoolean(),
                made = lines("made").map { MadeBackup(it.drop(1), complete = it.startsWith("+")) },
                running = p.getProperty("running").toBoolean(),
                writing = p.getProperty("writing"),
            )
        }
    }
}
