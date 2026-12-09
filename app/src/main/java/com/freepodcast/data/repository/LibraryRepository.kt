package com.freepodcast.data.repository

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.room.withTransaction
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.DownloadStatus
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.rss.OpmlParser
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.domain.model.RadioStationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream

/**
 * Single repository owning local persistence (Room), manual RSS/OPML subscriptions,
 * and system [DownloadManager] episode downloads.
 * All multi-item updates (OPML import, DownloadManager status sync) are batched to avoid
 * N+1 queries or external resource calls inside loops.
 */
class LibraryRepository(context: Context) {

    private val appContext = context.applicationContext
    private val db = FreePodcastDatabase.getInstance(appContext)
    private val subscriptionDao = db.subscriptionDao()
    private val episodeDao = db.episodeDao()
    private val downloadDao = db.downloadDao()
    private val httpClient = OkHttpFactory.getClient(appContext)
    private val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun observeSubscriptions(): Flow<List<SubscriptionEntity>> = subscriptionDao.observeAll()

    fun observeRecentEpisodes(limit: Int = 50): Flow<List<EpisodeEntity>> =
        episodeDao.observeRecentUnplayed(limit)

    fun observeEpisodesForSubscription(subscriptionId: Long): Flow<List<EpisodeEntity>> =
        episodeDao.observeBySubscription(subscriptionId)

    fun observeCompletedDownloads(): Flow<List<DownloadEntity>> =
        downloadDao.observeByStatus(DownloadStatus.COMPLETED)

    fun observeDownloadedEpisodes(): Flow<List<EpisodeEntity>> =
        downloadDao.observeDownloadedEpisodes()

    suspend fun getSubscription(id: Long): SubscriptionEntity? = withContext(Dispatchers.IO) {
        subscriptionDao.getById(id)
    }

    suspend fun subscribePodcastRss(feedUrl: String): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = feedUrl.trim()
            val parsed = fetchAndParseFeed(cleanUrl)

