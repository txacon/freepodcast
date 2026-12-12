package com.freepodcast.data.repository

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import coil3.SingletonImageLoader
import com.freepodcast.core.diagnostics.DiagnosticLogBuffer
import com.freepodcast.core.diagnostics.EmptyFeedException
import com.freepodcast.core.diagnostics.UserErrorMapper
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.core.security.CryptoHash
import com.freepodcast.core.security.FeedAuthCredential
import com.freepodcast.core.security.FeedAuthType
import com.freepodcast.core.security.PrivateFeedAuthStore
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.util.LocalSearchQuerySanitizer
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.DownloadStatus
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.PlaybackQueueEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.rss.OpmlParser
import com.freepodcast.data.remote.rss.ParsedChannelHeader
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.data.remote.rss.RssParseOptions
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.playback.EpisodePlaybackBoundsPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream

data class PlayableEpisodePayload(
    val episode: EpisodeEntity,
    val showTitle: String,
    val playableUri: String,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
)

data class ActiveDownloadProgress(
    val episodeId: Long,
    val bytesDownloaded: Long,
    val bytesTotal: Long,
    val bytesPerSecond: Long = 0L,
    val status: DownloadStatus = DownloadStatus.DOWNLOADING,
)

/**
 * Single repository owning local persistence (Room), manual RSS/OPML subscriptions,
 * radio favorites, and system [DownloadManager] episode storage management.
 *
 * Uses lightweight [EpisodeSummary] projections for lists, targeted [DownloadManager.Query.setFilterById]
 * lookups, and bounded streaming Producer–Consumer pipelines for RSS/OPML ingestion and SQL writes.
 */
class LibraryRepository(context: Context) {

    private val appContext = context.applicationContext
    private val db = FreePodcastDatabase.getInstance(appContext)
    private val subscriptionDao = db.subscriptionDao()
    private val episodeDao = db.episodeDao()
    private val downloadDao = db.downloadDao()
    private val playbackQueueDao = db.playbackQueueDao()
    private val listeningHistoryDao = db.listeningHistoryDao()
    private val bookmarkDao = db.bookmarkDao()
    private val httpClient by lazy { OkHttpFactory.getClient(appContext) }
    private val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private data class SystemDownloadRow(
        val sysId: Long,
        val status: DownloadStatus,
        val totalBytes: Long,
        val downloadedBytes: Long,
    )

    private sealed interface SubscribeStreamEvent {
        data class Batch(
            val header: ParsedChannelHeader,
            val episodes: List<ParsedEpisode>,
        ) : SubscribeStreamEvent
    }

    private sealed interface RefreshStreamEvent {
        data class Batch(
            val episodes: List<EpisodeEntity>,
        ) : RefreshStreamEvent

        data class Completed(
            val header: ParsedChannelHeader,
            val etag: String?,
            val lastModified: String?,
        ) : RefreshStreamEvent
    }

    private data class PreparedOpmlEntry(
        val cleanUrl: String,
        val isPrivate: Boolean,
        val savedCredential: Boolean,
    )

    private sealed interface OpmlImportEvent {
        data class EpisodeBatch(
            val feedUrl: String,
            val isPrivate: Boolean,
            val header: ParsedChannelHeader?,
            val episodes: List<ParsedEpisode>,
        ) : OpmlImportEvent
    }

    fun observeSubscriptions(): Flow<List<SubscriptionEntity>> = subscriptionDao.observeAll()

    suspend fun loadSubscriptionEpisodesPage(
        subscriptionId: Long,
        sortOrder: EpisodeSortOrder,
        pageSize: Int = 30,
        offset: Int = 0,
    ): List<EpisodeSummary> = withContext(Dispatchers.IO) {
        when (sortOrder) {
            EpisodeSortOrder.NEWEST -> episodeDao.getSubscriptionEpisodesNewest(subscriptionId, pageSize, offset)
            EpisodeSortOrder.OLDEST -> episodeDao.getSubscriptionEpisodesOldest(subscriptionId, pageSize, offset)
            EpisodeSortOrder.SHORTEST -> episodeDao.getSubscriptionEpisodesShortest(subscriptionId, pageSize, offset)
            EpisodeSortOrder.UNPLAYED_FIRST ->
                episodeDao.getSubscriptionEpisodesUnplayedFirst(subscriptionId, pageSize, offset)
        }
    }

    suspend fun loadRecentUnplayedPage(
        pageSize: Int = 30,
        offset: Int = 0,
    ): List<RecentEpisodeItem> = withContext(Dispatchers.IO) {
        episodeDao.getRecentUnplayedPage(pageSize, offset)
    }

    fun observeContinueListening(limit: Int = 8): Flow<List<RecentEpisodeItem>> =
        episodeDao.observeInProgressEpisodes(
            minPositionMs = EpisodePlaybackBoundsPolicy.CONTINUE_LISTENING_MIN_POSITION_MS,
            limit = limit,
        )

    suspend fun searchLocalEpisodes(
        query: String,
        limit: Int = 40,
    ): List<RecentEpisodeItem> = withContext(Dispatchers.IO) {
        val likePattern = LocalSearchQuerySanitizer.toSqlLikePattern(query)
            ?: return@withContext emptyList()
        episodeDao.searchLocalEpisodes(likePattern, limit)
    }

    fun observeActiveDownloadEpisodeIds(): Flow<Set<Long>> =
        downloadDao.observeActiveDownloadEpisodeIds().map { it.toSet() }

    fun observeDownloadedEpisodeItems(): Flow<List<DownloadedEpisodeItem>> =
        downloadDao.observeDownloadedEpisodeItems()

    fun observeQueue(): Flow<List<QueueEpisodeItem>> = playbackQueueDao.observeQueueItems()

    suspend fun getQueuePayloads(): List<PlayableEpisodePayload> = withContext(Dispatchers.IO) {
        val orderedEpisodeIds = playbackQueueDao.getEpisodeIds()
        if (orderedEpisodeIds.isEmpty()) return@withContext emptyList()

        val episodesById = orderedEpisodeIds
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> episodeDao.getEpisodesByIds(batch) }
            .associateBy { it.id }

