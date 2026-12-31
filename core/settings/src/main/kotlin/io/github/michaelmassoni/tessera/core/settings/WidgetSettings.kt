package io.github.michaelmassoni.tessera.core.settings

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.conflate
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What's behind a widget's content. Kept by name in each widget's state. */
enum class WidgetBackground { Solid, Tinted, Transparent }

/** A widget's own theme, or the Tessera apps'. Kept by name in each widget's state. */
enum class WidgetTheme { App, Light, Dark }

/** Draws the widget [appWidgetId] as it would look with some settings, at the size it's given. */
class WidgetPreview<S>(
    val appWidgetId: Int,
    /** Draws under Glance's throwaway id, never the placed widget's: Glance runs one composition per id. */
    val draw: suspend (settings: S, size: DpSize) -> RemoteViews,
)

/** Shows the wallpaper behind the window, for the preview in [WidgetSettingsScreen]. Call before `setTesseraContent`. */
fun ComponentActivity.showWallpaperBehind() {
    window.setFormat(PixelFormat.TRANSLUCENT)
    window.setBackgroundDrawableResource(android.R.color.transparent)
    window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
}

/**
 * The settings page of a placed widget: the widget as [settings] would have it, which stays in
 * view, above its [content] (beside it when wide). Nothing changes on the home screen until Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <S> WidgetSettingsScreen(
    title: String,
    settings: S,
    /** Null only in previews and tests, which have no placed widget. */
    preview: WidgetPreview<S>?,
    onClose: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(DesignR.drawable.ic_close), contentDescription = stringResource(R.string.widget_close))
                    }
                },
                actions = {
                    Button(onClick = onSave, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.widget_save)) }
                },
            )
        },
    ) { padding ->
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val size = remember(preview, configuration) { preview?.let { placedSize(context, it.appWidgetId) } ?: DefaultSize }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth >= 600.dp && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PreviewPane(settings, preview, size, Modifier.weight(1f).fillMaxHeight().padding(bottom = 16.dp))
                    Settings(Modifier.weight(1f), content)
                }
            } else {
                // At most two fifths of the page, so there's room for the settings under it.
                val height = (size.height + PreviewMargin * 2).coerceAtMost(maxHeight * 0.4f)
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PreviewPane(settings, preview, size, Modifier.widthIn(max = 640.dp).fillMaxWidth().height(height))
                    Settings(Modifier.weight(1f), content)
                }
            }
        }
    }
}

@Composable
private fun Settings(
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** The widget on the wallpaper (a plain colour when the window doesn't show it), scaled down when it doesn't fit. */
@Composable
private fun <S> PreviewPane(
    settings: S,
    preview: WidgetPreview<S>?,
    size: DpSize,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val current by rememberUpdatedState(settings)
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    LaunchedEffect(preview, size) {
        // Conflated, not restarted: dragging the opacity keeps drawing, and ends on the last value.
        if (preview != null) {
            snapshotFlow { current }.conflate().collect { s ->
                try {
                    views = preview.draw(s, size)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The settings still work without it: keep the last picture.
                    Log.w("WidgetPreview", "Couldn't draw the preview", e)
                }
            }
        }
    }
    val wallpaper =
        remember(context) {
            val flags = (context as? ComponentActivity)?.window?.attributes?.flags ?: 0
            flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0
        }
    val description = stringResource(R.string.widget_preview)
    BoxWithConstraints(
        modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .then(
                if (wallpaper) {
                    Modifier.drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }
                } else {
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)
                },
            ).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (preview != null) {
            val scale = fitScale(size, maxWidth - PreviewMargin * 2, maxHeight - PreviewMargin * 2)
            AndroidView(
                factory = { PreviewHostView(it, preview.appWidgetId) },
                update = { host -> views?.let(host::updateAppWidget) },
                modifier =
                    Modifier.requiredSize(size).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

/** How much a widget of [size] shrinks to fit; it's never enlarged. */
internal fun fitScale(
    size: DpSize,
    width: Dp,
    height: Dp,
): Float = minOf(width / size.width, height / size.height, 1f).coerceAtLeast(0f)

/**
 * Hosts the drawn widget. It has to be an [AppWidgetHostView] (RemoteViews fill lists nowhere else)
 * and is only a picture: taps would tick real tasks, and TalkBack would read a second widget.
 */
private class PreviewHostView(
    context: Context,
    appWidgetId: Int,
) : AppWidgetHostView(context) {
    init {
        setAppWidget(appWidgetId, AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId))
        setPadding(0, 0, 0, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true
}

private val PreviewMargin = 16.dp
private val DefaultSize = DpSize(300.dp, 200.dp)

/** The size the launcher gave the widget; while it's being placed, about what its provider asks for. */
private fun placedSize(
    context: Context,
    appWidgetId: Int,
): DpSize {
    val manager = AppWidgetManager.getInstance(context)
    val options = manager.getAppWidgetOptions(appWidgetId)
    val configuration = context.resources.configuration
    // A phone's home screen stays upright; a tablet's turns.
    val landscape = configuration.smallestScreenWidthDp >= 600 && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val width = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val height =
        options.getInt(
            if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
        )
    if (width > 0 && height > 0) return DpSize(width.dp, height.dp)
    val info = manager.getAppWidgetInfo(appWidgetId) ?: return DefaultSize
    return DpSize((info.targetCellWidth * 85).coerceAtLeast(85).dp, (info.targetCellHeight * 100).coerceAtLeast(85).dp)
}

/** A titled card of settings. Rows ([SwitchSetting], [RadioSetting]) go straight in it; other content brings its own padding. */
@Composable
fun WidgetSettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp).semantics { heading() },
        )
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), content = content)
        }
    }
}

