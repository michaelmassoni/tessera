package io.github.michaelmassoni.tessera.tasks.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.tasks.engine.Task
import io.github.michaelmassoni.tessera.tasks.engine.TaskList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Every list and task, as kept in `files/tasks.json`. */
@Serializable
data class TaskData(
    val lists: List<TaskList> = emptyList(),
    val tasks: List<Task> = emptyList(),
) {
    fun list(id: String) = lists.firstOrNull { it.id == id }

    fun task(id: String) = tasks.firstOrNull { it.id == id }

    fun tasksOf(listId: String) = tasks.filter { it.listId == listId && !it.deleted }
}

/**
 * The one copy of the tasks in this process, shared by the app, the widget, reminders and sync.
 * Changes apply at once to [data] and are written to disk in order, atomically.
 *
 * The file is read in the background from the start. Whoever needs [data] or [update] sooner waits
 * for it, so nobody ever sees or changes tasks that aren't loaded: on the main thread, or in a
 * coroutine, check [loaded] or call [awaitLoaded] first.
 */
class TaskStore(
    file: File,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val disk = DataFile(file)
    private val changes = Any()
    private val state by lazy { MutableStateFlow(load()) }
    private val _loaded = MutableStateFlow(false)

    /** What was last written. Touched only while holding [disk]. */
    private var written: TaskData? = null

    @Volatile private var changed = false

    /** Whether [data] can be read without waiting. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val data: StateFlow<TaskData> get() = state

    /** [data] from the first change made in this process on, without what was loaded. */
    val updates: Flow<TaskData> get() = data.dropWhile { !changed }

    init {
        scope.launch(Dispatchers.IO) { awaitLoaded() }
    }

    /** Waits for the file to be read, off the caller's thread. */
    suspend fun awaitLoaded() {
        withContext(Dispatchers.IO) { state }
        _loaded.value = true
    }

    private fun load(): TaskData {
        val loaded = disk.readOrNull { json.decodeFromString(TaskData.serializer(), it) }
        // A first list, on this phone, so there's always somewhere to add a task.
        return loaded?.takeIf { it.lists.isNotEmpty() } ?: TaskData(lists = listOf(TaskList(UUID.randomUUID().toString(), DEFAULT_NAME)))
    }

    /** Applies [change] and saves. Thread-safe; changes apply in the order made. */
    fun update(change: (TaskData) -> TaskData) {
        synchronized(changes) {
            val updated = change(state.value)
            if (updated == state.value) return
            changed = true
            state.value = updated
        }
        scope.launch(Dispatchers.IO) { save() }
    }

    /** Writes the latest tasks, unless a save asked for earlier already did. Changes don't wait for it. */
    private fun save() {
        synchronized(disk) {
            val latest = state.value
            if (latest === written) return
            // If it fails, the next change writes everything again.
            if (disk.tryWrite(json.encodeToString(TaskData.serializer(), latest))) written = latest
        }
    }

    companion object {
        /** Renamed by the app to the localised "My Tasks" when shown. */
        const val DEFAULT_NAME = "My Tasks"
    }
}
