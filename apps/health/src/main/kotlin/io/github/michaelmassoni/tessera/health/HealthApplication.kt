package io.github.michaelmassoni.tessera.health

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.health.data.HealthStore

/** Holds the one [HealthStore]. */
class HealthApplication : Application() {
    val store by lazy { HealthStore(this) }
}

val Context.healthStore: HealthStore get() = (applicationContext as HealthApplication).store