/** The look every such widget has: its background, how opaque that is, and its theme. */
@Composable
fun WidgetAppearanceSection(
    background: WidgetBackground,
    onBackgroundChange: (WidgetBackground) -> Unit,
    opacity: Int,
    onOpacityChange: (Int) -> Unit,
    theme: WidgetTheme,
    onThemeChange: (WidgetTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    WidgetSettingsSection(stringResource(R.string.widget_appearance), modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Label(stringResource(R.string.widget_background))
            Choice(
                options = WidgetBackground.entries,
                selected = background,
                label = {
                    when (it) {
                        WidgetBackground.Solid -> R.string.widget_background_solid
                        WidgetBackground.Tinted -> R.string.widget_background_tinted
                        WidgetBackground.Transparent -> R.string.widget_background_transparent
                    }
                },
                onSelect = onBackgroundChange,
            )
            if (background != WidgetBackground.Transparent) {
                val label = stringResource(R.string.widget_opacity)
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(label, Modifier.weight(1f))
                    Text(
                        stringResource(R.string.widget_opacity_value, opacity),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val state = remember { SliderState(opacity.toFloat(), trackRange = 0f..100f) }
                state.value = opacity.toFloat()
                Slider(
                    state = state,
                    onValueChange = { onOpacityChange((it / 5).roundToInt() * 5) },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
            Label(stringResource(R.string.widget_theme), Modifier.padding(top = 12.dp))
            Choice(
                options = WidgetTheme.entries,
                selected = theme,
                label = {
                    when (it) {
                        WidgetTheme.App -> R.string.widget_theme_app
                        WidgetTheme.Light -> R.string.settings_theme_light
                        WidgetTheme.Dark -> R.string.settings_theme_dark
                    }
                },
                onSelect = onThemeChange,
            )
        }
    }
}

@Composable
private fun Label(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(bottom = 8.dp))
}

@Composable
private fun <E> Choice(
    options: List<E>,
    selected: E,
    label: (E) -> Int,
    onSelect: (E) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(stringResource(label(option)), maxLines = 1) }
        }
    }
}

@TesseraPreviews
@Composable
private fun WidgetSettingsScreenPreview() =
    TesseraTheme(dynamicColor = false) {
        WidgetSettingsScreen(title = "Widget settings", settings = Unit, preview = null, onClose = {}, onSave = {}) {
            WidgetSettingsSection("Show") {
                SwitchSetting("List name", checked = true, onCheckedChange = {})
                SwitchSetting("Due dates", checked = false, onCheckedChange = {})
            }
            WidgetAppearanceSection(
                background = WidgetBackground.Tinted,
                onBackgroundChange = {},
                opacity = 80,
                onOpacityChange = {},
                theme = WidgetTheme.App,
                onThemeChange = {},
            )
        }
    }
