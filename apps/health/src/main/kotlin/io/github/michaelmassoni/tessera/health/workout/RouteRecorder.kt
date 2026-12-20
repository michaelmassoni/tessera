package io.github.michaelmassoni.tessera.health.workout

import android.content.Context
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.Routes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** The route so far for the workout that began at [workoutStart], and the latest fix (the dot). */
data class LiveRoute(
    val workoutStart: Long = 0,
    val points: List<RoutePoint> = emptyList(),
    val here: RoutePoint? = null,
    /** Jumps rejected in a row (Routes.step). */
    val jumps: Int = 0,
)

/**
 * The route of the workout in progress (docs/health.md, Routes): fixes appended to a file in
 * no-backup storage (a location history isn't something to copy to a new phone), and kept in memory
 * for the screen and the notification. File access is blocking: call off the main thread.
 */
object RouteRecorder {
    private const val FILE = "route.csv"
    private val _live = MutableStateFlow(LiveRoute())
    val live: StateFlow<LiveRoute> = _live.asStateFlow()

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    /** The route of the workout that began at [workoutStart], read from the file the first time. */
    @Synchronized
    fun load(
        context: Context,
        workoutStart: Long,
    ): LiveRoute {
        val current = _live.value
        if (current.workoutStart == workoutStart) return current
        val f = file(context)
        val points = if (f.exists()) runCatching { Routes.decode(f.readText(), workoutStart) }.getOrDefault(emptyList()) else emptyList()
        if (points.isEmpty()) {
            val _ = runCatching { f.writeText(Routes.header(workoutStart)) }
        }
        return LiveRoute(workoutStart, points).also { _live.value = it }
    }

    /** A new fix: always the dot, and on the route when [recording] and it's movement. */
    @Synchronized
    fun add(
        context: Context,
        workoutStart: Long,
        fix: RoutePoint,
        recording: Boolean,
    ) {
        val route = load(context, workoutStart)
        val step = if (recording) Routes.step(route.points.lastOrNull(), route.jumps, fix) else Routes.Step(null, route.jumps)
        val add = step.add
        if (add != null) {
            val _ = runCatching { file(context).appendText(Routes.encode(add)) }
        }
        _live.value = route.copy(points = if (add != null) route.points + add else route.points, here = fix, jumps = step.jumps)
    }

    /** Forgets the route, after it's saved or the workout is discarded. */
    @Synchronized
    fun clear(context: Context) {
        val _ = file(context).delete()
        _live.value = LiveRoute()
    }
}