            db.withTransaction {
                val subId = subscriptionDao.insert(
                    SubscriptionEntity(
                        sourceType = SourceType.PODCAST,
                        title = parsed.title.ifBlank { cleanUrl },
                        author = parsed.author,
                        description = parsed.description,
                        feedUrl = cleanUrl,
                        artworkUrl = parsed.artworkUrl,
                        websiteUrl = parsed.websiteUrl,
                        lastSyncedAt = System.currentTimeMillis(),
                    ),
                )
                if (subId > 0L && parsed.episodes.isNotEmpty()) {
                    episodeDao.insertNewEpisodes(mapEpisodes(subId, parsed))
                }
                subId
            }
        }
    }

    suspend fun subscribeRadioStation(station: RadioStationResult): Long = withContext(Dispatchers.IO) {
        subscriptionDao.insert(
            SubscriptionEntity(
                sourceType = SourceType.RADIO,
                title = station.title,
                author = station.subtitle,
                feedUrl = station.streamUrl,
                streamUrl = station.streamUrl,
                artworkUrl = station.artworkUrl,
            ),
        )
    }

    suspend fun unsubscribe(subscriptionId: Long) = withContext(Dispatchers.IO) {
        subscriptionDao.deleteById(subscriptionId)
    }

    suspend fun saveEpisodeProgress(
        episodeId: Long,
        positionMs: Long,
        durationMs: Long,
    ) = withContext(Dispatchers.IO) {
        val isPlayed = durationMs > 0L && positionMs >= (durationMs * 0.95).toLong()
        episodeDao.updateProgress(
            episodeId = episodeId,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs,
            isPlayed = isPlayed,
            playedAt = System.currentTimeMillis(),
        )
    }

    suspend fun resolvePlayableUri(episode: EpisodeEntity): String = withContext(Dispatchers.IO) {
        val download = downloadDao.getByEpisodeId(episode.id)
        if (download?.status == DownloadStatus.COMPLETED && !download.localFileUri.isNullOrBlank()) {
            val uri = Uri.parse(download.localFileUri)
            val fileExists = uri.scheme == "file" && uri.path?.let { File(it).exists() } == true
            if (fileExists) return@withContext download.localFileUri
        }
        episode.audioUrl
    }

    suspend fun enqueueDownload(episode: EpisodeEntity) = withContext(Dispatchers.IO) {
        val existing = downloadDao.getByEpisodeId(episode.id)
        if (existing?.status == DownloadStatus.COMPLETED || existing?.status == DownloadStatus.DOWNLOADING) {
            return@withContext
        }

        val targetDir = appContext.getExternalFilesDir(Environment.DIRECTORY_PODCASTS)
            ?: File(appContext.filesDir, "podcasts").apply { mkdirs() }
        val fileName = "ep_${episode.id}_${episode.guid.hashCode().toUInt()}.mp3"
        val destFile = File(targetDir, fileName)

        val request = DownloadManager.Request(Uri.parse(episode.audioUrl))
            .setTitle(episode.title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(false)
            .setAllowedOverRoaming(false)
            .setDestinationUri(Uri.fromFile(destFile))

        val downloadId = downloadManager.enqueue(request)
        downloadDao.upsert(
            DownloadEntity(
                episodeId = episode.id,
                systemDownloadId = downloadId,
                localFileUri = Uri.fromFile(destFile).toString(),
                status = DownloadStatus.DOWNLOADING,
            ),
        )
    }

    /**
     * Reads [DownloadManager] rows in a single pass, loads matching Room records in batched
     * `IN (...)` queries, and writes all diffs in one single transaction.
     */
    suspend fun syncDownloadStatuses() = withContext(Dispatchers.IO) {
        data class SystemDownloadRow(
            val sysId: Long,
            val status: DownloadStatus,
            val totalBytes: Long,
            val downloadedBytes: Long,
        )

        val systemRows = ArrayList<SystemDownloadRow>()
        downloadManager.query(DownloadManager.Query())?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
            val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val downloadedIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            if (idIdx < 0 || statusIdx < 0) return@use

            while (cursor.moveToNext()) {
                val mappedStatus = when (cursor.getInt(statusIdx)) {
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETED
                    DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                    DownloadManager.STATUS_PENDING -> DownloadStatus.QUEUED
                    else -> DownloadStatus.DOWNLOADING
                }
                systemRows.add(
                    SystemDownloadRow(
                        sysId = cursor.getLong(idIdx),
                        status = mappedStatus,
                        totalBytes = if (totalIdx >= 0) cursor.getLong(totalIdx).coerceAtLeast(0L) else 0L,
                        downloadedBytes = if (downloadedIdx >= 0) cursor.getLong(downloadedIdx).coerceAtLeast(0L) else 0L,
                    ),
                )
            }
        }
        if (systemRows.isEmpty()) return@withContext

        val rowBySysId = systemRows.associateBy { it.sysId }
        val existingEntities = rowBySysId.keys.toList()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getBySystemDownloadIds(batch) }

        val now = System.currentTimeMillis()
        val updates = existingEntities.mapNotNull { existing ->
            val sysRow = existing.systemDownloadId?.let(rowBySysId::get) ?: return@mapNotNull null
            if (existing.status == sysRow.status && existing.bytesDownloaded == sysRow.downloadedBytes) {
                return@mapNotNull null
            }
            existing.copy(
                status = sysRow.status,
                bytesTotal = sysRow.totalBytes,
                bytesDownloaded = sysRow.downloadedBytes,
                downloadedAt = if (sysRow.status == DownloadStatus.COMPLETED) {
                    existing.downloadedAt ?: now
                } else {
                    existing.downloadedAt
                },
            )
        }

        if (updates.isNotEmpty()) {
            db.withTransaction {
                downloadDao.upsertAll(updates)
            }
        }
    }

    /**
     * Imports OPML feeds by checking existing subscriptions in one batch, fetching missing
     * feeds with bounded parallelism, and committing all new shows + episodes in one transaction.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun importOpml(inputStream: InputStream): Int = withContext(Dispatchers.IO) {
        val entries = inputStream.use { OpmlParser.parse(it) }
        if (entries.isEmpty()) return@withContext 0

        val existingUrls = entries.map { it.feedUrl }
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> subscriptionDao.getExistingFeedUrls(batch) }
            .toHashSet()

        val pendingEntries = entries.filterNot { it.feedUrl in existingUrls }
        if (pendingEntries.isEmpty()) return@withContext 0

        val importDispatcher = Dispatchers.IO.limitedParallelism(4)
        val fetchedFeeds = coroutineScope {
            pendingEntries.map { entry ->
                async(importDispatcher) {
                    runCatching { entry.feedUrl to fetchAndParseFeed(entry.feedUrl) }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
        if (fetchedFeeds.isEmpty()) return@withContext 0

        val now = System.currentTimeMillis()
        db.withTransaction {
            val newSubs = fetchedFeeds.map { (url, parsed) ->
                SubscriptionEntity(
                    sourceType = SourceType.PODCAST,
                    title = parsed.title.ifBlank { url },
                    author = parsed.author,
                    description = parsed.description,
                    feedUrl = url,
                    artworkUrl = parsed.artworkUrl,
                    websiteUrl = parsed.websiteUrl,
                    lastSyncedAt = now,
                )
            }
            val insertedIds = subscriptionDao.insertAll(newSubs)
            val allEpisodes = ArrayList<EpisodeEntity>()
            insertedIds.forEachIndexed { index, subId ->
                if (subId > 0L) {
                    allEpisodes.addAll(mapEpisodes(subId, fetchedFeeds[index].second))
                }
            }
            if (allEpisodes.isNotEmpty()) {
                episodeDao.insertNewEpisodes(allEpisodes)
            }
            insertedIds.count { it > 0L }
        }
    }

    suspend fun exportOpml(): String = withContext(Dispatchers.IO) {
        val podcasts = subscriptionDao.getByType(SourceType.PODCAST)
        OpmlParser.export(podcasts)
    }

    private fun fetchAndParseFeed(cleanUrl: String): ParsedFeed {
        require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            "URL RSS inválida"
        }
        val request = Request.Builder().url(cleanUrl).build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Error HTTP ${response.code} al leer el feed")
            }
            val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
            bodyStream.use { RssFeedParser.parse(it) }
        }
    }

    private fun mapEpisodes(subscriptionId: Long, parsed: ParsedFeed): List<EpisodeEntity> {
        return parsed.episodes.map { ep ->
            EpisodeEntity(
                subscriptionId = subscriptionId,
                guid = ep.guid,
                title = ep.title,
                descriptionHtml = ep.descriptionHtml,
                audioUrl = ep.audioUrl,
                mimeType = ep.mimeType,
                durationMs = ep.durationMs,
                publishedAt = ep.publishedAt,
                artworkUrl = ep.artworkUrl,
            )
        }
    }

    companion object {
        private const val SQL_BATCH_LIMIT = 500
    }
}
