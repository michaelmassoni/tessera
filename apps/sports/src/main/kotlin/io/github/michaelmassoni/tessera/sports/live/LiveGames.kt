package io.github.michaelmassoni.tessera.sports.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.michaelmassoni.tessera.sports.MainActivity
import io.github.michaelmassoni.tessera.sports.R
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
import io.github.michaelmassoni.tessera.sports.engine.LiveScore
import io.github.michaelmassoni.tessera.sports.engine.Team
import io.github.michaelmassoni.tessera.sports.ui.icon
import io.github.michaelmassoni.tessera.sports.widget.SportsWidget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Live scores: while a followed team plays, its score sits in an ongoing notification laid out
 * as Apple Sports does (not promoted to an Android Live Update: that needs a standard layout).
 *
 * When it checks is [LiveSchedule]'s call (docs/sports.md, Refreshing): every 15 s while the
 * screen is on, every 2 minutes while it's off, and right away when the phone wakes ([LiveWake]).
 * It's not a foreground service (Android won't start one from the background for this), so with
 * the screen off and the phone idle Android may hold checks back.
 */
object LiveGames {
    private const val WORK = "live-games"
    const val CHANNEL = "live_games"
    private const val PREFS = "live"
    private const val KEY_SHOWN = "shown"
    private const val KEY_LEAGUES = "leagues"
    private const val KEY_FULL = "full"

    /** How faded a losing score is after full time. */
    private const val LOSER_ALPHA = 0.55f

    /** A check is running in this process (a wake then has nothing to start). */
    @Volatile
    internal var running = false

    /** The games the last check fetched, and when: the widget draws from them instead of fetching. */
    @Volatile
    var latest: Pair<List<Game>, Long>? = null
        internal set

    /** Starts (or restarts) the watch: right away, then as the games need. */
    fun kick(context: Context) = enqueue(context, delayMs = 0, ExistingWorkPolicy.REPLACE)

    /** The phone woke while a game is live: check now, unless a check is already running. */
    internal fun wake(context: Context) {
        if (!running) enqueue(context, delayMs = 0, ExistingWorkPolicy.REPLACE)
    }

