package com.freepodcast.data.repository

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.room.withTransaction
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSummary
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream

data class PlayableEpisodePayload(
    val episode: EpisodeEntity,
    val showTitle: String,
    val playableUri: String,
)

/**
 * Single repository owning local persistence (Room), manual RSS/OPML subscriptions,
 * radio favorites, and system [DownloadManager] episode storage management.
 *
 * Uses lightweight [EpisodeSummary] projections for lists, targeted [DownloadManager.Query.setFilterById]
 * lookups, and chunked parallel batching for OPML imports and SQL writes.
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

    fun observeFavoriteRadioUrls(): Flow<Set<String>> =
        subscriptionDao.observeFavoriteRadioUrls().map { it.toSet() }

    fun observeRecentEpisodes(limit: Int = 50): Flow<List<EpisodeSummary>> =
        episodeDao.observeRecentUnplayedSummaries(limit)

    fun observeEpisodesForSubscription(
        subscriptionId: Long,
        limit: Int = 200,
    ): Flow<List<EpisodeSummary>> = episodeDao.observeSummariesBySubscription(subscriptionId, limit)

    fun observeDownloadedEpisodeItems(): Flow<List<DownloadedEpisodeItem>> =
        downloadDao.observeDownloadedEpisodeItems()

    suspend fun getPlayableEpisodePayload(
        episodeId: Long,
        fallbackShowTitle: String? = null,
    ): PlayableEpisodePayload? = withContext(Dispatchers.IO) {
        val episode = episodeDao.getById(episodeId) ?: return@withContext null
        val download = downloadDao.getByEpisodeId(episodeId)
        val playableUri = if (download?.status == DownloadStatus.COMPLETED && !download.localFileUri.isNullOrBlank()) {
            val uri = Uri.parse(download.localFileUri)
            val fileExists = uri.scheme == "file" && uri.path?.let { File(it).exists() } == true
            if (fileExists) download.localFileUri else episode.audioUrl
        } else {
            episode.audioUrl
        }
        val showTitle = fallbackShowTitle
            ?: subscriptionDao.getById(episode.subscriptionId)?.title
            ?: "Podcast"
        PlayableEpisodePayload(episode = episode, showTitle = showTitle, playableUri = playableUri)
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
                    mapEpisodes(subId, parsed).chunked(EPISODE_INSERT_BATCH_SIZE).forEach { batch ->
                        episodeDao.insertNewEpisodes(batch)
                    }
                }
                subId
            }
        }
    }

    suspend fun toggleRadioFavoriteFromDirectory(station: RadioStationResult): Boolean =
        withContext(Dispatchers.IO) {
            val existing = subscriptionDao.getByFeedUrl(station.streamUrl)
            if (existing != null) {
                val next = !existing.isFavorite
                subscriptionDao.setFavorite(existing.id, next)
                next
            } else {
                subscriptionDao.insert(
                    SubscriptionEntity(
                        sourceType = SourceType.RADIO,
                        title = station.title,
                        author = station.subtitle,
                        feedUrl = station.streamUrl,
                        streamUrl = station.streamUrl,
                        artworkUrl = station.artworkUrl,
                        isFavorite = true,
                    ),
                )
                true
            }
        }

    suspend fun setFavorite(subscriptionId: Long, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        subscriptionDao.setFavorite(subscriptionId, isFavorite)
    }

    suspend fun setAutoCleanup(subscriptionId: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        subscriptionDao.setAutoCleanup(subscriptionId, enabled)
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

    suspend fun enqueueDownload(episode: EpisodeSummary) = withContext(Dispatchers.IO) {
        val existing = downloadDao.getByEpisodeId(episode.id)
        if (existing?.status == DownloadStatus.COMPLETED || existing?.status == DownloadStatus.DOWNLOADING) {
            return@withContext
        }

        val targetDir = appContext.getExternalFilesDir(Environment.DIRECTORY_PODCASTS)
            ?: File(appContext.filesDir, "podcasts").apply { mkdirs() }
        val fileName = "ep_${episode.id}_${episode.audioUrl.hashCode().toUInt()}.mp3"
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

    suspend fun deleteDownload(episodeId: Long) = withContext(Dispatchers.IO) {
        val entity = downloadDao.getByEpisodeId(episodeId) ?: return@withContext
        deleteLocalFiles(listOf(entity))
        downloadDao.deleteByEpisodeIds(listOf(episodeId))
    }

    suspend fun deletePlayedDownloads(): Int = withContext(Dispatchers.IO) {
        val played = downloadDao.getAllPlayedCompletedDownloads()
        if (played.isEmpty()) return@withContext 0
        deleteDownloadsBatch(played)
    }

    suspend fun deleteAllDownloads(): Int = withContext(Dispatchers.IO) {
        val all = downloadDao.getAllCompleted()
        if (all.isEmpty()) return@withContext 0
        deleteDownloadsBatch(all)
    }

    private suspend fun deleteDownloadsBatch(targets: List<DownloadEntity>): Int {
        deleteLocalFiles(targets)
        val ids = targets.map { it.episodeId }
        db.withTransaction {
            ids.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                downloadDao.deleteByEpisodeIds(batch)
            }
        }
        return targets.size
    }

    private fun deleteLocalFiles(targets: List<DownloadEntity>) {
        for (download in targets) {
            download.localFileUri?.let { uriString ->
                val uri = Uri.parse(uriString)
                if (uri.scheme == "file") {
                    uri.path?.let { File(it).delete() }
                }
            }
        }
    }

    /**
     * Queries Room first for active (`QUEUED`/`DOWNLOADING`) download IDs, then asks
     * [DownloadManager] only for those specific IDs in chunks instead of scanning full history.
     */
    suspend fun syncDownloadStatuses() = withContext(Dispatchers.IO) {
        val activeIds = downloadDao.getActiveSystemDownloadIds()
        if (activeIds.isEmpty()) return@withContext

        data class SystemDownloadRow(
            val sysId: Long,
            val status: DownloadStatus,
            val totalBytes: Long,
            val downloadedBytes: Long,
        )

        val systemRows = ArrayList<SystemDownloadRow>(activeIds.size)
        for (idChunk in activeIds.chunked(DOWNLOAD_MANAGER_QUERY_CHUNK)) {
            val query = DownloadManager.Query().setFilterById(*idChunk.toLongArray())
            downloadManager.query(query)?.use { cursor ->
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
        }
        if (systemRows.isEmpty()) return@withContext

        val rowBySysId = systemRows.associateBy { it.sysId }
        val existingEntities = rowBySysId.keys.toList()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getBySystemDownloadIds(batch) }

        val now = System.currentTimeMillis()
        val updates = existingEntities.mapNotNull { existing ->
            val sysRow = existing.systemDownloadId?.let(rowBySysId::get) ?: return@mapNotNull null
            val resolvedTotalBytes = when {
                sysRow.totalBytes > 0L -> sysRow.totalBytes
                sysRow.status == DownloadStatus.COMPLETED -> resolveLocalFileSize(existing.localFileUri)
                else -> 0L
            }
            if (existing.status == sysRow.status &&
                existing.bytesDownloaded == sysRow.downloadedBytes &&
                existing.bytesTotal == resolvedTotalBytes
            ) {
                return@mapNotNull null
            }
            existing.copy(
                status = sysRow.status,
                bytesTotal = resolvedTotalBytes,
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
                updates.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                    downloadDao.upsertAll(batch)
                }
            }
        }
    }

    private fun resolveLocalFileSize(localFileUri: String?): Long {
        if (localFileUri.isNullOrBlank()) return 0L
        val uri = Uri.parse(localFileUri)
        if (uri.scheme != "file") return 0L
        return uri.path?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
    }

    /**
     * Imports OPML feeds in bounded chunks (`FEED_CHUNK_SIZE = 8`, `limitedParallelism(4)`)
     * so large OPML files never hold all parsed XML trees in RAM at once, committing each chunk
     * in a single Room transaction with sub-chunked episode inserts.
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
        var importedTotal = 0
        val now = System.currentTimeMillis()

        for (chunk in pendingEntries.chunked(FEED_CHUNK_SIZE)) {
            val fetchedFeeds = coroutineScope {
                chunk.map { entry ->
                    async(importDispatcher) {
                        runCatching { entry.feedUrl to fetchAndParseFeed(entry.feedUrl) }.getOrNull()
                    }
                }.awaitAll().filterNotNull()
            }
            if (fetchedFeeds.isEmpty()) continue

            importedTotal += db.withTransaction {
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
                val chunkEpisodes = ArrayList<EpisodeEntity>()
                insertedIds.forEachIndexed { index, subId ->
                    if (subId > 0L) {
                        chunkEpisodes.addAll(mapEpisodes(subId, fetchedFeeds[index].second))
                    }
                }
                chunkEpisodes.chunked(EPISODE_INSERT_BATCH_SIZE).forEach { batch ->
                    episodeDao.insertNewEpisodes(batch)
                }
                insertedIds.count { it > 0L }
            }
        }
        importedTotal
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
        private const val DOWNLOAD_MANAGER_QUERY_CHUNK = 200
        private const val FEED_CHUNK_SIZE = 8
        private const val EPISODE_INSERT_BATCH_SIZE = 250
    }
}
