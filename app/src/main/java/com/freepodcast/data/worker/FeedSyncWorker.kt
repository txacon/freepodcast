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
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Batched background RSS refresh + auto-cleanup worker.
 * - Processes feeds in bounded chunks (`FEED_CHUNK_SIZE = 8`, `limitedParallelism(4)`) so
 *   parsed XML episodes do not accumulate unboundedly in RAM across large subscription lists.
 * - Commits each chunk's episodes (in sub-chunks of 250) and metadata in a single Room WAL transaction.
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
        val autoDownloadEpisodeIds = ArrayList<Long>()

        for (feedChunk in podcasts.chunked(FEED_CHUNK_SIZE)) {
            val fetchResults = coroutineScope {
                feedChunk.map { sub ->
                    async(syncDispatcher) {
                        fetchSingleFeed(httpClient, sub)
                    }
                }.awaitAll()
            }

            if (fetchResults.any { it is FetchResult.TransientError }) {
                anyTransientError = true
            }

            val updatedFeeds = fetchResults.filterIsInstance<FetchResult.Updated>()
            if (updatedFeeds.isNotEmpty()) {
                val autoDownloadSubIds = updatedFeeds
                    .asSequence()
                    .filter { it.subscription.autoDownloadNew }
                    .map { it.subscription.id }
                    .toHashSet()

                val chunkEpisodes = updatedFeeds.flatMap { result ->
                    result.parsed.episodes.map { ep ->
                        EpisodeEntity(
                            subscriptionId = result.subscription.id,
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
                }

                val chunkAutoDownloadIds = db.withTransaction {
                    val episodeDao = db.episodeDao()
                    val newestInsertedBySub = HashMap<Long, Pair<Long, Long>>()
                    chunkEpisodes.chunked(EPISODE_INSERT_BATCH_SIZE).forEach { batch ->
                        val insertedRowIds = episodeDao.insertNewEpisodes(batch)
                        if (autoDownloadSubIds.isNotEmpty()) {
                            insertedRowIds.forEachIndexed { index, rowId ->
                                if (rowId > 0L) {
                                    val ep = batch[index]
                                    if (ep.subscriptionId in autoDownloadSubIds) {
                                        val currentBest = newestInsertedBySub[ep.subscriptionId]
                                        if (currentBest == null || ep.publishedAt > currentBest.first) {
                                            newestInsertedBySub[ep.subscriptionId] = ep.publishedAt to rowId
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val subDao = db.subscriptionDao()
                    for (item in updatedFeeds) {
                        subDao.updateSyncMetadata(
                            id = item.subscription.id,
                            title = item.parsed.title.ifBlank { item.subscription.title },
                            author = item.parsed.author.ifBlank { item.subscription.author },
                            description = item.parsed.description.ifBlank { item.subscription.description },
                            artworkUrl = item.parsed.artworkUrl,
                            websiteUrl = item.parsed.websiteUrl,
                            etag = item.etag,
                            lastModified = item.lastModified,
                            syncedAt = now,
                        )
                    }
                    newestInsertedBySub.values.map { it.second }
                }
                autoDownloadEpisodeIds.addAll(chunkAutoDownloadIds)
            }
        }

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

    private fun fetchSingleFeed(
        httpClient: OkHttpClient,
        sub: SubscriptionEntity,
    ): FetchResult {
        val requestBuilder = Request.Builder().url(sub.feedUrl)
        sub.httpEtag?.let { requestBuilder.header("If-None-Match", it) }
        sub.httpLastModified?.let { requestBuilder.header("If-Modified-Since", it) }

        return try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                when {
                    response.code == 304 -> FetchResult.Unchanged
                    response.isSuccessful -> {
                        val bodyStream = response.body?.byteStream() ?: return@use FetchResult.TransientError
                        val parsed = bodyStream.use { RssFeedParser.parse(it) }
                        FetchResult.Updated(
                            subscription = sub,
                            parsed = parsed,
                            etag = response.header("ETag"),
                            lastModified = response.header("Last-Modified"),
                        )
                    }
                    response.code >= 500 -> FetchResult.TransientError
                    else -> FetchResult.PermanentSkip
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FetchResult.TransientError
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

    private sealed interface FetchResult {
        data object Unchanged : FetchResult
        data object TransientError : FetchResult
        data object PermanentSkip : FetchResult
        data class Updated(
            val subscription: SubscriptionEntity,
            val parsed: ParsedFeed,
            val etag: String?,
            val lastModified: String?,
        ) : FetchResult
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "freepodcast_batched_feed_sync"
        private const val MAX_CONCURRENT_FEEDS = 4
        private const val FEED_CHUNK_SIZE = 8
        private const val EPISODE_INSERT_BATCH_SIZE = 250
        private const val MAX_EPISODES_PER_PODCAST = 250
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
