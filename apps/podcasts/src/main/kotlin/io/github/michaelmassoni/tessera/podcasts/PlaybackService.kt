package io.github.michaelmassoni.tessera.podcasts

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.michaelmassoni.tessera.core.cast.Cast
import io.github.michaelmassoni.tessera.core.cast.CastContent
import io.github.michaelmassoni.tessera.core.cast.CastMedia
import io.github.michaelmassoni.tessera.core.cast.RemotePlayer
import io.github.michaelmassoni.tessera.podcasts.data.ArtProvider
import io.github.michaelmassoni.tessera.podcasts.data.Downloads
import io.github.michaelmassoni.tessera.podcasts.data.Net
import io.github.michaelmassoni.tessera.podcasts.data.Podcasts
import io.github.michaelmassoni.tessera.podcasts.engine.BrowseTree
import io.github.michaelmassoni.tessera.podcasts.engine.Episodes
import io.github.michaelmassoni.tessera.podcasts.widget.NowPlaying
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Background playback with Media3: the media notification, lock screen and Bluetooth controls,
 * audio focus and "becoming noisy". The player's playlist is Up Next (the episode playing first);
 * it's saved to the library whenever it changes, with each episode's position.
 *
 * Controllers send episodes by id only; [Callback.onAddMediaItems] builds the playable item (the
 * downloaded file, or the stream). Android Auto browses the library through [BrowseTree].
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val podcasts by lazy { applicationContext.podcasts }
    private val store get() = podcasts.store

    /** The episode playing and where it was last seen, for saving it after it's gone. */
    private var currentId: String? = null
    private var lastPositionMs = 0L
    private var lastDurationMs = 0L

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val http =
            DefaultHttpDataSource
                .Factory()
                .setUserAgent(Net.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
        val player =
            ExoPlayer
                .Builder(this)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                    true,
                ).setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setSeekBackIncrementMs(BACK_MS)
                .setSeekForwardIncrementMs(FORWARD_MS)
                .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
                .build()
        player.setPlaybackSpeed(store.library.value.speed)
        session =
            MediaLibrarySession
                .Builder(this, player, Callback())
                // Tapping the player (Quick Settings, notification, lock screen) opens the app on the player.
                .setSessionActivity(openPlayerIntent())
                .setMediaButtonPreferences(
                    listOf(
                        CommandButton
                            .Builder(CommandButton.ICON_SKIP_BACK_15)
                            .setDisplayName(getString(R.string.back_15))
                            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
                            .setSlots(CommandButton.SLOT_BACK)
                            .build(),
                        CommandButton
                            .Builder(CommandButton.ICON_SKIP_FORWARD_15)
                            .setDisplayName(getString(R.string.forward_15))
                            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                            .setSlots(CommandButton.SLOT_FORWARD)
                            .build(),
                    ),
                ).build()
        player.addListener(Listener(player))
        // Chapters in the audio itself (ID3 CHAP), which only the phone's player reads.
        player.addListener(
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    val id = player.currentMediaItem?.mediaId ?: return
                    EpisodeChapters.fromAudio(id, EpisodeChapters.id3(tracks))
                }
            },
        )
        scope.launch { restore(player) }
        scope.launch { sleepTimer() }
        exo = player
        // What the cast device gets for an episode: the download or the stream, and the cover,
        // served from the phone (publishers' http/https redirects are followed here, not there).
        val sources = DefaultDataSource.Factory(this, http)
        Cast.content =
            CastContent { item, phone ->
                val uri = item.localConfiguration?.uri ?: return@CastContent null
                val audio = phone.serve(uri, sources, "audio/mpeg") ?: return@CastContent null
                val m = item.mediaMetadata
                CastMedia(
                    url = audio.url,
                    contentType = audio.type,
                    title = m.title?.toString().orEmpty(),
                    artist = m.artist?.toString().orEmpty(),
                    album = "",
                    imageUrl = m.artworkUri?.let { phone.serve(it, sources, "image/jpeg") }?.url,
                )
            }
        scope.launch { Cast.link.collect(::castTo) }
    }

    /** Puts Up Next back, paused, once the episodes have loaded (unless a controller already set a queue). */
    private suspend fun restore(player: Player) {
        store.loaded.first { it }
        if (player.mediaItemCount > 0) return
        val lib = store.library.value
        val items = lib.upNext.mapNotNull(::mediaItem)
        if (items.isEmpty()) return
        val first = items.first().mediaId
        player.setMediaItems(items, 0, lib.state(first).positionMs)
        player.prepare()
        currentId = first
        loadChapters(first)
    }

    private suspend fun sleepTimer() {
        SleepTimer.state.collect { sleep ->
            if (sleep is SleepTimer.Sleep.At) {
                delay((sleep.endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                if (SleepTimer.state.value == sleep) {
                    session?.player?.pause() // the cast device's too, while casting
                    SleepTimer.set(SleepTimer.Sleep.Off)
                }
            }
        }
    }

    // The phone's player, and the cast device's while casting (the session plays through one or the other).
    private lateinit var exo: ExoPlayer
    private var remote: Pair<RemotePlayer, Listener>? = null

    /**
     * Casting started or ended (docs/podcasts.md, Casting): the session switches to the cast
     * device's player, which takes Up Next, the position, speed and play state, or back to
     * ExoPlayer, paused where the device was.
     */
    @OptIn(UnstableApi::class)
    private fun castTo(link: Cast.Link?) {
        val session = session ?: return
        remote?.takeIf { it.first.link !== link }?.let { (r, listener) ->
            savePosition(r)
            r.handBack(exo)
            r.removeListener(listener)
            session.player = exo
            r.release()
            remote = null
        }
        if (link != null && remote == null) {
            val r = RemotePlayer(link, mainLooper)
            savePosition(exo)
            r.start(exo, link.startVolume)
            exo.pause()
            val listener = Listener(r)
            r.addListener(listener)
            session.player = r
            remote = r to listener
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Stop when the app is swiped away while nothing is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        player?.let(::savePosition)
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    // RemotePlayer is a SimpleBasePlayer, unstable in Media3 1.x.
    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        session?.run {
            savePosition(player)
            remote?.first?.release()
            exo.release()
            release()
        }
        // The phone serves what the cast device plays, so casting can't outlive the service.
        Cast.disconnect()
        session = null
        scope.cancel()
        super.onDestroy()
    }

    /** The playable item for an episode: its download if there is one, else the stream. */
    private fun mediaItem(episodeId: String): MediaItem? {
        val episode = store.episode(episodeId) ?: return null
        val show = podcasts.show(episode.showId)
        val uri = Downloads.playable(this, store, episodeId)?.toUri() ?: episode.audioUrl.toUri()
        return MediaItem
            .Builder()
            .setMediaId(episode.id)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata
                    .Builder()
                    .setTitle(episode.title)
                    .setArtist(show?.title)
                    .setAlbumTitle(show?.title)
                    .setArtworkUri((episode.artworkUrl ?: show?.artworkUrl)?.toUri())
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            ).build()
    }

    /** Fetches the episode's chapters file, when its feed links one and it isn't loaded yet. */
    private fun loadChapters(id: String) {
        val url = store.episode(id)?.chaptersUrl ?: return
        if (!EpisodeChapters.shouldFetch(id)) return
        scope.launch(Dispatchers.IO) { EpisodeChapters.fetched(id, EpisodeChapters.fetch(url)) }
    }

    private fun savePosition(player: Player) {
        val id = currentId ?: return
        if (player.currentMediaItem?.mediaId == id) {
            lastPositionMs = player.currentPosition
            if (player.duration > 0) lastDurationMs = player.duration
        }
        savePosition(id, lastPositionMs, lastDurationMs)
    }

    private fun savePosition(
        id: String,
        positionMs: Long,
        durationMs: Long,
    ) {
        store.update { lib ->
            lib.withState(id) { s ->
                if (s.played) {
                    s.copy(durationMs = durationMs.takeIf { it > 0 } ?: s.durationMs)
                } else {
                    s.copy(
                        positionMs = positionMs,
                        durationMs =
                            durationMs.takeIf { it > 0 } ?: s.durationMs,
                    )
                }
            }
        }
    }

    private fun saveUpNext(player: Player) {
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        store.update { Podcasts.pruned(it.copy(upNext = ids)) }
    }

    private inner class Listener(
        private val player: Player,
    ) : Player.Listener {
        private var ticker: Job? = null

        override fun onMediaItemTransition(
            mediaItem: MediaItem?,
            reason: Int,
        ) {
            val previous = currentId
            if (previous != null && previous != mediaItem?.mediaId) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    finished(previous)
                } else {
                    savePosition(previous, lastPositionMs, lastDurationMs)
                    // Left in its last seconds (outro, ads): that counts as listened.
                    if (Episodes.nearEnd(lastPositionMs, lastDurationMs)) podcasts.markPlayed(previous, true)
                }
            }
            currentId = mediaItem?.mediaId
            lastPositionMs = 0
            lastDurationMs = 0
            val id = currentId ?: return
            loadChapters(id)
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                val state = store.library.value.state(id)
                if (!state.played && state.positionMs > 0) player.seekTo(state.positionMs)
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && SleepTimer.state.value == SleepTimer.Sleep.EndOfEpisode) {
                player.pause()
                SleepTimer.set(SleepTimer.Sleep.Off)
            }
        }

        /** An episode played to the end: marked played and taken out of Up Next. */
        private fun finished(id: String) {
            podcasts.markPlayed(id, true)
            val index = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id } ?: return
            // Removed after this callback: Media3 doesn't allow changing the playlist inside it.
            scope.launch {
                if (index < player.mediaItemCount && player.getMediaItemAt(index).mediaId == id) player.removeMediaItem(index)
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY && player.duration > 0) lastDurationMs = player.duration
            if (state == Player.STATE_ENDED) {
                val id = player.currentMediaItem?.mediaId ?: return
                if (SleepTimer.state.value == SleepTimer.Sleep.EndOfEpisode) SleepTimer.set(SleepTimer.Sleep.Off)
                currentId = null
                finished(id)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            savePosition(player)
            ticker?.cancel()
            if (!isPlaying) return
            ticker =
                scope.launch {
                    var seconds = 0
                    while (isActive) {
                        delay(1_000)
                        if (player.currentMediaItem?.mediaId == currentId) {
                            lastPositionMs = player.currentPosition
                            if (player.duration > 0) lastDurationMs = player.duration
                        }
                        if (++seconds % SAVE_EVERY_S == 0) savePosition(player)
                    }
                }
        }

        override fun onEvents(
            player: Player,
            events: Player.Events,
        ) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) saveUpNext(player)
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                NowPlaying.publish(this@PlaybackService, player)
            }
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) && player.currentMediaItem?.mediaId == currentId) {
                lastPositionMs = player.currentPosition
            }
            if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                val speed = player.playbackParameters.speed
                store.update { it.copy(speed = speed) }
            }
        }
    }

    /** The library as browsers see it now, once the episodes have loaded. */
    private suspend fun tree(): BrowseTree {
        store.loaded.first { it }
        return BrowseTree(store.library.value, store.episodes.value, System.currentTimeMillis())
    }

    /** Runs [block] on the service's scope and hands its result to Media3 as a future. */
    private fun <T : Any> later(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        scope.launch {
            try {
                future.set(block())
            } catch (e: CancellationException) {
                future.cancel(false)
                throw e
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    private fun sectionTitle(node: BrowseTree.Node): String =
        when (node.id) {
            BrowseTree.UP_NEXT -> getString(R.string.up_next)
            BrowseTree.NEW -> getString(R.string.new_episodes)
            BrowseTree.SHOWS -> getString(R.string.browse_shows)
            BrowseTree.DOWNLOADS -> getString(R.string.downloaded)
            else -> node.title
        }

    /**
     * A browse entry as a MediaItem: title, show, cover and how much was heard. The extras are
     * unstable in Media3 1.x, but they're how Android Auto is told about grids and progress.
     */
    @OptIn(UnstableApi::class)
    private fun browseItem(node: BrowseTree.Node): MediaItem {
        val episode = node.episode
        val art =
            when {
                episode != null && (episode.artworkUrl ?: node.show?.artworkUrl) != null -> ArtProvider.episode(episode.id)
                node.show?.artworkUrl != null -> ArtProvider.show(node.show.id)
                else -> null
            }
        val extras = Bundle()
        if (node.grid && !node.playable) {
            extras.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
        }
        if (node.playable) {
            val status =
                when {
                    node.progress >= 1f -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                    node.progress > 0f -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                    else -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
                }
            extras.putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, status)
            if (status == MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED) {
                extras.putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, node.progress.toDouble())
            }
        }
        return MediaItem
            .Builder()
            .setMediaId(node.id)
            .setMediaMetadata(
                MediaMetadata
                    .Builder()
                    .setTitle(sectionTitle(node))
                    .apply { if (node.subtitle.isNotBlank()) setSubtitle(node.subtitle).setArtist(node.subtitle) }
                    .setArtworkUri(art)
                    .setIsBrowsable(!node.playable)
                    .setIsPlayable(node.playable)
                    .setMediaType(
                        when {
                            node.playable -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                            node.show != null -> MediaMetadata.MEDIA_TYPE_PODCAST
                            else -> MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS
                        },
                    ).setExtras(extras)
                    .build(),
            ).build()
    }

    /** Up Next as Media3 items, starting at the first episode's saved position. */
    @OptIn(UnstableApi::class)
    private fun upNextItems(ids: List<String>): MediaItemsWithStartPosition {
        val items = ids.mapNotNull(::mediaItem)
        if (items.isEmpty()) throw UnsupportedOperationException("Nothing to play")
        val state = store.library.value.state(items.first().mediaId)
        return MediaItemsWithStartPosition(items, 0, if (state.played) 0 else state.positionMs)
    }

    private fun page(
        nodes: List<BrowseTree.Node>,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): LibraryResult<ImmutableList<MediaItem>> {
        val from = (page.coerceAtLeast(0).toLong() * pageSize).coerceAtMost(nodes.size.toLong()).toInt()
        return LibraryResult.ofItemList(ImmutableList.copyOf(nodes.drop(from).take(pageSize).map(::browseItem)), params)
    }

    // Media3 1.x marks parts of the library API unstable (params extras, start positions); they're
    // the documented way to serve Android Auto.
    @OptIn(UnstableApi::class)
    private inner class Callback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            // Answered at once, never after waiting on the main thread: Android Auto connects as a
            // legacy browser and Media3 holds the main thread until the root arrives (Music's car
            // spinner, docs/decisions.md).
            val root =
                MediaItem
                    .Builder()
                    .setMediaId(BrowseTree.ROOT)
                    .setMediaMetadata(
                        MediaMetadata
                            .Builder()
                            .setTitle(getString(R.string.app_name))
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS)
                            .build(),
                    ).build()
            val extras =
                Bundle().apply {
                    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
                    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
                }
            return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(extras).build()))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            later {
                val nodes = tree().children(parentId)
                if (nodes == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else page(nodes, page, pageSize, params)
            }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> =
            later {
                session.notifySearchResultChanged(browser, query, tree().searchNodes(query).size, params)
                LibraryResult.ofVoid()
            }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later { page(tree().searchNodes(query), page, pageSize, params) }

        /**
         * An episode picked in a browser, or asked for by voice ("play Radiolab on Podcasts"), plays
         * now with the rest of Up Next after it. The app's own requests (bare episode ids) go
         * through unchanged.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val single = mediaItems.singleOrNull()
            val query = single?.requestMetadata?.searchQuery
            val picked = single?.mediaId?.takeIf { it.startsWith(BrowseTree.EPISODE) }
            if (query == null && picked == null) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            return later {
                val t = tree()
                val upNext = if (picked != null) t.playNow(picked) else t.search(query.orEmpty())
                upNextItems(upNext ?: throw UnsupportedOperationException("Nothing matches"))
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.mapNotNull { mediaItem(BrowseTree.episodeId(it.mediaId)) }.toMutableList())

        /** Android's "resume playback" media controls, after the app was closed. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val lib = store.library.value
            val items = lib.upNext.mapNotNull(::mediaItem)
            if (items.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
            return Futures.immediateFuture(MediaItemsWithStartPosition(items, 0, lib.state(items.first().mediaId).positionMs))
        }
    }

    private fun openPlayerIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private companion object {
        const val BACK_MS = 15_000L
        const val FORWARD_MS = 15_000L
        const val SAVE_EVERY_S = 10
    }
}
