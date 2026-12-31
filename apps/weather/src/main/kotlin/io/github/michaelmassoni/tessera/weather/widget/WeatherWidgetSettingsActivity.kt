package io.github.michaelmassoni.tessera.weather.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.core.settings.RadioSetting
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.WidgetAppearanceSection
import io.github.michaelmassoni.tessera.core.settings.WidgetPreview
import io.github.michaelmassoni.tessera.core.settings.WidgetSettingsScreen
import io.github.michaelmassoni.tessera.core.settings.WidgetSettingsSection
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.core.settings.showWallpaperBehind
import io.github.michaelmassoni.tessera.weather.R
import io.github.michaelmassoni.tessera.weather.background.WeatherJobs
import io.github.michaelmassoni.tessera.weather.data.PlaceStore
import io.github.michaelmassoni.tessera.weather.data.weatherSettings
import io.github.michaelmassoni.tessera.weather.engine.Place
import kotlinx.coroutines.launch
import java.io.File

/**
 * A weather widget's settings (either kind): its place, what it shows, and its background and
 * theme. Opens when a widget is placed and from the launcher's widget settings; leaving without
 * Save keeps what it had.
 */
class WeatherWidgetSettingsActivity : ComponentActivity() {
    // Null until read, so the preview doesn't start with the defaults, nor Save write them over what the widget has.
    private var settings by mutableStateOf<WeatherWidgetSettings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId =
            intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        // Placed even if left with Back: the defaults are fine.
        setResult(RESULT_OK, result)
        val date =
            AppWidgetManager
                .getInstance(this)
                .getAppWidgetInfo(widgetId)
                ?.provider
                ?.className == DateWeatherWidgetReceiver::class.java.name
        val defaults = if (date) WeatherWidgetSettings.DATE_DEFAULTS else WeatherWidgetSettings()
        val glanceId = runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(widgetId) }.getOrNull()
        lifecycleScope.launch {
            settings =
                WeatherWidgetSettings.from(
                    glanceId?.let { getAppWidgetState(this@WeatherWidgetSettingsActivity, PreferencesGlanceStateDefinition, it) },
                    defaults,
                )
        }
        val preview =
            WidgetPreview<WeatherWidgetSettings>(widgetId) { settings, size ->
                (if (date) DateWeatherWidget(settings) else WeatherWidget(settings)).compose(applicationContext, size = size)
            }
        val prefs = weatherSettings()
        val here = if (prefs.useLocation == true) listOf(Place.HERE to getString(R.string.current_location)) else emptyList()
        val places = here + PlaceStore(File(filesDir, "places.json")).load().map { it.id to it.description }
        val main = WeatherJobs.primaryPlace(this)?.let { it.name.ifBlank { getString(R.string.current_location) } }
        showWallpaperBehind()
        setTesseraContent {
            val current = settings ?: return@setTesseraContent
            Screen(date, main, places, current, preview, { settings = it }, onClose = ::finish, onSave = {
                lifecycleScope.launch {
                    glanceId?.let { id ->
                        updateAppWidgetState(this@WeatherWidgetSettingsActivity, id) { current.write(it) }
                        WeatherJobs.schedule(applicationContext)
                        WeatherWidgets.refresh(this@WeatherWidgetSettingsActivity)
                    }
                    setResult(RESULT_OK, result)
                    finish()
                }
            })
        }
    }
}

@Composable
private fun Screen(
    date: Boolean,
    main: String?,
    places: List<Pair<Long, String>>,
    settings: WeatherWidgetSettings,
    preview: WidgetPreview<WeatherWidgetSettings>?,
    onChange: (WeatherWidgetSettings) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WidgetSettingsScreen(
        title = stringResource(R.string.widget_settings),
        settings = settings,
        preview = preview,
        onClose = onClose,
        onSave = onSave,
        modifier = modifier,
    ) {
        WidgetSettingsSection(stringResource(R.string.widget_place)) {
            Column(Modifier.selectableGroup()) {
                RadioSetting(
                    main?.let { stringResource(R.string.widget_place_main_named, it) } ?: stringResource(R.string.widget_place_main),
                    selected = settings.place == null || places.none { it.first == settings.place },
                    onSelect = { onChange(settings.copy(place = null)) },
                )
                places.forEach { (id, name) ->
                    RadioSetting(name, selected = settings.place == id, onSelect = { onChange(settings.copy(place = id)) })
                }
            }
        }
        WidgetSettingsSection(stringResource(R.string.widget_show)) {
            if (date) {
                SwitchSetting(
                    stringResource(R.string.widget_show_condition),
                    settings.showCondition,
                    { onChange(settings.copy(showCondition = it)) },
                )
            }
            SwitchSetting(
                stringResource(R.string.widget_show_high_low),
                settings.showHighLow,
                { onChange(settings.copy(showHighLow = it)) },
            )
            SwitchSetting(stringResource(R.string.widget_show_name), settings.showName, { onChange(settings.copy(showName = it)) })
            if (!date) {
                SwitchSetting(
                    stringResource(R.string.widget_show_hours),
                    settings.showHours,
                    { onChange(settings.copy(showHours = it)) },
                    summary = stringResource(R.string.widget_show_hours_summary),
                )
                SwitchSetting(
                    stringResource(R.string.widget_show_days),
                    settings.showDays,
                    { onChange(settings.copy(showDays = it)) },
                    summary = stringResource(R.string.widget_show_days_summary),
                )
            }
        }
        if (date) {
            WidgetSettingsSection(stringResource(R.string.widget_date)) {
                Column(Modifier.selectableGroup()) {
                    DateStyle.entries.forEach { s ->
                        RadioSetting(
                            stringResource(if (s == DateStyle.Long) R.string.widget_date_long else R.string.widget_date_short),
                            selected = settings.dateStyle == s,
                            onSelect = { onChange(settings.copy(dateStyle = s)) },
                        )
                    }
                }
            }
        }
        WidgetAppearanceSection(
            background = settings.background,
            onBackgroundChange = { onChange(settings.copy(background = it)) },
            opacity = settings.opacity,
            onOpacityChange = { onChange(settings.copy(opacity = it)) },
            theme = settings.theme,
            onThemeChange = { onChange(settings.copy(theme = it)) },
        )
    }
}
