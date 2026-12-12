package com.freepodcast.ui.state

import android.app.Application
import android.app.SearchManager
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freepodcast.R
import com.freepodcast.core.backup.AutoBackupStatus
import com.freepodcast.core.backup.FullBackupManager
import com.freepodcast.core.diagnostics.DiagnosticLogBuffer
import com.freepodcast.core.diagnostics.UserErrorKind
import com.freepodcast.core.diagnostics.UserErrorMapper
import com.freepodcast.core.security.FeedAuthCredential
import com.freepodcast.core.settings.AppSettings
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.AutoBackupFrequency
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.settings.HomeLayoutMode
import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.core.stats.ListeningStats
import com.freepodcast.core.stats.ListeningStatsRepository
import com.freepodcast.core.system.AlarmAudioExporter
import com.freepodcast.core.system.BatteryRestrictionStatus
import com.freepodcast.core.system.ExportedAlarmAudio
import com.freepodcast.core.system.OemBatteryGuard
import com.freepodcast.core.util.DeepLinkParser
import com.freepodcast.core.util.DownloadSpeedTracker
import com.freepodcast.core.util.LocalSearchQuerySanitizer
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.DirectoryRanker
import com.freepodcast.data.remote.directory.SourceLoadStage
import com.freepodcast.data.remote.directory.UnifiedDirectoryRepository
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.repository.ActiveDownloadProgress
import com.freepodcast.data.repository.ChapterRepository
import com.freepodcast.data.repository.LibraryRepository
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.ChapterTimeline
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.DownloadedLibrary
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioQualityFilter
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.domain.model.SubscriptionCatalog
import com.freepodcast.playback.EpisodePlaybackBoundsPolicy
import com.freepodcast.playback.PlayerControllerHolder
import com.freepodcast.playback.PlayerUiState
import com.freepodcast.playback.SleepTimerPreferencePolicy
import com.freepodcast.ui.components.labelRes
import com.freepodcast.ui.screens.ExploreFilter
import com.freepodcast.ui.screens.HomeFilter
import com.freepodcast.ui.screens.PodcastQuickFilter
import com.freepodcast.ui.screens.RadioQuickFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class ShortcutNavigationAction {
    RESUME,
    NEW_EPISODES,
    EXPLORE,
}

class FreePodcastViewModel(application: Application) : AndroidViewModel(application) {

    private val libraryRepo = LibraryRepository(application)
    private val directoryRepo = UnifiedDirectoryRepository(application)
    private val chapterRepo = ChapterRepository(application)
    private val settingsRepo = AppSettingsRepository.getInstance(application)
    private val statsRepo = ListeningStatsRepository.getInstance(application)
    private val backupManager = FullBackupManager(application)

    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val listeningStats: StateFlow<ListeningStats> = statsRepo.stats

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _autoBackupStatus = MutableStateFlow(AutoBackupStatus(exists = false))
    val autoBackupStatus: StateFlow<AutoBackupStatus> = _autoBackupStatus.asStateFlow()

    private val _diagnosticReportPreview = MutableStateFlow<String?>(null)
    val diagnosticReportPreview: StateFlow<String?> = _diagnosticReportPreview.asStateFlow()

    private val _settingsFeedbackMessage = MutableStateFlow<String?>(null)
    val settingsFeedbackMessage: StateFlow<String?> = _settingsFeedbackMessage.asStateFlow()

    private val _downloadsFeedbackMessage = MutableStateFlow<String?>(null)
    val downloadsFeedbackMessage: StateFlow<String?> = _downloadsFeedbackMessage.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _oemBatteryStatus = MutableStateFlow(OemBatteryGuard.checkStatus(application))
    val oemBatteryStatus: StateFlow<BatteryRestrictionStatus> = _oemBatteryStatus.asStateFlow()

    private val _shortcutNavigation = MutableStateFlow<ShortcutNavigationAction?>(null)
    val shortcutNavigation: StateFlow<ShortcutNavigationAction?> = _shortcutNavigation.asStateFlow()

    private val _notificationPermissionTrigger = MutableStateFlow(0)
    val notificationPermissionTrigger: StateFlow<Int> = _notificationPermissionTrigger.asStateFlow()

    private fun requestNotificationPermissionContextually() {
        _notificationPermissionTrigger.value = _notificationPermissionTrigger.value + 1
    }

    // Hoisted navigation/filter UI state so tab switches never reset user selections
    private val _homeFilter = MutableStateFlow(HomeFilter.ALL)
    val homeFilter: StateFlow<HomeFilter> = _homeFilter.asStateFlow()

    private val _exploreQuery = MutableStateFlow("")
    val exploreQuery: StateFlow<String> = _exploreQuery.asStateFlow()

    private val _exploreFilter = MutableStateFlow(ExploreFilter.ALL)
    val exploreFilter: StateFlow<ExploreFilter> = _exploreFilter.asStateFlow()

    private val _selectedPodcastFilter = MutableStateFlow(PodcastQuickFilter.TOP)
    val selectedPodcastFilter: StateFlow<PodcastQuickFilter> = _selectedPodcastFilter.asStateFlow()

    private val _selectedRadioFilter = MutableStateFlow(RadioQuickFilter.TOP)
    val selectedRadioFilter: StateFlow<RadioQuickFilter> = _selectedRadioFilter.asStateFlow()

    private val _selectedRadioQuality = MutableStateFlow(RadioQualityFilter.ALL)
    val selectedRadioQuality: StateFlow<RadioQualityFilter> = _selectedRadioQuality.asStateFlow()

    private val _playerSubTab = MutableStateFlow(0)
    val playerSubTab: StateFlow<Int> = _playerSubTab.asStateFlow()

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
    val playerPositionMs: StateFlow<Long> = playerHolder.positionMs
    val playerTimerTick: StateFlow<Long> = playerHolder.timerTick

