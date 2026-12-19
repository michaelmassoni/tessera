package io.github.michaelmassoni.tessera.health

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.health.data.HealthStore
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/** Holds the one [HealthStore], and redraws the widget when habits change (in the app, a reminder's Done or the widget). */
class HealthApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { HealthStore(this) }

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
    }

    private companion object {
        const val CHANGE_DELAY_MS = 300L
    }
}

val Context.healthStore: HealthStore get() = (applicationContext as HealthApplication).store
