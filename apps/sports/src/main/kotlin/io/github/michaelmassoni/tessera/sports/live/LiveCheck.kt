package io.github.michaelmassoni.tessera.sports.live

import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.michaelmassoni.tessera.sports.data.EspnSource
import io.github.michaelmassoni.tessera.sports.data.Follows
import io.github.michaelmassoni.tessera.sports.data.ScoreSource
import io.github.michaelmassoni.tessera.sports.data.followStore
import io.github.michaelmassoni.tessera.sports.data.followedGames
import io.github.michaelmassoni.tessera.sports.data.sportsSettings
import io.github.michaelmassoni.tessera.sports.engine.Game
import io.github.michaelmassoni.tessera.sports.engine.GameState
import io.github.michaelmassoni.tessera.sports.engine.League
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule
import io.github.michaelmassoni.tessera.sports.engine.Team
import io.github.michaelmassoni.tessera.sports.widget.SportsWidget
import java.time.ZoneId

/**
 * One check of the followed games, shared by [LiveWorker] and [LiveService]: [fetch] asks ESPN,
 * [post] puts the scores in their notifications and hands them to the widget.
 */
internal class LiveCheck(
    private val context: Context,
) {
    val source: ScoreSource = EspnSource()

    /** What the widget last got: it's redrawn only when a score or clock changes. */
    private var drawn: List<Game>? = null

    /** A check's followed games: those live, those that were showing and are over, and all of them. */
    class Found(
        val live: List<Game>,
        val ended: List<Game>,
        val mine: List<Game>,
        val followed: Set<String>,
        val at: Long,
    )

    /** The followed teams, or null when live scores are off or nothing is followed. */
    suspend fun follows(): Follows? {
        val follows = context.followStore().load()
        return follows.takeIf { context.sportsSettings().liveUpdates && it.teams.isNotEmpty() }
    }

    /**
     * Followed games for this check: while games are live, only their leagues' current
     * scoreboards (one small request each), or everything when [LiveSchedule.fullFetch] says so,
     * a game that was showing is missing, or none is live any more (to find the next one).
     * Throws when offline.
     */
    suspend fun fetch(
        follows: Follows,
        now: Long,
    ): Found {
        val shown = LiveGames.shown(context)
        val games = games(follows, shown, now)
        val followed = follows.teamKeys
        val mine = games.filter { it.involves(followed) }
        val live = mine.filter { it.state == GameState.Live }
        // A game that was showing and is over: leave its final score (dismissible).
        val ended = mine.filter { it.id in shown && it.state == GameState.Final }
        return Found(live, ended, mine, followed, now)
    }

    private suspend fun games(
        follows: Follows,
        shown: Set<String>,
        now: Long,
    ): List<Game> {
        val leagues = LiveGames.liveLeagues(context)
        if (!LiveSchedule.fullFetch(leagues, LiveGames.lastFull(context), now)) {
            val mine = leagues.mapNotNull(League::byId).flatMap { source.current(it) }.filter { it.involves(follows.teamKeys) }
            if (shown.all { id -> mine.any { it.id == id } } && mine.any { it.state == GameState.Live }) return mine
        }
        return source.followedGames(follows, ZoneId.systemDefault()).also { LiveGames.setLastFull(context, now) }
    }

    /** Posts [games]' scores (fetched at [at]) and hands them to the widget if they changed. */
    suspend fun post(
        games: List<Game>,
        followed: Set<String>,
        at: Long,
        refresh: Boolean,
    ) {
        LiveGames.latest = games to at
        LiveWake.refreshed(at)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        LiveGames.ensureChannel(context)
        if (manager.areNotificationsEnabled()) {
            val hide = context.sportsSettings().hideScores
            games.forEach { game ->
                val n = LiveGames.notification(context, game, followed, at, logo(game.away.team), logo(game.home.team), hide, refresh)
                LiveGames.posted[game.id] = n
                manager.notify(game.id.hashCode(), n)
            }
        }
        // The widget shows the same game: redraw it from these scores, only when they've changed
        // (each redraw is a Glance session, itself a WorkManager job).
        if (games != drawn) {
            drawn = games
            SportsWidget.refresh(context)
        }
    }

    /** A team's logo, light or dark to suit the notification shade (kept for the process). */
    suspend fun logo(team: Team): Bitmap? {
        val url = logoUrl(team) ?: return null
        LiveGames.logos[url]?.let { return it }
        val request =
            ImageRequest
                .Builder(context)
                .data(url)
                .size(128)
                .allowHardware(false)
                .build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        bitmap?.let { LiveGames.logos[url] = it }
        return bitmap
    }

    /** A logo already loaded in this process, without waiting for one. */
    fun cachedLogo(team: Team): Bitmap? = logoUrl(team)?.let { LiveGames.logos[it] }

    private fun logoUrl(team: Team): String? {
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return if (dark) team.logoOnDark() else team.logo
    }
}
