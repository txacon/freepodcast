package com.freepodcast.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freepodcast.ui.screens.ExploreScreen
import com.freepodcast.ui.screens.FullPlayerScreen
import com.freepodcast.ui.screens.HomeScreen
import com.freepodcast.ui.screens.MiniPlayerBar
import com.freepodcast.ui.state.FreePodcastViewModel

private enum class RootTab {
    HOME,
    EXPLORE,
    PLAYER,
}

@Composable
fun FreePodcastRoot(
    viewModel: FreePodcastViewModel,
    modifier: Modifier = Modifier,
) {
    var activeTab by rememberSaveable { mutableStateOf(RootTab.HOME) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val hasPodcastSubscriptions by viewModel.hasPodcastSubscriptions.collectAsStateWithLifecycle()
    val subscribedUrls by viewModel.subscribedUrls.collectAsStateWithLifecycle()
    val queueItems by viewModel.queueItems.collectAsStateWithLifecycle()
    val recentEpisodes by viewModel.recentEpisodes.collectAsStateWithLifecycle()
    val hasMoreRecentEpisodes by viewModel.hasMoreRecentEpisodes.collectAsStateWithLifecycle()
    val downloadedItems by viewModel.downloadedItems.collectAsStateWithLifecycle()
    val downloadedEpisodeIds by viewModel.downloadedEpisodeIds.collectAsStateWithLifecycle()
    val activeDownloadEpisodeIds by viewModel.activeDownloadEpisodeIds.collectAsStateWithLifecycle()
    val selectedSubscription by viewModel.selectedSubscription.collectAsStateWithLifecycle()
    val selectedEpisodes by viewModel.selectedEpisodes.collectAsStateWithLifecycle()
    val episodeSortOrder by viewModel.episodeSortOrder.collectAsStateWithLifecycle()
    val hasMoreSelectedEpisodes by viewModel.hasMoreSelectedEpisodes.collectAsStateWithLifecycle()
    val isRefreshingFeed by viewModel.isRefreshingFeed.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val isSubscribing by viewModel.isSubscribing.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    LifecycleStartEffect(Unit) {
        viewModel.setUiVisible(true)
        onStopOrDispose {
            viewModel.setUiVisible(false)
        }
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                if (activeTab != RootTab.PLAYER) {
                    MiniPlayerBar(
                        state = playerState,
                        onExpand = { activeTab = RootTab.PLAYER },
                        onTogglePlayPause = viewModel.playerHolder::togglePlayPause,
                    )
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = activeTab == RootTab.HOME,
                        onClick = { activeTab = RootTab.HOME },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                        label = { Text("Inicio") },
                    )
                    NavigationBarItem(
                        selected = activeTab == RootTab.EXPLORE,
                        onClick = { activeTab = RootTab.EXPLORE },
                        icon = { Icon(Icons.Outlined.Explore, contentDescription = null) },
                        label = { Text("Explorar") },
                    )
                    NavigationBarItem(
                        selected = activeTab == RootTab.PLAYER,
                        onClick = { activeTab = RootTab.PLAYER },
                        icon = { Icon(Icons.Outlined.GraphicEq, contentDescription = null) },
                        label = { Text("Reproductor") },
                    )
                }
            }
        },
    ) { innerPadding ->
        when (activeTab) {
            RootTab.HOME -> HomeScreen(
                subscriptions = subscriptions,
                recentEpisodes = recentEpisodes,
                hasMoreRecentEpisodes = hasMoreRecentEpisodes,
                downloadedItems = downloadedItems,
                downloadedEpisodeIds = downloadedEpisodeIds,
                activeDownloadEpisodeIds = activeDownloadEpisodeIds,
                selectedSubscription = selectedSubscription,
                selectedEpisodes = selectedEpisodes,
                episodeSortOrder = episodeSortOrder,
                hasMoreSelectedEpisodes = hasMoreSelectedEpisodes,
                isRefreshingFeed = isRefreshingFeed,
                onSubscriptionClick = viewModel::onSubscriptionTap,
                onToggleFavorite = viewModel::toggleSubscriptionFavorite,
                onToggleAutoCleanup = viewModel::toggleSelectedAutoCleanup,
                onRefreshSelectedFeed = viewModel::refreshSelectedFeed,
                onSelectSortOrder = viewModel::setEpisodeSortOrder,
                onLoadMoreSelectedEpisodes = viewModel::loadMoreSelectedEpisodes,
                onOpenRecentEpisodes = { viewModel.loadRecentEpisodes(reset = true) },
                onLoadMoreRecentEpisodes = { viewModel.loadRecentEpisodes(reset = false) },
                onDismissSubscription = { viewModel.selectSubscription(null) },
                onUnsubscribe = viewModel::unsubscribe,
                onPlayEpisode = viewModel::playEpisode,
                onPlayNextEpisode = viewModel::playNext,
                onAddToQueue = viewModel::addToQueue,
                onDownloadEpisode = viewModel::downloadEpisode,
                onDeleteDownload = viewModel::deleteDownload,
                onDeletePlayedDownloads = viewModel::deletePlayedDownloads,
                onDeleteAllDownloads = viewModel::deleteAllDownloads,
                onOpenDownloads = viewModel::refreshDownloads,
                modifier = Modifier.padding(innerPadding),
            )
            RootTab.EXPLORE -> ExploreScreen(
                results = searchResults,
                subscribedUrls = subscribedUrls,
                isSearching = isSearching,
                isSubscribing = isSubscribing,
                hasSubscriptionsToExport = hasPodcastSubscriptions,
                onSearch = viewModel::searchDirectory,
                onClearSearch = viewModel::loadDefaultDirectory,
                onRetry = viewModel::retryDirectorySearch,
                onSubscribePodcast = viewModel::subscribePodcast,
                onPlayRadio = viewModel::playRadioStation,
                onToggleRadioSubscription = viewModel::toggleRadioSubscription,
                onAddRssUrl = viewModel::subscribeRssUrl,
                onAddManualRadio = viewModel::subscribeManualRadio,
                onImportOpml = viewModel::importOpml,
                onExportOpmlToDownloads = viewModel::exportOpmlToDownloads,
                onShareOpml = {
                    viewModel.prepareOpmlShareFile { uri ->
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/xml"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Compartir OPML"))
                    }
                },
                onExportOpmlSaf = viewModel::exportOpml,
                modifier = Modifier.padding(innerPadding),
            )
            RootTab.PLAYER -> FullPlayerScreen(
                state = playerState,
                queueItems = queueItems,
                onTogglePlayPause = viewModel.playerHolder::togglePlayPause,
                onSeekBack = viewModel.playerHolder::seekBack,
                onSeekForward = viewModel.playerHolder::seekForward,
                onSeekTo = viewModel.playerHolder::seekTo,
                onCycleSpeed = viewModel.playerHolder::cycleSpeed,
                onSetSleepTimerMinutes = viewModel.playerHolder::setSleepTimerMinutes,
                onSetSleepTimerEndOfEpisode = viewModel.playerHolder::setSleepTimerEndOfEpisode,
                onCancelSleepTimer = viewModel.playerHolder::cancelSleepTimer,
                onPlayQueueAt = viewModel::playQueueAt,
                onResumeQueue = viewModel::resumeQueue,
                onMoveQueueItem = viewModel::moveQueueItem,
                onRemoveQueueItem = viewModel::removeFromQueue,
                onClearQueue = viewModel::clearQueue,
                onClearError = viewModel::clearPlaybackError,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}
