package com.freepodcast.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaLibraryService
import com.freepodcast.R
import com.freepodcast.core.util.LocalSearchQuerySanitizer
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.DownloadStatus
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lazy, on-demand [androidx.media3.session.MediaLibraryService] browse/search/resolution provider
 * backed directly by Room on [Dispatchers.IO]. Zero background observers or preloading occur
 * unless a media browser (Android Auto, Wear OS, system media surface) or resumption queries it.
 */
class MediaLibraryTreeProvider(context: Context) {

    private val appContext = context.applicationContext

    private val db: FreePodcastDatabase
        get() = FreePodcastDatabase.getInstance(appContext)

    fun rootMediaItem(): MediaItem = buildFolderItem(
        mediaId = ROOT_ID,
        title = appContext.getString(R.string.app_name),
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
    )

    fun buildRootLibraryParams(
        requested: MediaLibraryService.LibraryParams?,
    ): MediaLibraryService.LibraryParams {
        val extras = Bundle(requested?.extras ?: Bundle.EMPTY).apply {
            putBoolean(CONTENT_STYLE_SUPPORTED, true)
            putInt(CONTENT_STYLE_BROWSABLE_HINT, CONTENT_STYLE_LIST_ITEM_HINT_VALUE)
            putInt(CONTENT_STYLE_PLAYABLE_HINT, CONTENT_STYLE_LIST_ITEM_HINT_VALUE)
        }
        return MediaLibraryService.LibraryParams.Builder()
            .setExtras(extras)
            .apply {
                if (requested != null) {
                    setRecent(requested.isRecent)
                    setOffline(requested.isOffline)
                    setSuggested(requested.isSuggested)
                }
            }
            .build()
    }

    suspend fun getChildren(
        parentId: String,
        page: Int,
        pageSize: Int,
        includePrivate: Boolean = false,
    ): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val safePage = page.coerceAtLeast(0)
            val limit = pageSize.coerceIn(1, MAX_PAGE_SIZE)
            val offset = safePage * limit

