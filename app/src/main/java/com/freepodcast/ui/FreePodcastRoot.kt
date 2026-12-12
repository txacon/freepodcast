package com.freepodcast.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freepodcast.R
import com.freepodcast.core.diagnostics.UserErrorMapper
import com.freepodcast.core.system.OemBatteryGuard
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.formatBytesMb
import com.freepodcast.ui.screens.ExploreScreen
import com.freepodcast.ui.screens.FullPlayerScreen
import com.freepodcast.ui.screens.HomeScreen
import com.freepodcast.ui.screens.MiniPlayerBar
import com.freepodcast.ui.screens.SettingsModalSheet
import com.freepodcast.ui.state.FreePodcastViewModel
import com.freepodcast.ui.state.ShortcutNavigationAction
import com.freepodcast.ui.theme.StudioColors
import kotlinx.coroutines.launch

private enum class RootTab {
    HOME,
    EXPLORE,
    PLAYER,
}

@Composable
fun FreePodcastRoot(
    viewModel: FreePodcastViewModel,
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var activeTab by rememberSaveable { mutableStateOf(RootTab.HOME) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var openRecentTrigger by remember { mutableIntStateOf(0) }
    val tabStateHolder = rememberSaveableStateHolder()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val shareOpmlTitle = stringResource(R.string.chooser_share_opml)
    val shareReportTitle = stringResource(R.string.action_share_report)

    val subscriptionCatalog by viewModel.subscriptionCatalog.collectAsStateWithLifecycle()
    val homeFilter by viewModel.homeFilter.collectAsStateWithLifecycle()
    val queueItems by viewModel.queueItems.collectAsStateWithLifecycle()
    val historyItems by viewModel.historyItems.collectAsStateWithLifecycle()
    val currentEpisodeBookmarks by viewModel.currentEpisodeBookmarks.collectAsStateWithLifecycle()
    val currentChapterTimeline by viewModel.currentChapterTimeline.collectAsStateWithLifecycle()
    val playerSubTab by viewModel.playerSubTab.collectAsStateWithLifecycle()
    val recentEpisodes by viewModel.recentEpisodes.collectAsStateWithLifecycle()
    val hasMoreRecentEpisodes by viewModel.hasMoreRecentEpisodes.collectAsStateWithLifecycle()
    val continueListeningEpisodes by viewModel.continueListeningEpisodes.collectAsStateWithLifecycle()
    val localSearchQuery by viewModel.localSearchQuery.collectAsStateWithLifecycle()
    val localSearchEpisodes by viewModel.localSearchEpisodes.collectAsStateWithLifecycle()
    val isSearchingLocal by viewModel.isSearchingLocal.collectAsStateWithLifecycle()
    val downloadedLibrary by viewModel.downloadedLibrary.collectAsStateWithLifecycle()
    val activeDownloadEpisodeIds by viewModel.activeDownloadEpisodeIds.collectAsStateWithLifecycle()
    val selectedSubscription by viewModel.selectedSubscription.collectAsStateWithLifecycle()
    val selectedEpisodes by viewModel.selectedEpisodes.collectAsStateWithLifecycle()
    val episodeSortOrder by viewModel.episodeSortOrder.collectAsStateWithLifecycle()
    val hasMoreSelectedEpisodes by viewModel.hasMoreSelectedEpisodes.collectAsStateWithLifecycle()
    val isRefreshingFeed by viewModel.isRefreshingFeed.collectAsStateWithLifecycle()
    val exploreQuery by viewModel.exploreQuery.collectAsStateWithLifecycle()
    val exploreFilter by viewModel.exploreFilter.collectAsStateWithLifecycle()
    val selectedPodcastFilter by viewModel.selectedPodcastFilter.collectAsStateWithLifecycle()
    val selectedRadioFilter by viewModel.selectedRadioFilter.collectAsStateWithLifecycle()
    val selectedRadioQuality by viewModel.selectedRadioQuality.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val isLoadingMoreExplore by viewModel.isLoadingMoreExplore.collectAsStateWithLifecycle()
    val canLoadMoreExplore by viewModel.canLoadMoreExplore.collectAsStateWithLifecycle()
    val pendingDirectorySources by viewModel.pendingDirectorySources.collectAsStateWithLifecycle()
    val isShowingCachedCatalog by viewModel.isShowingCachedCatalog.collectAsStateWithLifecycle()
    val isSubscribing by viewModel.isSubscribing.collectAsStateWithLifecycle()
    val previewPodcast by viewModel.previewPodcast.collectAsStateWithLifecycle()
    val previewAudiobook by viewModel.previewAudiobook.collectAsStateWithLifecycle()
    val previewFeed by viewModel.previewFeed.collectAsStateWithLifecycle()
    val isLoadingPreview by viewModel.isLoadingPreview.collectAsStateWithLifecycle()
    val canLoadMorePreviewEpisodes by viewModel.canLoadMorePreviewEpisodes.collectAsStateWithLifecycle()
    val previewError by viewModel.previewError.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tempAllLanguagesOverride by viewModel.tempAllLanguagesOverride.collectAsStateWithLifecycle()
    val effectiveContentLanguages = remember(settings.contentLanguages, settings.useAllContentLanguages) {
        settings.effectiveContentLanguages()
    }
    val listeningStats by viewModel.listeningStats.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val autoBackupStatus by viewModel.autoBackupStatus.collectAsStateWithLifecycle()
    val oemBatteryStatus by viewModel.oemBatteryStatus.collectAsStateWithLifecycle()
    val settingsFeedbackMessage by viewModel.settingsFeedbackMessage.collectAsStateWithLifecycle()
    val downloadsFeedbackMessage by viewModel.downloadsFeedbackMessage.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val diagnosticReportPreview by viewModel.diagnosticReportPreview.collectAsStateWithLifecycle()
    val shortcutNavigation by viewModel.shortcutNavigation.collectAsStateWithLifecycle()
    val notificationPermissionTrigger by viewModel.notificationPermissionTrigger.collectAsStateWithLifecycle()

    LaunchedEffect(notificationPermissionTrigger) {
        if (notificationPermissionTrigger > 0) {
            onRequestNotificationPermission()
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == RootTab.EXPLORE) {
            viewModel.ensureDefaultDirectoryLoaded()
        }
    }

    LaunchedEffect(shortcutNavigation) {
        when (shortcutNavigation) {
            ShortcutNavigationAction.RESUME -> activeTab = RootTab.PLAYER
            ShortcutNavigationAction.NEW_EPISODES -> {
                activeTab = RootTab.HOME
                openRecentTrigger++
            }
            ShortcutNavigationAction.EXPLORE -> activeTab = RootTab.EXPLORE
            null -> return@LaunchedEffect
        }
        viewModel.consumeShortcutNavigation()
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::restoreFullBackup) }

    LifecycleResumeEffect(Unit) {
        viewModel.setUiVisible(true)
        onPauseOrDispose {
            viewModel.setUiVisible(false)
        }
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val playerErrorText = playerState.errorKind?.let { stringResource(UserErrorMapper.messageRes(it)) }
        ?: playerState.errorMessage
    LaunchedEffect(playerErrorText) {
        val msg = playerErrorText ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = StudioColors.OledBlack,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = StudioColors.SurfaceElevated,
                    contentColor = StudioColors.TextPrimary,
                    actionColor = StudioColors.Amber,
                )
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (activeTab != RootTab.PLAYER) {
                    MiniPlayerBar(
                        state = playerState,
                        positionMsFlow = viewModel.playerPositionMs,
                        onExpand = { activeTab = RootTab.PLAYER },
                        onTogglePlayPause = {
                            if (!playerState.isPlaying) onRequestNotificationPermission()
                            viewModel.playerHolder.togglePlayPause()
                        },
                    )
                }
                Surface(
                    color = StudioColors.NavBarSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        StudioHairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                .navigationBarsPadding()
                                .height(if (isLandscape) 40.dp else 60.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StudioBottomNavItem(
                                label = stringResource(R.string.nav_home),
                                icon = Icons.Outlined.Home,
                                selected = activeTab == RootTab.HOME,
                                isLandscape = isLandscape,
                                onClick = { activeTab = RootTab.HOME },
                                modifier = Modifier.weight(1f),
                            )
                            StudioBottomNavItem(
                                label = stringResource(R.string.nav_explore),
                                icon = Icons.Outlined.Search,
                                selected = activeTab == RootTab.EXPLORE,
                                isLandscape = isLandscape,
                                onClick = { activeTab = RootTab.EXPLORE },
                                modifier = Modifier.weight(1f),
                            )
                            StudioBottomNavItem(
                                label = stringResource(R.string.nav_player),
                                icon = StudioIcons.GraphicEq,
                                selected = activeTab == RootTab.PLAYER,
                                isLandscape = isLandscape,
                                onClick = { activeTab = RootTab.PLAYER },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        tabStateHolder.SaveableStateProvider(key = activeTab.name) {
            when (activeTab) {
                RootTab.HOME -> HomeScreen(
                    subscriptionCatalog = subscriptionCatalog,
                    filter = homeFilter,
                    onFilterChange = viewModel::setHomeFilter,
                    homeLayoutMode = settings.homeLayoutMode,
                    homeSortMode = settings.homeSortMode,
                    onSetHomeLayoutMode = viewModel::setHomeLayoutMode,
                    onSetHomeSortMode = viewModel::setHomeSortMode,
                    onCommitCustomOrder = viewModel::commitCustomSubscriptionOrder,
                    openRecentTrigger = openRecentTrigger,
                    recentEpisodes = recentEpisodes,
                    hasMoreRecentEpisodes = hasMoreRecentEpisodes,
                    continueListeningEpisodes = continueListeningEpisodes,
                    localSearchQuery = localSearchQuery,
                    localSearchEpisodes = localSearchEpisodes,
                    isSearchingLocal = isSearchingLocal,
                    onLocalSearchQueryChange = viewModel::setLocalSearchQuery,
                    onClearLocalSearch = viewModel::clearLocalSearch,
                    historyItems = historyItems,
                    downloadedLibrary = downloadedLibrary,
                    activeDownloadEpisodeIds = activeDownloadEpisodeIds,
                    activeDownloadsFlow = viewModel.activeDownloads,
                    selectedSubscription = selectedSubscription,
                    selectedEpisodes = selectedEpisodes,
                    episodeSortOrder = episodeSortOrder,
                    hasMoreSelectedEpisodes = hasMoreSelectedEpisodes,
                    isRefreshingFeed = isRefreshingFeed,
                    oemBatteryStatus = oemBatteryStatus,
                    showOemBatteryBanner = oemBatteryStatus.shouldWarnUser && !settings.oemBatteryBannerDismissed,
                    onOpenBatterySettings = { OemBatteryGuard.openBatteryOptimizationSettings(context) },
                    onDismissOemBatteryBanner = viewModel::dismissOemBatteryBanner,
                    onSubscriptionClick = viewModel::onSubscriptionTap,
                    onToggleFavorite = viewModel::toggleSubscriptionFavorite,
                    onToggleAutoCleanup = viewModel::toggleSelectedAutoCleanup,
                    onToggleAutoDownload = viewModel::toggleSelectedAutoDownload,
                    onSetSkipIntroOutro = viewModel::setSelectedSkipIntroOutro,
                    onRefreshSelectedFeed = viewModel::refreshSelectedFeed,
                    onSelectSortOrder = viewModel::setEpisodeSortOrder,
                    onLoadMoreSelectedEpisodes = viewModel::loadMoreSelectedEpisodes,
                    onOpenRecentEpisodes = { viewModel.loadRecentEpisodes(reset = true) },
                    onLoadMoreRecentEpisodes = { viewModel.loadRecentEpisodes(reset = false) },
                    onPlayHistoryItem = viewModel::playHistoryItem,
                    onDeleteHistoryItem = viewModel::deleteHistoryItem,
                    onClearHistory = viewModel::clearHistory,
                    onDismissSubscription = { viewModel.selectSubscription(null) },
                    onUnsubscribe = viewModel::unsubscribe,
                    onPlayEpisode = viewModel::playEpisode,
                    onToggleEpisodePlayed = viewModel::toggleEpisodePlayed,
                    onPlayNextEpisode = viewModel::playNext,
                    onAddToQueue = viewModel::addToQueue,
                    onDownloadEpisode = viewModel::downloadEpisode,
                    onCancelDownload = viewModel::cancelDownload,
                    onDeleteDownload = viewModel::deleteDownload,
                    onDeletePlayedDownloads = viewModel::deletePlayedDownloads,
                    onDeleteAllDownloads = viewModel::deleteAllDownloads,
                    onExportDownloadAsAlarm = { item, openClock ->
                        viewModel.exportDownloadAsAlarm(item, openClock) { exported ->
                            openSystemClockWithAlarmTone(context, item.episode.title, exported.contentUri)
                        }
                    },
                    downloadsFeedbackMessage = downloadsFeedbackMessage,
                    onDismissDownloadsFeedback = viewModel::clearDownloadsFeedback,
                    onOpenDownloads = {
                        viewModel.clearDownloadsFeedback()
                        viewModel.refreshDownloads()
                    },
                    onOpenSettings = {
                        viewModel.refreshCacheSize()
                        viewModel.refreshBackupStatus()
                        viewModel.refreshOemBatteryStatus()
                        viewModel.clearSettingsFeedback()
                        showSettingsSheet = true
                    },
                    modifier = Modifier.padding(innerPadding),
                )
                RootTab.EXPLORE -> ExploreScreen(
                    query = exploreQuery,
                    filter = exploreFilter,
                    selectedPodcastFilter = selectedPodcastFilter,
                    selectedRadioFilter = selectedRadioFilter,
                    selectedRadioQuality = selectedRadioQuality,
                    selectedContentLanguages = effectiveContentLanguages,
                    isUsingAllLanguagesTemp = tempAllLanguagesOverride,
                    results = searchResults,
                    subscribedUrls = subscriptionCatalog.subscribedFeedUrls,
                    isSearching = isSearching,
                    isLoadingMore = isLoadingMoreExplore,
                    canLoadMore = canLoadMoreExplore,
                    pendingSources = pendingDirectorySources,
                    isShowingCachedCatalog = isShowingCachedCatalog,
                    isSubscribing = isSubscribing,
                    hasSubscriptionsToExport = subscriptionCatalog.hasPodcasts,
                    privatePodcastCount = subscriptionCatalog.privatePodcastCount,
                    previewPodcast = previewPodcast,
                    previewAudiobook = previewAudiobook,
                    previewFeed = previewFeed,
                    isLoadingPreview = isLoadingPreview,
                    canLoadMorePreviewEpisodes = canLoadMorePreviewEpisodes,
                    previewError = previewError,
                    onQueryChange = viewModel::setExploreQuery,
                    onFilterChange = viewModel::setExploreFilter,
                    onSelectPodcastFilter = viewModel::selectPodcastFilter,
                    onSelectRadioFilter = viewModel::selectRadioFilter,
                    onSelectRadioQuality = viewModel::setRadioQualityFilter,
                    onUpdateContentLanguages = viewModel::setContentLanguages,
                    onSearchAllLanguagesTemp = viewModel::searchCurrentQueryInAllLanguages,
                    onSearch = viewModel::searchDirectory,
                    onClearSearch = viewModel::loadDefaultDirectory,
                    onRetry = viewModel::retryDirectorySearch,
                    onLoadMore = viewModel::loadMoreExploreResults,
                    onOpenPodcastPreview = viewModel::openPodcastPreview,
                    onOpenAudiobookPreview = viewModel::openAudiobookPreview,
                    onDismissPodcastPreview = viewModel::dismissPodcastPreview,
                    onRetryPodcastPreview = viewModel::retryPodcastPreview,
                    onLoadMorePreviewEpisodes = viewModel::loadMorePreviewEpisodes,
                    onPlayPreviewEpisode = viewModel::playPreviewEpisode,
                    onSubscribePodcast = viewModel::subscribePodcast,
                    onSubscribeAudiobook = viewModel::subscribeAudiobook,
                    onPlayRadio = viewModel::playRadioStation,
                    onToggleRadioSubscription = viewModel::toggleRadioSubscription,
                    onAddRssUrl = viewModel::addManualRss,
                    onAddManualRadio = viewModel::subscribeManualRadio,
                    onImportOpml = viewModel::importOpml,
                    onExportOpmlToDownloads = viewModel::exportOpmlToDownloads,
                    onShareOpml = { includePrivate ->
                        coroutineScope.launch {
                            val uri = viewModel.shareOpml(includePrivate) ?: return@launch
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/xml"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, shareOpmlTitle))
                        }
                    },
                    onExportOpmlSaf = viewModel::exportOpmlToSaf,
                    modifier = Modifier.padding(innerPadding),
                )
                RootTab.PLAYER -> FullPlayerScreen(
                    state = playerState,
                    positionMsFlow = viewModel.playerPositionMs,
                    timerTickFlow = viewModel.playerTimerTick,
                    activeTab = playerSubTab,
                    onActiveTabChange = viewModel::setPlayerSubTab,
                    queueItems = queueItems,
                    bookmarks = currentEpisodeBookmarks,
                    chapterTimeline = currentChapterTimeline,
                    skipSilenceEnabled = settings.skipSilenceEnabled,
                    voiceBoostEnabled = settings.voiceBoostEnabled,
                    onTogglePlayPause = {
                        if (!playerState.isPlaying) onRequestNotificationPermission()
                        viewModel.playerHolder.togglePlayPause()
                    },
                    onSeekBack = viewModel.playerHolder::seekBack,
                    onSeekForward = viewModel.playerHolder::seekForward,
                    onSeekTo = viewModel.playerHolder::seekTo,
                    onSetPlaybackSpeed = viewModel::setPlaybackSpeedForCurrentShow,
                    onSetSkipSilenceEnabled = viewModel::setSkipSilenceEnabled,
                    onSetVoiceBoostEnabled = viewModel::setVoiceBoostEnabled,
                    onSetSleepTimerMinutes = viewModel::setSleepTimerMinutes,
                    lastSleepTimerMinutes = settings.lastSleepTimerMinutes,
                    onExtendSleepTimerMinutes = viewModel::extendSleepTimerMinutes,
                    onSetSleepTimerEndOfEpisode = viewModel.playerHolder::setSleepTimerEndOfEpisode,
                    onCancelSleepTimer = viewModel.playerHolder::cancelSleepTimer,
                    onPlayQueueAt = viewModel::playQueueAt,
                    onResumeQueue = viewModel::resumeQueue,
                    onMoveQueueItem = viewModel::moveQueueItem,
                    onRemoveQueueItem = viewModel::removeFromQueue,
                    onClearQueue = viewModel::clearQueue,
                    onAddBookmark = viewModel::addBookmark,
                    onDeleteBookmark = viewModel::deleteBookmark,
                    onClearError = viewModel::clearPlaybackError,
                    seekBackSeconds = settings.seekBackSeconds,
                    seekForwardSeconds = settings.seekForwardSeconds,
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
    }

    if (showSettingsSheet) {
        val cacheLabel = remember(cacheSizeBytes) { formatBytesMb(cacheSizeBytes) }
        SettingsModalSheet(
            settings = settings,
            cacheSizeLabel = cacheLabel,
            autoBackupStatus = autoBackupStatus,
            listeningStats = listeningStats,
            oemBatteryStatus = oemBatteryStatus,
            settingsFeedbackMessage = settingsFeedbackMessage,
            isBackupBusy = isBackupBusy,
            onDismiss = {
                viewModel.clearSettingsFeedback()
                showSettingsSheet = false
            },
            onDismissFeedback = viewModel::clearSettingsFeedback,
            onSetWifiOnlyDownloadsAndSync = viewModel::setWifiOnlyDownloadsAndSync,
            onSetBlockStreamingOnMobileData = viewModel::setBlockStreamingOnMobileData,
            onSetBufferProfile = viewModel::setBufferProfile,
            onSetHardwareOffloadEnabled = viewModel::setHardwareOffloadEnabled,
            onSetSkipSilenceEnabled = viewModel::setSkipSilenceEnabled,
            onSetVoiceBoostEnabled = viewModel::setVoiceBoostEnabled,
            onSetSeekBackSeconds = viewModel::setSeekBackSeconds,
            onSetSeekForwardSeconds = viewModel::setSeekForwardSeconds,
            onSetDefaultPlaybackSpeed = viewModel::setDefaultPlaybackSpeed,
            onSetSyncIntervalHours = viewModel::setSyncIntervalHours,
            onSetGlobalAutoCleanup = viewModel::setGlobalAutoCleanup,
            onSetAutoBackupFrequency = viewModel::setAutoBackupFrequency,
            onUpdateCloudBackupNow = viewModel::updateCloudBackupNow,
            onSetThemeMode = viewModel::setThemeMode,
            onSetHomeLayoutMode = viewModel::setHomeLayoutMode,
            onSetHomeSortMode = viewModel::setHomeSortMode,
            onClearCache = viewModel::clearTemporaryCache,
            onExportBackup = viewModel::exportFullBackup,
            onRestoreBackup = {
                restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
            },
            onOpenLanguageSettings = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    runCatching { context.startActivity(intent) }
                        .onFailure { viewModel.showLanguageSettingsHint() }
                } else {
                    viewModel.showLanguageSettingsHint()
                }
            },
            onUpdateContentLanguages = viewModel::setContentLanguages,
            onOpenBatterySettings = { OemBatteryGuard.openBatteryOptimizationSettings(context) },
            diagnosticReportPreview = diagnosticReportPreview,
            onRequestDiagnosticReport = viewModel::requestDiagnosticReport,
            onDismissDiagnosticReport = viewModel::dismissDiagnosticReport,
            onShareDiagnosticReport = { report ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                context.startActivity(Intent.createChooser(sendIntent, shareReportTitle))
            },
            onCopyDiagnosticReport = { report ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("FreePodcast Diagnostic Report", report))
                viewModel.notifyDiagnosticReportCopied()
            },
            onClearDiagnosticLog = viewModel::clearDiagnosticLog,
        )
    }
}

@Composable
private fun StudioBottomNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    isLandscape: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) StudioColors.Amber else StudioColors.TextSecondary

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxHeight()
                .clickable(role = Role.Tab, onClick = onClick)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxHeight()
                .clickable(role = Role.Tab, onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun openSystemClockWithAlarmTone(
    context: Context,
    episodeTitle: String,
    ringtoneUri: Uri?,
) {
    val setAlarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_MESSAGE, episodeTitle)
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        ringtoneUri?.let { putExtra(AlarmClock.EXTRA_RINGTONE, it.toString()) }
    }
    val started = runCatching { context.startActivity(setAlarmIntent) }.isSuccess
    if (!started) {
        runCatching {
            context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        }
    }
}
