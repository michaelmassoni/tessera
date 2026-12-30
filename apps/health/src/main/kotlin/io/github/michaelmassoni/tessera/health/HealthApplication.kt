package io.github.michaelmassoni.tessera.health

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.health.data.HealthStore
import io.github.michaelmassoni.tessera.health.data.MedicationStore
import io.github.michaelmassoni.tessera.health.data.StrengthStore
import io.github.michaelmassoni.tessera.health.reminders.MedicationReminders
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import io.github.michaelmassoni.tessera.health.workout.RestService
import io.github.michaelmassoni.tessera.health.workout.WorkoutNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

/** Holds the one [HealthStore], [StrengthStore] and [MedicationStore], keeps the live notification current, and redraws the widget when habits change (in the app, a reminder's Done or the widget). */
class HealthApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Whether the live notification may be up, so nothing is cancelled needlessly at start.
    private var shown = true
    val store by lazy { HealthStore(this) }
    val strength by lazy { StrengthStore(this) }
    val medications by lazy { MedicationStore(this) }

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        store.data
            .filterNotNull()
            .distinctUntilChangedBy { Triple(it.habits, it.checkIns, it.prefs.stepGoal) }
            // The first value is the file as loaded, which the widget already shows.
            .drop(1)
            .debounce(CHANGE_DELAY_MS)
            .onEach { HealthWidget.refresh(this) }
            .launchIn(scope)

        // Reminders follow the medications and the answers given (docs/health.md, Medications), from the file as loaded on.
        medications.data
            .filterNotNull()
            .debounce(CHANGE_DELAY_MS)
            .onEach {
                withContext(Dispatchers.IO) { MedicationReminders.changed(this@HealthApplication) }
                HealthWidget.refresh(this)
            }.launchIn(scope)

        // The live notification follows the workout in progress (docs/health.md, Live notification).
        combine(store.data, strength.data) { health, lifting -> health?.workout to lifting?.let { it.active to it.settings } }
            .distinctUntilChanged()
            .debounce(NOTIFICATION_DELAY_MS)
            .onEach { (timed, lifting) ->
                if (timed == null && lifting?.first == null && !shown) return@onEach
                shown = timed != null || lifting?.first != null
                withContext(Dispatchers.IO) { WorkoutNotification.update(this@HealthApplication) }
                // A rest started in the app: its alarm needs the short service.
                RestService.startIfResting(this@HealthApplication)
            }.launchIn(scope)
    }

    private companion object {
        const val CHANGE_DELAY_MS = 300L
        const val NOTIFICATION_DELAY_MS = 500L
    }
}

val Context.healthStore: HealthStore get() = (applicationContext as HealthApplication).store

val Context.medicationStore: MedicationStore get() = (applicationContext as HealthApplication).medications

val Context.strengthStore: StrengthStore get() = (applicationContext as HealthApplication).strength
