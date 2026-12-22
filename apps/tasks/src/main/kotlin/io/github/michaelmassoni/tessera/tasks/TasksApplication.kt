package io.github.michaelmassoni.tessera.tasks

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.tasks.data.AccountStore
import io.github.michaelmassoni.tessera.tasks.data.TaskStore
import io.github.michaelmassoni.tessera.tasks.reminders.Reminders
import io.github.michaelmassoni.tessera.tasks.sync.SyncWorker
import io.github.michaelmassoni.tessera.tasks.widget.TasksWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.io.File

/**
 * Holds the one [TaskStore], and keeps everything that follows the tasks in step with them: the
 * reminder alarm, the widget, and a sync a few seconds after a change.
 */
class TasksApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store: TaskStore by lazy { TaskStore(File(filesDir, "tasks.json"), scope) }

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        Reminders.ensureChannel(this)
        // Follows the Sync settings (0.1 synced every 15 minutes, fixed).
        if (AccountStore(this).account != null) SyncWorker.schedule.apply(this)
        // Also starts reading the tasks, off the main thread.
        scope.launch(Dispatchers.IO) {
            store.updates.debounce(CHANGE_DELAY_MS).collect { data ->
                Reminders.schedule(this@TasksApplication)
                TasksWidget.refresh(this@TasksApplication)
                val synced =
                    data.lists
                        .filter { it.synced }
                        .map { it.id }
                        .toSet()
                val waiting = data.tasks.any { it.listId in synced && (it.dirty || it.deleted) }
                if (waiting && AccountStore(this@TasksApplication).account != null) {
                    SyncWorker.schedule.afterLocalChange(this@TasksApplication)
                }
            }
        }
    }

    private companion object {
        const val CHANGE_DELAY_MS = 500L
    }
}

val Context.tasks: TaskStore get() = (applicationContext as TasksApplication).store
