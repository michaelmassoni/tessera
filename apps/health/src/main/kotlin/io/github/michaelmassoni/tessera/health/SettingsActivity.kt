package io.github.michaelmassoni.tessera.health

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.health.data.Availability
import io.github.michaelmassoni.tessera.health.data.Connect
import io.github.michaelmassoni.tessera.health.data.PhoneSteps
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.Export
import io.github.michaelmassoni.tessera.health.engine.GlucoseUnit
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.TemperatureUnit
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.ui.formatHours
import io.github.michaelmassoni.tessera.health.ui.number
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    private fun prefs(change: (Prefs) -> Prefs) {
        Thread { healthStore.update { it.copy(prefs = change(it.prefs)) } }.start()
    }

    @Composable
    override fun categories(): List<SettingsCategory> {
        val data by healthStore.data.collectAsStateWithLifecycle()
        val loaded = data ?: remember { healthStore.current() }
        val prefs = loaded.prefs
        val units = prefs.units ?: Units.forCountry(LocalConfiguration.current.locales[0].country)
        val stepsLabel = pluralStringResource(R.plurals.steps, prefs.stepGoal, number(prefs.stepGoal.toDouble(), 0))
        return listOf(
            SettingsCategory(
                key = "goals",
                title = stringResource(R.string.settings_goals),
                icon = DesignR.drawable.ic_flag,
                summary = stepsLabel + " · " + formatHours(prefs.sleepGoal / 60.0),
            ) {
                ChoiceSetting(
                    title = stringResource(R.string.settings_step_goal),
                    options = (3..20).map { it * 1000 },
                    selected = prefs.stepGoal,
                    label = { pluralStringResource(R.plurals.steps, it, number(it.toDouble(), 0)) },
                    onSelect = { goal -> prefs { it.copy(stepGoal = goal) } },
                )
                ChoiceSetting(
                    title = stringResource(R.string.settings_sleep_goal),
                    options = (10..20).map { it * 30 },
                    selected = prefs.sleepGoal,
                    label = { formatHours(it / 60.0) },
                    onSelect = { goal -> prefs { it.copy(sleepGoal = goal) } },
                )
            },
            sourcesCategory(prefs),
            SettingsCategory(
                key = "units",
                title = stringResource(R.string.settings_units),
                icon = DesignR.drawable.ic_straighten,
            ) {
                fun set(u: Units) = prefs { it.copy(units = u) }
                ChoiceSetting(
                    title = stringResource(R.string.metric_weight),
                    options = WeightUnit.entries,
                    selected = units.weight,
                    label = { stringResource(if (it == WeightUnit.Kilograms) R.string.kilograms else R.string.pounds) },
                    onSelect = { set(units.copy(weight = it)) },
                )
                ChoiceSetting(
                    title = stringResource(R.string.metric_temperature),
                    options = TemperatureUnit.entries,
                    selected = units.temperature,
                    label = { stringResource(if (it == TemperatureUnit.Celsius) R.string.celsius else R.string.fahrenheit) },
                    onSelect = { set(units.copy(temperature = it)) },
                )
                ChoiceSetting(
                    title = stringResource(R.string.metric_blood_glucose),
                    options = GlucoseUnit.entries,
                    selected = units.glucose,
                    label = { stringResource(if (it == GlucoseUnit.MmolPerLitre) R.string.unit_mmol else R.string.unit_mg_dl) },
                    onSelect = { set(units.copy(glucose = it)) },
                )
                ChoiceSetting(
                    title = stringResource(R.string.metric_distance),
                    options = DistanceUnit.entries,
                    selected = units.distance,
                    label = { stringResource(if (it == DistanceUnit.Kilometres) R.string.kilometres else R.string.miles) },
                    onSelect = { set(units.copy(distance = it)) },
                )
            },
            measurementsCategory(loaded),
        )
    }

    @Composable
    private fun sourcesCategory(prefs: Prefs): SettingsCategory {
        val connect = remember { Connect(this) }
        val hasSensor = remember { PhoneSteps.hasSensor(this) }
        val counting = prefs.countSteps == true && PhoneSteps.permitted(this)
        val ask =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) {
                    Thread {
                        healthStore.update { it.copy(prefs = it.prefs.copy(countSteps = true)) }
                        PhoneSteps.sync(this)
                    }.start()
                }
            }
        return SettingsCategory(
            key = "sources",
            title = stringResource(R.string.settings_sources),
            icon = DesignR.drawable.ic_sync,
            summary = stringResource(if (counting) R.string.settings_counting_steps else R.string.settings_sources_summary),
        ) {
            if (hasSensor) {
                SwitchSetting(
                    title = stringResource(R.string.count_steps_setting),
                    summary = stringResource(R.string.count_steps_setting_summary),
                    checked = counting,
                    onCheckedChange = { on ->
                        if (on && !PhoneSteps.permitted(this@SettingsActivity)) {
                            ask.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                        } else {
                            Thread {
                                healthStore.update { it.copy(prefs = it.prefs.copy(countSteps = on)) }
                                PhoneSteps.sync(this@SettingsActivity)
                            }.start()
                        }
                    },
                )
            }
            if (connect.availability() == Availability.Available) {
                InfoSetting(
                    title = stringResource(R.string.settings_health_connect),
                    summary = stringResource(R.string.settings_health_connect_summary),
                    onClick = { val _ = runCatching { startActivity(connect.settingsIntent()) } },
                )
            }
            InfoSetting(
                title = stringResource(R.string.settings_privacy),
                summary = stringResource(R.string.settings_privacy_summary),
            )
        }
    }

    @Composable
    private fun measurementsCategory(data: HealthData): SettingsCategory =
        SettingsCategory(
            key = "measurements",
            title = stringResource(R.string.settings_measurements),
            icon = DesignR.drawable.ic_tune,
            summary = pluralStringResource(R.plurals.measurement_count, data.customTypes.size, data.customTypes.size),
        ) {
            var deleting by rememberSaveable { mutableStateOf<String?>(null) }
            if (data.customTypes.isEmpty()) {
                InfoSetting(title = stringResource(R.string.no_measurements), summary = stringResource(R.string.no_measurements_text))
            }
            data.customTypes.forEach { type ->
                val entries = data.customEntries.count { it.typeId == type.id }
                InfoSetting(
                    title = type.name,
                    summary =
                        pluralStringResource(
                            R.plurals.entry_count,
                            entries,
                            entries,
                        ) + " · " + stringResource(R.string.tap_to_delete),
                    onClick = { deleting = type.id },
                    external = false,
                )
            }
            data.customTypes.firstOrNull { it.id == deleting }?.let { type ->
                AlertDialog(
                    onDismissRequest = { deleting = null },
                    title = { Text(stringResource(R.string.delete_measurement_title, type.name)) },
                    text = { Text(stringResource(R.string.delete_measurement_text)) },
                    confirmButton = {
                        TextButton(onClick = {
                            deleting = null
                            Thread { healthStore.update { it.deleteCustomType(type.id) } }.start()
                        }) { Text(stringResource(R.string.delete)) }
                    },
                    dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
                )
            }
        }

    override val importExport: @Composable ColumnScope.() -> Unit = {
        val context = this@SettingsActivity
        val scope = rememberCoroutineScope()
        val exporter =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val ok =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = Export.zip(healthStore.current())
                                contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No output")
                            }.isSuccess
                        }
                    Toast.makeText(context, getString(if (ok) R.string.exported else R.string.export_failed), Toast.LENGTH_LONG).show()
                }
            }
        InfoSetting(
            title = stringResource(R.string.export_data),
            summary = stringResource(R.string.export_summary),
            onClick = { exporter.launch(getString(R.string.export_file_name)) },
            external = false,
        )
    }
}
