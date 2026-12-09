package com.freepodcast.ui.state

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freepodcast.data.local.db.entity.EpisodeEntity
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

    val recentEpisodes: StateFlow<List<EpisodeEntity>> = libraryRepo.observeRecentEpisodes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedEpisodes: StateFlow<List<EpisodeEntity>> = libraryRepo.observeDownloadedEpisodes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedSubscription = MutableStateFlow<SubscriptionEntity?>(null)
    val selectedSubscription: StateFlow<SubscriptionEntity?> = _selectedSubscription.asStateFlow()

    val selectedEpisodes: StateFlow<List<EpisodeEntity>> = _selectedSubscription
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

    fun playEpisode(episode: EpisodeEntity, showTitle: String? = null) {
        viewModelScope.launch {
            val playableUri = libraryRepo.resolvePlayableUri(episode)
            val resolvedTitle = showTitle
                ?: libraryRepo.getSubscription(episode.subscriptionId)?.title
                ?: "Podcast"
            playerHolder.playEpisode(episode, resolvedTitle, playableUri)
        }
    }

    fun downloadEpisode(episode: EpisodeEntity) {
        viewModelScope.launch {
            libraryRepo.enqueueDownload(episode)
            _statusMessage.value = "Descarga iniciada"
        }
    }

    fun refreshDownloads() {
        viewModelScope.launch { libraryRepo.syncDownloadStatuses() }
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

    fun subscribeAndPlayRadio(station: RadioStationResult) {
        viewModelScope.launch {
            libraryRepo.subscribeRadioStation(station)
            playerHolder.playRadioResult(station)
            _statusMessage.value = "Emisora guardada"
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
            out.bufferedWriter().use { it.write(xml) }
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
