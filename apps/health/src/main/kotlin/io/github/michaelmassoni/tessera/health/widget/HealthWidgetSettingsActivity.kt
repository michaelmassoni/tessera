package io.github.michaelmassoni.tessera.health.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.RadioSetting
import io.github.michaelmassoni.tessera.core.settings.SettingsHeader
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WidgetList
import kotlinx.coroutines.launch

/**
 * A Health widget's settings (docs/health.md, Widget). Opens when a widget is placed and from the
 * launcher's widget settings (it's reconfigurable); leaving without Done keeps what it had.
 */
class HealthWidgetSettingsActivity : ComponentActivity() {
    // Null until read, so a tap can't save the defaults over what the widget has.
    private var settings by mutableStateOf<HealthWidgetSettings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId =
            intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        // Placed even if left with Back: the defaults are fine.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        val glanceId = GlanceAppWidgetManager(this).getGlanceIdBy(widgetId)
        lifecycleScope.launch {
            settings = HealthWidgetSettings.from(getAppWidgetState(applicationContext, PreferencesGlanceStateDefinition, glanceId))
        }
        setTesseraContent {
            settings?.let { current ->
                HealthWidgetSettingsScreen(current, { settings = it }, onDone = {
                    lifecycleScope.launch {
                        updateAppWidgetState(applicationContext, glanceId) { current.write(it) }
                        HealthWidget().update(applicationContext, glanceId)
                        finish()
                    }
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HealthWidgetSettingsScreen(
    settings: HealthWidgetSettings,
    onChange: (HealthWidgetSettings) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.widget_settings)) },
                actions = { TextButton(onClick = onDone) { Text(stringResource(R.string.done)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            SettingsHeader(stringResource(R.string.widget_show))
            SwitchSetting(stringResource(R.string.widget_show_heading), settings.showHeading, { onChange(settings.copy(showHeading = it)) })
            SwitchSetting(stringResource(R.string.metric_steps), settings.showSteps, { onChange(settings.copy(showSteps = it)) })
            SettingsHeader(stringResource(R.string.widget_list))
            Column(Modifier.selectableGroup()) {
                WidgetList.entries.forEach { list ->
                    RadioSetting(
                        stringResource(
                            when (list) {
                                WidgetList.All -> R.string.widget_list_all
                                WidgetList.Habits -> R.string.habits
                                WidgetList.Doses -> R.string.medications_title
                            },
                        ),
                        selected = settings.list == list,
                        onSelect = { onChange(settings.copy(list = list)) },
                    )
                }
            }
            SettingsHeader(stringResource(R.string.widget_ticked))
            if (settings.list != WidgetList.Doses) {
                SwitchSetting(
                    stringResource(R.string.widget_hide_habits),
                    settings.hideDoneHabits,
                    { onChange(settings.copy(hideDoneHabits = it)) },
                )
            }
            if (settings.list != WidgetList.Habits) {
                SwitchSetting(
                    stringResource(R.string.widget_hide_doses),
                    settings.hideTakenDoses,
                    { onChange(settings.copy(hideTakenDoses = it)) },
                )
            }
        }
    }
}
