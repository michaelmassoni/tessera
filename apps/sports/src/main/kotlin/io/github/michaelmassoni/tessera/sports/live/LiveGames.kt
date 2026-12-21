package io.github.michaelmassoni.tessera.sports.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.michaelmassoni.tessera.sports.MainActivity
import io.github.michaelmassoni.tessera.sports.R
import io.github.michaelmassoni.tessera.sports.engine.Game
import io.github.michaelmassoni.tessera.sports.engine.GameState
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule
import io.github.michaelmassoni.tessera.sports.engine.LiveScore
import io.github.michaelmassoni.tessera.sports.engine.Team
import io.github.michaelmassoni.tessera.sports.ui.icon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Live scores: while a followed team plays, its score sits in an ongoing notification laid out
 * as Apple Sports does (not promoted to an Android Live Update: that needs a standard layout).
 *
 * When it checks is [LiveSchedule]'s call (docs/sports.md, Refreshing). While a game is live,
 * [LiveService] (a foreground service) watches it: every 15 s while the screen is on, every minute
 * while it's off, and right away when the phone wakes ([LiveWake]). Android lets it start from the
 * background only when the app's battery use is Unrestricted ([LiveBattery]); otherwise
 * [LiveWorker] watches as WorkManager allows, and the notification offers Refresh, which starts
 * the service.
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

    /** Each game's last notification: the service shows one as soon as it starts. */
    internal val posted: MutableMap<String, Notification> = ConcurrentHashMap()

    /** Team logos loaded in this process, by URL. */
    internal val logos: MutableMap<String, Bitmap> = ConcurrentHashMap()

    /** The games the last check fetched, and when: the widget draws from them instead of fetching. */
    @Volatile
    var latest: Pair<List<Game>, Long>? = null
        internal set

    /** Starts (or restarts) the watch: right away, then as the games need. */
    fun kick(context: Context) = enqueue(context, delayMs = 0, ExistingWorkPolicy.REPLACE)

    /** The phone woke while a game is live: check now, unless a check is already running. */
    internal fun wake(context: Context) {
        if (LiveService.running) {
            LiveService.poke()
        } else if (!running) {
            enqueue(context, delayMs = 0, ExistingWorkPolicy.REPLACE)
        }
    }

    fun stop(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        context.stopService(Intent(context, LiveService::class.java))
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

    /** From the service: book the next run in place of any that's queued. */
    internal fun schedule(
        context: Context,
        delayMs: Long,
    ) = enqueue(context, delayMs, ExistingWorkPolicy.REPLACE)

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
        /** A Refresh button, which starts [LiveService] (Android lets a tap start it). */
        refresh: Boolean = false,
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
        if (live && refresh) {
            val start =
                PendingIntent.getForegroundService(
                    context,
                    0,
                    Intent(context, LiveService::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            builder.addAction(
                Notification.Action
                    .Builder(Icon.createWithResource(context, R.drawable.ic_refresh), context.getString(R.string.live_refresh), start)
                    .build(),
            )
        }
        return builder.build()
    }
}

/**
 * A WorkManager check. With a game live it hands the watch to [LiveService]; when Android won't
 * let the service start from the background (the app's battery use isn't Unrestricted), it
 * watches itself, as WorkManager allows (docs/sports.md, Refreshing).
 */
class LiveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    private val checker = LiveCheck(context)

    override suspend fun doWork(): Result {
        LiveGames.running = true
        try {
            check()
        } finally {
            LiveGames.running = false
        }
        return Result.success()
    }

    private suspend fun check() {
        val context = applicationContext
        val follows = checker.follows()
        if (follows == null) {
            LiveGames.stop(context)
            return
        }
        if (LiveService.running) {
            // The service is watching: have it check now (a setting may have changed), and come back later.
            LiveService.poke()
            LiveGames.next(context, LiveSchedule.BACKSTOP_MS)
            return
        }
        val started = System.currentTimeMillis()
        val found =
            runCatching { checker.fetch(follows, started) }.getOrElse {
                // Offline: try again in a while.
                LiveGames.next(context, LiveSchedule.offline(LiveGames.shown(context).isNotEmpty()))
                return
            }
        var live = found.live
        // The service starts from the score posted here; if Android won't start it, the score is
        // posted again with Refresh (a tap on it is allowed to start the service).
        checker.post(live + found.ended, found.followed, started, refresh = false)
        LiveGames.setLive(context, live)
        if (live.isNotEmpty()) {
            // The service takes over from here (it books the backstop run that replaces this chain).
            if (LiveService.start(context)) return
            checker.post(live, found.followed, started, refresh = true)
        }
        if (live.isEmpty()) {
            LiveWake.stop(context)
            LiveGames.next(context, LiveSchedule.whileIdle(found.mine, found.followed, started))
            return
        }
        // Listen for the phone waking while a game is live (a receiver registered now: Android
        // doesn't deliver screen-on to the manifest).
        LiveWake.start(context)
        live = watch(live, found.followed, started + LiveSchedule.RUN_MS)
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
        start: List<Game>,
        followed: Set<String>,
        until: Long,
    ): List<Game> {
        val context = applicationContext
        val source = checker.source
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
            checker.post(updated, followed, now, refresh = true)
            live = updated.filter { it.state == GameState.Live }
            LiveGames.setLive(context, live)
        }
        return live
    }
}
