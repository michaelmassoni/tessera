package io.github.michaelmassoni.tessera.health.workout

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.adjustRest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.skipRest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.tick
import io.github.michaelmassoni.tessera.health.engine.strength.Previous
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.strengthStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The live notification's buttons: tick the current set, the rest's +15 s and Skip, Pause and Resume. */
class WorkoutReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handle(context.applicationContext, intent)
            } finally {
                pending.finish()
            }
        }
    }

    private fun handle(
        context: Context,
        intent: Intent,
    ) {
        val now = System.currentTimeMillis()
        val strength = context.strengthStore
        when (intent.action) {
            TICK -> {
                val exercise = intent.getIntExtra(EXTRA_EXERCISE, -1)
                val set = intent.getIntExtra(EXTRA_SET, -1)
                strength.update { data ->
                    val active = data.active ?: return@update data
                    val entry = active.exercises.getOrNull(exercise) ?: return@update data
                    val hint = Previous.hints(Previous.sets(data.sessions, entry.exerciseId), entry).getOrNull(set)
                    val kind = strength.library(data).of(entry.exerciseId).kind
                    data.copy(active = active.tick(exercise, set, hint, kind, now) ?: active)
                }
                // Tapping a notification's button lets the app start a foreground service.
                RestService.startIfResting(context)
            }

            ADD_REST -> {
                strength.update { d -> d.copy(active = d.active?.adjustRest(REST_STEP, now)) }
            }

            SKIP_REST -> {
                strength.update { d -> d.copy(active = d.active?.skipRest()) }
            }

            PAUSE -> {
                context.healthStore.update { d -> d.copy(workout = d.workout?.pause(now)) }
            }

            RESUME -> {
                context.healthStore.update { d -> d.copy(workout = d.workout?.resume(now)) }
            }
        }
        WorkoutNotification.update(context)
    }

    companion object {
        const val TICK = "io.github.michaelmassoni.tessera.health.TICK_SET"
        const val ADD_REST = "io.github.michaelmassoni.tessera.health.ADD_REST"
        const val SKIP_REST = "io.github.michaelmassoni.tessera.health.SKIP_REST"
        const val PAUSE = "io.github.michaelmassoni.tessera.health.PAUSE_WORKOUT"
        const val RESUME = "io.github.michaelmassoni.tessera.health.RESUME_WORKOUT"
        const val EXTRA_EXERCISE = "exercise"
        const val EXTRA_SET = "set"
        private const val REST_STEP = 15

        fun intent(
            context: Context,
            action: String,
        ): Intent = Intent(context, WorkoutReceiver::class.java).setAction(action)
    }
}
