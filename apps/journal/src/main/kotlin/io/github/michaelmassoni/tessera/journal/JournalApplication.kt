package io.github.michaelmassoni.tessera.journal

import android.app.Application
import android.content.Context
import android.content.res.Resources
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.core.settings.PortableBackup
import io.github.michaelmassoni.tessera.core.settings.SecretBox
import io.github.michaelmassoni.tessera.journal.data.JournalStore
import io.github.michaelmassoni.tessera.journal.data.KeySeal
import io.github.michaelmassoni.tessera.journal.engine.Questions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.time.LocalTime

/** Holds the one [JournalStore], and gives Tessera backups a portable copy of it. */
class JournalApplication :
    Application(),
    PortableBackup {
    // Not noBackupFilesDir: asking for it touches the disk, and this is first read on the main thread.
    val store by lazy { JournalStore(File(dataDir, "no_backup/journal"), KeystoreSeal, questions = { resources.questions().all }) }

    /** Outlives the activity, so what was being saved when it closed still is. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** One write at a time, in the order asked for. */
    val writes: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    override fun exportPortable(dir: File) = store.exportTo(dir)

    override fun importPortable(dir: File) = store.importFrom(dir)
}

private object KeystoreSeal : KeySeal {
    private val box = SecretBox("tessera-journal")

    override fun seal(secret: String) = box.seal(secret)

    override fun open(sealed: String) = box.open(sealed)
}

val Context.journal: JournalApplication get() = applicationContext as JournalApplication

/** The questions in strings.xml. */
fun Resources.questions(): Questions {
    fun list(id: Int) = getStringArray(id).toList()
    return Questions(
        usual = list(R.array.questions),
        yearEnd = list(R.array.questions_year_end),
        monthStart = list(R.array.questions_month_start),
        monthEnd = list(R.array.questions_month_end),
        occasions = list(R.array.questions_occasions),
    )
}

/** The app's own settings (Security has its own, in core:settings). */
class JournalSettings(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Suggest a question on an empty page. */
    var questions: Boolean
        get() = prefs.getBoolean("questions", true)
        set(value) = prefs.edit { putBoolean("questions", value) }

    /** Show the streak, and mention it in the reminder. */
    var streaks: Boolean
        get() = prefs.getBoolean("streaks", true)
        set(value) = prefs.edit { putBoolean("streaks", value) }

    var reminder: Boolean
        get() = prefs.getBoolean("reminder", false)
        set(value) = prefs.edit { putBoolean("reminder", value) }

    var reminderTime: LocalTime
        get() = LocalTime.ofSecondOfDay(prefs.getInt("reminder_minute", EVENING) * 60L)
        set(value) = prefs.edit { putInt("reminder_minute", value.toSecondOfDay() / 60) }

    /** The timeline has offered the reminder, or it has been turned on or off in Settings. */
    var reminderOffered: Boolean
        get() = prefs.getBoolean("reminder_offered", false) || prefs.contains("reminder")
        set(value) = prefs.edit { putBoolean("reminder_offered", value) }

    private companion object {
        const val EVENING = 20 * 60
    }
}
