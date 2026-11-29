package io.github.michaelmassoni.tessera.podcasts.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import io.github.michaelmassoni.tessera.podcasts.MainActivity
import io.github.michaelmassoni.tessera.podcasts.R
import io.github.michaelmassoni.tessera.podcasts.data.ArtProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The episode loaded, as the widget shows it. Written by the playback service, read by the widget. */
object NowPlaying {
    private const val PREFS = "now_playing"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    data class Snapshot(
        val episodeId: String,
        val title: String,
        val show: String,
        val isPlaying: Boolean,
    )

    /** Saves what [player] has loaded (or clears it) and redraws any widgets. */
    fun publish(
        context: Context,
        player: Player,
    ) {
        val item = player.currentMediaItem
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (item == null) {
                clear()
            } else {
                putString("id", item.mediaId)
                putString(
                    "title",
                    item.mediaMetadata.title
                        ?.toString()
                        .orEmpty(),
                )
                putString(
                    "show",
                    item.mediaMetadata.artist
                        ?.toString()
                        .orEmpty(),
                )
                putBoolean("playing", player.isPlaying)
            }
        }
        val app = context.applicationContext
        scope.launch {
            if (GlanceAppWidgetManager(app).getGlanceIds(NowPlayingWidget::class.java).isNotEmpty()) NowPlayingWidget().updateAll(app)
        }
    }

    fun read(context: Context): Snapshot? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString("id", null) ?: return null
        return Snapshot(
            id,
            prefs.getString("title", "").orEmpty(),
            prefs.getString("show", "").orEmpty(),
            prefs.getBoolean("playing", false),
        )
    }
}

/** The episode's cover, title and show, with back, play/pause and forward. */
class NowPlayingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        // Glance calls this on the main thread: read the snapshot and the cover off it.
        val (now, art) =
            withContext(Dispatchers.IO) {
                val now = NowPlaying.read(context)
                now to now?.let { cover(context, it.episodeId) }
            }
        provideContent { GlanceTheme { Content(context, now, art) } }
    }

    /** The cover through [ArtProvider], which fetches it once and keeps it scaled down in the cache. */
    private fun cover(
        context: Context,
        episodeId: String,
    ): Bitmap? =
        runCatching {
            context.contentResolver.openInputStream(ArtProvider.episode(episodeId))?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()

    @Composable
    private fun Content(
        context: Context,
        now: NowPlaying.Snapshot?,
        art: Bitmap?,
    ) {
        val open = actionStartActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Row(
            GlanceModifier
                .fillMaxSize()
                .cornerRadius(28.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(12.dp)
                .clickable(open),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                GlanceModifier.size(72.dp).cornerRadius(16.dp).background(GlanceTheme.colors.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (art != null) {
                    Image(ImageProvider(art), contentDescription = null, modifier = GlanceModifier.size(72.dp).cornerRadius(16.dp))
                } else {
                    Image(
                        ImageProvider(R.drawable.ic_podcasts),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
                        modifier = GlanceModifier.size(32.dp),
                    )
                }
            }
            Column(GlanceModifier.defaultWeight().padding(horizontal = 12.dp)) {
                Text(
                    now?.title ?: context.getString(R.string.widget_nothing_playing),
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    now?.show ?: context.getString(R.string.widget_tap_to_open),
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Control(context, R.drawable.ic_back_15, R.string.back_15, KeyEvent.KEYCODE_MEDIA_REWIND)
                    Control(
                        context,
                        if (now?.isPlaying == true) DesignR.drawable.ic_pause else DesignR.drawable.ic_play_arrow_filled,
                        if (now?.isPlaying == true) R.string.pause else R.string.play,
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    )
                    Control(context, R.drawable.ic_forward_15, R.string.forward_15, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                }
            }
        }
    }

    @Composable
    private fun Control(
        context: Context,
        icon: Int,
        label: Int,
        keyCode: Int,
    ) {
        Box(
            GlanceModifier
                .size(48.dp)
                .cornerRadius(24.dp)
                .clickable(mediaButton(context, keyCode))
                .semantics { contentDescription = context.getString(label) },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                ImageProvider(icon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                modifier = GlanceModifier.size(28.dp),
            )
        }
    }

    /** A media button press, sent to Media3's receiver: it starts the service and resumes Up Next if needed. */
    @OptIn(UnstableApi::class)
    private fun mediaButton(
        context: Context,
        keyCode: Int,
    ): Action =
        actionSendBroadcast(
            Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode)),
        )
}

class NowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NowPlayingWidget()
}
