package com.freepodcast.ui.state

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.UnifiedDirectoryRepository
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.repository.LibraryRepository
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.playback.PlayerControllerHolder
import com.freepodcast.playback.PlayerUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FreePodcastViewModel(application: Application) : AndroidViewModel(application) {

    private val libraryRepo = LibraryRepository(application)
    private val directoryRepo = UnifiedDirectoryRepository(application)

    val playerHolder = PlayerControllerHolder(
        context = application,
        onPersistProgress = { episodeId, positionMs, durationMs ->
            viewModelScope.launch {
                libraryRepo.saveEpisodeProgress(episodeId, positionMs, durationMs)
            }
        },
        onConnected = {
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
    private var lastSearchQuery: String = ""

    private val _searchResults = MutableStateFlow(UnifiedSearchResult(emptyList(), emptyList()))
    val searchResults: StateFlow<UnifiedSearchResult> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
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
                        "$added episodios nuevos"
                    } else {
                        "Feed actualizado"
                    }
                }
                .onFailure { error ->
                    _statusMessage.value = error.message ?: "Error al actualizar feed"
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
            playerHolder.playSubscriptionRadio(subscription)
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

    fun playEpisode(episode: EpisodeSummary, showTitle: String? = null) {
        viewModelScope.launch {
            var allPayloads = libraryRepo.getQueuePayloads()
            var targetIndex = allPayloads.indexOfFirst { it.episode.id == episode.id }
            if (targetIndex < 0) {
                libraryRepo.insertNextInQueue(episode.id, afterEpisodeId = null)
                allPayloads = libraryRepo.getQueuePayloads()
                targetIndex = allPayloads.indexOfFirst { it.episode.id == episode.id }.coerceAtLeast(0)
            }
            if (allPayloads.isNotEmpty()) {
                playerHolder.playQueue(allPayloads, targetIndex)
            } else {
                val payload = libraryRepo.getPlayableEpisodePayload(episode.id, showTitle) ?: return@launch
                playerHolder.playQueue(listOf(payload), 0)
            }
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
            _statusMessage.value = "Añadido a la cola"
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
            _statusMessage.value = "Se reproducirá a continuación"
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
            _statusMessage.value = "Descarga iniciada"
        }
    }

    fun deleteDownload(episodeId: Long) {
        viewModelScope.launch {
            libraryRepo.deleteDownload(episodeId)
            _statusMessage.value = "Descarga eliminada"
        }
    }

    fun deletePlayedDownloads() {
        viewModelScope.launch {
            val count = libraryRepo.deletePlayedDownloads()
            _statusMessage.value = if (count > 0) {
                "Eliminados $count episodios escuchados"
            } else {
                "No hay descargas escuchadas"
            }
        }
    }

    fun deleteAllDownloads() {
        viewModelScope.launch {
            val count = libraryRepo.deleteAllDownloads()
            _statusMessage.value = if (count > 0) {
                "Liberadas $count descargas"
            } else {
                "Sin descargas para eliminar"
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
                        "Suscripción añadida"
                    } else {
                        "Ya estás suscrito"
                    }
                },
                onFailure = { it.message ?: "Error al añadir RSS" },
            )
        }
    }

    fun subscribeManualRadio(title: String, streamUrl: String) {
        viewModelScope.launch {
            val outcome = libraryRepo.subscribeManualRadio(title, streamUrl)
            _statusMessage.value = outcome.fold(
                onSuccess = { added -> if (added) "Emisora añadida" else "Ya estás suscrito a esa emisora" },
                onFailure = { it.message ?: "URL de radio inválida" },
            )
        }
    }

    fun playRadioStation(station: RadioStationResult) {
        playerHolder.playRadioResult(station)
    }

    fun toggleRadioSubscription(station: RadioStationResult) {
        viewModelScope.launch {
            val isSubscribed = libraryRepo.toggleRadioSubscription(station)
            _statusMessage.value = if (isSubscribed) {
                "Emisora añadida a suscripciones"
            } else {
                "Emisora eliminada de suscripciones"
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
                _statusMessage.value = "No se pudo abrir el archivo OPML"
                return@launch
            }
            _isSubscribing.value = true
            val importedCount = libraryRepo.importOpml(stream)
            _isSubscribing.value = false
            loadRecentEpisodes(reset = true)
            _statusMessage.value = "Importadas $importedCount suscripciones"
        }
    }

    fun exportOpmlToDownloads() {
        viewModelScope.launch {
            libraryRepo.exportOpmlToDownloads()
                .onSuccess { path ->
                    _statusMessage.value = "OPML guardado en $path"
                }
                .onFailure { error ->
                    _statusMessage.value = error.message ?: "No se pudo guardar el archivo OPML"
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
                    _statusMessage.value = error.message ?: "No se pudo preparar el archivo OPML"
                }
        }
    }

    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            val xml = libraryRepo.exportOpml()
            val out = getApplication<Application>().contentResolver.openOutputStream(uri)
            if (out == null) {
                _statusMessage.value = "No se pudo guardar el archivo OPML"
                return@launch
            }
            out.writer(Charsets.UTF_8).buffered(32 * 1024).use { it.write(xml) }
            _statusMessage.value = "Lista OPML exportada"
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
    }
}
