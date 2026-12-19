package io.github.michaelmassoni.tessera.messages.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.video.VideoFrameDecoder
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.MediaItem
import io.github.michaelmassoni.tessera.messages.engine.conversationMedia
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Every picture and video in the conversation, newest first, as a grid; tap one to open it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationMedia(
    thread: OpenThread,
    actions: MessagesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val media = remember(thread.messages) { conversationMedia(thread.messages) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.images_and_videos)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (media.isEmpty()) {
            Text(
                stringResource(R.string.no_media),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(padding).padding(32.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(112.dp),
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding(),
                    bottom =
                        padding.calculateBottomPadding() + 12.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(media, key = { it.attachment.uri }) { item ->
                MediaTile(item, actions, Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
            }
        }
    }
}

/** A picture, or a video's first frame with a play mark; tap to open it in another app. */
@Composable
internal fun MediaTile(
    item: MediaItem,
    actions: MessagesActions,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val at = DateUtils.formatDateTime(context, item.date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    val model =
        remember(item.attachment.uri) {
            ImageRequest
                .Builder(context)
                .data(item.attachment.uri)
                .apply { if (item.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                .build()
        }
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { actions.openAttachment(item.attachment) },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = stringResource(if (item.isVideo) R.string.video_from else R.string.picture_from, at),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (item.isVideo) {
            Icon(
                painterResource(DesignR.drawable.ic_play_arrow_filled),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier =
                    Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), CircleShape)
                        .padding(8.dp),
            )
        }
    }
}
