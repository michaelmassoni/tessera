package io.github.michaelmassoni.tessera.podcasts.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import io.github.michaelmassoni.tessera.podcasts.R
import io.github.michaelmassoni.tessera.podcasts.engine.Ids
import io.github.michaelmassoni.tessera.podcasts.podcasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/** Downloaded episodes: in the app's own external folder, one file per episode. */
object Downloads {
    const val TAG = "download"
    const val KEY_EPISODE = "episode"
    const val KEY_PROGRESS = "progress"
    const val CHANNEL = "downloads"

    private const val EPISODE_TAG = "episode:"

    fun dir(context: Context): File =
        (context.getExternalFilesDir(Environment.DIRECTORY_PODCASTS) ?: File(context.filesDir, "downloads")).also { it.mkdirs() }

    fun file(
        context: Context,
        name: String,
    ) = File(dir(context), name)

    private fun workName(episodeId: String) = "download-$episodeId"

    /** Downloads [episodeId]: a tap ([manual]) may use mobile data if Settings allow it; automatic ones wait for Wi-Fi. */
    fun enqueue(
        context: Context,
        episodeId: String,
        manual: Boolean,
    ) {
        val network = if (manual && Prefs.mobileDownloads(context)) NetworkType.CONNECTED else NetworkType.UNMETERED
        val request =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_EPISODE to episodeId))
                .setConstraints(
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(network)
                        .setRequiresStorageNotLow(true)
                        .build(),
                ).addTag(TAG)
                .addTag(EPISODE_TAG + episodeId)
                .addTag(showTag(Ids.showOf(episodeId)))
                .apply { if (manual) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(episodeId), ExistingWorkPolicy.KEEP, request)
    }

    /** Stops [episodeId]'s download and deletes what had arrived. */
    suspend fun cancel(
        context: Context,
        episodeId: String,
    ) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(episodeId)).await()
        discardPartials(context, PartialFile.baseName(episodeId) + ".")
    }

    /** [cancel], for every episode of [showId]. */
    suspend fun cancelShow(
        context: Context,
        showId: String,
    ) {
        WorkManager.getInstance(context).cancelAllWorkByTag(showTag(showId)).await()
        discardPartials(context, PartialFile.baseName("$showId:"))
    }

    /** A download still running deletes its own (see [DownloadWorker]), so this is for those that were waiting. */
    private suspend fun discardPartials(
        context: Context,
        prefix: String,
    ) = withContext(Dispatchers.IO) {
        PartialFile.partials(names(context)).filter { it.startsWith(prefix) }.forEach { file(context, it).delete() }
    }

    /** Deletes partial files no waiting or running download will carry on. */
    suspend fun cleanUp(context: Context) =
        withContext(Dispatchers.IO) {
            // Listed before asking what's queued: a download that starts in between keeps its file.
            val names = names(context)
            if (PartialFile.partials(names).isEmpty()) return@withContext
            val queued =
                WorkManager
                    .getInstance(context)
                    .getWorkInfosByTagFlow(TAG)
                    .first()
                    .filterNot { it.state.isFinished }
                    .mapNotNull(::episodeOf)
                    .toSet()
            PartialFile.leftovers(names, queued).forEach { file(context, it).delete() }
        }

    /** Which episode a download is for. */
    fun episodeOf(info: WorkInfo): String? = info.tags.firstOrNull { it.startsWith(EPISODE_TAG) }?.removePrefix(EPISODE_TAG)

    private fun names(context: Context): List<String> = dir(context).list().orEmpty().toList()

    /** One download at a time writes an episode's files: a cancelled one may still be stopping when the next starts. */
    internal fun lock(episodeId: String): Mutex = locks.getOrPut(episodeId) { Mutex() }

    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun showTag(showId: String) = "show:$showId"

    /** Deletes the episode's download, if any. */
    fun delete(
        context: Context,
        store: PodcastStore,
        episodeId: String,
    ) {
        val name =
            store.library.value
                .state(episodeId)
                .download ?: return
        file(context, name).delete()
        store.update { lib -> lib.withState(episodeId) { it.copy(download = null) } }
    }

    /** The playable file for [episodeId], or null (not downloaded, or the file has gone). */
    fun playable(
        context: Context,
        store: PodcastStore,
        episodeId: String,
    ): File? {
        val name =
            store.library.value
                .state(episodeId)
                .download ?: return null
        val file = file(context, name)
        if (file.exists()) return file
        store.update { lib -> lib.withState(episodeId) { it.copy(download = null) } }
        return null
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** A file name for the download: the episode id (safe for files) and the audio's extension. */
    fun fileName(
        episodeId: String,
        audioUrl: String,
        type: String?,
    ): String {
        val fromUrl =
            audioUrl
                .substringBefore('?')
                .substringAfterLast('/')
                .substringAfterLast('.', "")
                .lowercase()
        val ext =
            fromUrl.takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }
                ?: when (type) {
                    "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
                    "audio/ogg" -> "ogg"
                    "audio/opus" -> "opus"
                    "video/mp4" -> "mp4"
                    else -> "mp3"
                }
        return PartialFile.baseName(episodeId) + "." + ext
    }
}

/** Downloads one episode, showing its progress in a notification. Retries when the connection drops. */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    private val episodeId = inputData.getString(Downloads.KEY_EPISODE).orEmpty()

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0)

    private fun foreground(percent: Int): ForegroundInfo {
        val store = applicationContext.podcasts.store
        val title = store.episode(episodeId)?.title ?: applicationContext.getString(R.string.downloading)
        val notification =
            NotificationCompat
                .Builder(applicationContext, Downloads.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(applicationContext.getString(R.string.downloading))
                .setProgress(100, percent, percent == 0)
                .setOngoing(true)
                .setSilent(true)
                .addAction(
                    0,
                    applicationContext.getString(R.string.cancel),
                    WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
                ).build()
        return ForegroundInfo(episodeId.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    override suspend fun doWork(): Result {
        val podcasts = applicationContext.podcasts
        val store = podcasts.store
        val episode = store.episode(episodeId) ?: return Result.failure()
        if (store.library.value
                .state(episodeId)
                .download != null
        ) {
            return Result.success()
        }
        Downloads.ensureChannel(applicationContext)
        val _ = runCatching { setForeground(foreground(0)) }
        val name = Downloads.fileName(episodeId, episode.audioUrl, episode.audioType)
        return withContext(Dispatchers.IO) {
            Downloads.lock(episodeId).withLock { download(episode.audioUrl, name) }
        }
    }

    private suspend fun download(
        url: String,
        name: String,
    ): Result {
        val partial = PartialFile(Downloads.file(applicationContext, name))
        return try {
            showProgress(partial.percent(url))
            ResumableDownload(Net.client).fetch(url, partial, ::showProgress)
            partial.finish()
            applicationContext.podcasts.store.update { lib -> lib.withState(episodeId) { it.copy(download = name) } }
            Result.success()
        } catch (e: CancellationException) {
            // Stopped by the system, it carries on later. Cancelled (in the app or the notification), it doesn't.
            if (stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) partial.discard()
            throw e
        } catch (_: IOException) {
            if (runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                partial.discard()
                Result.failure()
            }
        }
    }

    private suspend fun showProgress(percent: Int) {
        setProgress(workDataOf(Downloads.KEY_EPISODE to episodeId, Downloads.KEY_PROGRESS to percent))
        val _ = runCatching { setForeground(foreground(percent)) }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