            when {
                parentId == ROOT_ID -> {
                    val hasSubscriptions = db.subscriptionDao()
                        .getAll()
                        .any { includePrivate || !it.isPrivate }
                    val folderIds = if (hasSubscriptions) {
                        listOf(RECENT_ID, PODCASTS_ID, RADIOS_ID, QUEUE_ID)
                    } else {
                        listOf(DISCOVER_RADIOS_ID, RADIOS_ID, PODCASTS_ID, RECENT_ID)
                    }
                    val folders = folderIds.mapNotNull(::buildTopLevelFolderItem)
                    paginateList(folders, offset, limit)
                }

                parentId == DISCOVER_RADIOS_ID -> {
                    paginateList(featuredPublicRadioItems(), offset, limit)
                }

                parentId == RECENT_ID -> {
                    val recentItems = db.episodeDao().getRecentUnplayedPage(limit = limit, offset = offset)
                    if (recentItems.isEmpty()) return@withContext emptyList()
                    val subsById = subscriptionsMap(recentItems.map { it.episode.subscriptionId })
                    val visibleItems = if (includePrivate) {
                        recentItems
                    } else {
                        recentItems.filter { subsById[it.episode.subscriptionId]?.isPrivate != true }
                    }
                    if (visibleItems.isEmpty()) return@withContext emptyList()
                    val downloadsByEpisodeId = completedDownloadsMap(visibleItems.map { it.episode.id })
                    visibleItems.map { item ->
                        val sub = subsById[item.episode.subscriptionId]
                        buildEpisodeSummaryItem(
                            episode = item.episode,
                            showTitle = item.showTitle,
                            download = downloadsByEpisodeId[item.episode.id],
                            skipIntroSec = sub?.skipIntroSec ?: 0,
                            skipOutroSec = sub?.skipOutroSec ?: 0,
                            isPrivate = sub?.isPrivate == true,
                        )
                    }
                }

                parentId == PODCASTS_ID -> {
                    val podcasts = (
                        db.subscriptionDao().getByType(SourceType.PODCAST) +
                            db.subscriptionDao().getByType(SourceType.AUDIOBOOK)
                        )
                        .filter { includePrivate || !it.isPrivate }
                        .sortedBy { it.title.lowercase() }
                    paginateList(podcasts, offset, limit).map(::buildPodcastFolderItem)
                }

                parentId == RADIOS_ID -> {
                    val radios = db.subscriptionDao()
                        .getByType(SourceType.RADIO)
                        .filter { includePrivate || !it.isPrivate }
                        .sortedWith(
                            compareByDescending<SubscriptionEntity> { it.isFavorite }
                                .thenBy { it.title.lowercase() },
                        )
                    val radioItems = if (radios.isEmpty()) {
                        featuredPublicRadioItems()
                    } else {
                        radios.map(::buildRadioItem)
                    }
                    paginateList(radioItems, offset, limit)
                }

                parentId == QUEUE_ID -> {
                    val queueItems = db.playbackQueueDao().getQueueItems()
                    val visibleItems = if (includePrivate) {
                        queueItems
                    } else {
                        val subsById = subscriptionsMap(queueItems.map { it.episode.subscriptionId })
                        queueItems.filter { subsById[it.episode.subscriptionId]?.isPrivate != true }
                    }
                    val paged = paginateList(visibleItems, offset, limit)
                    if (paged.isEmpty()) return@withContext emptyList()
                    val downloadsByEpisodeId = completedDownloadsMap(paged.map { it.episode.id })
                    paged.map { item ->
                        buildEpisodeSummaryItem(
                            episode = item.episode,
                            showTitle = item.showTitle,
                            download = downloadsByEpisodeId[item.episode.id],
                            skipIntroSec = item.skipIntroSec,
                            skipOutroSec = item.skipOutroSec,
                        )
                    }
                }

                parentId.startsWith(PODCAST_PREFIX) -> {
                    val subscriptionId = parentId.removePrefix(PODCAST_PREFIX).toLongOrNull()
                        ?: return@withContext emptyList()
                    val sub = db.subscriptionDao().getById(subscriptionId)
                    if (sub == null || sub.sourceType == SourceType.RADIO || (!includePrivate && sub.isPrivate)) {
                        return@withContext emptyList()
                    }
                    val showTitle = sub.title
                    val episodes = db.episodeDao().getSubscriptionEpisodesNewest(
                        subscriptionId = subscriptionId,
                        limit = limit,
                        offset = offset,
                    )
                    if (episodes.isEmpty()) return@withContext emptyList()
                    val downloadsByEpisodeId = completedDownloadsMap(episodes.map { it.id })
                    episodes.map { episode ->
                        buildEpisodeSummaryItem(
                            episode = episode,
                            showTitle = showTitle,
                            download = downloadsByEpisodeId[episode.id],
                            skipIntroSec = sub.skipIntroSec,
                            skipOutroSec = sub.skipOutroSec,
                            isPrivate = sub.isPrivate,
                        )
                    }
                }

                else -> emptyList()
            }
        }

    suspend fun getItem(mediaId: String, includePrivate: Boolean = false): MediaItem? =
        withContext(Dispatchers.IO) {
            when {
                mediaId == ROOT_ID -> rootMediaItem()
                mediaId == RECENT_ID ||
                    mediaId == PODCASTS_ID ||
                    mediaId == RADIOS_ID ||
                    mediaId == QUEUE_ID ||
                    mediaId == DISCOVER_RADIOS_ID -> buildTopLevelFolderItem(mediaId)
                mediaId.startsWith(FEATURED_RADIO_PREFIX) -> resolveFeaturedRadioItem(mediaId)
                mediaId.startsWith(PODCAST_PREFIX) -> {
                    val subId = mediaId.removePrefix(PODCAST_PREFIX).toLongOrNull() ?: return@withContext null
                    val sub = db.subscriptionDao().getById(subId) ?: return@withContext null
                    if (sub.sourceType == SourceType.RADIO || (!includePrivate && sub.isPrivate)) {
                        return@withContext null
                    }
                    buildPodcastFolderItem(sub)
                }
                mediaId.startsWith(EPISODE_PREFIX) -> {
                    val episodeId = mediaId.removePrefix(EPISODE_PREFIX).toLongOrNull() ?: return@withContext null
                    resolveEpisodeMediaItem(episodeId, includePrivate = includePrivate)
                }
                mediaId.startsWith(RADIO_PREFIX) -> {
                    val subId = mediaId.removePrefix(RADIO_PREFIX).toLongOrNull() ?: return@withContext null
                    resolveRadioMediaItem(subId, includePrivate = includePrivate)
                }
                else -> null
            }
        }

    suspend fun search(
        query: String,
        limit: Int = 25,
        includePrivate: Boolean = false,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)

        val allPodcastSubs = (
            db.subscriptionDao().getByType(SourceType.PODCAST) +
                db.subscriptionDao().getByType(SourceType.AUDIOBOOK)
            )
        val podcastSubs = allPodcastSubs.filter { includePrivate || !it.isPrivate }
        val podcastMatches = podcastSubs
            .asSequence()
            .filter {
                it.title.contains(cleanQuery, ignoreCase = true) ||
                    it.author.contains(cleanQuery, ignoreCase = true) ||
                    it.description.contains(cleanQuery, ignoreCase = true)
            }
            .map(::buildPodcastFolderItem)

        val radioMatches = db.subscriptionDao()
            .getByType(SourceType.RADIO)
            .asSequence()
            .filter { includePrivate || !it.isPrivate }
            .filter {
                it.title.contains(cleanQuery, ignoreCase = true) ||
                    it.author.contains(cleanQuery, ignoreCase = true)
            }
            .map(::buildRadioItem)

        val likePattern = LocalSearchQuerySanitizer.toSqlLikePattern(cleanQuery)
        val episodeMatchesRaw = if (likePattern != null) {
            db.episodeDao().searchLocalEpisodes(likePattern, limit = safeLimit)
        } else {
            db.episodeDao()
                .getRecentUnplayedPage(limit = RECENT_SEARCH_SCAN_LIMIT, offset = 0)
                .filter {
                    it.episode.title.contains(cleanQuery, ignoreCase = true) ||
                        it.showTitle.contains(cleanQuery, ignoreCase = true)
                }
        }

        val allSubsById = allPodcastSubs.associateBy { it.id }
        val visibleEpisodes = if (includePrivate) {
            episodeMatchesRaw
        } else {
            episodeMatchesRaw.filter { allSubsById[it.episode.subscriptionId]?.isPrivate != true }
        }
        val downloadsByEpisodeId = completedDownloadsMap(visibleEpisodes.map { it.episode.id })

        val episodeMatches = visibleEpisodes.asSequence().map { item ->
            val sub = allSubsById[item.episode.subscriptionId]
            buildEpisodeSummaryItem(
                episode = item.episode,
                showTitle = item.showTitle,
                download = downloadsByEpisodeId[item.episode.id],
                skipIntroSec = sub?.skipIntroSec ?: 0,
                skipOutroSec = sub?.skipOutroSec ?: 0,
                isPrivate = sub?.isPrivate == true,
            )
        }

        val dbMatches = (podcastMatches + radioMatches + episodeMatches)
            .take(safeLimit)
            .toList()
        if (dbMatches.isNotEmpty()) return@withContext dbMatches

        FEATURED_PUBLIC_STATIONS
            .asSequence()
            .filter {
                it.title.contains(cleanQuery, ignoreCase = true) ||
                    it.id.contains(cleanQuery, ignoreCase = true)
            }
            .map(::buildFeaturedRadioItem)
            .take(safeLimit)
            .toList()
    }

    suspend fun resolveMediaItems(
        requestedItems: List<MediaItem>,
        allowFallbackUri: Boolean = false,
        includePrivate: Boolean = false,
    ): List<MediaItem> =
        withContext(Dispatchers.IO) {
            if (requestedItems.isEmpty()) return@withContext emptyList()

            val episodeIds = requestedItems.mapNotNull { item ->
                item.mediaId.takeIf { it.startsWith(EPISODE_PREFIX) }
                    ?.removePrefix(EPISODE_PREFIX)
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
            }.distinct()

            val episodesById = if (episodeIds.isNotEmpty()) {
                episodeIds.chunked(SQL_BATCH_LIMIT)
                    .flatMap { batch -> db.episodeDao().getEpisodesByIds(batch) }
                    .associateBy { it.id }
            } else {
                emptyMap()
            }

            val radioSubIds = requestedItems.mapNotNull { item ->
                item.mediaId.takeIf { it.startsWith(RADIO_PREFIX) }
                    ?.removePrefix(RADIO_PREFIX)
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
            }.distinct()

            val allSubIds = (episodesById.values.map { it.subscriptionId } + radioSubIds).distinct()
            val subscriptionsById = subscriptionsMap(allSubIds)

            val downloadsByEpisodeId = completedDownloadsMap(episodesById.keys.toList())

            requestedItems.mapNotNull { requested ->
                val mediaId = requested.mediaId
                when {
                    mediaId.startsWith(EPISODE_PREFIX) -> {
                        val episodeId = mediaId.removePrefix(EPISODE_PREFIX).toLongOrNull()
                        val episode = episodeId?.let(episodesById::get)
                        if (episode != null) {
                            val sub = subscriptionsById[episode.subscriptionId]
                            if (!includePrivate && sub?.isPrivate == true) {
                                null
                            } else {
                                buildEpisodeEntityItem(
                                    episode = episode,
                                    showTitle = sub?.title ?: appContext.getString(R.string.label_podcast),
                                    fallbackArtworkUrl = sub?.artworkUrl,
                                    download = downloadsByEpisodeId[episode.id],
                                    skipIntroSec = sub?.skipIntroSec ?: 0,
                                    skipOutroSec = sub?.skipOutroSec ?: 0,
                                    isPrivate = sub?.isPrivate == true,
                                )
                            }
                        } else if (allowFallbackUri) {
                            normalizeFallbackItem(requested, isLiveRadio = false)
                        } else {
                            null
                        }
                    }

                    mediaId.startsWith(RADIO_PREFIX) -> {
                        val subId = mediaId.removePrefix(RADIO_PREFIX).toLongOrNull()
                        val sub = subId?.let(subscriptionsById::get)
                            ?.takeIf {
                                it.sourceType == SourceType.RADIO && (includePrivate || !it.isPrivate)
                            }
                        if (sub != null) {
                            buildRadioItem(sub)
                        } else if (allowFallbackUri) {
                            normalizeFallbackItem(requested, isLiveRadio = true)
                        } else {
                            null
                        }
                    }

                    mediaId.startsWith(FEATURED_RADIO_PREFIX) -> {
                        resolveFeaturedRadioItem(mediaId)
                    }

                    mediaId.startsWith(PODCAST_PREFIX) -> {
                        val subId = mediaId.removePrefix(PODCAST_PREFIX).toLongOrNull()
                        val sub = subId?.let { db.subscriptionDao().getById(it) }
                        if (sub == null || sub.sourceType == SourceType.RADIO || (!includePrivate && sub.isPrivate)) {
                            null
                        } else {
                            val newest = db.episodeDao()
                                .getSubscriptionEpisodesNewest(sub.id, limit = 1, offset = 0)
                                .firstOrNull()
                            newest?.let { resolveEpisodeMediaItem(it.id, includePrivate = includePrivate) }
                        }
                    }

                    else -> {
                        val voiceQuery = requested.requestMetadata.searchQuery?.takeIf { it.isNotBlank() }
                        if (requested.localConfiguration == null && voiceQuery != null) {
                            search(voiceQuery, limit = 1, includePrivate = includePrivate).firstOrNull {
                                it.mediaMetadata.isPlayable == true
                            }
                        } else if (allowFallbackUri) {
                            normalizeFallbackItem(
                                requested,
                                isLiveRadio = requested.mediaMetadata.extras
                                    ?.getBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false) == true,
                            )
                        } else {
                            null
                        }
                    }
                }
            }
        }

    suspend fun getResumptionItems(includePrivate: Boolean = false): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val queueItems = db.playbackQueueDao().getQueueItems()
            val orderedIds = if (queueItems.isNotEmpty()) {
                queueItems.map { it.episode.id }
            } else {
                val recent = db.episodeDao().getRecentUnplayedPage(
                    limit = if (includePrivate) 1 else 10,
                    offset = 0,
                )
                recent.map { it.episode.id }
            }
            if (orderedIds.isNotEmpty()) {
                val episodesById = orderedIds.chunked(SQL_BATCH_LIMIT)
                    .flatMap { batch -> db.episodeDao().getEpisodesByIds(batch) }
                    .associateBy { it.id }

                val subIds = episodesById.values.map { it.subscriptionId }.distinct()
                val subsById = subscriptionsMap(subIds)
                val downloadsByEpisodeId = completedDownloadsMap(episodesById.keys.toList())
                val defaultPodcastTitle = appContext.getString(R.string.label_podcast)

                val resolved = orderedIds.mapNotNull { episodeId ->
                    val episode = episodesById[episodeId] ?: return@mapNotNull null
                    val sub = subsById[episode.subscriptionId]
                    if (!includePrivate && sub?.isPrivate == true) return@mapNotNull null
                    buildEpisodeEntityItem(
                        episode = episode,
                        showTitle = sub?.title ?: defaultPodcastTitle,
                        fallbackArtworkUrl = sub?.artworkUrl,
                        download = downloadsByEpisodeId[episode.id],
                        skipIntroSec = sub?.skipIntroSec ?: 0,
                        skipOutroSec = sub?.skipOutroSec ?: 0,
                        isPrivate = sub?.isPrivate == true,
                    )
                }
                if (resolved.isNotEmpty()) {
                    return@withContext if (queueItems.isEmpty()) resolved.take(1) else resolved
                }
            }

            val fallbackRadio = db.subscriptionDao()
                .getByType(SourceType.RADIO)
                .filter { includePrivate || !it.isPrivate }
                .sortedWith(
                    compareByDescending<SubscriptionEntity> { it.isFavorite }
                        .thenBy { it.title.lowercase() },
                )
                .firstOrNull()
            if (fallbackRadio != null) {
                return@withContext listOf(buildRadioItem(fallbackRadio))
            }

            listOf(buildFeaturedRadioItem(FEATURED_PUBLIC_STATIONS.first()))
        }

    private suspend fun resolveEpisodeMediaItem(
        episodeId: Long,
        includePrivate: Boolean = false,
    ): MediaItem? {
        val episode = db.episodeDao().getById(episodeId) ?: return null
        val sub = db.subscriptionDao().getById(episode.subscriptionId)
        if (!includePrivate && sub?.isPrivate == true) return null
        val download = db.downloadDao().getByEpisodeId(episodeId)
        return buildEpisodeEntityItem(
            episode = episode,
            showTitle = sub?.title ?: appContext.getString(R.string.label_podcast),
            fallbackArtworkUrl = sub?.artworkUrl,
            download = download,
            skipIntroSec = sub?.skipIntroSec ?: 0,
            skipOutroSec = sub?.skipOutroSec ?: 0,
            isPrivate = sub?.isPrivate == true,
        )
    }

    private suspend fun resolveRadioMediaItem(
        subscriptionId: Long,
        includePrivate: Boolean = false,
    ): MediaItem? {
        val sub = db.subscriptionDao().getById(subscriptionId) ?: return null
        if (sub.sourceType != SourceType.RADIO || (!includePrivate && sub.isPrivate)) return null
        return buildRadioItem(sub)
    }

    private suspend fun subscriptionsMap(subscriptionIds: List<Long>): Map<Long, SubscriptionEntity> {
        if (subscriptionIds.isEmpty()) return emptyMap()
        return subscriptionIds.distinct()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> db.subscriptionDao().getByIds(batch) }
            .associateBy { it.id }
    }

    private suspend fun completedDownloadsMap(episodeIds: List<Long>): Map<Long, DownloadEntity> {
        if (episodeIds.isEmpty()) return emptyMap()
        return episodeIds.distinct()
            .chunked(SQL_BATCH_LIMIT)
            .flatMap { batch -> db.downloadDao().getCompletedByEpisodeIds(batch) }
            .associateBy { it.episodeId }
    }

    private fun resourceIconUri(@DrawableRes drawableRes: Int): Uri =
        Uri.parse("android.resource://${appContext.packageName}/$drawableRes")

    private fun buildTopLevelFolderItem(folderId: String): MediaItem? = when (folderId) {
        RECENT_ID -> buildFolderItem(
            mediaId = RECENT_ID,
            title = appContext.getString(R.string.auto_folder_recent),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            artworkUri = resourceIconUri(R.drawable.ic_auto_recent),
        )
        PODCASTS_ID -> buildFolderItem(
            mediaId = PODCASTS_ID,
            title = appContext.getString(R.string.auto_folder_podcasts),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS,
            artworkUri = resourceIconUri(R.drawable.ic_auto_podcasts),
        )
        RADIOS_ID -> buildFolderItem(
            mediaId = RADIOS_ID,
            title = appContext.getString(R.string.auto_folder_radios),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS,
            artworkUri = resourceIconUri(R.drawable.ic_auto_radio),
        )
        QUEUE_ID -> buildFolderItem(
            mediaId = QUEUE_ID,
            title = appContext.getString(R.string.auto_folder_queue),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
            artworkUri = resourceIconUri(R.drawable.ic_auto_queue),
        )
        DISCOVER_RADIOS_ID -> buildFolderItem(
            mediaId = DISCOVER_RADIOS_ID,
            title = appContext.getString(R.string.auto_folder_discover),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS,
            artworkUri = resourceIconUri(R.drawable.ic_auto_discover),
        )
        else -> null
    }

    private fun featuredPublicRadioItems(): List<MediaItem> =
        FEATURED_PUBLIC_STATIONS.map(::buildFeaturedRadioItem)

    private fun resolveFeaturedRadioItem(mediaId: String): MediaItem? {
        val stationId = mediaId.removePrefix(FEATURED_RADIO_PREFIX)
        return FEATURED_PUBLIC_STATIONS
            .firstOrNull { it.id == stationId }
            ?.let(::buildFeaturedRadioItem)
    }

    private fun buildFeaturedRadioItem(station: FeaturedPublicStation): MediaItem {
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, true)
            putString(FreePodcastMediaService.EXTRA_STREAM_URL, station.streamUrl)
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(station.title)
            .setArtist(appContext.getString(R.string.auto_featured_station_subtitle))
            .setStation(station.title)
            .setArtworkUri(Uri.parse(station.artworkUrl))
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId("$FEATURED_RADIO_PREFIX${station.id}")
            .setUri(station.streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildFolderItem(
        mediaId: String,
        title: String,
        mediaType: Int,
        artist: String? = null,
        artworkUrl: String? = null,
        artworkUri: Uri? = null,
    ): MediaItem {
        val resolvedArtworkUri = artworkUri ?: artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .apply {
                if (!artist.isNullOrBlank()) setArtist(artist)
                resolvedArtworkUri?.let(::setArtworkUri)
            }
            .setMediaType(mediaType)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildPodcastFolderItem(sub: SubscriptionEntity): MediaItem = buildFolderItem(
        mediaId = "$PODCAST_PREFIX${sub.id}",
        title = sub.title,
        mediaType = MediaMetadata.MEDIA_TYPE_PODCAST,
        artist = sub.author,
        artworkUrl = sub.artworkUrl,
    )

    private fun buildRadioItem(sub: SubscriptionEntity): MediaItem {
        val streamUrl = sub.streamUrl?.takeIf { it.isNotBlank() } ?: sub.feedUrl
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, true)
            if (!sub.isPrivate) {
                putString(FreePodcastMediaService.EXTRA_STREAM_URL, streamUrl)
            }
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(sub.title)
            .setArtist(sub.author.ifBlank { appContext.getString(R.string.label_live_radio) })
            .setStation(sub.title)
            .setArtworkUri(sub.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId("$RADIO_PREFIX${sub.id}")
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildEpisodeSummaryItem(
        episode: EpisodeSummary,
        showTitle: String,
        download: DownloadEntity?,
        skipIntroSec: Int = 0,
        skipOutroSec: Int = 0,
        isPrivate: Boolean = false,
    ): MediaItem = buildEpisodeMediaItemInternal(
        episodeId = episode.id,
        title = episode.title,
        audioUrl = episode.audioUrl,
        durationMs = episode.durationMs,
        artworkUrl = episode.artworkUrl,
        playbackPositionMs = episode.playbackPositionMs,
        descriptionHtml = null,
        showTitle = showTitle,
        download = download,
        skipIntroSec = skipIntroSec,
        skipOutroSec = skipOutroSec,
        isPrivate = isPrivate,
    )

    private fun buildEpisodeEntityItem(
        episode: EpisodeEntity,
        showTitle: String,
        fallbackArtworkUrl: String?,
        download: DownloadEntity?,
        skipIntroSec: Int = 0,
        skipOutroSec: Int = 0,
        isPrivate: Boolean = false,
    ): MediaItem = buildEpisodeMediaItemInternal(
        episodeId = episode.id,
        title = episode.title,
        audioUrl = episode.audioUrl,
        durationMs = episode.durationMs,
        artworkUrl = episode.artworkUrl?.takeIf { it.isNotBlank() } ?: fallbackArtworkUrl,
        playbackPositionMs = episode.playbackPositionMs,
        descriptionHtml = episode.descriptionHtml,
        showTitle = showTitle,
        download = download,
        skipIntroSec = skipIntroSec,
        skipOutroSec = skipOutroSec,
        isPrivate = isPrivate,
    )

    private fun buildEpisodeMediaItemInternal(
        episodeId: Long,
        title: String,
        audioUrl: String,
        durationMs: Long,
        artworkUrl: String?,
        playbackPositionMs: Long,
        descriptionHtml: String?,
        showTitle: String,
        download: DownloadEntity?,
        skipIntroSec: Int,
        skipOutroSec: Int,
        isPrivate: Boolean,
    ): MediaItem {
        val (playableUri, isLocal) = resolvePlayableUri(audioUrl, download)
        val normalizedSkipIntro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipIntroSec)
        val normalizedSkipOutro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipOutroSec)
        val resumePos = EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
            savedPositionMs = playbackPositionMs,
            durationMs = durationMs,
            skipIntroSeconds = normalizedSkipIntro,
        )
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false)
            putLong(FreePodcastMediaService.EXTRA_EPISODE_ID, episodeId)
            if (descriptionHtml != null) {
                putString(FreePodcastMediaService.EXTRA_DESCRIPTION_HTML, descriptionHtml)
            }
            if (!isPrivate) {
                putString(FreePodcastMediaService.EXTRA_STREAM_URL, playableUri)
            }
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, isLocal)
            putLong(FreePodcastMediaService.EXTRA_RESUME_POSITION_MS, resumePos)
            putInt(FreePodcastMediaService.EXTRA_SKIP_INTRO_SEC, normalizedSkipIntro)
            putInt(FreePodcastMediaService.EXTRA_SKIP_OUTRO_SEC, normalizedSkipOutro)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(showTitle)
            .setAlbumTitle(showTitle)
            .setArtworkUri(artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setDurationMs(durationMs.takeIf { it > 0L })
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId("$EPISODE_PREFIX$episodeId")
            .setUri(playableUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun normalizeFallbackItem(requested: MediaItem, isLiveRadio: Boolean): MediaItem? {
        val existingUri = requested.localConfiguration?.uri?.toString()
            ?: requested.requestMetadata.mediaUri?.toString()
            ?: requested.mediaMetadata.extras?.getString(FreePodcastMediaService.EXTRA_STREAM_URL)
        if (existingUri.isNullOrBlank()) return null

        val scheme = Uri.parse(existingUri).scheme?.lowercase()
        val isLocal = !isLiveRadio && (scheme == "file" || scheme == "content")
        val updatedExtras = Bundle(requested.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, isLiveRadio)
            putString(FreePodcastMediaService.EXTRA_STREAM_URL, existingUri)
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, isLocal)
        }
        val metadataBuilder = requested.mediaMetadata.buildUpon()
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(updatedExtras)
        if (isLiveRadio) {
            metadataBuilder.setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            if (requested.mediaMetadata.station.isNullOrBlank() && !requested.mediaMetadata.title.isNullOrBlank()) {
                metadataBuilder.setStation(requested.mediaMetadata.title)
            }
        } else if (requested.mediaMetadata.mediaType == null) {
            metadataBuilder.setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
        }

        return requested.buildUpon()
            .setUri(existingUri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun resolvePlayableUri(remoteAudioUrl: String, download: DownloadEntity?): Pair<String, Boolean> {
        if (download?.status == DownloadStatus.COMPLETED && !download.localFileUri.isNullOrBlank()) {
            val uri = Uri.parse(download.localFileUri)
            val fileExists = uri.scheme == "file" && uri.path?.let { File(it).exists() } == true
            if (fileExists) return download.localFileUri to true
        }
        val scheme = Uri.parse(remoteAudioUrl).scheme?.lowercase()
        return remoteAudioUrl to (scheme == "file" || scheme == "content")
    }

    private fun <T> paginateList(items: List<T>, offset: Int, limit: Int): List<T> {
        if (offset >= items.size || limit <= 0) return emptyList()
        return items.subList(offset, minOf(offset + limit, items.size))
    }

    private data class FeaturedPublicStation(
        val id: String,
        val title: String,
        val streamUrl: String,
        val artworkUrl: String,
    )

    companion object {
        const val ROOT_ID = "freepodcast_root"
        const val RECENT_ID = "node_recent"
        const val PODCASTS_ID = "node_podcasts"
        const val RADIOS_ID = "node_radios"
        const val QUEUE_ID = "node_queue"
        const val DISCOVER_RADIOS_ID = "discover_radios"

        const val PODCAST_PREFIX = "pod_"
        const val EPISODE_PREFIX = "ep_"
        const val RADIO_PREFIX = "radio_"
        const val FEATURED_RADIO_PREFIX = "featured_radio_"

        private const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val CONTENT_STYLE_LIST_ITEM_HINT_VALUE = 1

        private const val MAX_PAGE_SIZE = 50
        private const val SQL_BATCH_LIMIT = 500
        private const val RECENT_SEARCH_SCAN_LIMIT = 200

        private val FEATURED_PUBLIC_STATIONS = listOf(
            FeaturedPublicStation(
                id = "groovesalad",
                title = "SomaFM: Groove Salad",
                streamUrl = "https://ice1.somafm.com/groovesalad-128-aac",
                artworkUrl = "https://api.somafm.com/img3/groovesalad-400.jpg",
            ),
            FeaturedPublicStation(
                id = "dronezone",
                title = "SomaFM: Drone Zone",
                streamUrl = "https://ice2.somafm.com/dronezone-128-aac",
                artworkUrl = "https://api.somafm.com/img3/dronezone-400.jpg",
            ),
            FeaturedPublicStation(
                id = "secretagent",
                title = "SomaFM: Secret Agent",
                streamUrl = "https://ice4.somafm.com/secretagent-128-aac",
                artworkUrl = "https://api.somafm.com/img3/secretagent-400.jpg",
            ),
            FeaturedPublicStation(
                id = "defcon",
                title = "SomaFM: DEF CON Radio",
                streamUrl = "https://ice6.somafm.com/defcon-128-aac",
                artworkUrl = "https://api.somafm.com/img3/defcon-400.png",
            ),
        )
    }
}
