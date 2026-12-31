package io.github.michaelmassoni.tessera.tasks.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.mutablePreferencesOf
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
import io.github.michaelmassoni.tessera.tasks.R
import io.github.michaelmassoni.tessera.tasks.data.TasksPrefs
import io.github.michaelmassoni.tessera.tasks.engine.Sort
import io.github.michaelmassoni.tessera.tasks.engine.TaskList
import io.github.michaelmassoni.tessera.tasks.tasks
import io.github.michaelmassoni.tessera.tasks.ui.title
import kotlinx.coroutines.launch

/**
 * A Tasks widget's settings: the list, the order (due date first by default), what each row shows,
 * and the background and theme. Opens when a widget is placed and from the launcher's widget
 * settings (it's reconfigurable); leaving without Save keeps what it had.
 */
class TasksWidgetSettingsActivity : ComponentActivity() {
    // Null until read, so the preview doesn't start with the defaults, nor Save write them over what the widget has.
    private var settings by mutableStateOf<TasksWidgetSettings?>(null)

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
        val glanceId = runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(widgetId) }.getOrNull()
        lifecycleScope.launch {
            settings =
                TasksWidgetSettings.from(
                    glanceId?.let { getAppWidgetState(this@TasksWidgetSettingsActivity, PreferencesGlanceStateDefinition, it) },
                )
        }
        val preview =
            WidgetPreview<TasksWidgetSettings>(widgetId) { settings, size ->
                TasksWidget().compose(applicationContext, size = size, state = mutablePreferencesOf().also(settings::write))
            }
        val stars = TasksPrefs.stars(this)
        showWallpaperBehind()
        setTesseraContent {
            val loaded by tasks.loaded.collectAsState()
            val current = settings
            if (!loaded || current == null) return@setTesseraContent
            val lists =
                remember {
                    tasks.data.value.lists
                        .sortedBy { it.order }
                }
            Screen(lists, stars, current, preview, { settings = it }, onClose = ::finish, onSave = {
                lifecycleScope.launch {
                    glanceId?.let { id ->
                        updateAppWidgetState(this@TasksWidgetSettingsActivity, id) { current.write(it) }
                        TasksWidget().update(this@TasksWidgetSettingsActivity, id)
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
    lists: List<TaskList>,
    stars: Boolean,
    settings: TasksWidgetSettings,
    preview: WidgetPreview<TasksWidgetSettings>?,
    onChange: (TasksWidgetSettings) -> Unit,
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
        if (lists.size > 1) {
            WidgetSettingsSection(stringResource(R.string.widget_list)) {
                Column(Modifier.selectableGroup()) {
                    lists.forEachIndexed { i, l ->
                        // No list chosen (or it was deleted): the first, as the widget shows.
                        val selected = settings.list == l.id || (i == 0 && lists.none { it.id == settings.list })
                        RadioSetting(l.title(), selected = selected, onSelect = { onChange(settings.copy(list = l.id)) })
                    }
                }
            }
        }
        WidgetSettingsSection(stringResource(R.string.widget_sort)) {
            Column(Modifier.selectableGroup()) {
                Sort.entries.filter { stars || it != Sort.Starred }.forEach { s ->
                    RadioSetting(
                        stringResource(
                            when (s) {
                                Sort.Date -> R.string.sort_date
                                Sort.MyOrder -> R.string.sort_my_order
                                Sort.Starred -> R.string.sort_starred
                                Sort.Title -> R.string.sort_title
                            },
                        ),
                        selected = settings.sort == s,
                        onSelect = { onChange(settings.copy(sort = s)) },
                    )
                }
            }
        }
        WidgetSettingsSection(stringResource(R.string.widget_show)) {
            SwitchSetting(stringResource(R.string.widget_show_name), settings.showName, { onChange(settings.copy(showName = it)) })
            SwitchSetting(stringResource(R.string.widget_show_dates), settings.showDates, { onChange(settings.copy(showDates = it)) })
        }
        WidgetSettingsSection(stringResource(R.string.widget_upcoming)) {
            Column(Modifier.selectableGroup()) {
                Upcoming.entries.forEach { u ->
                    RadioSetting(
                        stringResource(
                            when (u) {
                                Upcoming.All -> R.string.widget_upcoming_all
                                Upcoming.Week -> R.string.widget_upcoming_week
                                Upcoming.None -> R.string.widget_upcoming_none
                            },
                        ),
                        selected = settings.upcoming == u,
                        onSelect = { onChange(settings.copy(upcoming = u)) },
                    )
                }
            }
            Text(
                stringResource(R.string.widget_upcoming_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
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