    fun stop(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        LiveWake.stop(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        shown(context).forEach { manager?.cancel(it.hashCode()) }
        setLive(context, emptyList())
        latest = null
    }

    /**
     * Queues a run. One due now is expedited, so Doze and the app's standby bucket don't hold it
     * back (it falls back to ordinary work when the expedited quota is spent); WorkManager can't
     * delay expedited work, so later runs are ordinary.
     */
    private fun enqueue(
        context: Context,
        delayMs: Long,
        policy: ExistingWorkPolicy,
    ) {
        val request =
            OneTimeWorkRequestBuilder<LiveWorker>()
                .apply {
                    if (delayMs <= 0) {
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    } else {
                        setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    }
                }.build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    /** From inside the worker: queue the next run behind this one. */
    internal fun next(
        context: Context,
        delayMs: Long,
    ) = enqueue(context, delayMs, ExistingWorkPolicy.APPEND_OR_REPLACE)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Ids of the games whose live score is showing. */
    internal fun shown(context: Context): Set<String> = prefs(context).getStringSet(KEY_SHOWN, emptySet()).orEmpty()

    /** The leagues of the games whose live score is showing: a quick check asks only these. */
    internal fun liveLeagues(context: Context): Set<String> = prefs(context).getStringSet(KEY_LEAGUES, emptySet()).orEmpty()

    internal fun setLive(
        context: Context,
        live: List<Game>,
    ) = prefs(context).edit {
        putStringSet(KEY_SHOWN, live.map { it.id }.toSet())
        putStringSet(KEY_LEAGUES, live.map { it.league.id }.toSet())
    }

    /** When everything followed was last fetched. */
    internal fun lastFull(context: Context): Long = prefs(context).getLong(KEY_FULL, 0)

    internal fun setLastFull(
        context: Context,
        at: Long,
    ) = prefs(context).edit { putLong(KEY_FULL, at) }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_live), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    /**
     * A score layout ([layout]: collapsed or expanded) filled in. Spoiler-free ([hide]) leaves out the
     * scores and the last play. After full time the losing score is dimmed, as Apple Sports does.
     */
    private fun scoreViews(
        context: Context,
        layout: Int,
        game: Game,
        status: String,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        hide: Boolean,
    ): RemoteViews =
        RemoteViews(context.packageName, layout).apply {
            awayLogo?.let { setImageViewBitmap(R.id.away_logo, it) } ?: setViewVisibility(R.id.away_logo, View.GONE)
            homeLogo?.let { setImageViewBitmap(R.id.home_logo, it) } ?: setViewVisibility(R.id.home_logo, View.GONE)
            setTextViewText(R.id.status, status)
            if (hide) {
                setViewVisibility(R.id.away_score, View.GONE)
                setViewVisibility(R.id.home_score, View.GONE)
            } else {
                setTextViewText(R.id.away_score, game.away.score.orEmpty())
                setTextViewText(R.id.home_score, game.home.score.orEmpty())
                if (game.state == GameState.Final) {
                    if (game.home.winner) setFloat(R.id.away_score, "setAlpha", LOSER_ALPHA)
                    if (game.away.winner) setFloat(R.id.home_score, "setAlpha", LOSER_ALPHA)
                }
            }
            if (layout == R.layout.live_expanded) {
                setTextViewText(R.id.league, game.league.shortName)
                setTextViewText(R.id.away_name, game.away.team.shortName)
                setTextViewText(R.id.home_name, game.home.team.shortName)
                game.situation?.let { setTextViewText(R.id.situation, it) } ?: setViewVisibility(R.id.situation, View.GONE)
                game.lastPlay?.takeUnless { hide || game.state != GameState.Live }?.let { setTextViewText(R.id.last_play, it) }
                    ?: setViewVisibility(R.id.last_play, View.GONE)
            }
        }

    /**
     * The notification for [game]: ongoing while live, a dismissible final score after.
     *
     * The title and text read "Rockets 115 · Nuggets 117" and "3:20 - 4th · Nuggets by 2" (also what
     * screen readers and watches get); the layouts show the score as Apple Sports does. The time is
     * when the score was fetched, so an old score never looks current.
     */
    internal fun notification(
        context: Context,
        game: Game,
        followed: Set<String>,
        updatedAt: Long,
        awayLogo: Bitmap? = null,
        homeLogo: Bitmap? = null,
        /** Spoiler-free: the teams and the clock, no score or margin. */
        hide: Boolean = false,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val live = game.state == GameState.Live
        val title =
            if (hide) {
                context.getString(R.string.live_title_hidden, game.away.team.shortName, game.home.team.shortName)
            } else {
                context.getString(
                    R.string.live_title,
                    game.away.team.shortName,
                    game.away.score.orEmpty(),
                    game.home.team.shortName,
                    game.home.score.orEmpty(),
                )
            }
        val leader = LiveScore.leader(game)
        val gap = abs((game.home.score?.toIntOrNull() ?: 0) - (game.away.score?.toIntOrNull() ?: 0))
        val text =
            if (hide) {
                if (live) game.status else context.getString(R.string.final_score)
            } else if (live) {
                context.getString(
                    R.string.live_text,
                    game.status,
                    leader?.let { context.getString(R.string.live_leads, it.team.shortName, gap) } ?: context.getString(R.string.live_tied),
                )
            } else {
                context.getString(
                    R.string.live_text,
                    context.getString(R.string.final_score),
                    leader?.let { context.getString(R.string.live_won, it.team.shortName) } ?: context.getString(R.string.live_drawn),
                )
            }
        val builder =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(game.league.sport.icon())
                .setContentTitle(title)
                .setContentText(text)
                .setWhen(updatedAt)
                .setShowWhen(true)
                .setContentIntent(open)
                .setCategory(Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(live)
                .setAutoCancel(!live)
        // In the spirit of Apple Sports: logos and big scores at the sides, the clock between, names
        // under the logos, then the situation and the last play (expanded). A custom layout can't be
        // promoted to an Android Live Update; docs/sports.md says why it's worth it.
        val status = if (live) game.status else context.getString(R.string.final_score)
        builder
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(scoreViews(context, R.layout.live_collapsed, game, status, awayLogo, homeLogo, hide))
            .setCustomBigContentView(scoreViews(context, R.layout.live_expanded, game, status, awayLogo, homeLogo, hide))
        if (!live) builder.setTimeoutAfter(3 * 60 * 60 * 1000L)
        return builder.build()
    }
}

class LiveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    private val source: ScoreSource = EspnSource()

    /** Team logos for this run, light or dark to suit the notification shade. */
    private val logos = mutableMapOf<String, Bitmap?>()

    /** What the widget last got: it's redrawn only when a score or clock changes. */
    private var drawn: List<Game>? = null

    private suspend fun logo(team: Team): Bitmap? {
        val context = applicationContext
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val url = (if (dark) team.logoOnDark() else team.logo) ?: return null
        return logos.getOrPut(url) {
            val request =
                ImageRequest
                    .Builder(context)
                    .data(url)
                    .size(128)
                    .allowHardware(false)
                    .build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }
    }

    /** Posts [games]' scores (fetched at [at]) and hands them to the widget if they changed. */
    private suspend fun post(
        manager: NotificationManager,
        games: List<Game>,
        followed: Set<String>,
        at: Long,
        canPost: Boolean,
    ) {
        LiveGames.latest = games to at
        LiveWake.refreshed(at)
        if (!canPost) return
        val hide = applicationContext.sportsSettings().hideScores
        games.forEach { game ->
            val n = LiveGames.notification(applicationContext, game, followed, at, logo(game.away.team), logo(game.home.team), hide)
            manager.notify(game.id.hashCode(), n)
        }
        // The widget shows the same game: redraw it from these scores, only when they've changed
        // (each redraw is a Glance session, itself a WorkManager job).
        if (games != drawn) {
            drawn = games
            SportsWidget.refresh(applicationContext)
        }
    }

    override suspend fun doWork(): Result {
        LiveGames.running = true
        try {
            check()
        } finally {
            LiveGames.running = false
        }
        return Result.success()
    }

    /**
     * Followed games for this check: while games are live, only their leagues' current
     * scoreboards (one small request each), or everything when [LiveSchedule.fullFetch] says so,
     * a game that was showing is missing, or none is live any more (to find the next one).
     */
    private suspend fun fetch(
        follows: Follows,
        now: Long,
    ): List<Game> {
        val context = applicationContext
        val leagues = LiveGames.liveLeagues(context)
        if (!LiveSchedule.fullFetch(leagues, LiveGames.lastFull(context), now)) {
            val shown = LiveGames.shown(context)
            val mine = leagues.mapNotNull(League::byId).flatMap { source.current(it) }.filter { it.involves(follows.teamKeys) }
            if (shown.all { id -> mine.any { it.id == id } } && mine.any { it.state == GameState.Live }) return mine
        }
        return source.followedGames(follows, ZoneId.systemDefault()).also { LiveGames.setLastFull(context, now) }
    }

    private suspend fun check() {
        val context = applicationContext
        val follows = context.followStore().load()
        if (!context.sportsSettings().liveUpdates || follows.teams.isEmpty()) {
            LiveGames.stop(context)
            return
        }
        val started = System.currentTimeMillis()
        val shown = LiveGames.shown(context)
        val games =
            runCatching { fetch(follows, started) }.getOrElse {
                // Offline: try again in a while.
                LiveGames.next(context, LiveSchedule.offline(shown.isNotEmpty()))
                return
            }
        val followed = follows.teamKeys
        val mine = games.filter { it.involves(followed) }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        LiveGames.ensureChannel(context)
        val canPost = manager.areNotificationsEnabled()
        var live = mine.filter { it.state == GameState.Live }
        // A game that was showing and is over: leave its final score (dismissible).
        val ended = mine.filter { it.id in shown && it.state == GameState.Final }
        post(manager, live + ended, followed, started, canPost)
        LiveGames.setLive(context, live)
        if (live.isEmpty()) {
            LiveWake.stop(context)
            LiveGames.next(context, LiveSchedule.whileIdle(mine, followed, started))
            return
        }
        // Listen for the phone waking while a game is live (a receiver registered now: Android
        // doesn't deliver screen-on to the manifest).
        LiveWake.start(context)
        live = watch(manager, live, followed, started + LiveSchedule.RUN_MS, canPost)
        if (live.isEmpty()) {
            // Over: a full check in a minute finds the next game (and leaves the final scores).
            LiveWake.stop(context)
            LiveGames.next(context, LiveSchedule.STARTING_INTERVAL_MS)
        } else {
            LiveGames.next(context, LiveSchedule.whileLive(LiveWake.screenOn(context)))
        }
    }

    /**
     * While the screen is on, refreshes [start] games every [LiveSchedule.LIVE_INTERVAL_MS] until
     * they've all ended, the screen goes off or [until]. One scoreboard request per league; a game
     * the scoreboard no longer lists is asked for by itself.
     */
    private suspend fun watch(
        manager: NotificationManager,
        start: List<Game>,
        followed: Set<String>,
        until: Long,
        canPost: Boolean,
    ): List<Game> {
        val context = applicationContext
        var live = start
        while (LiveSchedule.keepWatching(live.isNotEmpty(), LiveWake.screenOn(context), System.currentTimeMillis(), until)) {
            // Wait for the next check; the screen going off ends the watch (the next run is short).
            val off = withTimeoutOrNull(LiveSchedule.LIVE_INTERVAL_MS) { LiveWake.screen.first { !it } }
            if (off != null) break
            val fresh = live.map { it.league }.distinct().flatMap { runCatching { source.current(it) }.getOrDefault(emptyList()) }
            val missing = live.filter { g -> fresh.none { it.league == g.league && it.id == g.id } }
            val asked = missing.mapNotNull { runCatching { source.detail(it)?.game }.getOrNull() }
            val now = System.currentTimeMillis()
            val updated = LiveScore.update(live, fresh + asked)
            post(manager, updated, followed, now, canPost)
            live = updated.filter { it.state == GameState.Live }
            LiveGames.setLive(context, live)
        }
        return live
    }
}
