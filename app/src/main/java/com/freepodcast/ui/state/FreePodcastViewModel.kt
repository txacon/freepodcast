package com.freepodcast.ui.state

import android.app.Application
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freepodcast.R
import com.freepodcast.core.backup.FullBackupManager
import com.freepodcast.core.settings.AppSettings
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.AutoBackupFrequency
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.system.AlarmAudioExporter
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.UnifiedDirectoryRepository
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.repository.LibraryRepository
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.playback.PlayerControllerHolder
import com.freepodcast.playback.PlayerUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class FreePodcastViewModel(application: Application) : AndroidViewModel(application) {

    private val libraryRepo = LibraryRepository(application)
    private val directoryRepo = UnifiedDirectoryRepository(application)
    private val settingsRepo = AppSettingsRepository.getInstance(application)
    private val backupManager = FullBackupManager(application)

    val settings: StateFlow<AppSettings> = settingsRepo.settings

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _lastAutoBackupTimestamp = MutableStateFlow(backupManager.getLastAutoBackupTimestamp())
    val lastAutoBackupTimestamp: StateFlow<Long> = _lastAutoBackupTimestamp.asStateFlow()

    private val playerConnected = CompletableDeferred<Unit>()

    val playerHolder = PlayerControllerHolder(
        context = application,
        onPersistProgress = { episodeId, positionMs, durationMs ->
            viewModelScope.launch {
                libraryRepo.saveEpisodeProgress(episodeId, positionMs, durationMs)
            }
        },
        onConnected = {
            playerConnected.complete(Unit)
            restoreQueueIfIdle()
        },
    ).apply { connect() }

    val playerState: StateFlow<PlayerUiState> = playerHolder.uiState

    val subscriptions: StateFlow<List<SubscriptionEntity>> = libraryRepo.observeSubscriptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val hasPodcastSubscriptions: StateFlow<Boolean> = subscriptions
        .map { list -> list.any { it.sourceType == SourceType.PODCAST } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val subscribedUrls: StateFlow<Set<String>> = libraryRepo.observeSubscribedFeedUrls()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val queueItems: StateFlow<List<QueueEpisodeItem>> = libraryRepo.observeQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyItems: StateFlow<List<ListeningHistoryEntity>> = libraryRepo.observeHistory(limit = 30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentEpisodeBookmarks: StateFlow<List<BookmarkEntity>> = playerState
        .map { if (it.isLiveRadio) null else it.episodeId }
        .distinctUntilChanged()
        .flatMapLatest { episodeId ->
            if (episodeId == null) flowOf(emptyList()) else libraryRepo.observeBookmarks(episodeId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _recentEpisodes = MutableStateFlow<List<RecentEpisodeItem>>(emptyList())
    val recentEpisodes: StateFlow<List<RecentEpisodeItem>> = _recentEpisodes.asStateFlow()

    private val _hasMoreRecentEpisodes = MutableStateFlow(false)
    val hasMoreRecentEpisodes: StateFlow<Boolean> = _hasMoreRecentEpisodes.asStateFlow()

    val downloadedItems: StateFlow<List<DownloadedEpisodeItem>> = libraryRepo.observeDownloadedEpisodeItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedEpisodeIds: StateFlow<Set<Long>> = downloadedItems
        .map { list -> list.map { it.episode.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val activeDownloadEpisodeIds: StateFlow<Set<Long>> = libraryRepo.observeActiveDownloadEpisodeIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _selectedSubscription = MutableStateFlow<SubscriptionEntity?>(null)
    val selectedSubscription: StateFlow<SubscriptionEntity?> = _selectedSubscription.asStateFlow()

    private val _episodeSortOrder = MutableStateFlow(EpisodeSortOrder.NEWEST)
    val episodeSortOrder: StateFlow<EpisodeSortOrder> = _episodeSortOrder.asStateFlow()

    private val _selectedEpisodes = MutableStateFlow<List<EpisodeSummary>>(emptyList())
    val selectedEpisodes: StateFlow<List<EpisodeSummary>> = _selectedEpisodes.asStateFlow()

    private val _hasMoreSelectedEpisodes = MutableStateFlow(false)
    val hasMoreSelectedEpisodes: StateFlow<Boolean> = _hasMoreSelectedEpisodes.asStateFlow()

    private val _isRefreshingFeed = MutableStateFlow(false)
    val isRefreshingFeed: StateFlow<Boolean> = _isRefreshingFeed.asStateFlow()

    private val _isSubscribing = MutableStateFlow(false)
    val isSubscribing: StateFlow<Boolean> = _isSubscribing.asStateFlow()

    private var selectedEpisodesJob: Job? = null
    private var isLoadingMoreSelected = false
    private var recentEpisodesJob: Job? = null
    private var isLoadingRecentEpisodes = false
    private var previewJob: Job? = null
    private var radioBrowseJob: Job? = null
    private var lastSearchQuery: String = ""

    private val _searchResults = MutableStateFlow(UnifiedSearchResult(emptyList(), emptyList()))
    val searchResults: StateFlow<UnifiedSearchResult> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _previewPodcast = MutableStateFlow<PodcastSearchResult?>(null)
    val previewPodcast: StateFlow<PodcastSearchResult?> = _previewPodcast.asStateFlow()

    private val _previewFeed = MutableStateFlow<ParsedFeed?>(null)
    val previewFeed: StateFlow<ParsedFeed?> = _previewFeed.asStateFlow()

    private val _isLoadingPreview = MutableStateFlow(false)
    val isLoadingPreview: StateFlow<Boolean> = _isLoadingPreview.asStateFlow()

    private val _previewError = MutableStateFlow(false)
    val previewError: StateFlow<Boolean> = _previewError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            val restoredCount = backupManager.restoreAutoBackupIfFreshInstall()
            if (restoredCount > 0) {
                loadRecentEpisodes(reset = true)
                _lastAutoBackupTimestamp.value = backupManager.getLastAutoBackupTimestamp()
            }
        }
        loadDefaultDirectory()
        loadRecentEpisodes(reset = true)
    }

    private fun restoreQueueIfIdle() {
        viewModelScope.launch {
            val payloads = libraryRepo.getQueuePayloads()
            playerHolder.restoreQueueIfIdle(payloads)
        }
    }

    fun setUiVisible(visible: Boolean) {
        playerHolder.setUiVisible(visible)
        if (visible) {
            viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
        }
    }

    fun selectSubscription(subscription: SubscriptionEntity?) {
        _selectedSubscription.value = subscription
        selectedEpisodesJob?.cancel()
        isLoadingMoreSelected = false
        if (subscription == null || subscription.sourceType != SourceType.PODCAST) {
            _selectedEpisodes.value = emptyList()
            _hasMoreSelectedEpisodes.value = false
            return
        }
        loadSelectedEpisodesPage(subscription.id, _episodeSortOrder.value, reset = true)
    }

    fun setEpisodeSortOrder(order: EpisodeSortOrder) {
        if (_episodeSortOrder.value == order) return
        _episodeSortOrder.value = order
        val sub = _selectedSubscription.value ?: return
        if (sub.sourceType != SourceType.PODCAST) return
        selectedEpisodesJob?.cancel()
        isLoadingMoreSelected = false
        loadSelectedEpisodesPage(sub.id, order, reset = true)
    }

    fun loadMoreSelectedEpisodes() {
        val sub = _selectedSubscription.value ?: return
        if (isLoadingMoreSelected || !_hasMoreSelectedEpisodes.value) return
        loadSelectedEpisodesPage(sub.id, _episodeSortOrder.value, reset = false)
    }

    fun refreshSelectedFeed() {
        val sub = _selectedSubscription.value ?: return
        if (sub.sourceType != SourceType.PODCAST || _isRefreshingFeed.value) return
        viewModelScope.launch {
            _isRefreshingFeed.value = true
            libraryRepo.refreshSubscription(sub.id)
                .onSuccess { added ->
                    loadSelectedEpisodesPage(sub.id, _episodeSortOrder.value, reset = true)
                    _statusMessage.value = if (added > 0) {
                        getApplication<Application>().getString(R.string.msg_new_episodes_count, added)
                    } else {
                        getApplication<Application>().getString(R.string.msg_feed_updated)
                    }
                }
                .onFailure { error ->
                    _statusMessage.value = error.message
                        ?: getApplication<Application>().getString(R.string.msg_feed_refresh_error)
                }
            _isRefreshingFeed.value = false
        }
    }

    private fun loadSelectedEpisodesPage(
        subscriptionId: Long,
        sortOrder: EpisodeSortOrder,
        reset: Boolean,
    ) {
        val offset = if (reset) 0 else _selectedEpisodes.value.size
        isLoadingMoreSelected = true
        selectedEpisodesJob = viewModelScope.launch {
            try {
                val page = libraryRepo.loadSubscriptionEpisodesPage(
                    subscriptionId = subscriptionId,
                    sortOrder = sortOrder,
                    pageSize = EPISODES_PAGE_SIZE,
                    offset = offset,
                )
                if (_selectedSubscription.value?.id != subscriptionId || _episodeSortOrder.value != sortOrder) {
                    return@launch
                }
                _selectedEpisodes.value = if (reset) page else _selectedEpisodes.value + page
                _hasMoreSelectedEpisodes.value = page.size == EPISODES_PAGE_SIZE
            } finally {
                isLoadingMoreSelected = false
            }
        }
    }

    fun loadRecentEpisodes(reset: Boolean) {
        if (!reset && (isLoadingRecentEpisodes || !_hasMoreRecentEpisodes.value)) return
        if (reset) {
            recentEpisodesJob?.cancel()
        }
        val offset = if (reset) 0 else _recentEpisodes.value.size
        isLoadingRecentEpisodes = true
        recentEpisodesJob = viewModelScope.launch {
            try {
                val page = libraryRepo.loadRecentUnplayedPage(
                    pageSize = EPISODES_PAGE_SIZE,
                    offset = offset,
                )
                _recentEpisodes.value = if (reset) page else _recentEpisodes.value + page
                _hasMoreRecentEpisodes.value = page.size == EPISODES_PAGE_SIZE
            } finally {
                isLoadingRecentEpisodes = false
            }
        }
    }

    fun onSubscriptionTap(subscription: SubscriptionEntity) {
        if (subscription.sourceType == SourceType.RADIO) {
            if (isMobileStreamingBlocked(isLocalUri = false)) return
            playerHolder.playSubscriptionRadio(subscription)
            val streamUrl = subscription.streamUrl ?: subscription.feedUrl
            recordHistoryAsync(
                itemKey = "radio:$streamUrl",
                isLiveRadio = true,
                subscriptionId = subscription.id,
                title = subscription.title,
                subtitle = subscription.author,
                streamOrAudioUrl = streamUrl,
                artworkUrl = subscription.artworkUrl,
            )
        } else {
            selectSubscription(subscription)
        }
    }

    fun toggleSubscriptionFavorite(subscription: SubscriptionEntity) {
        viewModelScope.launch {
            libraryRepo.setFavorite(subscription.id, !subscription.isFavorite)
        }
    }

    fun toggleSelectedAutoCleanup() {
        val current = _selectedSubscription.value ?: return
        val next = !current.autoCleanupPlayed
        _selectedSubscription.value = current.copy(autoCleanupPlayed = next)
        viewModelScope.launch {
            libraryRepo.setAutoCleanup(current.id, next)
        }
    }

    fun toggleSelectedAutoDownload() {
        val current = _selectedSubscription.value ?: return
        val next = !current.autoDownloadNew
        _selectedSubscription.value = current.copy(autoDownloadNew = next)
        viewModelScope.launch {
            libraryRepo.setAutoDownloadNew(current.id, next)
        }
    }

    fun playEpisode(episode: EpisodeSummary, showTitle: String? = null) {
        playEpisodeById(episode.id, showTitle)
    }

    private fun playEpisodeById(episodeId: Long, showTitle: String? = null) {
        viewModelScope.launch {
            val singlePayload = libraryRepo.getPlayableEpisodePayload(episodeId, showTitle) ?: return@launch
            val isLocal = singlePayload.playableUri.startsWith("file:") ||
                singlePayload.playableUri.startsWith("content:")
            if (isMobileStreamingBlocked(isLocalUri = isLocal)) return@launch

            var allPayloads = libraryRepo.getQueuePayloads()
            var targetIndex = allPayloads.indexOfFirst { it.episode.id == episodeId }
            if (targetIndex < 0) {
                libraryRepo.insertNextInQueue(episodeId, afterEpisodeId = null)
                allPayloads = libraryRepo.getQueuePayloads()
                targetIndex = allPayloads.indexOfFirst { it.episode.id == episodeId }.coerceAtLeast(0)
            }
            val shouldApplyDefaultSpeed = !playerState.value.hasMedia || playerState.value.isLiveRadio
            if (allPayloads.isNotEmpty()) {
                playerHolder.playQueue(allPayloads, targetIndex)
            } else {
                playerHolder.playQueue(listOf(singlePayload), 0)
            }
            if (shouldApplyDefaultSpeed) {
                playerHolder.setPlaybackSpeed(settings.value.defaultPlaybackSpeed)
            }
            recordHistoryAsync(
                itemKey = "ep:${singlePayload.episode.id}",
                isLiveRadio = false,
                episodeId = singlePayload.episode.id,
                subscriptionId = singlePayload.episode.subscriptionId,
                title = singlePayload.episode.title,
                subtitle = singlePayload.showTitle,
                streamOrAudioUrl = singlePayload.episode.audioUrl,
                artworkUrl = singlePayload.episode.artworkUrl,
            )
        }
    }

    fun playHistoryItem(item: ListeningHistoryEntity) {
        if (item.isLiveRadio) {
            if (isMobileStreamingBlocked(isLocalUri = false)) return
            playerHolder.playRadioResult(
                RadioStationResult(
                    title = item.title,
                    subtitle = item.subtitle,
                    artworkUrl = item.artworkUrl,
                    streamUrl = item.streamOrAudioUrl,
                    codec = "",
                    bitrateKbps = 0,
                    isHls = item.streamOrAudioUrl.contains(".m3u8", ignoreCase = true),
                    countryCode = "",
                ),
            )
            recordHistoryAsync(
                itemKey = item.itemKey,
                isLiveRadio = true,
                subscriptionId = item.subscriptionId,
                title = item.title,
                subtitle = item.subtitle,
                streamOrAudioUrl = item.streamOrAudioUrl,
                artworkUrl = item.artworkUrl,
            )
            return
        }

        val epId = item.episodeId
        if (epId != null) {
            viewModelScope.launch {
                val payload = libraryRepo.getPlayableEpisodePayload(epId, item.subtitle)
                if (payload != null) {
                    playEpisodeById(epId, item.subtitle)
                } else {
                    if (isMobileStreamingBlocked(isLocalUri = false)) return@launch
                    playerHolder.playPreviewEpisode(
                        title = item.title,
                        showTitle = item.subtitle,
                        audioUrl = item.streamOrAudioUrl,
                        artworkUrl = item.artworkUrl,
                        descriptionHtml = "",
                        defaultSpeed = settings.value.defaultPlaybackSpeed,
                    )
                    recordHistoryAsync(
                        itemKey = item.itemKey,
                        isLiveRadio = false,
                        title = item.title,
                        subtitle = item.subtitle,
                        streamOrAudioUrl = item.streamOrAudioUrl,
                        artworkUrl = item.artworkUrl,
                    )
                }
            }
        } else {
            if (isMobileStreamingBlocked(isLocalUri = false)) return
            playerHolder.playPreviewEpisode(
                title = item.title,
                showTitle = item.subtitle,
                audioUrl = item.streamOrAudioUrl,
                artworkUrl = item.artworkUrl,
                descriptionHtml = "",
                defaultSpeed = settings.value.defaultPlaybackSpeed,
            )
            recordHistoryAsync(
                itemKey = item.itemKey,
                isLiveRadio = false,
                title = item.title,
                subtitle = item.subtitle,
                streamOrAudioUrl = item.streamOrAudioUrl,
                artworkUrl = item.artworkUrl,
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepo.clearHistory()
        }
    }

    fun addBookmark(positionMs: Long, note: String) {
        val episodeId = playerState.value.takeIf { !it.isLiveRadio }?.episodeId ?: return
        viewModelScope.launch {
            libraryRepo.addBookmark(episodeId = episodeId, positionMs = positionMs, note = note)
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_bookmark_saved)
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch {
            libraryRepo.deleteBookmark(bookmarkId)
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_bookmark_deleted)
        }
    }

    private fun recordHistoryAsync(
        itemKey: String,
        isLiveRadio: Boolean,
        episodeId: Long? = null,
        subscriptionId: Long? = null,
        title: String,
        subtitle: String = "",
        streamOrAudioUrl: String,
        artworkUrl: String? = null,
    ) {
        viewModelScope.launch {
            libraryRepo.recordListeningHistory(
                itemKey = itemKey,
                isLiveRadio = isLiveRadio,
                episodeId = episodeId,
                subscriptionId = subscriptionId,
                title = title,
                subtitle = subtitle,
                streamOrAudioUrl = streamOrAudioUrl,
                artworkUrl = artworkUrl,
            )
        }
    }

    fun addToQueue(episode: EpisodeSummary) {
        viewModelScope.launch {
            libraryRepo.appendToQueue(episode.id)
            if (!playerState.value.hasMedia) {
                playerHolder.restoreQueueIfIdle(libraryRepo.getQueuePayloads())
            } else if (!playerState.value.isLiveRadio) {
                libraryRepo.getPlayableEpisodePayload(episode.id)?.let { payload ->
                    playerHolder.appendMediaItem(payload)
                }
            }
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_added_to_queue)
        }
    }

    fun playNext(episode: EpisodeSummary) {
        viewModelScope.launch {
            val anchorEpisodeId = if (playerState.value.isLiveRadio) null else playerState.value.episodeId
            libraryRepo.insertNextInQueue(episode.id, anchorEpisodeId)
            if (!playerState.value.hasMedia) {
                playerHolder.restoreQueueIfIdle(libraryRepo.getQueuePayloads())
            } else if (!playerState.value.isLiveRadio) {
                libraryRepo.getPlayableEpisodePayload(episode.id)?.let { payload ->
                    playerHolder.insertNextMediaItem(payload)
                }
            }
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_playing_next)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            libraryRepo.moveQueueItem(fromIndex, toIndex)
            playerHolder.moveQueueItem(fromIndex, toIndex)
        }
    }

    fun removeFromQueue(episodeId: Long, index: Int) {
        viewModelScope.launch {
            libraryRepo.removeFromQueue(episodeId)
            playerHolder.removeQueueItem(index)
        }
    }

    fun playQueueAt(index: Int) {
        viewModelScope.launch {
            val state = playerState.value
            if (state.isLiveRadio || !state.hasMedia) {
                val payloads = libraryRepo.getQueuePayloads()
                if (payloads.isNotEmpty()) {
                    playerHolder.playQueue(payloads, index)
                }
            } else {
                playerHolder.jumpToQueueIndex(index)
            }
        }
    }

    fun resumeQueue() {
        playQueueAt(0)
    }

    fun clearQueue() {
        viewModelScope.launch {
            libraryRepo.clearQueue()
            playerHolder.clearPodcastQueue()
        }
    }

    fun clearPlaybackError() {
        playerHolder.clearError()
    }

    fun downloadEpisode(episode: EpisodeSummary) {
        viewModelScope.launch {
            libraryRepo.enqueueDownload(episode)
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_download_started)
        }
    }

    fun deleteDownload(episodeId: Long) {
        viewModelScope.launch {
            libraryRepo.deleteDownload(episodeId)
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_download_deleted)
        }
    }

    fun deletePlayedDownloads() {
        viewModelScope.launch {
            val count = libraryRepo.deletePlayedDownloads()
            _statusMessage.value = if (count > 0) {
                getApplication<Application>().getString(R.string.msg_played_downloads_deleted, count)
            } else {
                getApplication<Application>().getString(R.string.msg_no_played_downloads)
            }
        }
    }

    fun deleteAllDownloads() {
        viewModelScope.launch {
            val count = libraryRepo.deleteAllDownloads()
            _statusMessage.value = if (count > 0) {
                getApplication<Application>().getString(R.string.msg_all_downloads_cleared, count)
            } else {
                getApplication<Application>().getString(R.string.msg_no_downloads_to_clear)
            }
        }
    }

    fun exportDownloadAsAlarm(item: DownloadedEpisodeItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val localUri = item.localFileUri
            if (localUri.isNullOrBlank()) {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_alarm_export_error)
                return@launch
            }
            AlarmAudioExporter.exportToSystemAlarms(
                context = getApplication(),
                localFileUri = localUri,
                title = item.episode.title,
            ).onSuccess { exportedPath ->
                _statusMessage.value = getApplication<Application>().getString(
                    R.string.msg_alarm_exported,
                    exportedPath,
                )
            }.onFailure {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_alarm_export_error)
            }
        }
    }

    fun refreshDownloads() {
        viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
    }

    fun loadDefaultDirectory() {
        lastSearchQuery = ""
        viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = directoryRepo.loadDefaultCatalog()
            _isSearching.value = false
        }
    }

    fun searchDirectory(query: String) {
        lastSearchQuery = query.trim()
        viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = directoryRepo.searchAll(lastSearchQuery)
            _isSearching.value = false
        }
    }

    fun retryDirectorySearch() {
        if (lastSearchQuery.isBlank()) {
            loadDefaultDirectory()
        } else {
            searchDirectory(lastSearchQuery)
        }
    }

    fun browseRadioByFilter(countryCode: String?, tag: String?) {
        radioBrowseJob?.cancel()
        radioBrowseJob = viewModelScope.launch {
            _isSearching.value = true
            val stations = directoryRepo.browseRadioStations(
                countryCode = countryCode,
                tag = tag,
            )
            _searchResults.value = _searchResults.value.copy(stations = stations)
            _isSearching.value = false
        }
    }

    fun openPodcastPreview(podcast: PodcastSearchResult) {
        _previewPodcast.value = podcast
        _previewFeed.value = null
        _previewError.value = false
        _isLoadingPreview.value = true
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            directoryRepo.fetchPodcastPreview(podcast.feedUrl)
                .onSuccess { feed ->
                    if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _previewFeed.value = feed
                        _isLoadingPreview.value = false
                    }
                }
                .onFailure {
                    if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _previewError.value = true
                        _isLoadingPreview.value = false
                    }
                }
        }
    }

    fun retryPodcastPreview() {
        val current = _previewPodcast.value ?: return
        openPodcastPreview(current)
    }

    fun dismissPodcastPreview() {
        previewJob?.cancel()
        _previewPodcast.value = null
        _previewFeed.value = null
        _isLoadingPreview.value = false
        _previewError.value = false
    }

    fun playPreviewEpisode(
        episode: ParsedEpisode,
        showTitle: String,
        fallbackArtworkUrl: String?,
    ) {
        if (isMobileStreamingBlocked(isLocalUri = false)) return
        val artwork = episode.artworkUrl ?: fallbackArtworkUrl
        playerHolder.playPreviewEpisode(
            title = episode.title,
            showTitle = showTitle,
            audioUrl = episode.audioUrl,
            artworkUrl = artwork,
            descriptionHtml = episode.descriptionHtml,
            defaultSpeed = settings.value.defaultPlaybackSpeed,
        )
        recordHistoryAsync(
            itemKey = "preview:${episode.audioUrl}",
            isLiveRadio = false,
            title = episode.title,
            subtitle = showTitle,
            streamOrAudioUrl = episode.audioUrl,
            artworkUrl = artwork,
        )
        _statusMessage.value = getApplication<Application>().getString(R.string.preview_playing_notice)
    }

    fun subscribePodcast(result: PodcastSearchResult) {
        subscribeRssUrl(result.feedUrl)
    }

    fun subscribeRssUrl(feedUrl: String) {
        viewModelScope.launch {
            _isSubscribing.value = true
            val outcome = libraryRepo.subscribePodcastRss(feedUrl)
            _isSubscribing.value = false
            _statusMessage.value = outcome.fold(
                onSuccess = { added ->
                    if (added) {
                        loadRecentEpisodes(reset = true)
                        getApplication<Application>().getString(R.string.msg_subscription_added)
                    } else {
                        getApplication<Application>().getString(R.string.msg_already_subscribed)
                    }
                },
                onFailure = {
                    it.message ?: getApplication<Application>().getString(R.string.msg_rss_error)
                },
            )
        }
    }

    fun subscribeManualRadio(title: String, streamUrl: String) {
        viewModelScope.launch {
            val outcome = libraryRepo.subscribeManualRadio(title, streamUrl)
            _statusMessage.value = outcome.fold(
                onSuccess = { added ->
                    if (added) {
                        getApplication<Application>().getString(R.string.msg_radio_added)
                    } else {
                        getApplication<Application>().getString(R.string.msg_radio_already_subscribed)
                    }
                },
                onFailure = {
                    it.message ?: getApplication<Application>().getString(R.string.error_invalid_http_url)
                },
            )
        }
    }

    fun playRadioStation(station: RadioStationResult) {
        if (isMobileStreamingBlocked(isLocalUri = false)) return
        playerHolder.playRadioResult(station)
        recordHistoryAsync(
            itemKey = "radio:${station.streamUrl}",
            isLiveRadio = true,
            title = station.title,
            subtitle = station.subtitle,
            streamOrAudioUrl = station.streamUrl,
            artworkUrl = station.artworkUrl,
        )
    }

    fun exportFullBackup() {
        viewModelScope.launch {
            backupManager.exportBackupToDownloads()
                .onSuccess { fileName ->
                    _lastAutoBackupTimestamp.value = backupManager.getLastAutoBackupTimestamp()
                    _statusMessage.value = getApplication<Application>().getString(
                        R.string.msg_backup_saved,
                        fileName,
                    )
                }
                .onFailure {
                    _statusMessage.value = getApplication<Application>().getString(R.string.msg_backup_error)
                }
        }
    }

    fun restoreFullBackup(uri: Uri) {
        viewModelScope.launch {
            backupManager.restoreBackupFromUri(uri)
                .onSuccess { restoredCount ->
                    loadRecentEpisodes(reset = true)
                    _statusMessage.value = getApplication<Application>().getString(
                        R.string.msg_backup_restored,
                        restoredCount,
                    )
                }
                .onFailure {
                    _statusMessage.value = getApplication<Application>().getString(R.string.msg_backup_error)
                }
        }
    }

    fun setWifiOnlyDownloadsAndSync(enabled: Boolean) = settingsRepo.setWifiOnlyDownloadsAndSync(enabled)
    fun setBlockStreamingOnMobileData(enabled: Boolean) = settingsRepo.setBlockStreamingOnMobileData(enabled)
    fun setBufferProfile(profile: BufferProfile) = settingsRepo.setBufferProfile(profile)
    fun setHardwareOffloadEnabled(enabled: Boolean) = settingsRepo.setHardwareOffloadEnabled(enabled)
    fun setSkipSilenceEnabled(enabled: Boolean) = settingsRepo.setSkipSilenceEnabled(enabled)
    fun setVoiceBoostEnabled(enabled: Boolean) = settingsRepo.setVoiceBoostEnabled(enabled)
    fun setSeekBackSeconds(seconds: Int) = settingsRepo.setSeekBackSeconds(seconds)
    fun setSeekForwardSeconds(seconds: Int) = settingsRepo.setSeekForwardSeconds(seconds)
    fun setDefaultPlaybackSpeed(speed: Float) = settingsRepo.setDefaultPlaybackSpeed(speed)
    fun setSyncIntervalHours(hours: Int) = settingsRepo.setSyncIntervalHours(hours)
    fun setGlobalAutoCleanup(enabled: Boolean) = settingsRepo.setGlobalAutoCleanup(enabled)
    fun setAutoBackupFrequency(frequency: AutoBackupFrequency) = settingsRepo.setAutoBackupFrequency(frequency)
    fun setThemeMode(mode: AppThemeMode) = settingsRepo.setThemeMode(mode)

    fun refreshBackupStatus() {
        _lastAutoBackupTimestamp.value = backupManager.getLastAutoBackupTimestamp()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheSizeBytes.value = libraryRepo.calculateCacheSizeBytes()
        }
    }

    fun clearTemporaryCache() {
        viewModelScope.launch {
            libraryRepo.clearTemporaryCache()
            _cacheSizeBytes.value = libraryRepo.calculateCacheSizeBytes()
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_cache_cleared)
        }
    }

    fun showLanguageSettingsHint() {
        _statusMessage.value = getApplication<Application>().getString(R.string.msg_language_settings_hint)
    }

    private fun isMobileStreamingBlocked(isLocalUri: Boolean): Boolean {
        if (isLocalUri) return false
        if (settings.value.blockStreamingOnMobileData && libraryRepo.isOnMeteredNetwork()) {
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_mobile_streaming_blocked)
            return true
        }
        return false
    }

    fun toggleRadioSubscription(station: RadioStationResult) {
        viewModelScope.launch {
            val isSubscribed = libraryRepo.toggleRadioSubscription(station)
            _statusMessage.value = if (isSubscribed) {
                getApplication<Application>().getString(R.string.msg_radio_subscribed)
            } else {
                getApplication<Application>().getString(R.string.msg_radio_unsubscribed)
            }
        }
    }

    fun unsubscribe(subscriptionId: Long) {
        viewModelScope.launch {
            libraryRepo.unsubscribe(subscriptionId)
            if (_selectedSubscription.value?.id == subscriptionId) {
                selectSubscription(null)
            }
        }
    }

    fun importOpml(uri: Uri) {
        viewModelScope.launch {
            val stream = getApplication<Application>().contentResolver.openInputStream(uri)
            if (stream == null) {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_open_error)
                return@launch
            }
            _isSubscribing.value = true
            val importedCount = libraryRepo.importOpml(stream)
            _isSubscribing.value = false
            loadRecentEpisodes(reset = true)
            _statusMessage.value = getApplication<Application>().getString(
                R.string.msg_opml_imported,
                importedCount,
            )
        }
    }

    fun exportOpmlToDownloads() {
        viewModelScope.launch {
            libraryRepo.exportOpmlToDownloads()
                .onSuccess { path ->
                    _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_saved, path)
                }
                .onFailure { error ->
                    _statusMessage.value = error.message
                        ?: getApplication<Application>().getString(R.string.msg_opml_save_error)
                }
        }
    }

    fun prepareOpmlShareFile(onReady: (Uri) -> Unit) {
        viewModelScope.launch {
            libraryRepo.exportOpmlToCacheFile()
                .onSuccess { file ->
                    val app = getApplication<Application>()
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                    onReady(uri)
                }
                .onFailure { error ->
                    _statusMessage.value = error.message
                        ?: getApplication<Application>().getString(R.string.msg_opml_save_error)
                }
        }
    }

    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            val xml = libraryRepo.exportOpml()
            val out = getApplication<Application>().contentResolver.openOutputStream(uri)
            if (out == null) {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_save_error)
                return@launch
            }
            out.writer(Charsets.UTF_8).buffered(32 * 1024).use { it.write(xml) }
            _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_exported)
        }
    }

    fun handleExternalIntent(intent: Intent) {
        val query: String = when {
            intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                intent.getStringExtra(SearchManager.QUERY)?.trim().orEmpty()
            }
            intent.action == Intent.ACTION_VIEW &&
                intent.data?.scheme == "freepodcast" &&
                intent.data?.host == "play" -> {
                val radioParam = intent.data?.getQueryParameter("radio")?.trim()?.takeIf { it.isNotEmpty() }
                val queryParam = intent.data?.getQueryParameter("query")?.trim()?.takeIf { it.isNotEmpty() }
                radioParam ?: queryParam.orEmpty()
            }
            else -> return
        }

        viewModelScope.launch {
            if (query.isBlank()) {
                val queuePayloads = libraryRepo.getQueuePayloads()
                if (queuePayloads.isNotEmpty()) {
                    awaitPlayerConnected()
                    resumeQueue()
                    return@launch
                }
                val firstRadio = libraryRepo.observeSubscriptions().first()
                    .firstOrNull { it.sourceType == SourceType.RADIO }
                if (firstRadio != null) {
                    awaitPlayerConnected()
                    playerHolder.playSubscriptionRadio(firstRadio)
                    return@launch
                }
                val newestRecent = libraryRepo.loadRecentUnplayedPage(pageSize = 1, offset = 0).firstOrNull()
                if (newestRecent != null) {
                    awaitPlayerConnected()
                    playEpisode(newestRecent.episode, newestRecent.showTitle)
                }
                return@launch
            }

            // 1. Subscribed radios and podcasts
            val subscriptions = libraryRepo.observeSubscriptions().first()
            val subscribedRadio = subscriptions.firstOrNull {
                it.sourceType == SourceType.RADIO && it.title.contains(query, ignoreCase = true)
            }
            if (subscribedRadio != null) {
                awaitPlayerConnected()
                playerHolder.playSubscriptionRadio(subscribedRadio)
                return@launch
            }

            val subscribedPodcast = subscriptions.firstOrNull {
                it.sourceType == SourceType.PODCAST && it.title.contains(query, ignoreCase = true)
            }
            if (subscribedPodcast != null) {
                val newestEpisode = libraryRepo.loadSubscriptionEpisodesPage(
                    subscriptionId = subscribedPodcast.id,
                    sortOrder = EpisodeSortOrder.NEWEST,
                    pageSize = 1,
                    offset = 0,
                ).firstOrNull()
                if (newestEpisode != null) {
                    awaitPlayerConnected()
                    playEpisode(newestEpisode, subscribedPodcast.title)
                    return@launch
                }
            }

            // 2. Recent unplayed episodes
            val recentMatch = libraryRepo.loadRecentUnplayedPage(30, 0).firstOrNull {
                it.episode.title.contains(query, ignoreCase = true)
            }
            if (recentMatch != null) {
                awaitPlayerConnected()
                playEpisode(recentMatch.episode, recentMatch.showTitle)
                return@launch
            }

            // 3. Fallback to open directory search
            val directoryResults = directoryRepo.searchAll(query)
            val matchedStation = directoryResults.stations.firstOrNull()
            if (matchedStation != null) {
                awaitPlayerConnected()
                playerHolder.playRadioResult(matchedStation)
                return@launch
            }

            val matchedPodcast = directoryResults.podcasts.firstOrNull()
            if (matchedPodcast != null) {
                val subscribeResult = libraryRepo.subscribePodcastRss(matchedPodcast.feedUrl)
                if (subscribeResult.isSuccess) {
                    loadRecentEpisodes(reset = true)
                    val subscribed = libraryRepo.observeSubscriptions().first().firstOrNull {
                        it.sourceType == SourceType.PODCAST &&
                            (it.feedUrl.equals(matchedPodcast.feedUrl.trim(), ignoreCase = true) ||
                                it.title.contains(query, ignoreCase = true))
                    }
                    if (subscribed != null) {
                        val newestEpisode = libraryRepo.loadSubscriptionEpisodesPage(
                            subscriptionId = subscribed.id,
                            sortOrder = EpisodeSortOrder.NEWEST,
                            pageSize = 1,
                            offset = 0,
                        ).firstOrNull()
                        if (newestEpisode != null) {
                            awaitPlayerConnected()
                            playEpisode(newestEpisode, subscribed.title)
                            return@launch
                        }
                    }
                }
            }

            _statusMessage.value = getApplication<Application>().getString(
                R.string.msg_voice_no_match,
                query,
            )
        }
    }

    private suspend fun awaitPlayerConnected() {
        withTimeoutOrNull(PLAYER_CONNECT_WAIT_MS) {
            playerConnected.await()
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    override fun onCleared() {
        playerHolder.release()
        super.onCleared()
    }

    companion object {
        private const val EPISODES_PAGE_SIZE = 30
        private const val PLAYER_CONNECT_WAIT_MS = 5_000L
    }
}
