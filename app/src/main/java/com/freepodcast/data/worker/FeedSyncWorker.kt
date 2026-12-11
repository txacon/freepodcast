package com.freepodcast.data.worker

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.rss.ParsedChannelHeader
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.data.remote.rss.RssParseOptions
import com.freepodcast.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.getOrElse
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Streaming background RSS refresh + auto-cleanup worker.
 * - Uses a bounded Producer–Consumer pipeline (`MAX_CONCURRENT_FEEDS = 3`, `Channel(capacity = 4)`)
 *   with incremental known-GUID early stop (`KNOWN_GUID_WINDOW = 30`, `CONSECUTIVE_KNOWN_TO_STOP = 5`)
 *   so parsed XML episodes never accumulate unboundedly in RAM across large subscription lists.
 * - Single consumer writes 64-episode batches and sync metadata sequentially without WAL contention.
 */
class FeedSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val db = FreePodcastDatabase.getInstance(applicationContext)
        val httpClient = OkHttpFactory.getClient(applicationContext)

        val podcasts = db.subscriptionDao().getByType(SourceType.PODCAST)
        val now = System.currentTimeMillis()
        val syncDispatcher = Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_FEEDS)
        var anyTransientError = false
        val newestInsertedBySub = HashMap<Long, Pair<Long, Long>>()

        if (podcasts.isNotEmpty()) {
            val channel = Channel<SyncEvent>(capacity = SYNC_CHANNEL_CAPACITY)
            coroutineScope {
                val producersJob = launch {
                    try {
                        coroutineScope {
                            for (sub in podcasts) {
                                launch(syncDispatcher) {
                                    fetchAndStreamFeed(httpClient, db, sub, channel)
                                }
                            }
                        }
                    } finally {
                        channel.close()
                    }
                }

                val episodeDao = db.episodeDao()
                val subDao = db.subscriptionDao()

                try {
                    for (event in channel) {
                        when (event) {
                            is SyncEvent.EpisodeBatch -> {
                                val insertedRowIds = episodeDao.insertNewEpisodes(event.episodes)
                                if (event.subscription.autoDownloadNew) {
                                    insertedRowIds.forEachIndexed { index, rowId ->
                                        if (rowId > 0L) {
                                            val ep = event.episodes[index]
                                            val currentBest = newestInsertedBySub[event.subscription.id]
                                            if (currentBest == null || ep.publishedAt > currentBest.first) {
                                                newestInsertedBySub[event.subscription.id] = ep.publishedAt to rowId
                                            }
                                        }
                                    }
                                }
                            }
                            is SyncEvent.FeedCompleted -> {
                                subDao.updateSyncMetadata(
                                    id = event.subscription.id,
                                    title = event.header.title.ifBlank { event.subscription.title },
                                    author = event.header.author.ifBlank { event.subscription.author },
                                    description = event.header.description.ifBlank { event.subscription.description },
                                    artworkUrl = event.header.artworkUrl,
                                    websiteUrl = event.header.websiteUrl,
                                    etag = event.etag,
                                    lastModified = event.lastModified,
                                    syncedAt = now,
                                )
                            }
                            SyncEvent.TransientError -> {
                                anyTransientError = true
                            }
                        }
                    }
                } finally {
                    channel.cancel()
                    producersJob.cancel()
                }
            }
        }

        val autoDownloadEpisodeIds = newestInsertedBySub.values.map { it.second }
        if (autoDownloadEpisodeIds.isNotEmpty()) {
            val repo = LibraryRepository(applicationContext)
            for (episodeId in autoDownloadEpisodeIds) {
                runCatching { repo.enqueueDownloadById(episodeId) }
            }
        }

        cleanupPlayedDownloads(db)

        db.withTransaction {
            val episodeDao = db.episodeDao()
            for (podcast in podcasts) {
                episodeDao.pruneOldEpisodes(podcast.id, MAX_EPISODES_PER_PODCAST)
            }
        }
        db.performMaintenance()

        if (anyTransientError) Result.retry() else Result.success()
    }

    private suspend fun fetchAndStreamFeed(
        httpClient: OkHttpClient,
        db: FreePodcastDatabase,
        sub: SubscriptionEntity,
        channel: SendChannel<SyncEvent>,
    ) {
        try {
            val requestBuilder = Request.Builder().url(sub.feedUrl)
            sub.httpEtag?.let { requestBuilder.header("If-None-Match", it) }
            sub.httpLastModified?.let { requestBuilder.header("If-Modified-Since", it) }

            val call = httpClient.newCall(requestBuilder.build())
            call.execute().use { response ->
                when {
                    response.code == 304 -> return
                    response.isSuccessful -> {
                        val bodyStream = response.body?.byteStream()
                        if (bodyStream == null) {
                            channel.send(SyncEvent.TransientError)
                            return
                        }
                        val knownGuids = db.episodeDao()
                            .getRecentGuids(sub.id, KNOWN_GUID_WINDOW)
                            .toHashSet()
                        val etag = response.header("ETag")
                        val lastModified = response.header("Last-Modified")
                        val summary = bodyStream.use { stream ->
                            RssFeedParser.parseStreaming(
                                inputStream = stream,
                                options = RssParseOptions(
                                    maxEpisodes = MAX_EPISODES_PER_PODCAST,
                                    batchSize = EPISODE_STREAM_BATCH_SIZE,
                                    maxDescriptionChars = MAX_DESCRIPTION_CHARS,
                                    stopOnKnownGuids = knownGuids,
                                    consecutiveKnownToStop = CONSECUTIVE_KNOWN_TO_STOP,
                                ),
                                onEpisodeBatch = { batch ->
                                    val entities = batch.map { ep ->
                                        EpisodeEntity(
                                            subscriptionId = sub.id,
                                            guid = ep.guid,
                                            title = ep.title,
                                            descriptionHtml = ep.descriptionHtml,
                                            audioUrl = ep.audioUrl,
                                            mimeType = ep.mimeType,
                                            durationMs = ep.durationMs,
                                            publishedAt = ep.publishedAt,
                                            artworkUrl = ep.artworkUrl,
                                            chaptersUrl = ep.chaptersUrl,
                                        )
                                    }
                                    channel.trySend(SyncEvent.EpisodeBatch(sub, entities)).getOrElse {
                                        runBlocking { channel.send(SyncEvent.EpisodeBatch(sub, entities)) }
                                    }
                                },
                            ).also { sum ->
                                if (sum.stoppedEarly) {
                                    runCatching { call.cancel() }
                                }
                            }
                        }
                        channel.send(
                            SyncEvent.FeedCompleted(
                                subscription = sub,
                                header = summary.header,
                                etag = etag,
                                lastModified = lastModified,
                            ),
                        )
                    }
                    response.code >= 500 -> channel.send(SyncEvent.TransientError)
                    else -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            runCatching { channel.send(SyncEvent.TransientError) }
        }
    }

    private suspend fun cleanupPlayedDownloads(db: FreePodcastDatabase) {
        val downloadDao = db.downloadDao()
        val cleanupTargets = downloadDao.getEligibleForAutoCleanup()
        if (cleanupTargets.isEmpty()) return

        for (download in cleanupTargets) {
            download.localFileUri?.let { uriString ->
                val uri = Uri.parse(uriString)
                if (uri.scheme == "file") {
                    uri.path?.let { File(it).delete() }
                }
            }
        }

        val episodeIds = cleanupTargets.map { it.episodeId }
        db.withTransaction {
            episodeIds.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                downloadDao.deleteByEpisodeIds(batch)
            }
        }
    }

    private sealed interface SyncEvent {
        data class EpisodeBatch(
            val subscription: SubscriptionEntity,
            val episodes: List<EpisodeEntity>,
        ) : SyncEvent

        data class FeedCompleted(
            val subscription: SubscriptionEntity,
            val header: ParsedChannelHeader,
            val etag: String?,
            val lastModified: String?,
        ) : SyncEvent

        data object TransientError : SyncEvent
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "freepodcast_batched_feed_sync"
        private const val MAX_CONCURRENT_FEEDS = 3
        private const val SYNC_CHANNEL_CAPACITY = 4
        private const val EPISODE_STREAM_BATCH_SIZE = 64
        private const val MAX_EPISODES_PER_PODCAST = 250
        private const val MAX_DESCRIPTION_CHARS = 30_720
        private const val KNOWN_GUID_WINDOW = 30
        private const val CONSECUTIVE_KNOWN_TO_STOP = 5
        private const val SQL_BATCH_LIMIT = 500

        fun schedulePeriodicSync(context: Context) {
            val current = AppSettingsRepository.getInstance(context).settings.value
            applyScheduleInternal(
                context = context,
                intervalHours = current.syncIntervalHours,
                wifiOnly = current.wifiOnlyDownloadsAndSync,
                existingPolicy = ExistingPeriodicWorkPolicy.KEEP,
            )
        }

        fun applySchedule(context: Context, intervalHours: Int, wifiOnly: Boolean) {
            applyScheduleInternal(
                context = context,
                intervalHours = intervalHours,
                wifiOnly = wifiOnly,
                existingPolicy = ExistingPeriodicWorkPolicy.UPDATE,
            )
        }

        private fun applyScheduleInternal(
            context: Context,
            intervalHours: Int,
            wifiOnly: Boolean,
            existingPolicy: ExistingPeriodicWorkPolicy,
        ) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (intervalHours <= 0) {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<FeedSyncWorker>(
                intervalHours.toLong(),
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                existingPolicy,
                request,
            )
        }
    }
}