    val subscriptionCatalog: StateFlow<SubscriptionCatalog> = libraryRepo.observeSubscriptions()
        .map(::SubscriptionCatalog)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubscriptionCatalog.EMPTY)

    val queueItems: StateFlow<List<QueueEpisodeItem>> = libraryRepo.observeQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyItems: StateFlow<List<ListeningHistoryEntity>> = libraryRepo.observeHistory(limit = 100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val continueListeningEpisodes: StateFlow<List<RecentEpisodeItem>> = libraryRepo.observeContinueListening(limit = 8)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentEpisodeBookmarks: StateFlow<List<BookmarkEntity>> = playerState
        .map { if (it.isLiveRadio) null else it.episodeId }
        .distinctUntilChanged()
        .flatMapLatest { episodeId ->
            if (episodeId == null) flowOf(emptyList()) else libraryRepo.observeBookmarks(episodeId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentChapterTimeline: StateFlow<ChapterTimeline> = playerState
        .map { Triple(it.isLiveRadio, it.chaptersUrl, it.id3ChaptersJson) }
        .distinctUntilChanged()
        .flatMapLatest { (isLive, chaptersUrl, id3Json) ->
            if (isLive) {
                flowOf(ChapterTimeline.EMPTY)
            } else {
                flow {
                    val id3Parsed = if (id3Json.isNotBlank()) {
                        ChapterRepository.parseId3ChaptersJson(id3Json)
                    } else {
                        emptyList()
                    }
                    val id3Timeline = ChapterTimeline.from(id3Parsed)
                    if (!chaptersUrl.isNullOrBlank()) {
                        if (!id3Timeline.isEmpty) emit(id3Timeline)
                        val remote = chapterRepo.fetchChapters(chaptersUrl)
                        emit(if (remote.isNotEmpty()) ChapterTimeline.from(remote) else id3Timeline)
                    } else {
                        emit(id3Timeline)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChapterTimeline.EMPTY)

    private val _recentEpisodes = MutableStateFlow<List<RecentEpisodeItem>>(emptyList())
    val recentEpisodes: StateFlow<List<RecentEpisodeItem>> = _recentEpisodes.asStateFlow()

    private val _localSearchQuery = MutableStateFlow("")
    val localSearchQuery: StateFlow<String> = _localSearchQuery.asStateFlow()

    private val _localSearchEpisodes = MutableStateFlow<List<RecentEpisodeItem>>(emptyList())
    val localSearchEpisodes: StateFlow<List<RecentEpisodeItem>> = _localSearchEpisodes.asStateFlow()

    private val _isSearchingLocal = MutableStateFlow(false)
    val isSearchingLocal: StateFlow<Boolean> = _isSearchingLocal.asStateFlow()

    private var localSearchJob: Job? = null

    private val _hasMoreRecentEpisodes = MutableStateFlow(false)
    val hasMoreRecentEpisodes: StateFlow<Boolean> = _hasMoreRecentEpisodes.asStateFlow()

    val downloadedLibrary: StateFlow<DownloadedLibrary> = libraryRepo.observeDownloadedEpisodeItems()
        .map(::DownloadedLibrary)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadedLibrary.EMPTY)

    val activeDownloadEpisodeIds: StateFlow<Set<Long>> = libraryRepo.observeActiveDownloadEpisodeIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _isUiVisible = MutableStateFlow(false)

    private val downloadSpeedTracker = DownloadSpeedTracker()
    private val cancelledDownloadIds = ConcurrentHashMap.newKeySet<Long>()

    private val _activeDownloads = MutableStateFlow<Map<Long, ActiveDownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<Long, ActiveDownloadProgress>> = _activeDownloads.asStateFlow()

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
    private var podcastBrowseJob: Job? = null
    private var audiobookBrowseJob: Job? = null
    private var searchDirectoryJob: Job? = null
    private var loadMoreExploreJob: Job? = null
    private var playEpisodeJob: Job? = null
    private var podcastsPage = 0
    private var radiosPage = 0
    private var audiobooksPage = 0
    private var currentPreviewEpisodeLimit = UnifiedDirectoryRepository.PREVIEW_EPISODE_LIMIT
    private var lastSearchQuery: String = ""
    private var hasLoadedInitialDirectory = false

    private val _tempAllLanguagesOverride = MutableStateFlow(false)
    val tempAllLanguagesOverride: StateFlow<Boolean> = _tempAllLanguagesOverride.asStateFlow()

    private val _searchResults = MutableStateFlow(UnifiedSearchResult(emptyList(), emptyList()))
    val searchResults: StateFlow<UnifiedSearchResult> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isLoadingMoreExplore = MutableStateFlow(false)
    val isLoadingMoreExplore: StateFlow<Boolean> = _isLoadingMoreExplore.asStateFlow()

    private val _canLoadMoreExplore = MutableStateFlow(true)
    val canLoadMoreExplore: StateFlow<Boolean> = _canLoadMoreExplore.asStateFlow()

    private val _pendingDirectorySources = MutableStateFlow<List<SourceLoadStage>>(emptyList())
    val pendingDirectorySources: StateFlow<List<SourceLoadStage>> = _pendingDirectorySources.asStateFlow()

    private val _isShowingCachedCatalog = MutableStateFlow(false)
    val isShowingCachedCatalog: StateFlow<Boolean> = _isShowingCachedCatalog.asStateFlow()

    private val _previewPodcast = MutableStateFlow<PodcastSearchResult?>(null)
    val previewPodcast: StateFlow<PodcastSearchResult?> = _previewPodcast.asStateFlow()

    private val _previewAudiobook = MutableStateFlow<AudiobookSearchResult?>(null)
    val previewAudiobook: StateFlow<AudiobookSearchResult?> = _previewAudiobook.asStateFlow()

    private val _previewFeed = MutableStateFlow<ParsedFeed?>(null)
    val previewFeed: StateFlow<ParsedFeed?> = _previewFeed.asStateFlow()

    private val _isLoadingPreview = MutableStateFlow(false)
    val isLoadingPreview: StateFlow<Boolean> = _isLoadingPreview.asStateFlow()

    private val _canLoadMorePreviewEpisodes = MutableStateFlow(false)
    val canLoadMorePreviewEpisodes: StateFlow<Boolean> = _canLoadMorePreviewEpisodes.asStateFlow()

    private val _previewError = MutableStateFlow(false)
    val previewError: StateFlow<Boolean> = _previewError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { libraryRepo.syncDownloadStatuses() }
        }
        viewModelScope.launch {
            val restoredCount = backupManager.restoreAutoBackupIfFreshInstall()
            if (restoredCount > 0) {
                loadRecentEpisodes(reset = true)
            }
            _autoBackupStatus.value = backupManager.getAutoBackupStatusAsync()
        }
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            _isUiVisible
                .flatMapLatest { visible ->
                    if (!visible) {
                        flowOf(false)
                    } else {
                        activeDownloadEpisodeIds.map { it.isNotEmpty() }
                    }
                }
                .distinctUntilChanged()
                .collectLatest { shouldPoll ->
                    if (!shouldPoll) {
                        downloadSpeedTracker.clear()
                        if (activeDownloadEpisodeIds.value.isEmpty()) {
                            cancelledDownloadIds.clear()
                        }
                        _activeDownloads.value = emptyMap()
                        return@collectLatest
                    }
                    while (currentCoroutineContext().isActive) {
                        val list = libraryRepo.queryActiveDownloadsProgress()
                        val now = System.currentTimeMillis()
                        val queriedIds = HashSet<Long>(list.size)
                        val activeMap = LinkedHashMap<Long, ActiveDownloadProgress>(list.size)
                        for (item in list) {
                            queriedIds.add(item.episodeId)
                            if (item.episodeId in cancelledDownloadIds) continue
                            val emaBps = downloadSpeedTracker.update(item.episodeId, item.bytesDownloaded, now)
                            activeMap[item.episodeId] = item.copy(bytesPerSecond = emaBps)
                        }
                        cancelledDownloadIds.retainAll(queriedIds)
                        downloadSpeedTracker.retainOnly(activeMap.keys)
                        _activeDownloads.value = activeMap
                        delay(DOWNLOAD_POLL_INTERVAL_MS)
                    }
                }
        }
        loadRecentEpisodes(reset = true)
    }

    fun ensureDefaultDirectoryLoaded() {
        if (hasLoadedInitialDirectory) return
        hasLoadedInitialDirectory = true
        loadDefaultDirectory()
    }

    fun setHomeFilter(filter: HomeFilter) {
        _homeFilter.value = filter
    }

    fun setPlayerSubTab(tab: Int) {
        _playerSubTab.value = tab
    }

    fun setExploreQuery(query: String) {
        _exploreQuery.value = query
    }

    fun setExploreFilter(filter: ExploreFilter) {
        val previous = _exploreFilter.value
        val wasAudiobooks = previous == ExploreFilter.AUDIOBOOKS
        _exploreFilter.value = filter
        if (filter != previous) {
            loadMoreExploreJob?.cancel()
            _isLoadingMoreExplore.value = false
            _canLoadMoreExplore.value = true
        }
        if (filter == ExploreFilter.AUDIOBOOKS) {
            val hadTempOverride = _tempAllLanguagesOverride.value
            _tempAllLanguagesOverride.value = false
            if (_exploreQuery.value.isBlank() &&
                (_searchResults.value.audiobooks.isEmpty() || (hadTempOverride && !wasAudiobooks))
            ) {
                browseAudiobooks()
            }
        }
    }

    fun setRadioQualityFilter(quality: RadioQualityFilter) {
        _selectedRadioQuality.value = quality
        resetExplorePagination()
    }

    fun consumeShortcutNavigation() {
        _shortcutNavigation.value = null
    }

    fun clearSettingsFeedback() {
        _settingsFeedbackMessage.value = null
    }

    fun clearDownloadsFeedback() {
        _downloadsFeedbackMessage.value = null
    }

    private fun restoreQueueIfIdle() {
        viewModelScope.launch {
            val payloads = libraryRepo.getQueuePayloads()
            playerHolder.restoreQueueIfIdle(payloads)
        }
    }

    fun setUiVisible(visible: Boolean) {
        _isUiVisible.value = visible
        playerHolder.setUiVisible(visible)
        if (visible) {
            refreshOemBatteryStatus()
            viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
        }
    }

    fun refreshOemBatteryStatus() {
        _oemBatteryStatus.value = OemBatteryGuard.checkStatus(getApplication())
    }

    fun selectSubscription(subscription: SubscriptionEntity?) {
        _selectedSubscription.value = subscription
        selectedEpisodesJob?.cancel()
        isLoadingMoreSelected = false
        if (subscription == null ||
            (subscription.sourceType != SourceType.PODCAST && subscription.sourceType != SourceType.AUDIOBOOK)
        ) {
            _selectedEpisodes.value = emptyList()
            _hasMoreSelectedEpisodes.value = false
            return
        }
        val defaultSort = if (subscription.sourceType == SourceType.AUDIOBOOK) {
            EpisodeSortOrder.OLDEST
        } else {
            EpisodeSortOrder.NEWEST
        }
        _episodeSortOrder.value = defaultSort
        loadSelectedEpisodesPage(subscription.id, defaultSort, reset = true)
    }

    fun setEpisodeSortOrder(order: EpisodeSortOrder) {
        if (_episodeSortOrder.value == order) return
        _episodeSortOrder.value = order
        val sub = _selectedSubscription.value ?: return
        if (sub.sourceType != SourceType.PODCAST && sub.sourceType != SourceType.AUDIOBOOK) return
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
        if ((sub.sourceType != SourceType.PODCAST && sub.sourceType != SourceType.AUDIOBOOK) ||
            _isRefreshingFeed.value
        ) return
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
                    _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), error)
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
            requestNotificationPermissionContextually()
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

    fun setSelectedSkipIntroOutro(skipIntroSec: Int, skipOutroSec: Int) {
        val current = _selectedSubscription.value ?: return
        val safeIntro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipIntroSec)
        val safeOutro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipOutroSec)
        _selectedSubscription.value = current.copy(skipIntroSec = safeIntro, skipOutroSec = safeOutro)
        playerHolder.updateActiveSkipBounds(current.id, safeIntro, safeOutro)
        viewModelScope.launch {
            libraryRepo.setSkipIntroOutro(current.id, safeIntro, safeOutro)
        }
    }

    fun setLocalSearchQuery(query: String) {
        _localSearchQuery.value = query
        localSearchJob?.cancel()
        if (LocalSearchQuerySanitizer.normalizeQuery(query).length < LocalSearchQuerySanitizer.MIN_QUERY_LENGTH) {
            _localSearchEpisodes.value = emptyList()
            _isSearchingLocal.value = false
            return
        }
        localSearchJob = viewModelScope.launch {
            delay(180L)
            _isSearchingLocal.value = true
            try {
                _localSearchEpisodes.value = libraryRepo.searchLocalEpisodes(query, limit = 40)
            } finally {
                if (currentCoroutineContext()[Job] == localSearchJob) {
                    _isSearchingLocal.value = false
                }
            }
        }
    }

    fun clearLocalSearch() {
        localSearchJob?.cancel()
        _localSearchQuery.value = ""
        _localSearchEpisodes.value = emptyList()
        _isSearchingLocal.value = false
    }

    fun toggleEpisodePlayed(episode: EpisodeSummary) {
        val targetPlayed = !episode.isPlayed
        viewModelScope.launch {
            libraryRepo.setEpisodePlayed(episode.id, targetPlayed)
            if (targetPlayed && !playerState.value.isLiveRadio && playerState.value.episodeId != episode.id) {
                playerHolder.removeQueueItemByEpisodeId(episode.id)
            }
            fun EpisodeSummary.withPlayedToggle(): EpisodeSummary =
                if (id != episode.id) {
                    this
                } else {
                    copy(
                        isPlayed = targetPlayed,
                        playbackPositionMs = if (targetPlayed) {
                            if (durationMs > 0L) durationMs else playbackPositionMs
                        } else {
                            0L
                        },
                    )
                }
            _selectedEpisodes.value = _selectedEpisodes.value.map { it.withPlayedToggle() }
            _recentEpisodes.value = if (targetPlayed) {
                _recentEpisodes.value.filterNot { it.episode.id == episode.id }
            } else {
                _recentEpisodes.value.map { it.copy(episode = it.episode.withPlayedToggle()) }
            }
            _localSearchEpisodes.value = _localSearchEpisodes.value.map {
                it.copy(episode = it.episode.withPlayedToggle())
            }
            _statusMessage.value = getApplication<Application>().getString(
                if (targetPlayed) R.string.msg_marked_played else R.string.msg_marked_unplayed,
            )
        }
    }

    fun playEpisode(episode: EpisodeSummary, showTitle: String? = null) {
        playEpisodeById(episode.id, showTitle)
    }

    private fun playEpisodeById(episodeId: Long, showTitle: String? = null) {
        requestNotificationPermissionContextually()
        playEpisodeJob?.cancel()
        playEpisodeJob = viewModelScope.launch {
            val singlePayload = libraryRepo.getPlayableEpisodePayload(episodeId, showTitle) ?: return@launch
            val isLocal = singlePayload.playableUri.startsWith("file:") ||
                singlePayload.playableUri.startsWith("content:")
            if (isMobileStreamingBlocked(isLocalUri = isLocal)) return@launch

            val existingPayloads = libraryRepo.getQueuePayloads()
            val existingIndex = existingPayloads.indexOfFirst { it.episode.id == episodeId }
            val (allPayloads, targetIndex) = if (existingIndex >= 0) {
                existingPayloads to existingIndex
            } else {
                libraryRepo.insertNextInQueue(episodeId, afterEpisodeId = null)
                (listOf(singlePayload) + existingPayloads) to 0
            }
            val showPreferredSpeed = libraryRepo.getPreferredSpeed(singlePayload.episode.subscriptionId)
            val targetSpeed = showPreferredSpeed ?: settings.value.defaultPlaybackSpeed
            playerHolder.playQueue(allPayloads, targetIndex, playbackSpeed = targetSpeed)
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
        requestNotificationPermissionContextually()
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
                    playHistoryAsPreview(item)
                }
            }
        } else {
            playHistoryAsPreview(item)
        }
    }

    private fun playHistoryAsPreview(item: ListeningHistoryEntity) {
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

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            libraryRepo.deleteHistoryEntry(id)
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
        requestNotificationPermissionContextually()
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

    fun setPlaybackSpeedForCurrentShow(speed: Float) {
        playerHolder.setPlaybackSpeed(speed)
        val subId = playerState.value.takeIf { !it.isLiveRadio }?.subscriptionId ?: return
        viewModelScope.launch {
            libraryRepo.setPreferredSpeed(subId, speed)
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        val safe = SleepTimerPreferencePolicy.normalizeMinutes(minutes)
        settingsRepo.setLastSleepTimerMinutes(safe)
        playerHolder.setSleepTimerMinutes(safe)
    }

    fun extendSleepTimerMinutes(extraMinutes: Int = SleepTimerPreferencePolicy.QUICK_EXTEND_MINUTES) {
        playerHolder.extendSleepTimerMinutes(extraMinutes)
    }

    fun downloadEpisode(episode: EpisodeSummary) {
        requestNotificationPermissionContextually()
        cancelledDownloadIds.remove(episode.id)
        viewModelScope.launch {
            runCatching {
                libraryRepo.enqueueDownload(episode)
            }.onSuccess {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_download_started)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                val kind = UserErrorMapper.classifyThrowable(err)
                val message = getApplication<Application>().getString(UserErrorMapper.messageRes(kind))
                _statusMessage.value = message
                _downloadsFeedbackMessage.value = message
                DiagnosticLogBuffer.getInstance(getApplication()).record(
                    "DOWNLOAD",
                    UserErrorMapper.shortDiagnosticCode(err),
                    err.message.orEmpty(),
                )
            }
        }
    }

    fun cancelDownload(episodeId: Long) {
        cancelledDownloadIds.add(episodeId)
        _activeDownloads.value = _activeDownloads.value - episodeId
        viewModelScope.launch {
            libraryRepo.cancelDownload(episodeId)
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

    fun exportDownloadAsAlarm(
        item: DownloadedEpisodeItem,
        openClock: Boolean = false,
        onExportedForClock: (ExportedAlarmAudio) -> Unit = {},
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val localUri = item.localFileUri
            if (localUri.isNullOrBlank()) {
                val msg = getApplication<Application>().getString(R.string.msg_alarm_export_error)
                _downloadsFeedbackMessage.value = msg
                _statusMessage.value = msg
                return@launch
            }
            AlarmAudioExporter.exportToSystemAlarms(
                context = getApplication(),
                localFileUri = localUri,
                title = item.episode.title,
            ).onSuccess { exported ->
                val msg = getApplication<Application>().getString(
                    R.string.msg_alarm_exported,
                    exported.displayPath,
                )
                _downloadsFeedbackMessage.value = msg
                _statusMessage.value = msg
                if (openClock) {
                    withContext(Dispatchers.Main) {
                        onExportedForClock(exported)
                    }
                }
            }.onFailure {
                val msg = getApplication<Application>().getString(R.string.msg_alarm_export_error)
                _downloadsFeedbackMessage.value = msg
                _statusMessage.value = msg
            }
        }
    }

    fun refreshDownloads() {
        viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
    }

    private fun activeContentLanguages(): Set<String> =
        if (_tempAllLanguagesOverride.value) emptySet() else settings.value.effectiveContentLanguages()

    private fun resetExplorePagination() {
        loadMoreExploreJob?.cancel()
        podcastsPage = 0
        radiosPage = 0
        audiobooksPage = 0
        _isLoadingMoreExplore.value = false
        _canLoadMoreExplore.value = true
    }

    private fun selectedPodcastTag(): String? = when (_selectedPodcastFilter.value) {
        PodcastQuickFilter.TOP -> null
        PodcastQuickFilter.LOCAL -> "local"
        PodcastQuickFilter.TECH -> "technology"
        PodcastQuickFilter.NEWS -> "news"
        PodcastQuickFilter.COMEDY -> "comedy"
        PodcastQuickFilter.HISTORY -> "history"
        PodcastQuickFilter.SCIENCE -> "science"
        PodcastQuickFilter.SOCIETY -> "society"
    }

    private fun radioCountryAndTag(filter: RadioQuickFilter): Pair<String?, String?> = when (filter) {
        RadioQuickFilter.TOP -> null to null
        RadioQuickFilter.LOCAL -> {
            val code = Locale.getDefault().country
                .takeIf { it.length == 2 }
                ?.uppercase(Locale.US)
                ?: "ES"
            code to null
        }
        RadioQuickFilter.NEWS -> null to "news"
        RadioQuickFilter.MUSIC -> null to "music"
        RadioQuickFilter.JAZZ -> null to "jazz"
        RadioQuickFilter.ELECTRONIC -> null to "electronic"
        RadioQuickFilter.CLASSICAL -> null to "classical"
        RadioQuickFilter.ROCK -> null to "rock"
    }

    private fun selectedRadioCountry(): String? = radioCountryAndTag(_selectedRadioFilter.value).first

    private fun selectedRadioTag(): String? = radioCountryAndTag(_selectedRadioFilter.value).second

    fun loadMoreExploreResults() {
        if (_isLoadingMoreExplore.value || _isSearching.value || !_canLoadMoreExplore.value) return
        loadMoreExploreJob = viewModelScope.launch {
            _isLoadingMoreExplore.value = true
            try {
                val filter = _exploreFilter.value
                val query = _exploreQuery.value.trim()
                val preferredLanguages = activeContentLanguages()
                val locale = Locale.getDefault()
                val countryCode = locale.country
                val languageCode = locale.language
                val currentResults = _searchResults.value

                when (filter) {
                    ExploreFilter.PODCASTS -> {
                        val existingUrls = currentResults.podcasts.mapTo(HashSet()) { it.feedUrl }
                        val more = directoryRepo.loadMorePodcasts(
                            query = query,
                            categoryTag = selectedPodcastTag(),
                            countryCode = countryCode,
                            languageCode = languageCode,
                            preferredLanguages = preferredLanguages,
                            page = podcastsPage + 1,
                            existingFeedUrls = existingUrls,
                        )
                        podcastsPage++
                        if (more.isNotEmpty()) {
                            val latest = _searchResults.value
                            val latestKeys = latest.podcasts.mapTo(HashSet()) {
                                DirectoryRanker.canonicalUrlKey(it.feedUrl)
                            }
                            val unique = more.filter {
                                DirectoryRanker.canonicalUrlKey(it.feedUrl) !in latestKeys
                            }
                            if (unique.isNotEmpty()) {
                                _searchResults.value = latest.copy(podcasts = latest.podcasts + unique)
                            }
                        }
                        _canLoadMoreExplore.value = more.isNotEmpty()
                    }

                    ExploreFilter.RADIO -> {
                        val existingUrls = currentResults.stations.mapTo(HashSet()) { it.streamUrl }
                        val more = directoryRepo.loadMoreRadioStations(
                            query = query,
                            countryCode = selectedRadioCountry(),
                            tag = selectedRadioTag(),
                            preferredLanguages = preferredLanguages,
                            qualityFilter = _selectedRadioQuality.value,
                            page = radiosPage + 1,
                            existingStreamUrls = existingUrls,
                        )
                        radiosPage++
                        if (more.isNotEmpty()) {
                            val latest = _searchResults.value
                            val latestKeys = latest.stations.mapTo(HashSet()) {
                                DirectoryRanker.canonicalUrlKey(it.streamUrl)
                            }
                            val unique = more.filter {
                                DirectoryRanker.canonicalUrlKey(it.streamUrl) !in latestKeys
                            }
                            if (unique.isNotEmpty()) {
                                _searchResults.value = latest.copy(stations = latest.stations + unique)
                            }
                        }
                        _canLoadMoreExplore.value = more.isNotEmpty()
                    }

                    ExploreFilter.AUDIOBOOKS -> {
                        val existingUrls = currentResults.audiobooks.mapTo(HashSet()) { it.feedUrl }
                        val more = directoryRepo.loadMoreAudiobooks(
                            query = query,
                            languageCode = languageCode,
                            preferredLanguages = preferredLanguages,
                            page = audiobooksPage + 1,
                            existingFeedUrls = existingUrls,
                        )
                        audiobooksPage++
                        if (more.isNotEmpty()) {
                            val latest = _searchResults.value
                            val latestKeys = latest.audiobooks.mapTo(HashSet()) {
                                DirectoryRanker.canonicalUrlKey(it.feedUrl)
                            }
                            val unique = more.filter {
                                DirectoryRanker.canonicalUrlKey(it.feedUrl) !in latestKeys
                            }
                            if (unique.isNotEmpty()) {
                                _searchResults.value = latest.copy(audiobooks = latest.audiobooks + unique)
                            }
                        }
                        _canLoadMoreExplore.value = more.isNotEmpty()
                    }

                    ExploreFilter.ALL -> supervisorScope {
                        val podcastUrls = currentResults.podcasts.mapTo(HashSet()) { it.feedUrl }
                        val radioUrls = currentResults.stations.mapTo(HashSet()) { it.streamUrl }
                        val audiobookUrls = currentResults.audiobooks.mapTo(HashSet()) { it.feedUrl }

                        val podcastsDeferred = async {
                            directoryRepo.loadMorePodcasts(
                                query = query,
                                categoryTag = selectedPodcastTag(),
                                countryCode = countryCode,
                                languageCode = languageCode,
                                preferredLanguages = preferredLanguages,
                                page = podcastsPage + 1,
                                existingFeedUrls = podcastUrls,
                            )
                        }
                        val radiosDeferred = async {
                            directoryRepo.loadMoreRadioStations(
                                query = query,
                                countryCode = selectedRadioCountry(),
                                tag = selectedRadioTag(),
                                preferredLanguages = preferredLanguages,
                                qualityFilter = _selectedRadioQuality.value,
                                page = radiosPage + 1,
                                existingStreamUrls = radioUrls,
                            )
                        }
                        val audiobooksDeferred = async {
                            directoryRepo.loadMoreAudiobooks(
                                query = query,
                                languageCode = languageCode,
                                preferredLanguages = preferredLanguages,
                                page = audiobooksPage + 1,
                                existingFeedUrls = audiobookUrls,
                            )
                        }

                        val morePodcastsResult = runCatching { podcastsDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }
                        val moreRadiosResult = runCatching { radiosDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }
                        val moreAudiobooksResult = runCatching { audiobooksDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }

                        if (morePodcastsResult.isSuccess) podcastsPage++
                        if (moreRadiosResult.isSuccess) radiosPage++
                        if (moreAudiobooksResult.isSuccess) audiobooksPage++

                        val morePodcasts = morePodcastsResult.getOrDefault(emptyList())
                        val moreRadios = moreRadiosResult.getOrDefault(emptyList())
                        val moreAudiobooks = moreAudiobooksResult.getOrDefault(emptyList())

                        val latest = _searchResults.value
                        val latestPodcastKeys = latest.podcasts.mapTo(HashSet()) {
                            DirectoryRanker.canonicalUrlKey(it.feedUrl)
                        }
                        val latestRadioKeys = latest.stations.mapTo(HashSet()) {
                            DirectoryRanker.canonicalUrlKey(it.streamUrl)
                        }
                        val latestAudiobookKeys = latest.audiobooks.mapTo(HashSet()) {
                            DirectoryRanker.canonicalUrlKey(it.feedUrl)
                        }

                        val uniquePodcasts = morePodcasts.filter {
                            DirectoryRanker.canonicalUrlKey(it.feedUrl) !in latestPodcastKeys
                        }
                        val uniqueRadios = moreRadios.filter {
                            DirectoryRanker.canonicalUrlKey(it.streamUrl) !in latestRadioKeys
                        }
                        val uniqueAudiobooks = moreAudiobooks.filter {
                            DirectoryRanker.canonicalUrlKey(it.feedUrl) !in latestAudiobookKeys
                        }

                        val anyNew = uniquePodcasts.isNotEmpty() ||
                            uniqueRadios.isNotEmpty() ||
                            uniqueAudiobooks.isNotEmpty()
                        if (anyNew) {
                            _searchResults.value = latest.copy(
                                podcasts = latest.podcasts + uniquePodcasts,
                                stations = latest.stations + uniqueRadios,
                                audiobooks = latest.audiobooks + uniqueAudiobooks,
                            )
                        }
                        _canLoadMoreExplore.value = anyNew
                    }
                }
            } finally {
                if (currentCoroutineContext()[Job] == loadMoreExploreJob) {
                    _isLoadingMoreExplore.value = false
                }
            }
        }
    }

    fun loadDefaultDirectory() {
        _tempAllLanguagesOverride.value = false
        loadDefaultDirectoryInternal()
    }

    private fun loadDefaultDirectoryInternal() {
        resetExplorePagination()
        hasLoadedInitialDirectory = true
        lastSearchQuery = ""
        _exploreQuery.value = ""
        _selectedPodcastFilter.value = PodcastQuickFilter.TOP
        _selectedRadioFilter.value = RadioQuickFilter.TOP
        searchDirectoryJob?.cancel()
        audiobookBrowseJob?.cancel()
        podcastBrowseJob?.cancel()
        radioBrowseJob?.cancel()
        searchDirectoryJob = viewModelScope.launch {
            val locale = Locale.getDefault()
            val countryCode = locale.country
            val languageCode = locale.language
            _isSearching.value = true
            directoryRepo.loadDefaultCatalogProgressive(
                countryCode = countryCode,
                languageCode = languageCode,
                preferredLanguages = activeContentLanguages(),
            ).collect { update ->
                _searchResults.value = update.result
                _pendingDirectorySources.value = update.pendingSources
                _isShowingCachedCatalog.value = update.fromCache
                _isSearching.value = !update.isComplete &&
                    update.result.podcasts.isEmpty() &&
                    update.result.stations.isEmpty() &&
                    update.result.audiobooks.isEmpty()
            }
            _pendingDirectorySources.value = emptyList()
            _isSearching.value = false
        }
    }

    fun searchDirectory(query: String) {
        _tempAllLanguagesOverride.value = false
        searchDirectoryInternal(query)
    }

    fun searchCurrentQueryInAllLanguages() {
        _tempAllLanguagesOverride.value = true
        val query = _exploreQuery.value
        if (query.isBlank()) {
            refreshBlankExploreActiveFilter(clearStaleLists = false)
        } else {
            searchDirectoryInternal(query)
        }
    }

    private fun refreshBlankExploreActiveFilter(clearStaleLists: Boolean) {
        when (_exploreFilter.value) {
            ExploreFilter.ALL -> loadDefaultDirectoryInternal()
            ExploreFilter.PODCASTS -> {
                if (clearStaleLists) {
                    _searchResults.value = UnifiedSearchResult(emptyList(), emptyList(), emptyList())
                }
                selectPodcastFilterInternal(_selectedPodcastFilter.value)
            }
            ExploreFilter.RADIO -> {
                if (clearStaleLists) {
                    _searchResults.value = UnifiedSearchResult(emptyList(), emptyList(), emptyList())
                }
                selectRadioFilterInternal(_selectedRadioFilter.value)
            }
            ExploreFilter.AUDIOBOOKS -> {
                if (clearStaleLists) {
                    _searchResults.value = UnifiedSearchResult(emptyList(), emptyList(), emptyList())
                }
                browseAudiobooks()
            }
        }
    }

    private fun searchDirectoryInternal(query: String) {
        resetExplorePagination()
        hasLoadedInitialDirectory = true
        val trimmed = query.trim()
        lastSearchQuery = trimmed
        _exploreQuery.value = query
        if (trimmed.isEmpty()) {
            loadDefaultDirectoryInternal()
            return
        }
        _selectedPodcastFilter.value = PodcastQuickFilter.TOP
        _selectedRadioFilter.value = RadioQuickFilter.TOP
        searchDirectoryJob?.cancel()
        audiobookBrowseJob?.cancel()
        podcastBrowseJob?.cancel()
        radioBrowseJob?.cancel()
        searchDirectoryJob = viewModelScope.launch {
            val locale = Locale.getDefault()
            val countryCode = locale.country
            val languageCode = locale.language
            _isSearching.value = true
            _isShowingCachedCatalog.value = false
            directoryRepo.searchAllProgressive(
                query = trimmed,
                countryCode = countryCode,
                languageCode = languageCode,
                preferredLanguages = activeContentLanguages(),
            ).collect { update ->
                _searchResults.value = update.result
                _pendingDirectorySources.value = update.pendingSources
                _isShowingCachedCatalog.value = false
                _isSearching.value = !update.isComplete &&
                    update.result.podcasts.isEmpty() &&
                    update.result.stations.isEmpty() &&
                    update.result.audiobooks.isEmpty()
            }
            _pendingDirectorySources.value = emptyList()
            _isSearching.value = false
        }
    }

    private fun browseAudiobooks() {
        resetExplorePagination()
        hasLoadedInitialDirectory = true
        searchDirectoryJob?.cancel()
        audiobookBrowseJob?.cancel()
        audiobookBrowseJob = viewModelScope.launch {
            _isSearching.value = true
            _pendingDirectorySources.value = listOf(
                SourceLoadStage.LIBRIVOX,
                SourceLoadStage.INTERNET_ARCHIVE,
            )
            _isShowingCachedCatalog.value = false
            val languageCode = Locale.getDefault().language
            val books = directoryRepo.browseAudiobooks(
                query = "",
                languageCode = languageCode,
                lite = false,
                preferredLanguages = activeContentLanguages(),
            )
            _searchResults.value = _searchResults.value.copy(audiobooks = books)
            _pendingDirectorySources.value = emptyList()
            _isSearching.value = false
        }
    }

    fun retryDirectorySearch() {
        if (lastSearchQuery.isBlank()) {
            refreshBlankExploreActiveFilter(clearStaleLists = false)
        } else {
            searchDirectoryInternal(lastSearchQuery)
        }
    }

    fun selectPodcastFilter(filter: PodcastQuickFilter) {
        _tempAllLanguagesOverride.value = false
        selectPodcastFilterInternal(filter)
    }

    private fun selectPodcastFilterInternal(filter: PodcastQuickFilter) {
        resetExplorePagination()
        hasLoadedInitialDirectory = true
        _selectedPodcastFilter.value = filter
        searchDirectoryJob?.cancel()
        podcastBrowseJob?.cancel()
        podcastBrowseJob = viewModelScope.launch {
            _isSearching.value = true
            _pendingDirectorySources.value = emptyList()
            _isShowingCachedCatalog.value = false
            val locale = Locale.getDefault()
            val countryCode = locale.country.takeIf { it.length == 2 }?.uppercase(Locale.US) ?: "ES"
            val languageCode = locale.language.takeIf { it.length == 2 }?.lowercase(Locale.US) ?: "es"
            val preferredLanguages = activeContentLanguages()
            val tag = selectedPodcastTag()
            val podcasts = if (tag == "local") {
                directoryRepo.browsePodcasts(
                    categoryTag = tag,
                    countryCode = countryCode,
                    languageCode = languageCode,
                    preferredLanguages = preferredLanguages,
                )
            } else {
                directoryRepo.browsePodcasts(
                    categoryTag = tag,
                    preferredLanguages = preferredLanguages,
                )
            }
            _searchResults.value = _searchResults.value.copy(podcasts = podcasts)
            _isSearching.value = false
        }
    }

    fun selectRadioFilter(filter: RadioQuickFilter) {
        _tempAllLanguagesOverride.value = false
        selectRadioFilterInternal(filter)
    }

    private fun selectRadioFilterInternal(filter: RadioQuickFilter) {
        resetExplorePagination()
        hasLoadedInitialDirectory = true
        _selectedRadioFilter.value = filter
        searchDirectoryJob?.cancel()
        val (countryCode, tag) = radioCountryAndTag(filter)
        browseRadioByFilter(countryCode = countryCode, tag = tag)
    }

    private fun browseRadioByFilter(countryCode: String?, tag: String?) {
        radioBrowseJob?.cancel()
        radioBrowseJob = viewModelScope.launch {
            _isSearching.value = true
            _pendingDirectorySources.value = emptyList()
            _isShowingCachedCatalog.value = false
            val stations = directoryRepo.browseRadioStations(
                countryCode = countryCode,
                tag = tag,
                preferredLanguages = activeContentLanguages(),
            )
            _searchResults.value = _searchResults.value.copy(stations = stations)
            _isSearching.value = false
        }
    }

    fun openPodcastPreview(podcast: PodcastSearchResult) {
        currentPreviewEpisodeLimit = UnifiedDirectoryRepository.PREVIEW_EPISODE_LIMIT
        _canLoadMorePreviewEpisodes.value = false
        _previewAudiobook.value = null
        _previewPodcast.value = podcast
        _previewFeed.value = null
        _previewError.value = false
        _isLoadingPreview.value = true
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            directoryRepo.fetchPodcastPreview(podcast.feedUrl, maxEpisodes = currentPreviewEpisodeLimit)
                .onSuccess { feed ->
                    if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _previewFeed.value = feed
                        _canLoadMorePreviewEpisodes.value =
                            feed.episodes.size >= currentPreviewEpisodeLimit &&
                                currentPreviewEpisodeLimit < MAX_PREVIEW_EPISODES
                        _isLoadingPreview.value = false
                    }
                }
                .onFailure { err ->
                    if (UserErrorMapper.classifyThrowable(err) == UserErrorKind.EMPTY_FEED) {
                        if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                            _previewPodcast.value = null
                            _previewFeed.value = null
                            _previewError.value = false
                            _canLoadMorePreviewEpisodes.value = false
                            _isLoadingPreview.value = false
                        }
                        markAndRemoveEmptyFeed(podcast.feedUrl)
                        _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
                    } else if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _previewError.value = true
                        _canLoadMorePreviewEpisodes.value = false
                        _isLoadingPreview.value = false
                    }
                }
        }
    }

    fun loadMorePreviewEpisodes() {
        val podcast = _previewPodcast.value ?: return
        if (_isLoadingPreview.value || !_canLoadMorePreviewEpisodes.value) return
        currentPreviewEpisodeLimit = (currentPreviewEpisodeLimit + 30).coerceAtMost(MAX_PREVIEW_EPISODES)
        _isLoadingPreview.value = true
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            directoryRepo.fetchPodcastPreview(podcast.feedUrl, maxEpisodes = currentPreviewEpisodeLimit)
                .onSuccess { feed ->
                    if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _previewFeed.value = feed
                        _canLoadMorePreviewEpisodes.value =
                            feed.episodes.size >= currentPreviewEpisodeLimit &&
                                currentPreviewEpisodeLimit < MAX_PREVIEW_EPISODES
                        _isLoadingPreview.value = false
                    }
                }
                .onFailure { err ->
                    if (_previewPodcast.value?.feedUrl == podcast.feedUrl) {
                        _isLoadingPreview.value = false
                        _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
                    }
                }
        }
    }

    fun openAudiobookPreview(book: AudiobookSearchResult) {
        _canLoadMorePreviewEpisodes.value = false
        _previewPodcast.value = null
        _previewAudiobook.value = book
        _previewFeed.value = null
        _previewError.value = false
        _isLoadingPreview.value = true
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            directoryRepo.fetchAudiobookPreview(book)
                .onSuccess { feed ->
                    if (_previewAudiobook.value?.feedUrl == book.feedUrl) {
                        _previewFeed.value = feed
                        _isLoadingPreview.value = false
                    }
                }
                .onFailure {
                    if (_previewAudiobook.value?.feedUrl == book.feedUrl) {
                        _previewError.value = true
                        _isLoadingPreview.value = false
                    }
                }
        }
    }

    fun retryPodcastPreview() {
        _previewPodcast.value?.let {
            openPodcastPreview(it)
            return
        }
        _previewAudiobook.value?.let {
            openAudiobookPreview(it)
        }
    }

    fun dismissPodcastPreview() {
        previewJob?.cancel()
        _previewPodcast.value = null
        _previewAudiobook.value = null
        _previewFeed.value = null
        _canLoadMorePreviewEpisodes.value = false
        _isLoadingPreview.value = false
        _previewError.value = false
    }

    fun playPreviewEpisode(
        episode: ParsedEpisode,
        showTitle: String,
        fallbackArtworkUrl: String?,
    ) {
        requestNotificationPermissionContextually()
        if (isMobileStreamingBlocked(isLocalUri = false)) return
        val artwork = episode.artworkUrl ?: fallbackArtworkUrl
        playerHolder.playPreviewEpisode(
            title = episode.title,
            showTitle = showTitle,
            audioUrl = episode.audioUrl,
            artworkUrl = artwork,
            descriptionHtml = episode.descriptionHtml,
            defaultSpeed = settings.value.defaultPlaybackSpeed,
            chaptersUrl = episode.chaptersUrl,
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
        addManualRss(result.feedUrl)
    }

    fun addManualRss(url: String, authCredential: FeedAuthCredential? = null) {
        viewModelScope.launch {
            _isSubscribing.value = true
            val outcome = libraryRepo.subscribePodcastRss(url, authCredential)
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
                onFailure = { err ->
                    if (UserErrorMapper.classifyThrowable(err) == UserErrorKind.EMPTY_FEED) {
                        markAndRemoveEmptyFeed(url)
                    }
                    UserErrorMapper.resolveMessage(getApplication(), err)
                },
            )
        }
    }

    private fun markAndRemoveEmptyFeed(feedUrl: String) {
        directoryRepo.markFeedEmpty(feedUrl)
        val targetKey = DirectoryRanker.canonicalUrlKey(feedUrl)
        if (targetKey.isNotEmpty()) {
            val current = _searchResults.value
            val filtered = current.podcasts.filter {
                DirectoryRanker.canonicalUrlKey(it.feedUrl) != targetKey
            }
            if (filtered.size != current.podcasts.size) {
                _searchResults.value = current.copy(podcasts = filtered)
            }
        }
    }

    fun subscribeAudiobook(book: AudiobookSearchResult) {
        viewModelScope.launch {
            _isSubscribing.value = true
            val cachedFeed = _previewFeed.value?.takeIf {
                _previewAudiobook.value?.feedUrl == book.feedUrl
            }
            val feedResult = if (cachedFeed != null) {
                Result.success(cachedFeed)
            } else {
                directoryRepo.fetchAudiobookPreview(book)
            }
            val outcome = feedResult.fold(
                onSuccess = { parsedFeed ->
                    libraryRepo.subscribeAudiobook(book, parsedFeed)
                },
                onFailure = { err ->
                    Result.failure(err)
                },
            )
            _isSubscribing.value = false
            _statusMessage.value = outcome.fold(
                onSuccess = { added ->
                    if (added) {
                        loadRecentEpisodes(reset = true)
                        getApplication<Application>().getString(
                            R.string.msg_audiobook_subscribed,
                            book.title,
                        )
                    } else {
                        getApplication<Application>().getString(R.string.msg_already_subscribed)
                    }
                },
                onFailure = { err ->
                    UserErrorMapper.resolveMessage(getApplication(), err)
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
                onFailure = { err ->
                    UserErrorMapper.resolveMessage(getApplication(), err)
                },
            )
        }
    }

    fun playRadioStation(station: RadioStationResult) {
        requestNotificationPermissionContextually()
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

    fun updateCloudBackupNow() {
        viewModelScope.launch {
            _isBackupBusy.value = true
            runCatching { backupManager.writeAutoBackupSnapshotIfChanged(force = true) }
                .onSuccess {
                    _autoBackupStatus.value = backupManager.getAutoBackupStatusAsync()
                    _settingsFeedbackMessage.value =
                        getApplication<Application>().getString(R.string.msg_auto_backup_updated)
                }
                .onFailure { err ->
                    _settingsFeedbackMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
                }
            _isBackupBusy.value = false
        }
    }

    fun exportFullBackup() {
        viewModelScope.launch {
            _isBackupBusy.value = true
            backupManager.exportBackupToDownloads()
                .onSuccess { fileName ->
                    _autoBackupStatus.value = backupManager.getAutoBackupStatusAsync()
                    val msg = getApplication<Application>().getString(R.string.msg_backup_saved, fileName)
                    _settingsFeedbackMessage.value = msg
                    _statusMessage.value = msg
                }
                .onFailure { err ->
                    val msg = UserErrorMapper.resolveMessage(getApplication(), err)
                    _settingsFeedbackMessage.value = msg
                    _statusMessage.value = msg
                }
            _isBackupBusy.value = false
        }
    }

    fun restoreFullBackup(uri: Uri) {
        viewModelScope.launch {
            _isBackupBusy.value = true
            backupManager.restoreBackupFromUri(uri)
                .onSuccess { restoredCount ->
                    loadRecentEpisodes(reset = true)
                    _autoBackupStatus.value = backupManager.getAutoBackupStatusAsync()
                    val msg = getApplication<Application>().getString(
                        R.string.msg_backup_restored,
                        restoredCount,
                    )
                    _settingsFeedbackMessage.value = msg
                    _statusMessage.value = msg
                }
                .onFailure { err ->
                    val msg = UserErrorMapper.resolveMessage(getApplication(), err)
                    _settingsFeedbackMessage.value = msg
                    _statusMessage.value = msg
                }
            _isBackupBusy.value = false
        }
    }

    fun setWifiOnlyDownloadsAndSync(enabled: Boolean) = settingsRepo.setWifiOnlyDownloadsAndSync(enabled)
    fun setBlockStreamingOnMobileData(enabled: Boolean) = settingsRepo.setBlockStreamingOnMobileData(enabled)
    fun setBufferProfile(profile: BufferProfile) {
        settingsRepo.setBufferProfile(profile)
        val app = getApplication<Application>()
        _settingsFeedbackMessage.value =
            "${app.getString(R.string.settings_buffer_applied)}: ${app.getString(profile.labelRes())}"
    }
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
    fun setHomeLayoutMode(mode: HomeLayoutMode) = settingsRepo.setHomeLayoutMode(mode)
    fun setHomeSortMode(mode: HomeSortMode) = settingsRepo.setHomeSortMode(mode)
    fun dismissOemBatteryBanner() = settingsRepo.setOemBatteryBannerDismissed(true)

    fun setContentLanguages(languages: Set<String>) {
        _tempAllLanguagesOverride.value = false
        settingsRepo.setContentLanguages(languages)
        refreshExploreAfterLanguageChange()
    }

    private fun refreshExploreAfterLanguageChange() {
        if (!hasLoadedInitialDirectory) return
        val currentQuery = _exploreQuery.value
        if (currentQuery.isNotBlank()) {
            searchDirectoryInternal(currentQuery)
            return
        }
        refreshBlankExploreActiveFilter(clearStaleLists = true)
    }

    fun commitCustomSubscriptionOrder(orderedIds: List<Long>) {
        viewModelScope.launch {
            libraryRepo.updateSubscriptionsOrder(orderedIds)
        }
    }

    fun requestDiagnosticReport() {
        viewModelScope.launch {
            _diagnosticReportPreview.value =
                DiagnosticLogBuffer.getInstance(getApplication()).buildAnonymousReportAsync(getApplication(), settings.value)
        }
    }

    fun dismissDiagnosticReport() {
        _diagnosticReportPreview.value = null
    }

    fun clearDiagnosticLog() {
        DiagnosticLogBuffer.getInstance(getApplication()).clear()
        _settingsFeedbackMessage.value =
            getApplication<Application>().getString(R.string.msg_diagnostics_cleared)
    }

    fun notifyDiagnosticReportCopied() {
        _settingsFeedbackMessage.value =
            getApplication<Application>().getString(R.string.msg_report_copied)
    }

    fun refreshBackupStatus() {
        viewModelScope.launch {
            _autoBackupStatus.value = backupManager.getAutoBackupStatusAsync()
        }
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
            val msg = getApplication<Application>().getString(R.string.msg_cache_cleared)
            _settingsFeedbackMessage.value = msg
            _statusMessage.value = msg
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
            _isSubscribing.value = true
            runCatching {
                val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: error("Could not open OPML file")
                stream.use { libraryRepo.importOpml(it) }
            }.onSuccess { importedCount ->
                loadRecentEpisodes(reset = true)
                _statusMessage.value = getApplication<Application>().getString(
                    R.string.msg_opml_imported,
                    importedCount,
                )
            }.onFailure { err ->
                _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
            }
            _isSubscribing.value = false
        }
    }

    fun exportOpmlToDownloads(includePrivate: Boolean = false) {
        viewModelScope.launch {
            writeOpmlToDownloads(includePrivate)
                .onSuccess { path ->
                    _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_saved, path)
                }
                .onFailure { err ->
                    _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
                }
        }
    }

    suspend fun shareOpml(includePrivate: Boolean = false): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val xml = libraryRepo.exportOpml(includePrivate)
            val app = getApplication<Application>()
            val exportsDir = File(app.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, OPML_EXPORT_FILENAME)
            outFile.outputStream().writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                writer.write(xml)
            }
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", outFile)
        }.onFailure { err ->
            _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
        }.getOrNull()
    }

    fun exportOpmlToSaf(uri: Uri, includePrivate: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val xml = libraryRepo.exportOpml(includePrivate)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: error("Could not open output stream")
                    out.writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { it.write(xml) }
                }
            }.onSuccess {
                _statusMessage.value = getApplication<Application>().getString(R.string.msg_opml_exported)
            }.onFailure { err ->
                _statusMessage.value = UserErrorMapper.resolveMessage(getApplication(), err)
            }
        }
    }

    private suspend fun writeOpmlToDownloads(includePrivate: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val xml = libraryRepo.exportOpml(includePrivate)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, OPML_EXPORT_FILENAME)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/xml")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val resolver = app.contentResolver
                    val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create OPML file in Downloads")
                    try {
                        val outputStream = resolver.openOutputStream(itemUri)
                            ?: error("Could not open Downloads output stream")
                        outputStream.writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                            writer.write(xml)
                        }
                        val publishValues = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        resolver.update(itemUri, publishValues, null, null)
                        "${Environment.DIRECTORY_DOWNLOADS}/$OPML_EXPORT_FILENAME"
                    } catch (t: Throwable) {
                        resolver.delete(itemUri, null, null)
                        throw t
                    }
                } else {
                    val downloadsDir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                        ?: File(app.filesDir, "downloads")
                    downloadsDir.mkdirs()
                    val outFile = File(downloadsDir, OPML_EXPORT_FILENAME)
                    outFile.outputStream().writer(Charsets.UTF_8).buffered(OPML_BUFFER_BYTES).use { writer ->
                        writer.write(xml)
                    }
                    outFile.absolutePath
                }
            }
        }

    fun handleExternalIntent(intent: Intent) {
        val data = intent.data
        val scheme = data?.scheme?.lowercase(Locale.US)
        if (intent.action == Intent.ACTION_VIEW && scheme in DEEP_LINK_FEED_SCHEMES) {
            val normalizedUrl = DeepLinkParser.normalizeFeedDeepLink(data?.toString())
            if (normalizedUrl != null) {
                viewModelScope.launch {
                    val subscriptions = subscriptionCatalog.value
                        .takeIf { it !== SubscriptionCatalog.EMPTY }
                        ?.all
                        ?: libraryRepo.observeSubscriptions().first()
                    val existing = subscriptions.firstOrNull { it.feedUrl == normalizedUrl }
                    if (existing != null) {
                        selectSubscription(existing)
                        _statusMessage.value = getApplication<Application>().getString(
                            R.string.msg_already_subscribed,
                        )
                    } else {
                        openPodcastPreview(
                            PodcastSearchResult(
                                provider = DirectoryProvider.PODCAST_INDEX,
                                title = normalizedUrl.substringAfter("://").substringBefore('/'),
                                subtitle = "",
                                artworkUrl = null,
                                feedUrl = normalizedUrl,
                            ),
                        )
                        _shortcutNavigation.value = ShortcutNavigationAction.EXPLORE
                    }
                }
            }
            return
        }

        if (intent.action == Intent.ACTION_VIEW &&
            intent.data?.scheme == "freepodcast" &&
            intent.data?.host == "shortcut"
        ) {
            when (intent.data?.lastPathSegment?.lowercase(Locale.US)) {
                "resume" -> {
                    _shortcutNavigation.value = ShortcutNavigationAction.RESUME
                    viewModelScope.launch {
                        awaitPlayerConnected()
                        if (playerState.value.hasMedia) {
                            if (!playerState.value.isPlaying) playerHolder.togglePlayPause()
                        } else if (libraryRepo.getQueuePayloads().isNotEmpty()) {
                            resumeQueue()
                        }
                    }
                }
                "new" -> _shortcutNavigation.value = ShortcutNavigationAction.NEW_EPISODES
                "explore" -> _shortcutNavigation.value = ShortcutNavigationAction.EXPLORE
            }
            return
        }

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
                    if (isMobileStreamingBlocked(isLocalUri = false)) return@launch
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
                if (isMobileStreamingBlocked(isLocalUri = false)) return@launch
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
                if (isMobileStreamingBlocked(isLocalUri = false)) return@launch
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
        private const val MAX_PREVIEW_EPISODES = 90
        private const val PLAYER_CONNECT_WAIT_MS = 5_000L
        private const val DOWNLOAD_POLL_INTERVAL_MS = 1_500L
        private const val OPML_BUFFER_BYTES = 32 * 1024
        private const val OPML_EXPORT_FILENAME = "freepodcast_subscriptions.opml"
        private val DEEP_LINK_FEED_SCHEMES = setOf("podcast", "pcast", "itpc", "feed")
    }
}
