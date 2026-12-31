package io.github.michaelmassoni.tessera.calendar.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import io.github.michaelmassoni.tessera.calendar.R
import io.github.michaelmassoni.tessera.calendar.data.CalendarRepository
import io.github.michaelmassoni.tessera.calendar.engine.CalendarInfo
import io.github.michaelmassoni.tessera.calendar.ui.calendarName
import io.github.michaelmassoni.tessera.core.settings.SettingsTile
import io.github.michaelmassoni.tessera.core.settings.WidgetAppearanceSection
import io.github.michaelmassoni.tessera.core.settings.WidgetPreview
import io.github.michaelmassoni.tessera.core.settings.WidgetSettingsScreen
import io.github.michaelmassoni.tessera.core.settings.WidgetSettingsSection
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.core.settings.showWallpaperBehind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The month widget's settings: shown when the widget is added, and from its long-press menu
 * (Settings). A live preview of the widget, then its appearance and which calendars it shows.
 */
class MonthWidgetSettingsActivity : ComponentActivity() {
    private var glanceId: GlanceId? = null
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId =
            intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out of a new widget's settings cancels adding it, as the platform expects.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        lifecycleScope.launch {
            val id = runCatching { GlanceAppWidgetManager(this@MonthWidgetSettingsActivity).getGlanceIdBy(appWidgetId) }.getOrNull()
            if (id == null) {
                finish()
                return@launch
            }
            glanceId = id
            val initial =
                MonthWidgetSettings.from(
                    getAppWidgetState(this@MonthWidgetSettingsActivity, PreferencesGlanceStateDefinition, id),
                )
            val calendars =
                withContext(Dispatchers.IO) {
                    if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                        runCatching { CalendarRepository(contentResolver).calendars().filter { it.visible } }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }
            val preview =
                WidgetPreview<MonthWidgetSettings>(appWidgetId) { settings, size ->
                    MonthWidget(preview = settings.copy(offset = 0)).compose(applicationContext, size = size)
                }
            showWallpaperBehind()
            setTesseraContent {
                Screen(initial, calendars, preview, onClose = ::finish, onSave = ::save)
            }
        }
    }

    private fun save(settings: MonthWidgetSettings) {
        val id = glanceId ?: return
        lifecycleScope.launch {
            updateAppWidgetState(this@MonthWidgetSettingsActivity, id) { prefs ->
                // Keep the month the widget is on; bump the stamp so it reloads with the new calendars.
                settings.copy(offset = prefs[MonthWidgetSettings.OFFSET] ?: 0, stamp = System.currentTimeMillis()).write(prefs)
            }
            MonthWidget().update(this@MonthWidgetSettingsActivity, id)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }
}

@Composable
private fun Screen(
    initial: MonthWidgetSettings,
    calendars: List<CalendarInfo>,
    preview: WidgetPreview<MonthWidgetSettings>,
    onClose: () -> Unit,
    onSave: (MonthWidgetSettings) -> Unit,
) {
    var settings by remember { mutableStateOf(initial) }
    val resources = LocalResources.current
    WidgetSettingsScreen(
        title = stringResource(R.string.widget_month_name),
        settings = settings,
        preview = preview,
        onClose = onClose,
        onSave = { onSave(settings) },
    ) {
        WidgetAppearanceSection(
            background = settings.background,
            onBackgroundChange = { settings = settings.copy(background = it) },
            opacity = settings.opacity,
            onOpacityChange = { settings = settings.copy(opacity = it) },
            theme = settings.theme,
            onThemeChange = { settings = settings.copy(theme = it) },
        )
        if (calendars.isNotEmpty()) {
            WidgetSettingsSection(stringResource(R.string.widget_calendars)) {
                calendars.forEach { calendar ->
                    val shown = calendar.id !in settings.hidden
                    SettingsTile {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(value = shown, role = Role.Checkbox, onValueChange = {
                                    settings =
                                        settings.copy(hidden = if (it) settings.hidden - calendar.id else settings.hidden + calendar.id)
                                })
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(calendar.color).copy(alpha = 1f)))
                            Text(
                                calendarName(calendar, resources),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).padding(start = 16.dp),
                            )
                            Checkbox(checked = shown, onCheckedChange = null)
                        }
                    }
                }
            }
        }
    }
}
