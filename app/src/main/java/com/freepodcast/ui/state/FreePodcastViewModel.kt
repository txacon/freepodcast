package com.freepodcast.ui.state

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.UnifiedDirectoryRepository
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.repository.LibraryRepository
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.playback.PlayerControllerHolder
import com.freepodcast.playback.PlayerUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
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
    ).apply { connect() }

    val playerState: StateFlow<PlayerUiState> = playerHolder.uiState

    val subscriptions: StateFlow<List<SubscriptionEntity>> = libraryRepo.observeSubscriptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteRadioUrls: StateFlow<Set<String>> = libraryRepo.observeFavoriteRadioUrls()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val recentEpisodes: StateFlow<List<EpisodeSummary>> = libraryRepo.observeRecentEpisodes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedItems: StateFlow<List<DownloadedEpisodeItem>> = libraryRepo.observeDownloadedEpisodeItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedEpisodeIds: StateFlow<Set<Long>> = downloadedItems
        .map { list -> list.map { it.episode.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _selectedSubscription = MutableStateFlow<SubscriptionEntity?>(null)
    val selectedSubscription: StateFlow<SubscriptionEntity?> = _selectedSubscription.asStateFlow()

    val selectedEpisodes: StateFlow<List<EpisodeSummary>> = _selectedSubscription
        .flatMapLatest { sub ->
            if (sub == null) flowOf(emptyList())
            else libraryRepo.observeEpisodesForSubscription(sub.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _searchResults = MutableStateFlow(UnifiedSearchResult(emptyList(), emptyList()))
    val searchResults: StateFlow<UnifiedSearchResult> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        loadDefaultDirectory()
    }

    fun setUiVisible(visible: Boolean) {
        playerHolder.setUiVisible(visible)
        if (visible) {
            viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
        }
    }

    fun selectSubscription(subscription: SubscriptionEntity?) {
        _selectedSubscription.value = subscription
    }

    fun onSubscriptionTap(subscription: SubscriptionEntity) {
        if (subscription.sourceType == SourceType.RADIO) {
            playerHolder.playSubscriptionRadio(subscription)
        } else {
            _selectedSubscription.value = subscription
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
            val payload = libraryRepo.getPlayableEpisodePayload(episode.id, showTitle) ?: return@launch
            playerHolder.playEpisode(payload.episode, payload.showTitle, payload.playableUri)
        }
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
        viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = directoryRepo.loadDefaultCatalog()
            _isSearching.value = false
        }
    }

    fun searchDirectory(query: String) {
        viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = directoryRepo.searchAll(query)
            _isSearching.value = false
        }
    }

    fun subscribePodcast(result: PodcastSearchResult) {
        subscribeRssUrl(result.feedUrl)
    }

    fun subscribeRssUrl(feedUrl: String) {
        viewModelScope.launch {
            val outcome = libraryRepo.subscribePodcastRss(feedUrl)
            _statusMessage.value = if (outcome.isSuccess) {
                "Suscripción añadida"
            } else {
                outcome.exceptionOrNull()?.message ?: "Error al añadir RSS"
            }
        }
    }

    fun playRadioStation(station: RadioStationResult) {
        playerHolder.playRadioResult(station)
    }

    fun toggleDirectoryRadioFavorite(station: RadioStationResult) {
        viewModelScope.launch {
            val isNowFavorite = libraryRepo.toggleRadioFavoriteFromDirectory(station)
            _statusMessage.value = if (isNowFavorite) {
                "Emisora añadida a favoritas"
            } else {
                "Emisora quitada de favoritas"
            }
        }
    }

    fun unsubscribe(subscriptionId: Long) {
        viewModelScope.launch {
            libraryRepo.unsubscribe(subscriptionId)
            if (_selectedSubscription.value?.id == subscriptionId) {
                _selectedSubscription.value = null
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
            val importedCount = libraryRepo.importOpml(stream)
            _statusMessage.value = "Importadas $importedCount suscripciones"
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
            out.bufferedWriter(Charsets.UTF_8).use { it.write(xml) }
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
}