        val subscriptionIds = episodesById.values.map { it.subscriptionId }.distinct()
        val subscriptionsById = subscriptionIds
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> subscriptionDao.getByIds(batch) }
            .associateBy { it.id }

        val completedDownloadsByEpisodeId = orderedEpisodeIds
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getCompletedByEpisodeIds(batch) }
            .associateBy { it.episodeId }

        orderedEpisodeIds.mapNotNull { episodeId ->
            val episode = episodesById[episodeId] ?: return@mapNotNull null
            val playableUri = resolvePlayableUri(episode, completedDownloadsByEpisodeId[episodeId])
            val sub = subscriptionsById[episode.subscriptionId]
            val showTitle = sub?.title ?: "Podcast"
            PlayableEpisodePayload(
                episode = episode,
                showTitle = showTitle,
                playableUri = playableUri,
                skipIntroSec = sub?.skipIntroSec ?: 0,
                skipOutroSec = sub?.skipOutroSec ?: 0,
            )
        }
    }

    suspend fun appendToQueue(episodeId: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val current = playbackQueueDao.getEpisodeIds()
            if (episodeId in current) return@withTransaction
            writeQueueIds(current + episodeId)
        }
    }

    suspend fun insertNextInQueue(episodeId: Long, afterEpisodeId: Long?) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val current = playbackQueueDao.getEpisodeIds()
                .filterNot { it == episodeId }
                .toMutableList()
            val insertIndex = if (afterEpisodeId != null) {
                val anchorIndex = current.indexOf(afterEpisodeId)
                if (anchorIndex >= 0) anchorIndex + 1 else 0
            } else {
                0
            }
            current.add(insertIndex, episodeId)
            writeQueueIds(current)
        }
    }

    suspend fun moveQueueItem(fromIndex: Int, toIndex: Int) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val current = playbackQueueDao.getEpisodeIds().toMutableList()
            if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
                return@withTransaction
            }
            val moved = current.removeAt(fromIndex)
            current.add(toIndex, moved)
            writeQueueIds(current)
        }
    }

    suspend fun removeFromQueue(episodeId: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val current = playbackQueueDao.getEpisodeIds()
            if (episodeId !in current) return@withTransaction
            writeQueueIds(current.filterNot { it == episodeId })
        }
    }

    suspend fun clearQueue() = withContext(Dispatchers.IO) {
        playbackQueueDao.clearAll()
    }

    private suspend fun writeQueueIds(episodeIds: List<Long>) {
        val distinctIds = episodeIds.distinct()
        playbackQueueDao.clearAll()
        if (distinctIds.isNotEmpty()) {
            val entities = distinctIds.mapIndexed { index, id ->
                PlaybackQueueEntity(position = index, episodeId = id)
            }
            entities.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                playbackQueueDao.insertAll(batch)
            }
        }
    }

    suspend fun getPlayableEpisodePayload(
        episodeId: Long,
        fallbackShowTitle: String? = null,
    ): PlayableEpisodePayload? = withContext(Dispatchers.IO) {
        val episode = episodeDao.getById(episodeId) ?: return@withContext null
        val download = downloadDao.getByEpisodeId(episodeId)
        val playableUri = resolvePlayableUri(episode, download)
        val sub = subscriptionDao.getById(episode.subscriptionId)
        val showTitle = fallbackShowTitle ?: sub?.title ?: "Podcast"
        PlayableEpisodePayload(
            episode = episode,
            showTitle = showTitle,
            playableUri = playableUri,
            skipIntroSec = sub?.skipIntroSec ?: 0,
            skipOutroSec = sub?.skipOutroSec ?: 0,
        )
    }

    private fun resolvePlayableUri(episode: EpisodeEntity, download: DownloadEntity?): String {
        if (download?.status == DownloadStatus.COMPLETED && !download.localFileUri.isNullOrBlank()) {
            val uri = Uri.parse(download.localFileUri)
            val fileExists = uri.scheme == "file" && uri.path?.let { File(it).exists() } == true
            if (fileExists) return download.localFileUri
        }
        return episode.audioUrl
    }

    suspend fun subscribePodcastRss(
        feedUrl: String,
        authCredential: FeedAuthCredential? = null,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        var savedNewCredential = false
        var cleanUrlForCleanup = ""
        runCatching {
            val (cleanUrl, embeddedCred) = PrivateFeedAuthStore.extractEmbeddedBasicAuth(feedUrl.trim())
            cleanUrlForCleanup = cleanUrl
            if (subscriptionDao.getByFeedUrl(cleanUrl) != null) {
                return@runCatching false
            }
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "URL RSS inválida"
            }

            val effectiveCred = authCredential?.takeIf { it.type != FeedAuthType.NONE } ?: embeddedCred
            val hasAuthCred = effectiveCred != null && effectiveCred.type != FeedAuthType.NONE
            val authStore = PrivateFeedAuthStore.getInstance(appContext)
            if (hasAuthCred) {
                authStore.saveCredential(cleanUrl, effectiveCred!!)
                savedNewCredential = true
            }

            val isPrivate = hasAuthCred || PrivateFeedAuthStore.isLikelyPrivateFeedUrl(cleanUrl)
            val globalAutoCleanup = AppSettingsRepository.getInstance(appContext).settings.value.globalAutoCleanup
            val channel = Channel<SubscribeStreamEvent.Batch>(capacity = STREAM_CHANNEL_CAPACITY)

            coroutineScope {
                val producerJob = launch {
                    try {
                        val call = httpClient.newCall(Request.Builder().url(cleanUrl).build())
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                error("Error HTTP ${response.code} al leer el feed")
                            }
                            val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
                            bodyStream.use { stream ->
                                var streamHeader: ParsedChannelHeader? = null
                                val summary = RssFeedParser.parseStreaming(
                                    inputStream = stream,
                                    options = RssParseOptions(
                                        maxEpisodes = MAX_EPISODES_PER_PODCAST,
                                        batchSize = EPISODE_STREAM_BATCH_SIZE,
                                        maxDescriptionChars = MAX_DESCRIPTION_CHARS,
                                    ),
                                    onHeader = { streamHeader = it },
                                    onEpisodeBatch = { batch ->
                                        val header = streamHeader ?: ParsedChannelHeader(
                                            title = cleanUrl,
                                            author = "",
                                            description = "",
                                        )
                                        channel.sendBlocking(
                                            SubscribeStreamEvent.Batch(
                                                header = header,
                                                episodes = batch,
                                            ),
                                        )
                                    },
                                )
                                if (summary.stoppedEarly) {
                                    runCatching { call.cancel() }
                                }
                                if (summary.emittedEpisodes == 0) {
                                    throw EmptyFeedException()
                                }
                            }
                        }
                        channel.close()
                    } catch (e: CancellationException) {
                        channel.close(e)
                        throw e
                    } catch (t: Throwable) {
                        channel.close(t)
                    }
                }

                try {
                    val firstResult = channel.receiveCatching()
                    val firstBatch = firstResult.getOrNull()
                    if (firstBatch == null) {
                        firstResult.exceptionOrNull()?.let { throw it }
                        return@coroutineScope false
                    }

                    val subId = db.withTransaction {
                        val nextOrder = (subscriptionDao.getMaxCustomOrder() ?: -1) + 1
                        val header = firstBatch.header
                        val insertedId = subscriptionDao.insert(
                            SubscriptionEntity(
                                sourceType = SourceType.PODCAST,
                                title = header.title.ifBlank { cleanUrl },
                                author = header.author,
                                description = header.description,
                                feedUrl = cleanUrl,
                                artworkUrl = header.artworkUrl,
                                websiteUrl = header.websiteUrl,
                                lastSyncedAt = System.currentTimeMillis(),
                                autoCleanupPlayed = globalAutoCleanup,
                                customOrder = nextOrder,
                                isPrivate = isPrivate,
                            ),
                        )
                        if (insertedId > 0L) {
                            episodeDao.insertNewEpisodes(firstBatch.episodes.map { it.toEntity(insertedId) })
                        }
                        insertedId
                    }
                    if (subId > 0L) {
                        for (nextBatch in channel) {
                            db.withTransaction {
                                episodeDao.insertNewEpisodes(nextBatch.episodes.map { it.toEntity(subId) })
                            }
                        }
                        true
                    } else {
                        false
                    }
                } finally {
                    channel.cancel()
                    producerJob.cancel()
                }
            }
        }.onFailure { err ->
            if (savedNewCredential && cleanUrlForCleanup.isNotBlank()) {
                PrivateFeedAuthStore.getInstance(appContext).removeCredential(cleanUrlForCleanup)
            }
            if (err is CancellationException) throw err
            DiagnosticLogBuffer.getInstance(appContext).record(
                "RSS",
                UserErrorMapper.shortDiagnosticCode(err),
                err.message.orEmpty(),
            )
        }
    }

    suspend fun subscribeAudiobook(
        book: AudiobookSearchResult,
        parsedFeed: ParsedFeed,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (subscriptionDao.getByFeedUrl(book.feedUrl) != null) {
                return@runCatching false
            }
            val globalAutoCleanup = AppSettingsRepository.getInstance(appContext).settings.value.globalAutoCleanup

            db.withTransaction {
                val nextOrder = (subscriptionDao.getMaxCustomOrder() ?: -1) + 1
                val subId = subscriptionDao.insert(
                    SubscriptionEntity(
                        sourceType = SourceType.AUDIOBOOK,
                        title = parsedFeed.title.ifBlank { book.title },
                        author = parsedFeed.author.ifBlank { book.subtitle },
                        description = parsedFeed.description,
                        feedUrl = book.feedUrl,
                        artworkUrl = parsedFeed.artworkUrl ?: book.artworkUrl,
                        websiteUrl = parsedFeed.websiteUrl,
                        lastSyncedAt = System.currentTimeMillis(),
                        autoCleanupPlayed = globalAutoCleanup,
                        customOrder = nextOrder,
                    ),
                )
                if (subId > 0L && parsedFeed.episodes.isNotEmpty()) {
                    mapEpisodes(subId, parsedFeed).chunked(EPISODE_INSERT_BATCH_SIZE).forEach { batch ->
                        episodeDao.insertNewEpisodes(batch)
                    }
                }
                subId > 0L
            }
        }.onFailure { err ->
            DiagnosticLogBuffer.getInstance(appContext).record(
                "RSS",
                UserErrorMapper.shortDiagnosticCode(err),
                err.message.orEmpty(),
            )
        }
    }

    suspend fun subscribeManualRadio(title: String, streamUrl: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanUrl = streamUrl.trim()
                require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                    "URL de stream inválida"
                }
                db.withTransaction {
                    if (subscriptionDao.getByFeedUrl(cleanUrl) != null) {
                        return@withTransaction false
                    }
                    val nextOrder = (subscriptionDao.getMaxCustomOrder() ?: -1) + 1
                    subscriptionDao.insert(
                        SubscriptionEntity(
                            sourceType = SourceType.RADIO,
                            title = title.trim().ifBlank { cleanUrl },
                            author = "Radio manual",
                            feedUrl = cleanUrl,
                            streamUrl = cleanUrl,
                            customOrder = nextOrder,
                        ),
                    ) > 0L
                }
            }
        }

    suspend fun refreshSubscription(subscriptionId: Long): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = subscriptionDao.getById(subscriptionId)
            if (sub == null ||
                (sub.sourceType != SourceType.PODCAST && sub.sourceType != SourceType.AUDIOBOOK) ||
                !sub.feedUrl.startsWith("http", ignoreCase = true)
            ) {
                return@runCatching 0
            }

            val isAudiobook = sub.sourceType == SourceType.AUDIOBOOK
            val options = RssParseOptions(
                maxEpisodes = if (isAudiobook) Int.MAX_VALUE else MAX_EPISODES_PER_PODCAST,
                batchSize = EPISODE_STREAM_BATCH_SIZE,
                maxDescriptionChars = MAX_DESCRIPTION_CHARS,
                preserveAscendingOrder = isAudiobook,
            )

            val requestBuilder = Request.Builder().url(sub.feedUrl)
            sub.httpEtag?.let { requestBuilder.header("If-None-Match", it) }
            sub.httpLastModified?.let { requestBuilder.header("If-Modified-Since", it) }

            val channel = Channel<RefreshStreamEvent>(capacity = STREAM_CHANNEL_CAPACITY)
            coroutineScope {
                val producerJob = launch {
                    try {
                        val call = httpClient.newCall(requestBuilder.build())
                        call.execute().use { response ->
                            when {
                                response.code == 304 -> Unit
                                response.isSuccessful -> {
                                    val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
                                    val etag = response.header("ETag")
                                    val lastModified = response.header("Last-Modified")
                                    val summary = bodyStream.use { stream ->
                                        RssFeedParser.parseStreaming(
                                            inputStream = stream,
                                            options = options,
                                            onEpisodeBatch = { batch ->
                                                channel.sendBlocking(
                                                    RefreshStreamEvent.Batch(
                                                        batch.map { it.toEntity(sub.id) },
                                                    ),
                                                )
                                            },
                                        ).also { sum ->
                                            if (sum.stoppedEarly) {
                                                runCatching { call.cancel() }
                                            }
                                        }
                                    }
                                    channel.send(
                                        RefreshStreamEvent.Completed(
                                            header = summary.header,
                                            etag = etag,
                                            lastModified = lastModified,
                                        ),
                                    )
                                }
                                else -> error("Error HTTP ${response.code} al leer el feed")
                            }
                        }
                        channel.close()
                    } catch (e: CancellationException) {
                        channel.close(e)
                        throw e
                    } catch (t: Throwable) {
                        channel.close(t)
                    }
                }

                var newCount = 0
                try {
                    for (event in channel) {
                        when (event) {
                            is RefreshStreamEvent.Batch -> {
                                val insertedIds = episodeDao.insertNewEpisodes(event.episodes)
                                newCount += insertedIds.count { it > 0L }
                            }
                            is RefreshStreamEvent.Completed -> {
                                subscriptionDao.updateSyncMetadata(
                                    id = sub.id,
                                    title = event.header.title.ifBlank { sub.title },
                                    author = event.header.author.ifBlank { sub.author },
                                    description = event.header.description.ifBlank { sub.description },
                                    artworkUrl = event.header.artworkUrl,
                                    websiteUrl = event.header.websiteUrl,
                                    etag = event.etag,
                                    lastModified = event.lastModified,
                                    syncedAt = System.currentTimeMillis(),
                                )
                            }
                        }
                    }
                } finally {
                    channel.cancel()
                    producerJob.cancel()
                }
                newCount
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            DiagnosticLogBuffer.getInstance(appContext).record(
                "RSS",
                UserErrorMapper.shortDiagnosticCode(err),
                err.message.orEmpty(),
            )
        }
    }

    suspend fun toggleRadioSubscription(station: RadioStationResult): Boolean =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val existing = subscriptionDao.getByFeedUrl(station.streamUrl)
                if (existing != null) {
                    subscriptionDao.deleteById(existing.id)
                    false
                } else {
                    val nextOrder = (subscriptionDao.getMaxCustomOrder() ?: -1) + 1
                    subscriptionDao.insert(
                        SubscriptionEntity(
                            sourceType = SourceType.RADIO,
                            title = station.title,
                            author = station.subtitle,
                            feedUrl = station.streamUrl,
                            streamUrl = station.streamUrl,
                            artworkUrl = station.artworkUrl,
                            isFavorite = false,
                            customOrder = nextOrder,
                        ),
                    )
                    true
                }
            }
        }

    suspend fun updateSubscriptionsOrder(orderedIds: List<Long>) = withContext(Dispatchers.IO) {
        if (orderedIds.isEmpty()) return@withContext
        db.withTransaction {
            orderedIds.forEachIndexed { index, id ->
                subscriptionDao.updateCustomOrder(id, index)
            }
        }
    }

    suspend fun setFavorite(subscriptionId: Long, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        subscriptionDao.setFavorite(subscriptionId, isFavorite)
    }

    suspend fun setAutoCleanup(subscriptionId: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        subscriptionDao.setAutoCleanup(subscriptionId, enabled)
    }

    suspend fun setAutoDownloadNew(subscriptionId: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        subscriptionDao.setAutoDownloadNew(subscriptionId, enabled)
    }

    suspend fun setPreferredSpeed(subscriptionId: Long, speed: Float?) = withContext(Dispatchers.IO) {
        subscriptionDao.setPreferredSpeed(subscriptionId, speed)
    }

    suspend fun getPreferredSpeed(subscriptionId: Long): Float? = withContext(Dispatchers.IO) {
        subscriptionDao.getById(subscriptionId)?.preferredSpeed
    }

    suspend fun setSkipIntroOutro(
        subscriptionId: Long,
        skipIntroSec: Int,
        skipOutroSec: Int,
    ) = withContext(Dispatchers.IO) {
        subscriptionDao.setSkipIntroOutro(
            id = subscriptionId,
            skipIntroSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipIntroSec),
            skipOutroSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipOutroSec),
        )
    }

    fun observeHistory(limit: Int = MAX_HISTORY_ROWS): Flow<List<ListeningHistoryEntity>> =
        listeningHistoryDao.observeRecent(limit)

    suspend fun recordListeningHistory(
        itemKey: String,
        isLiveRadio: Boolean,
        episodeId: Long? = null,
        subscriptionId: Long? = null,
        title: String,
        subtitle: String = "",
        streamOrAudioUrl: String,
        artworkUrl: String? = null,
    ) {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                listeningHistoryDao.upsert(
                    ListeningHistoryEntity(
                        itemKey = itemKey,
                        isLiveRadio = isLiveRadio,
                        episodeId = episodeId,
                        subscriptionId = subscriptionId,
                        title = title,
                        subtitle = subtitle,
                        streamOrAudioUrl = streamOrAudioUrl,
                        artworkUrl = artworkUrl,
                        playedAt = System.currentTimeMillis(),
                    ),
                )
                listeningHistoryDao.pruneOld(MAX_HISTORY_ROWS)
            }
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        listeningHistoryDao.clearAll()
    }

    suspend fun deleteHistoryEntry(id: Long) = withContext(Dispatchers.IO) {
        listeningHistoryDao.deleteById(id)
    }

    fun observeBookmarks(episodeId: Long): Flow<List<BookmarkEntity>> =
        bookmarkDao.observeForEpisode(episodeId)

    suspend fun addBookmark(episodeId: Long, positionMs: Long, note: String): Long =
        withContext(Dispatchers.IO) {
            bookmarkDao.insert(
                BookmarkEntity(
                    episodeId = episodeId,
                    positionMs = positionMs.coerceAtLeast(0L),
                    note = note.trim(),
                ),
            )
        }

    suspend fun deleteBookmark(bookmarkId: Long) = withContext(Dispatchers.IO) {
        bookmarkDao.deleteById(bookmarkId)
    }

    suspend fun unsubscribe(subscriptionId: Long) = withContext(Dispatchers.IO) {
        val (existing, downloadsToClean) = db.withTransaction {
            val sub = subscriptionDao.getById(subscriptionId)
            val downloads = downloadDao.getBySubscriptionId(subscriptionId)
            if (sub != null) {
                listeningHistoryDao.deleteBySubscriptionId(subscriptionId)
                subscriptionDao.deleteById(subscriptionId)
            }
            sub to downloads
        }
        for (download in downloadsToClean) {
            if (download.status == DownloadStatus.QUEUED || download.status == DownloadStatus.DOWNLOADING) {
                download.systemDownloadId?.let { sysId ->
                    runCatching { downloadManager.remove(sysId) }
                }
            }
        }
        deleteLocalFiles(downloadsToClean)
        if (existing != null) {
            PrivateFeedAuthStore.getInstance(appContext).removeCredential(existing.feedUrl)
        }
    }

    suspend fun saveEpisodeProgress(
        episodeId: Long,
        positionMs: Long,
        durationMs: Long,
        respectSkipOutro: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val downloadToDelete = db.withTransaction {
            val episode = episodeDao.getProgressMetaById(episodeId)
            val sub = episode?.let { subscriptionDao.getById(it.subscriptionId) }
            val skipOutro = if (respectSkipOutro) (sub?.skipOutroSec ?: 0) else 0
            val isPlayed = EpisodePlaybackBoundsPolicy.isEpisodeCompleted(
                positionMs = positionMs,
                durationMs = durationMs,
                skipOutroSeconds = skipOutro,
            )
            episodeDao.updateProgress(
                episodeId = episodeId,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs,
                isPlayed = isPlayed,
                playedAt = System.currentTimeMillis(),
            )
            if (isPlayed) {
                playbackQueueDao.deleteByEpisodeId(episodeId)
                takeDownloadForAutoCleanup(episodeId, sub)
            } else {
                null
            }
        }
        if (downloadToDelete != null) {
            deleteLocalFiles(listOf(downloadToDelete))
        }
    }

    suspend fun setEpisodePlayed(episodeId: Long, played: Boolean) = withContext(Dispatchers.IO) {
        val downloadToDelete = db.withTransaction {
            val episode = episodeDao.getProgressMetaById(episodeId) ?: return@withTransaction null
            if (played) {
                val finalPos = if (episode.durationMs > 0L) episode.durationMs else episode.playbackPositionMs
                episodeDao.setPlayedState(
                    episodeId = episodeId,
                    isPlayed = true,
                    positionMs = finalPos,
                    playedAt = System.currentTimeMillis(),
                )
                playbackQueueDao.deleteByEpisodeId(episodeId)
                val sub = subscriptionDao.getById(episode.subscriptionId)
                takeDownloadForAutoCleanup(episodeId, sub)
            } else {
                episodeDao.setPlayedState(
                    episodeId = episodeId,
                    isPlayed = false,
                    positionMs = 0L,
                    playedAt = null,
                )
                null
            }
        }
        if (downloadToDelete != null) {
            deleteLocalFiles(listOf(downloadToDelete))
        }
    }

    private suspend fun takeDownloadForAutoCleanup(
        episodeId: Long,
        sub: SubscriptionEntity?,
    ): DownloadEntity? {
        if (!AppSettingsRepository.getInstance(appContext).settings.value.globalAutoCleanup ||
            sub?.autoCleanupPlayed != true
        ) {
            return null
        }
        val download = downloadDao.getByEpisodeId(episodeId) ?: return null
        if (download.status != DownloadStatus.COMPLETED) return null
        downloadDao.deleteByEpisodeIds(listOf(episodeId))
        return download
    }

    suspend fun enqueueDownload(episode: EpisodeSummary) = withContext(Dispatchers.IO) {
        enqueueDownloadInternal(episode.id, episode.title, episode.audioUrl)
    }

    suspend fun enqueueDownloadById(episodeId: Long) = withContext(Dispatchers.IO) {
        val episode = episodeDao.getDownloadMetaById(episodeId) ?: return@withContext
        enqueueDownloadInternal(episode.id, episode.title, episode.audioUrl)
    }

    private suspend fun enqueueDownloadInternal(
        episodeId: Long,
        title: String,
        audioUrl: String,
    ) {
        val existing = downloadDao.getByEpisodeId(episodeId)
        if (existing?.status == DownloadStatus.COMPLETED || existing?.status == DownloadStatus.DOWNLOADING) {
            return
        }

        val targetDir = (appContext.getExternalFilesDir(Environment.DIRECTORY_PODCASTS)
            ?: File(appContext.filesDir, "podcasts")).apply { mkdirs() }
        if (targetDir.usableSpace in 1 until MIN_FREE_STORAGE_BYTES) {
            throw IOException("Insufficient storage space")
        }
        val fileName = "ep_${episodeId}_${CryptoHash.sha256Hex(audioUrl, maxHexChars = 16)}.mp3"
        val destFile = File(targetDir, fileName)

        val wifiOnly = AppSettingsRepository.getInstance(appContext).settings.value.wifiOnlyDownloadsAndSync
        val request = DownloadManager.Request(Uri.parse(audioUrl))
            .setTitle(title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(false)
            .setDestinationUri(Uri.fromFile(destFile))
        PrivateFeedAuthStore.getInstance(appContext)
            .getAuthorizationHeader(audioUrl)
            ?.let { authHeader ->
                request.addRequestHeader("Authorization", authHeader)
            }

        val downloadId = try {
            downloadManager.enqueue(request)
        } catch (err: Throwable) {
            runCatching { destFile.delete() }
            throw err
        }
        downloadDao.upsert(
            DownloadEntity(
                episodeId = episodeId,
                systemDownloadId = downloadId,
                localFileUri = Uri.fromFile(destFile).toString(),
                status = DownloadStatus.DOWNLOADING,
            ),
        )
    }

    suspend fun cancelDownload(episodeId: Long) = withContext(Dispatchers.IO) {
        val entity = downloadDao.getByEpisodeId(episodeId) ?: return@withContext
        entity.systemDownloadId?.let { sysId ->
            runCatching { downloadManager.remove(sysId) }
        }
        deleteLocalFiles(listOf(entity))
        downloadDao.deleteByEpisodeIds(listOf(episodeId))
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

    fun isOnMeteredNetwork(): Boolean {
        val connectivityManager =
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
        return connectivityManager.isActiveNetworkMetered
    }

    suspend fun calculateCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        directorySizeBytes(File(appContext.cacheDir, "http_cache")) +
            directorySizeBytes(File(appContext.cacheDir, "image_cache")) +
            exploreCatalogCacheSizeBytes()
    }

    suspend fun clearTemporaryCache() = withContext(Dispatchers.IO) {
        runCatching {
            val imageLoader = SingletonImageLoader.get(appContext)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
        runCatching {
            httpClient.cache?.evictAll()
        }
        OkHttpFactory.evictIdleConnections()
        runCatching {
            File(appContext.cacheDir, "exports").deleteRecursively()
        }
        runCatching {
            exploreCatalogCacheFiles().forEach { it.delete() }
        }
        Unit
    }

    private fun exploreCatalogCacheFiles(): List<File> {
        return appContext.cacheDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(EXPLORE_CACHE_FILE_PREFIX) &&
                file.name.endsWith(EXPLORE_CACHE_FILE_SUFFIX)
        }?.toList().orEmpty()
    }

    private fun exploreCatalogCacheSizeBytes(): Long {
        return runCatching {
            exploreCatalogCacheFiles().sumOf { it.length() }
        }.getOrDefault(0L)
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching {
            dir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
        }.getOrDefault(0L)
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
        downloadDao.deleteOrphanedNullSystemDownloads()
        val activeIds = downloadDao.getActiveSystemDownloadIds()
        if (activeIds.isEmpty()) return@withContext

        val systemRows = querySystemDownloads(activeIds) ?: return@withContext
        val rowBySysId = systemRows.associateBy { it.sysId }
        val missingSysIds = activeIds.filter { it !in rowBySysId }
        deleteOrphanedDownloads(missingSysIds)

        if (rowBySysId.isEmpty()) return@withContext

        val existingEntities = rowBySysId.keys.toList()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getBySystemDownloadIds(batch) }

        val now = System.currentTimeMillis()
        val failedEntities = ArrayList<DownloadEntity>()
        val updates = existingEntities.mapNotNull { existing ->
            val sysRow = existing.systemDownloadId?.let(rowBySysId::get) ?: return@mapNotNull null
            if (sysRow.status == DownloadStatus.FAILED) {
                failedEntities.add(existing)
                return@mapNotNull null
            }
            val resolvedTotalBytes = resolveTotalBytes(sysRow, existing.localFileUri)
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

        if (failedEntities.isNotEmpty()) {
            deleteDownloadsBatch(failedEntities)
        }

        if (updates.isNotEmpty()) {
            db.withTransaction {
                updates.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                    downloadDao.upsertAll(batch)
                }
            }
        }
    }

    /**
     * Queries active (`QUEUED`/`DOWNLOADING`) downloads and polls [DownloadManager] in chunks.
     * Returns only still-active entries in memory without writing to Room while downloads remain active,
     * persisting terminal (`COMPLETED`/`FAILED`) transitions in a batched transaction and cleaning up
     * any orphaned rows missing from [DownloadManager].
     */
    suspend fun queryActiveDownloadsProgress(): List<ActiveDownloadProgress> = withContext(Dispatchers.IO) {
        val activeIds = downloadDao.getActiveSystemDownloadIds()
        if (activeIds.isEmpty()) {
            return@withContext emptyList()
        }

        val systemRows = querySystemDownloads(activeIds) ?: return@withContext emptyList()
        val rowBySysId = systemRows.associateBy { it.sysId }
        val missingSysIds = activeIds.filter { it !in rowBySysId }
        deleteOrphanedDownloads(missingSysIds)

        if (rowBySysId.isEmpty()) return@withContext emptyList()

        val activeEntities = rowBySysId.keys.toList()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getBySystemDownloadIds(batch) }
            .filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
        if (activeEntities.isEmpty()) return@withContext emptyList()

        val now = System.currentTimeMillis()
        val progressList = ArrayList<ActiveDownloadProgress>(activeEntities.size)
        val terminalUpdates = ArrayList<DownloadEntity>()
        val failedEntities = ArrayList<DownloadEntity>()

        for (existing in activeEntities) {
            val sysRow = existing.systemDownloadId?.let(rowBySysId::get) ?: continue
            val resolvedTotalBytes = resolveTotalBytes(sysRow, existing.localFileUri)

            when (sysRow.status) {
                DownloadStatus.FAILED -> failedEntities.add(existing)
                DownloadStatus.COMPLETED -> {
                    terminalUpdates.add(
                        existing.copy(
                            status = DownloadStatus.COMPLETED,
                            bytesTotal = resolvedTotalBytes,
                            bytesDownloaded = sysRow.downloadedBytes,
                            downloadedAt = existing.downloadedAt ?: now,
                        ),
                    )
                }
                else -> {
                    progressList.add(
                        ActiveDownloadProgress(
                            episodeId = existing.episodeId,
                            bytesDownloaded = sysRow.downloadedBytes,
                            bytesTotal = resolvedTotalBytes,
                            bytesPerSecond = 0L,
                            status = sysRow.status,
                        ),
                    )
                }
            }
        }

        if (failedEntities.isNotEmpty()) {
            deleteDownloadsBatch(failedEntities)
        }

        if (terminalUpdates.isNotEmpty()) {
            db.withTransaction {
                terminalUpdates.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                    downloadDao.upsertAll(batch)
                }
            }
        }

        progressList
    }

    private suspend fun deleteOrphanedDownloads(missingSysIds: List<Long>) {
        if (missingSysIds.isEmpty()) return
        val orphanedEntities = missingSysIds
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> downloadDao.getBySystemDownloadIds(batch) }
            .filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
        if (orphanedEntities.isEmpty()) return

        deleteLocalFiles(orphanedEntities)
        val episodeIds = orphanedEntities.map { it.episodeId }
        db.withTransaction {
            episodeIds.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                downloadDao.deleteByEpisodeIds(batch)
            }
        }
    }

    private fun querySystemDownloads(activeIds: List<Long>): List<SystemDownloadRow>? {
        val systemRows = ArrayList<SystemDownloadRow>(activeIds.size)
        for (idChunk in activeIds.chunked(DOWNLOAD_MANAGER_QUERY_CHUNK)) {
            val query = DownloadManager.Query().setFilterById(*idChunk.toLongArray())
            val cursor = downloadManager.query(query) ?: return null
            cursor.use { c ->
                val idIdx = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val downloadedIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                if (idIdx < 0 || statusIdx < 0) return null

                while (c.moveToNext()) {
                    val mappedStatus = when (c.getInt(statusIdx)) {
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETED
                        DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                        DownloadManager.STATUS_PENDING -> DownloadStatus.QUEUED
                        else -> DownloadStatus.DOWNLOADING
                    }
                    systemRows.add(
                        SystemDownloadRow(
                            sysId = c.getLong(idIdx),
                            status = mappedStatus,
                            totalBytes = if (totalIdx >= 0) c.getLong(totalIdx).coerceAtLeast(0L) else 0L,
                            downloadedBytes = if (downloadedIdx >= 0) c.getLong(downloadedIdx).coerceAtLeast(0L) else 0L,
                        ),
                    )
                }
            }
        }
        return systemRows
    }

    private fun resolveTotalBytes(sysRow: SystemDownloadRow, localFileUri: String?): Long = when {
        sysRow.totalBytes > 0L -> sysRow.totalBytes
        sysRow.status == DownloadStatus.COMPLETED -> resolveLocalFileSize(localFileUri)
        else -> 0L
    }

    private fun resolveLocalFileSize(localFileUri: String?): Long {
        if (localFileUri.isNullOrBlank()) return 0L
        val uri = Uri.parse(localFileUri)
        if (uri.scheme != "file") return 0L
        return uri.path?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
    }

    /**
     * Imports OPML feeds via a bounded Producer–Consumer pipeline (`limitedParallelism(3)`,
     * `Channel(capacity = 4)`) so large OPML files never hold multiple parsed XML trees in RAM
     * or contend on SQLite WAL writes, skipping feeds with zero playable episodes.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun importOpml(inputStream: InputStream): Int = withContext(Dispatchers.IO) {
        val entries = inputStream.use { OpmlParser.parse(it) }
        if (entries.isEmpty()) return@withContext 0

        val authStore = PrivateFeedAuthStore.getInstance(appContext)
        val extractedEntries = entries.mapNotNull { entry ->
            val (cleanUrl, cred) = PrivateFeedAuthStore.extractEmbeddedBasicAuth(entry.feedUrl.trim())
            if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
                !cleanUrl.startsWith("https://", ignoreCase = true)
            ) {
                return@mapNotNull null
            }
            Triple(cleanUrl, cred, (cred != null) || PrivateFeedAuthStore.isLikelyPrivateFeedUrl(cleanUrl))
        }.distinctBy { it.first }
        if (extractedEntries.isEmpty()) return@withContext 0

        val existingUrls = extractedEntries.map { it.first }
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> subscriptionDao.getExistingFeedUrls(batch) }
            .toHashSet()

        val pendingEntries = extractedEntries
            .filterNot { (cleanUrl, _, _) -> cleanUrl in existingUrls }
            .map { (cleanUrl, cred, isPrivate) ->
                val hasCred = cred != null && cred.type != FeedAuthType.NONE
                if (hasCred) {
                    authStore.saveCredential(cleanUrl, cred!!)
                }
                PreparedOpmlEntry(
                    cleanUrl = cleanUrl,
                    isPrivate = isPrivate,
                    savedCredential = hasCred,
                )
            }
        if (pendingEntries.isEmpty()) return@withContext 0

        val importDispatcher = Dispatchers.IO.limitedParallelism(OPML_IMPORT_CONCURRENCY)
        val channel = Channel<OpmlImportEvent>(capacity = STREAM_CHANNEL_CAPACITY)

        coroutineScope {
            val producersJob = launch {
                try {
                    coroutineScope {
                        for (entry in pendingEntries) {
                            launch(importDispatcher) {
                                runCatching {
                                    streamOpmlFeed(entry, channel)
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                }
                            }
                        }
                    }
                } finally {
                    channel.close()
                }
            }

            var importedTotal = 0
            val subIdByUrl = HashMap<String, Long>()
            var nextOrder = (subscriptionDao.getMaxCustomOrder() ?: -1) + 1
            val now = System.currentTimeMillis()

            try {
                for (event in channel) {
                    when (event) {
                        is OpmlImportEvent.EpisodeBatch -> {
                            var subId = subIdByUrl[event.feedUrl]
                            if (subId == null) {
                                subId = db.withTransaction {
                                    val insertedId = subscriptionDao.insert(
                                        SubscriptionEntity(
                                            sourceType = SourceType.PODCAST,
                                            title = event.header?.title?.ifBlank { event.feedUrl } ?: event.feedUrl,
                                            author = event.header?.author.orEmpty(),
                                            description = event.header?.description.orEmpty(),
                                            feedUrl = event.feedUrl,
                                            artworkUrl = event.header?.artworkUrl,
                                            websiteUrl = event.header?.websiteUrl,
                                            lastSyncedAt = now,
                                            customOrder = nextOrder,
                                            isPrivate = event.isPrivate,
                                        ),
                                    )
                                    if (insertedId > 0L) {
                                        nextOrder++
                                        episodeDao.insertNewEpisodes(event.episodes.map { it.toEntity(insertedId) })
                                    }
                                    insertedId
                                }
                                subIdByUrl[event.feedUrl] = subId
                                if (subId > 0L) {
                                    importedTotal++
                                }
                            } else if (subId > 0L) {
                                db.withTransaction {
                                    episodeDao.insertNewEpisodes(event.episodes.map { it.toEntity(subId) })
                                }
                            }
                        }
                    }
                }
            } finally {
                channel.cancel()
                producersJob.cancel()
                for (entry in pendingEntries) {
                    if (entry.savedCredential && (subIdByUrl[entry.cleanUrl] ?: 0L) <= 0L) {
                        authStore.removeCredential(entry.cleanUrl)
                    }
                }
            }
            importedTotal
        }
    }

    suspend fun exportOpml(includePrivate: Boolean = false): String = withContext(Dispatchers.IO) {
        val podcasts = subscriptionDao.getByType(SourceType.PODCAST)
        OpmlParser.export(podcasts, includePrivate = includePrivate)
    }

    suspend fun exportOpmlToDownloads(
        fileName: String = DEFAULT_OPML_FILENAME,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeExportFileName(fileName)
            val xml = exportOpml()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/xml")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = appContext.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("No se pudo crear el archivo en Descargas")
                try {
                    val outputStream = resolver.openOutputStream(itemUri)
                        ?: error("No se pudo abrir el stream de escritura en Descargas")
                    outputStream.writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                        writer.write(xml)
                    }
                    val publishValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, publishValues, null, null)
                    "Descargas/$safeName"
                } catch (t: Throwable) {
                    resolver.delete(itemUri, null, null)
                    throw t
                }
            } else {
                val downloadsDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(appContext.filesDir, "downloads")
                downloadsDir.mkdirs()
                val outFile = File(downloadsDir, safeName)
                outFile.outputStream().writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                    writer.write(xml)
                }
                outFile.absolutePath
            }
        }
    }

    suspend fun exportOpmlToCacheFile(
        fileName: String = DEFAULT_OPML_FILENAME,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeExportFileName(fileName)
            val xml = exportOpml()
            val exportsDir = File(appContext.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, safeName)
            outFile.outputStream().writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                writer.write(xml)
            }
            outFile
        }
    }

    private fun sanitizeExportFileName(fileName: String): String {
        val base = fileName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
        if (base.isEmpty() || base == "." || base == "..") {
            return DEFAULT_OPML_FILENAME
        }
        val sanitized = base
            .replace(UNSAFE_FILENAME_CHAR_REGEX, "_")
            .trimStart('.')
        if (sanitized.isBlank() || sanitized == "." || sanitized == "..") {
            return DEFAULT_OPML_FILENAME
        }
        return sanitized
    }

    private fun streamOpmlFeed(
        entry: PreparedOpmlEntry,
        channel: SendChannel<OpmlImportEvent>,
    ) {
        val cleanUrl = entry.cleanUrl
        val call = httpClient.newCall(Request.Builder().url(cleanUrl).build())
        call.execute().use { response ->
            if (!response.isSuccessful) {
                error("Error HTTP ${response.code} al leer el feed")
            }
            val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
            bodyStream.use { stream ->
                var streamHeader: ParsedChannelHeader? = null
                var headerSent = false
                val summary = RssFeedParser.parseStreaming(
                    inputStream = stream,
                    options = RssParseOptions(
                        maxEpisodes = MAX_EPISODES_PER_PODCAST,
                        batchSize = EPISODE_STREAM_BATCH_SIZE,
                        maxDescriptionChars = MAX_DESCRIPTION_CHARS,
                    ),
                    onHeader = { streamHeader = it },
                    onEpisodeBatch = { batch ->
                        val headerToSend = if (!headerSent) {
                            headerSent = true
                            streamHeader
                        } else {
                            null
                        }
                        channel.sendBlocking(
                            OpmlImportEvent.EpisodeBatch(
                                feedUrl = cleanUrl,
                                isPrivate = entry.isPrivate,
                                header = headerToSend,
                                episodes = batch,
                            ),
                        )
                    },
                )
                if (summary.stoppedEarly) {
                    runCatching { call.cancel() }
                }
            }
        }
    }

    private fun <T> SendChannel<T>.sendBlocking(element: T) {
        val result = trySend(element)
        if (result.isSuccess) return
        if (result.isClosed) {
            throw (result.exceptionOrNull() ?: CancellationException("Channel closed"))
        }
        runBlocking { send(element) }
    }

    private fun ParsedEpisode.toEntity(subscriptionId: Long): EpisodeEntity = EpisodeEntity(
        subscriptionId = subscriptionId,
        guid = guid,
        title = title,
        descriptionHtml = descriptionHtml,
        audioUrl = audioUrl,
        mimeType = mimeType,
        durationMs = durationMs,
        publishedAt = publishedAt,
        artworkUrl = artworkUrl,
        chaptersUrl = chaptersUrl,
    )

    private fun mapEpisodes(subscriptionId: Long, parsed: ParsedFeed): List<EpisodeEntity> {
        return parsed.episodes.map { it.toEntity(subscriptionId) }
    }

    companion object {
        private const val SQL_BATCH_LIMIT = 500
        private const val DOWNLOAD_MANAGER_QUERY_CHUNK = 200
        private const val MIN_FREE_STORAGE_BYTES = 25L * 1024L * 1024L
        private const val EPISODE_INSERT_BATCH_SIZE = 250
        private const val MAX_EPISODES_PER_PODCAST = 250
        private const val EPISODE_STREAM_BATCH_SIZE = 64
        private const val MAX_DESCRIPTION_CHARS = 30_720
        private const val OPML_IMPORT_CONCURRENCY = 3
        private const val STREAM_CHANNEL_CAPACITY = 4
        private const val OPML_BUFFER_BYTES = 32 * 1024
        private const val DEFAULT_OPML_FILENAME = "freepodcast_subscriptions.opml"
        private const val MAX_HISTORY_ROWS = 100
        private const val EXPLORE_CACHE_FILE_PREFIX = "explore_catalog_cache_"
        private const val EXPLORE_CACHE_FILE_SUFFIX = ".json"
        private val UNSAFE_FILENAME_CHAR_REGEX = Regex("[^A-Za-z0-9._-]")
    }
}
