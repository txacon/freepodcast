package com.freepodcast.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freepodcast.R
import com.freepodcast.core.settings.HomeLayoutMode
import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.core.system.BatteryRestrictionStatus
import com.freepodcast.core.util.LocalSearchQuerySanitizer
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.repository.ActiveDownloadProgress
import com.freepodcast.domain.model.DownloadedLibrary
import com.freepodcast.domain.model.SubscriptionCatalog
import com.freepodcast.domain.model.SubscriptionFilter
import com.freepodcast.playback.EpisodePlaybackBoundsPolicy
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioFeedbackBanner
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.StudioLiveBadge
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.studioHorizontalFadeEdge
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.components.batteryGuidanceRes
import com.freepodcast.ui.components.computeDownloadPercent
import com.freepodcast.ui.components.computeGridSwap
import com.freepodcast.ui.components.formatBytesMb
import com.freepodcast.ui.components.formatCompactEpisodeDate
import com.freepodcast.ui.components.formatSpeedBytesPerSec
import com.freepodcast.ui.components.moveListItem
import com.freepodcast.ui.theme.StudioColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

private enum class HomeQuickSheet {
    NONE,
    NEW_EPISODES,
    HISTORY,
    DOWNLOADS,
    LOCAL_SEARCH,
}

typealias HomeFilter = SubscriptionFilter

private val TileActionScrim = Color.Black.copy(alpha = 0.65f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    subscriptionCatalog: SubscriptionCatalog,
    filter: HomeFilter,
    onFilterChange: (HomeFilter) -> Unit,
    homeLayoutMode: HomeLayoutMode,
    homeSortMode: HomeSortMode,
    onSetHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSetHomeSortMode: (HomeSortMode) -> Unit,
    onCommitCustomOrder: (List<Long>) -> Unit,
    openRecentTrigger: Int,
    recentEpisodes: List<RecentEpisodeItem>,
    hasMoreRecentEpisodes: Boolean,
    historyItems: List<ListeningHistoryEntity>,
    downloadedLibrary: DownloadedLibrary,
    activeDownloadEpisodeIds: Set<Long>,
    activeDownloadsFlow: StateFlow<Map<Long, ActiveDownloadProgress>>,
    selectedSubscription: SubscriptionEntity?,
    selectedEpisodes: List<EpisodeSummary>,
    episodeSortOrder: EpisodeSortOrder,
    hasMoreSelectedEpisodes: Boolean,
    isRefreshingFeed: Boolean,
    oemBatteryStatus: BatteryRestrictionStatus?,
    showOemBatteryBanner: Boolean,
    onOpenBatterySettings: () -> Unit,
    onDismissOemBatteryBanner: () -> Unit,
    onSubscriptionClick: (SubscriptionEntity) -> Unit,
    onToggleFavorite: (SubscriptionEntity) -> Unit,
    onToggleAutoCleanup: () -> Unit,
    onToggleAutoDownload: () -> Unit,
    onRefreshSelectedFeed: () -> Unit,
    onSelectSortOrder: (EpisodeSortOrder) -> Unit,
    onLoadMoreSelectedEpisodes: () -> Unit,
    onOpenRecentEpisodes: () -> Unit,
    onLoadMoreRecentEpisodes: () -> Unit,
    onPlayHistoryItem: (ListeningHistoryEntity) -> Unit,
    onClearHistory: () -> Unit,
    onDismissSubscription: () -> Unit,
    onUnsubscribe: (Long) -> Unit,
    onPlayEpisode: (EpisodeSummary, String?) -> Unit,
    onPlayNextEpisode: (EpisodeSummary) -> Unit,
    onAddToQueue: (EpisodeSummary) -> Unit,
    onDownloadEpisode: (EpisodeSummary) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onDeletePlayedDownloads: () -> Unit,
    onDeleteAllDownloads: () -> Unit,
    onExportDownloadAsAlarm: (DownloadedEpisodeItem, openClock: Boolean) -> Unit,
    downloadsFeedbackMessage: String?,
    onDismissDownloadsFeedback: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    continueListeningEpisodes: List<RecentEpisodeItem> = emptyList(),
    localSearchQuery: String = "",
    localSearchEpisodes: List<RecentEpisodeItem> = emptyList(),
    isSearchingLocal: Boolean = false,
    onLocalSearchQueryChange: (String) -> Unit = {},
    onClearLocalSearch: () -> Unit = {},
    onSetSkipIntroOutro: (skipIntroSec: Int, skipOutroSec: Int) -> Unit = { _, _ -> },
    onDeleteHistoryItem: (Long) -> Unit = {},
    onToggleEpisodePlayed: (EpisodeSummary) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var quickSheet by remember { mutableStateOf(HomeQuickSheet.NONE) }
    var pendingUnsubscribe by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var pendingAlarmExport by remember { mutableStateOf<DownloadedEpisodeItem?>(null) }
    var pendingDownloadForAlarm by remember { mutableStateOf<EpisodeSummary?>(null) }
    var showConfirmClearDownloads by remember { mutableStateOf(false) }
    var showSkipIntroOutroDialog by remember(selectedSubscription?.id) { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    var reorderList by remember { mutableStateOf<List<SubscriptionEntity>>(emptyList()) }
    var draggedId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val density = LocalDensity.current

    LaunchedEffect(openRecentTrigger) {
        if (openRecentTrigger > 0) {
            onOpenRecentEpisodes()
            quickSheet = HomeQuickSheet.NEW_EPISODES
        }
    }

    LaunchedEffect(isReorderMode) {
        if (isReorderMode) {
            reorderList = subscriptionCatalog.all
        } else {
            draggedId = null
            dragOffsetX = 0f
            dragOffsetY = 0f
        }
    }

    LaunchedEffect(subscriptionCatalog) {
        if (isReorderMode) {
            if (subscriptionCatalog.isEmpty) {
                isReorderMode = false
                reorderList = emptyList()
            } else {
                reorderList = subscriptionCatalog.reorderSnapshot(reorderList.map { it.id })
            }
        }
    }

    val commitReorderOrder: () -> Unit = {
        if (reorderList.isNotEmpty()) {
            onCommitCustomOrder(reorderList.map { it.id })
            if (homeSortMode != HomeSortMode.CUSTOM) {
                onSetHomeSortMode(HomeSortMode.CUSTOM)
            }
        }
    }
    val currentCommitOrder by rememberUpdatedState(commitReorderOrder)
    val currentReorderList by rememberUpdatedState(reorderList)
    val toggleReorderMode: () -> Unit = {
        if (isReorderMode) {
            currentCommitOrder()
            isReorderMode = false
        } else if (!subscriptionCatalog.isEmpty) {
            isReorderMode = true
        }
    }

    val filteredSubscriptions = remember(subscriptionCatalog, filter, homeSortMode) {
        subscriptionCatalog.view(filter, homeSortMode)
    }

    val displayedSubscriptions = if (isReorderMode) reorderList else filteredSubscriptions
    val showContinueListening = !isReorderMode && filter != HomeFilter.RADIOS && continueListeningEpisodes.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp),
    ) {
        if (isLandscape) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = StudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HomeFilterChipsRow(
                    filter = filter,
                    showAudiobooks = subscriptionCatalog.hasAudiobooks || filter == HomeFilter.AUDIOBOOKS,
                    onFilterChange = onFilterChange,
                    modifier = Modifier.weight(1f),
                )
                val nextLayout = when (homeLayoutMode) {
                    HomeLayoutMode.GRID -> HomeLayoutMode.COMPACT_GRID
                    HomeLayoutMode.COMPACT_GRID -> HomeLayoutMode.LIST
                    HomeLayoutMode.LIST -> HomeLayoutMode.GRID
                }
                StudioCircularIconButton(
                    icon = if (homeLayoutMode == HomeLayoutMode.LIST) {
                        StudioIcons.ViewList
                    } else {
                        StudioIcons.GridView
                    },
                    contentDescription = stringResource(R.string.home_layout_title),
                    onClick = { onSetHomeLayoutMode(nextLayout) },
                    active = homeLayoutMode != HomeLayoutMode.GRID,
                    size = 34.dp,
                    iconSize = 17.dp,
                )
                StudioCircularIconButton(
                    icon = StudioIcons.DragHandle,
                    contentDescription = stringResource(R.string.action_reorder_mode),
                    onClick = toggleReorderMode,
                    active = isReorderMode,
                    enabled = !subscriptionCatalog.isEmpty || isReorderMode,
                    size = 34.dp,
                    iconSize = 17.dp,
                )
                HomeUtilityPillsRow(
                    downloadedCount = downloadedLibrary.size,
                    quickSheet = quickSheet,
                    onOpenNewEpisodes = {
                        onOpenRecentEpisodes()
                        quickSheet = HomeQuickSheet.NEW_EPISODES
                    },
                    onOpenHistory = { quickSheet = HomeQuickSheet.HISTORY },
                    onOpenDownloads = {
                        onOpenDownloads()
                        quickSheet = HomeQuickSheet.DOWNLOADS
                    },
                    onOpenLocalSearch = { quickSheet = HomeQuickSheet.LOCAL_SEARCH },
                    onOpenSettings = onOpenSettings,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        } else {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = StudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HomeUtilityPillsRow(
                    downloadedCount = downloadedLibrary.size,
                    quickSheet = quickSheet,
                    onOpenNewEpisodes = {
                        onOpenRecentEpisodes()
                        quickSheet = HomeQuickSheet.NEW_EPISODES
                    },
                    onOpenHistory = { quickSheet = HomeQuickSheet.HISTORY },
                    onOpenDownloads = {
                        onOpenDownloads()
                        quickSheet = HomeQuickSheet.DOWNLOADS
                    },
                    onOpenLocalSearch = { quickSheet = HomeQuickSheet.LOCAL_SEARCH },
                    onOpenSettings = onOpenSettings,
                    trailingOverflow = {
                        HomeViewOptionsButton(
                            homeLayoutMode = homeLayoutMode,
                            homeSortMode = homeSortMode,
                            isReorderMode = isReorderMode,
                            canReorder = !subscriptionCatalog.isEmpty,
                            onSetHomeLayoutMode = onSetHomeLayoutMode,
                            onSetHomeSortMode = onSetHomeSortMode,
                            onToggleReorderMode = toggleReorderMode,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            HomeFilterChipsRow(
                filter = filter,
                showAudiobooks = subscriptionCatalog.hasAudiobooks || filter == HomeFilter.AUDIOBOOKS,
                onFilterChange = onFilterChange,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(14.dp))
        }

        if (isReorderMode) {
            HomeReorderBanner(
                onDone = {
                    currentCommitOrder()
                    isReorderMode = false
                },
                modifier = Modifier.padding(bottom = 10.dp),
            )
        } else if (showOemBatteryBanner && oemBatteryStatus != null) {
            OemBatteryBannerCard(
                status = oemBatteryStatus,
                onOpenBatterySettings = onOpenBatterySettings,
                onDismiss = onDismissOemBatteryBanner,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        if (displayedSubscriptions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (filter == HomeFilter.FAVORITES) {
                        stringResource(R.string.empty_favorites)
                    } else {
                        stringResource(R.string.empty_subscriptions)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (homeLayoutMode == HomeLayoutMode.LIST) {
            val listSpacing = if (isLandscape) 8.dp else 10.dp
            val listSpacingPx = with(density) { listSpacing.toPx() }
            LazyColumn(
                contentPadding = PaddingValues(bottom = if (isLandscape) 8.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(listSpacing),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (showContinueListening) {
                    item(
                        key = "continue_listening_strip",
                        contentType = "continue_listening",
                    ) {
                        ContinueListeningSection(
                            episodes = continueListeningEpisodes,
                            onPlayEpisode = onPlayEpisode,
                        )
                    }
                }
                items(
                    items = displayedSubscriptions,
                    key = { it.id },
                    contentType = { "subscription_row" },
                ) { sub ->
                    val isDragged = isReorderMode && draggedId == sub.id
                    var rowHeightPx by remember(sub.id) { mutableFloatStateOf(0f) }
                    val dragHandleModifier = if (isReorderMode) {
                        Modifier.pointerInput(isReorderMode, sub.id) {
                            var orderChanged = false
                            detectDragGestures(
                                onDragStart = {
                                    draggedId = sub.id
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                    orderChanged = false
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                    val strideY = rowHeightPx + listSpacingPx
                                    if (strideY <= 1f) return@detectDragGestures
                                    val list = currentReorderList
                                    val currentIndex = list.indexOfFirst { it.id == sub.id }
                                    if (currentIndex >= 0) {
                                        val rowShift = (dragOffsetY / strideY).roundToInt()
                                        if (rowShift != 0) {
                                            val targetIndex = (currentIndex + rowShift).coerceIn(0, list.lastIndex)
                                            if (targetIndex != currentIndex) {
                                                reorderList = moveListItem(list, currentIndex, targetIndex)
                                                dragOffsetY -= (targetIndex - currentIndex) * strideY
                                                orderChanged = true
                                            }
                                        }
                                    }
                                },
                                onDragEnd = {
                                    draggedId = null
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                    currentCommitOrder()
                                },
                                onDragCancel = {
                                    if (orderChanged) {
                                        currentCommitOrder()
                                    }
                                    draggedId = null
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                },
                            )
                        }
                    } else {
                        Modifier
                    }

                    SubscriptionListRow(
                        subscription = sub,
                        isReorderMode = isReorderMode,
                        isDragged = isDragged,
                        dragHandleModifier = dragHandleModifier,
                        onClick = { if (!isReorderMode) onSubscriptionClick(sub) },
                        onLongClick = { if (!isReorderMode) isReorderMode = true },
                        onToggleFavorite = { onToggleFavorite(sub) },
                        onRequestUnsubscribe = { pendingUnsubscribe = sub },
                        modifier = (if (!isDragged) Modifier.animateItem() else Modifier)
                            .zIndex(if (isDragged) 1f else 0f)
                            .onSizeChanged { size ->
                                if (isReorderMode) {
                                    rowHeightPx = size.height.toFloat()
                                }
                            }
                            .graphicsLayer {
                                translationY = if (isDragged) dragOffsetY else 0f
                                scaleX = if (isDragged) 1.02f else 1f
                                scaleY = if (isDragged) 1.02f else 1f
                                alpha = if (isDragged) 0.92f else 1f
                            },
                    )
                }
            }
        } else {
            val isCompact = homeLayoutMode == HomeLayoutMode.COMPACT_GRID
            val columns = if (isCompact) {
                if (isLandscape) 6 else 3
            } else {
                if (isLandscape) 4 else 2
            }
            val hSpacing = if (isCompact) 10.dp else if (isLandscape) 12.dp else 14.dp
            val vSpacing = if (isCompact) 10.dp else if (isLandscape) 12.dp else 18.dp
            val hSpacingPx = with(density) { hSpacing.toPx() }
            val vSpacingPx = with(density) { vSpacing.toPx() }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(bottom = if (isLandscape) 8.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(hSpacing),
                verticalArrangement = Arrangement.spacedBy(vSpacing),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (showContinueListening) {
                    item(
                        key = "continue_listening_strip",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "continue_listening",
                    ) {
                        ContinueListeningSection(
                            episodes = continueListeningEpisodes,
                            onPlayEpisode = onPlayEpisode,
                        )
                    }
                }
                items(
                    items = displayedSubscriptions,
                    key = { it.id },
                    contentType = { "subscription_tile" },
                ) { sub ->
                    val isDragged = isReorderMode && draggedId == sub.id
                    var cellWidthPx by remember(sub.id) { mutableFloatStateOf(0f) }
                    var cellHeightPx by remember(sub.id) { mutableFloatStateOf(0f) }
                    val dragHandleModifier = if (isReorderMode) {
                        Modifier.pointerInput(isReorderMode, sub.id, columns) {
                            var orderChanged = false
                            detectDragGestures(
                                onDragStart = {
                                    draggedId = sub.id
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                    orderChanged = false
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetX += dragAmount.x
                                    dragOffsetY += dragAmount.y
                                    val strideX = cellWidthPx + hSpacingPx
                                    val strideY = cellHeightPx + vSpacingPx
                                    if (strideX <= 1f || strideY <= 1f) return@detectDragGestures
                                    val list = currentReorderList
                                    val currentIndex = list.indexOfFirst { it.id == sub.id }
                                    if (currentIndex >= 0) {
                                        val colDelta = (dragOffsetX / strideX).roundToInt()
                                        val rowDelta = (dragOffsetY / strideY).roundToInt()
                                        val swap = computeGridSwap(
                                            currentIndex = currentIndex,
                                            itemCount = list.size,
                                            columns = columns,
                                            colDelta = colDelta,
                                            rowDelta = rowDelta,
                                        )
                                        if (swap != null) {
                                            reorderList = moveListItem(list, currentIndex, swap.targetIndex)
                                            dragOffsetX -= swap.colStep * strideX
                                            dragOffsetY -= swap.rowStep * strideY
                                            orderChanged = true
                                        }
                                    }
                                },
                                onDragEnd = {
                                    draggedId = null
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                    currentCommitOrder()
                                },
                                onDragCancel = {
                                    if (orderChanged) {
                                        currentCommitOrder()
                                    }
                                    draggedId = null
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                },
                            )
                        }
                    } else {
                        Modifier
                    }

                    SubscriptionTile(
                        subscription = sub,
                        isLandscape = isLandscape,
                        isCompact = isCompact,
                        isReorderMode = isReorderMode,
                        isDragged = isDragged,
                        dragHandleModifier = dragHandleModifier,
                        onClick = { if (!isReorderMode) onSubscriptionClick(sub) },
                        onLongClick = { if (!isReorderMode) isReorderMode = true },
                        onToggleFavorite = { onToggleFavorite(sub) },
                        onRequestUnsubscribe = { pendingUnsubscribe = sub },
                        modifier = (if (!isDragged) Modifier.animateItem() else Modifier)
                            .zIndex(if (isDragged) 1f else 0f)
                            .onSizeChanged { size ->
                                if (isReorderMode) {
                                    cellWidthPx = size.width.toFloat()
                                    cellHeightPx = size.height.toFloat()
                                }
                            }
                            .graphicsLayer {
                                translationX = if (isDragged) dragOffsetX else 0f
                                translationY = if (isDragged) dragOffsetY else 0f
                                scaleX = if (isDragged) 1.04f else 1f
                                scaleY = if (isDragged) 1.04f else 1f
                                alpha = if (isDragged) 0.92f else 1f
                            },
                    )
                }
            }
        }
    }

    if (selectedSubscription != null) {
        ModalBottomSheet(
            onDismissRequest = {
                onDismissDownloadsFeedback()
                onDismissSubscription()
            },
            containerColor = StudioColors.Surface,
        ) {
            val activeDownloads by activeDownloadsFlow.collectAsStateWithLifecycle()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                StudioFeedbackBanner(
                    message = downloadsFeedbackMessage,
                    onDismiss = onDismissDownloadsFeedback,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = selectedSubscription.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StudioCircularIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.action_refresh_feed),
                        onClick = onRefreshSelectedFeed,
                    )
                    StudioCircularIconButton(
                        icon = StudioIcons.DeleteOutline,
                        contentDescription = stringResource(R.string.action_unsubscribe),
                        onClick = { pendingUnsubscribe = selectedSubscription },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioPillChip(
                        label = stringResource(R.string.label_auto_cleanup),
                        selected = selectedSubscription.autoCleanupPlayed,
                        onClick = onToggleAutoCleanup,
                    )
                    StudioPillChip(
                        label = stringResource(R.string.label_auto_download),
                        selected = selectedSubscription.autoDownloadNew,
                        onClick = onToggleAutoDownload,
                    )
                    if (selectedSubscription.sourceType != SourceType.RADIO) {
                        val hasSkip = selectedSubscription.skipIntroSec > 0 || selectedSubscription.skipOutroSec > 0
                        StudioPillChip(
                            label = if (hasSkip) {
                                stringResource(
                                    R.string.label_skip_intro_outro_active,
                                    selectedSubscription.skipIntroSec,
                                    selectedSubscription.skipOutroSec,
                                )
                            } else {
                                stringResource(R.string.label_skip_intro_outro)
                            },
                            selected = hasSkip,
                            onClick = { showSkipIntroOutroDialog = true },
                        )
                    }
                }
                if (isRefreshingFeed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = StudioColors.Amber,
                        trackColor = StudioColors.Divider,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EpisodeSortOrder.entries.forEach { order ->
                        StudioPillChip(
                            label = order.displayLabel(),
                            selected = episodeSortOrder == order,
                            onClick = { onSelectSortOrder(order) },
                        )
                    }
                }
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(
                        items = selectedEpisodes,
                        key = { _, ep -> ep.id },
                        contentType = { _, _ -> "episode_row" },
                    ) { index, episode ->
                        if (index > 0) {
                            StudioHairlineDivider()
                        }
                        EpisodeRow(
                            episode = episode,
                            isDownloaded = episode.id in downloadedLibrary,
                            isDownloading = episode.id in activeDownloadEpisodeIds || episode.id in activeDownloads,
                            downloadProgress = activeDownloads[episode.id],
                            onPlay = {
                                onPlayEpisode(episode, selectedSubscription.title)
                                onDismissSubscription()
                            },
                            onPlayNext = { onPlayNextEpisode(episode) },
                            onAddToQueue = { onAddToQueue(episode) },
                            onTogglePlayed = { onToggleEpisodePlayed(episode) },
                            onUseAsAlarm = {
                                val downloaded = downloadedLibrary[episode.id]
                                if (downloaded != null) {
                                    pendingAlarmExport = downloaded
                                } else {
                                    pendingDownloadForAlarm = episode
                                }
                            },
                            onDownload = { onDownloadEpisode(episode) },
                            onCancelDownload = { onCancelDownload(episode.id) },
                            onDeleteDownload = { onDeleteDownload(episode.id) },
                        )
                    }
                    if (hasMoreSelectedEpisodes) {
                        loadMoreFooter(
                            key = "load_more_selected",
                            onLoadMore = onLoadMoreSelectedEpisodes,
                        )
                    }
                }
            }
        }
    }

    if (quickSheet == HomeQuickSheet.NEW_EPISODES) {
        ModalBottomSheet(
            onDismissRequest = {
                onDismissDownloadsFeedback()
                quickSheet = HomeQuickSheet.NONE
            },
            containerColor = StudioColors.Surface,
        ) {
            val activeDownloads by activeDownloadsFlow.collectAsStateWithLifecycle()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                StudioFeedbackBanner(
                    message = downloadsFeedbackMessage,
                    onDismiss = onDismissDownloadsFeedback,
                )
                Text(
                    text = stringResource(R.string.library_recent_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                if (recentEpisodes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_recent_episodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(
                            items = recentEpisodes,
                            key = { _, item -> item.episode.id },
                            contentType = { _, _ -> "episode_row" },
                        ) { index, item ->
                            if (index > 0) {
                                StudioHairlineDivider()
                            }
                            EpisodeRow(
                                episode = item.episode,
                                showTitle = item.showTitle,
                                isDownloaded = item.episode.id in downloadedLibrary,
                                isDownloading = item.episode.id in activeDownloadEpisodeIds || item.episode.id in activeDownloads,
                                downloadProgress = activeDownloads[item.episode.id],
                                onPlay = {
                                    onPlayEpisode(item.episode, item.showTitle)
                                    quickSheet = HomeQuickSheet.NONE
                                },
                                onPlayNext = { onPlayNextEpisode(item.episode) },
                                onAddToQueue = { onAddToQueue(item.episode) },
                                onTogglePlayed = { onToggleEpisodePlayed(item.episode) },
                                onUseAsAlarm = {
                                    val downloaded = downloadedLibrary[item.episode.id]
                                    if (downloaded != null) {
                                        pendingAlarmExport = downloaded
                                    } else {
                                        pendingDownloadForAlarm = item.episode
                                    }
                                },
                                onDownload = { onDownloadEpisode(item.episode) },
                                onCancelDownload = { onCancelDownload(item.episode.id) },
                                onDeleteDownload = { onDeleteDownload(item.episode.id) },
                            )
                        }
                        if (hasMoreRecentEpisodes) {
                            loadMoreFooter(
                                key = "load_more_recent",
                                onLoadMore = onLoadMoreRecentEpisodes,
                            )
                        }
                    }
                }
            }
        }
    }

    if (quickSheet == HomeQuickSheet.HISTORY) {
        ModalBottomSheet(
            onDismissRequest = { quickSheet = HomeQuickSheet.NONE },
            containerColor = StudioColors.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.home_history),
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                    if (historyItems.isNotEmpty()) {
                        TextButton(onClick = onClearHistory) {
                            Text(
                                text = stringResource(R.string.label_clear),
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioColors.Amber,
                            )
                        }
                    }
                }
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                if (historyItems.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_history),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(historyItems, key = { _, item -> item.id }) { index, item ->
                            if (index > 0) {
                                StudioHairlineDivider()
                            }
                            HistoryItemRow(
                                item = item,
                                onPlay = {
                                    onPlayHistoryItem(item)
                                    quickSheet = HomeQuickSheet.NONE
                                },
                                onDelete = { onDeleteHistoryItem(item.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (quickSheet == HomeQuickSheet.DOWNLOADS) {
        ModalBottomSheet(
            onDismissRequest = {
                onDismissDownloadsFeedback()
                quickSheet = HomeQuickSheet.NONE
            },
            containerColor = StudioColors.Surface,
        ) {
            val activeDownloads by activeDownloadsFlow.collectAsStateWithLifecycle()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                StudioFeedbackBanner(
                    message = downloadsFeedbackMessage,
                    onDismiss = onDismissDownloadsFeedback,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.home_downloads_count, downloadedLibrary.size),
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                        Text(
                            text = stringResource(
                                R.string.meta_downloads_summary,
                                downloadedLibrary.size,
                                formatBytesMb(downloadedLibrary.totalBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!downloadedLibrary.isEmpty) {
                        Row {
                            TextButton(onClick = onDeletePlayedDownloads) {
                                Text(
                                    stringResource(R.string.label_clean_played),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            TextButton(onClick = { showConfirmClearDownloads = true }) {
                                Text(
                                    stringResource(R.string.label_clear),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                DownloadsAlarmTipCard()
                if (activeDownloads.isNotEmpty()) {
                    val activeTitles = remember(activeDownloads.keys, selectedEpisodes, recentEpisodes, downloadedLibrary) {
                        buildMap {
                            selectedEpisodes.forEach { put(it.id, it.title) }
                            recentEpisodes.forEach { put(it.episode.id, it.episode.title) }
                            downloadedLibrary.items.forEach { put(it.episode.id, it.episode.title) }
                        }
                    }
                    ActiveDownloadsSection(
                        activeDownloads = activeDownloads,
                        episodeTitles = activeTitles,
                        onCancelDownload = onCancelDownload,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
                if (downloadedLibrary.isEmpty && activeDownloads.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_downloads),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(downloadedLibrary.items, key = { _, item -> item.episode.id }) { index, item ->
                            if (index > 0) {
                                StudioHairlineDivider()
                            }
                            DownloadedEpisodeRow(
                                item = item,
                                onPlay = {
                                    onPlayEpisode(item.episode, item.showTitle)
                                    quickSheet = HomeQuickSheet.NONE
                                },
                                onExportAsAlarm = { pendingAlarmExport = item },
                                onDelete = { onDeleteDownload(item.episode.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (quickSheet == HomeQuickSheet.LOCAL_SEARCH) {
        ModalBottomSheet(
            onDismissRequest = {
                onDismissDownloadsFeedback()
                onClearLocalSearch()
                quickSheet = HomeQuickSheet.NONE
            },
            containerColor = StudioColors.Surface,
        ) {
            val activeDownloads by activeDownloadsFlow.collectAsStateWithLifecycle()
            val normalizedQuery = remember(localSearchQuery) {
                LocalSearchQuerySanitizer.normalizeQuery(localSearchQuery)
            }
            val matchingSubs = remember(normalizedQuery, subscriptionCatalog) {
                if (normalizedQuery.length < LocalSearchQuerySanitizer.MIN_QUERY_LENGTH) {
                    emptyList()
                } else {
                    subscriptionCatalog.all.filter { sub ->
                        LocalSearchQuerySanitizer.matchesFields(normalizedQuery, sub.title, sub.author)
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                StudioFeedbackBanner(
                    message = downloadsFeedbackMessage,
                    onDismiss = onDismissDownloadsFeedback,
                )
                OutlinedTextField(
                    value = localSearchQuery,
                    onValueChange = onLocalSearchQueryChange,
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = StudioColors.TextSecondary,
                        )
                    },
                    trailingIcon = if (localSearchQuery.isNotBlank()) {
                        {
                            IconButton(onClick = onClearLocalSearch) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.label_clear),
                                    tint = StudioColors.TextSecondary,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.local_search_hint),
                            color = StudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = StudioColors.SurfaceElevated,
                        unfocusedContainerColor = StudioColors.SurfaceElevated,
                        focusedBorderColor = StudioColors.Amber,
                        unfocusedBorderColor = StudioColors.Border,
                        cursorColor = StudioColors.Amber,
                        focusedTextColor = StudioColors.TextPrimary,
                        unfocusedTextColor = StudioColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                when {
                    normalizedQuery.length < LocalSearchQuerySanitizer.MIN_QUERY_LENGTH -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.local_search_empty_prompt),
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    isSearchingLocal && matchingSubs.isEmpty() && localSearchEpisodes.isEmpty() -> {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp)
                                .height(2.dp),
                            color = StudioColors.Amber,
                            trackColor = StudioColors.Divider,
                        )
                    }
                    matchingSubs.isEmpty() && localSearchEpisodes.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.local_search_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    else -> {
                        if (isSearchingLocal) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .height(2.dp),
                                color = StudioColors.Amber,
                                trackColor = StudioColors.Divider,
                            )
                        }
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            if (matchingSubs.isNotEmpty()) {
                                item(
                                    key = "local_search_subs_header",
                                    contentType = "section_header",
                                ) {
                                    StudioSectionLabel(
                                        text = stringResource(R.string.local_search_section_subscriptions),
                                    )
                                }
                                itemsIndexed(
                                    items = matchingSubs,
                                    key = { _, sub -> "sub_${sub.id}" },
                                    contentType = { _, _ -> "local_sub_row" },
                                ) { index, sub ->
                                    if (index > 0) {
                                        StudioHairlineDivider()
                                    }
                                    LocalSearchSubscriptionRow(
                                        subscription = sub,
                                        onClick = {
                                            onClearLocalSearch()
                                            quickSheet = HomeQuickSheet.NONE
                                            onSubscriptionClick(sub)
                                        },
                                    )
                                }
                            }
                            if (localSearchEpisodes.isNotEmpty()) {
                                item(
                                    key = "local_search_eps_header",
                                    contentType = "section_header",
                                ) {
                                    StudioSectionLabel(
                                        text = stringResource(R.string.local_search_section_episodes),
                                        modifier = Modifier.padding(top = if (matchingSubs.isNotEmpty()) 12.dp else 0.dp),
                                    )
                                }
                                itemsIndexed(
                                    items = localSearchEpisodes,
                                    key = { _, item -> "ep_${item.episode.id}" },
                                    contentType = { _, _ -> "episode_row" },
                                ) { index, item ->
                                    if (index > 0) {
                                        StudioHairlineDivider()
                                    }
                                    EpisodeRow(
                                        episode = item.episode,
                                        showTitle = item.showTitle,
                                        isDownloaded = item.episode.id in downloadedLibrary,
                                        isDownloading = item.episode.id in activeDownloadEpisodeIds || item.episode.id in activeDownloads,
                                        downloadProgress = activeDownloads[item.episode.id],
                                        onPlay = {
                                            onPlayEpisode(item.episode, item.showTitle)
                                            onClearLocalSearch()
                                            quickSheet = HomeQuickSheet.NONE
                                        },
                                        onPlayNext = { onPlayNextEpisode(item.episode) },
                                        onAddToQueue = { onAddToQueue(item.episode) },
                                        onTogglePlayed = { onToggleEpisodePlayed(item.episode) },
                                        onUseAsAlarm = {
                                            val downloaded = downloadedLibrary[item.episode.id]
                                            if (downloaded != null) {
                                                pendingAlarmExport = downloaded
                                            } else {
                                                pendingDownloadForAlarm = item.episode
                                            }
                                        },
                                        onDownload = { onDownloadEpisode(item.episode) },
                                        onCancelDownload = { onCancelDownload(item.episode.id) },
                                        onDeleteDownload = { onDeleteDownload(item.episode.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSkipIntroOutroDialog && selectedSubscription != null) {
        SkipBoundsDialog(
            initialIntroSec = selectedSubscription.skipIntroSec,
            initialOutroSec = selectedSubscription.skipOutroSec,
            subscriptionId = selectedSubscription.id,
            onConfirm = { introSec, outroSec ->
                onSetSkipIntroOutro(introSec, outroSec)
                showSkipIntroOutroDialog = false
            },
            onDismiss = { showSkipIntroOutroDialog = false },
        )
    }

    pendingAlarmExport?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingAlarmExport = null },
            containerColor = StudioColors.Surface,
            titleContentColor = StudioColors.TextPrimary,
            textContentColor = StudioColors.TextPrimary,
            title = {
                Text(
                    text = stringResource(R.string.dialog_alarm_export_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.dialog_alarm_export_message, item.episode.title),
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextSecondary,
                    )
                    Button(
                        onClick = {
                            onExportDownloadAsAlarm(item, true)
                            pendingAlarmExport = null
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioColors.Amber,
                            contentColor = StudioColors.OnAmber,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.action_save_and_open_clock),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onExportDownloadAsAlarm(item, false)
                            pendingAlarmExport = null
                        },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, StudioColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StudioColors.SurfaceElevated,
                            contentColor = StudioColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.action_save_alarm_only),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { pendingAlarmExport = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
                    Text(stringResource(R.string.label_cancel))
                }
            },
        )
    }

    pendingDownloadForAlarm?.let { episode ->
        AlertDialog(
            onDismissRequest = { pendingDownloadForAlarm = null },
            containerColor = StudioColors.Surface,
            titleContentColor = StudioColors.TextPrimary,
            textContentColor = StudioColors.TextPrimary,
            title = {
                Text(
                    text = stringResource(R.string.dialog_alarm_download_first_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dialog_alarm_download_first_message, episode.title),
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDownloadEpisode(episode)
                        pendingDownloadForAlarm = null
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Amber,
                        contentColor = StudioColors.OnAmber,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.action_download_now),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDownloadForAlarm = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
                    Text(stringResource(R.string.label_cancel))
                }
            },
        )
    }

    pendingUnsubscribe?.let { sub ->
        AlertDialog(
            onDismissRequest = { pendingUnsubscribe = null },
            containerColor = StudioColors.Surface,
            title = { Text(stringResource(R.string.dialog_unsubscribe_title)) },
            text = { Text(stringResource(R.string.dialog_unsubscribe_message, sub.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUnsubscribe(sub.id)
                        pendingUnsubscribe = null
                    },
                ) {
                    Text(stringResource(R.string.label_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnsubscribe = null }) {
                    Text(stringResource(R.string.label_cancel))
                }
            },
        )
    }

    if (showConfirmClearDownloads) {
        AlertDialog(
            onDismissRequest = { showConfirmClearDownloads = false },
            containerColor = StudioColors.Surface,
            title = { Text(stringResource(R.string.dialog_clear_downloads_title)) },
            text = { Text(stringResource(R.string.dialog_clear_downloads_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAllDownloads()
                        showConfirmClearDownloads = false
                    },
                ) {
                    Text(stringResource(R.string.label_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmClearDownloads = false }) {
                    Text(stringResource(R.string.label_cancel))
                }
            },
        )
    }
}

@Composable
private fun HomeUtilityPillsRow(
    downloadedCount: Int,
    quickSheet: HomeQuickSheet,
    onOpenNewEpisodes: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    trailingOverflow: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val pillsScrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .studioHorizontalFadeEdge(pillsScrollState, backgroundColor)
                .horizontalScroll(pillsScrollState),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioUtilityPill(
                label = stringResource(R.string.home_new_episodes),
                onClick = onOpenNewEpisodes,
                highlighted = quickSheet == HomeQuickSheet.NEW_EPISODES,
            )
            StudioUtilityPill(
                label = stringResource(R.string.home_history),
                onClick = onOpenHistory,
                highlighted = quickSheet == HomeQuickSheet.HISTORY,
            )
            StudioUtilityPill(
                label = stringResource(R.string.home_downloads_count, downloadedCount),
                onClick = onOpenDownloads,
                highlighted = quickSheet == HomeQuickSheet.DOWNLOADS,
            )
        }
        StudioCircularIconButton(
            icon = Icons.Outlined.Search,
            contentDescription = stringResource(R.string.action_search_library),
            onClick = onOpenLocalSearch,
            active = quickSheet == HomeQuickSheet.LOCAL_SEARCH,
            size = 34.dp,
            iconSize = 17.dp,
        )
        trailingOverflow?.invoke()
        StudioCircularIconButton(
            icon = Icons.Outlined.Settings,
            contentDescription = stringResource(R.string.action_settings),
            onClick = onOpenSettings,
            size = 34.dp,
            iconSize = 17.dp,
        )
    }
}

@Composable
private fun ContinueListeningSection(
    episodes: List<RecentEpisodeItem>,
    onPlayEpisode: (EpisodeSummary, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.home_continue_listening),
            style = MaterialTheme.typography.labelMedium,
            color = StudioColors.TextSecondary,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(episodes, key = { it.episode.id }) { item ->
                val ep = item.episode
                val shape = RoundedCornerShape(12.dp)
                Surface(
                    color = StudioColors.Surface,
                    shape = shape,
                    border = BorderStroke(1.dp, StudioColors.Border),
                    modifier = Modifier
                        .width(236.dp)
                        .clip(shape)
                        .clickable { onPlayEpisode(ep, item.showTitle) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioArtworkBox(
                            artworkUrl = ep.artworkUrl,
                            contentDescription = ep.title,
                            cornerRadius = 8.dp,
                            fallbackIconSize = 18.dp,
                            decodeSizePx = 140,
                            modifier = Modifier.size(44.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = ep.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = StudioColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val remainingLabel = if (ep.durationMs > ep.playbackPositionMs) {
                                val mins = ((ep.durationMs - ep.playbackPositionMs) / 60_000L).coerceAtLeast(1L)
                                stringResource(R.string.meta_minutes_left, mins)
                            } else {
                                null
                            }
                            Text(
                                text = if (remainingLabel != null) "${item.showTitle} · $remainingLabel" else item.showTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (ep.durationMs > 0L) {
                                val progress = (ep.playbackPositionMs.toFloat() / ep.durationMs.toFloat())
                                    .coerceIn(0f, 1f)
                                Spacer(modifier = Modifier.height(2.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.dp)
                                        .clip(RoundedCornerShape(1.dp)),
                                    color = StudioColors.Amber,
                                    trackColor = StudioColors.Divider,
                                )
                            }
                        }
                        StudioCircularIconButton(
                            icon = Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            onClick = { onPlayEpisode(ep, item.showTitle) },
                            active = true,
                            size = 32.dp,
                            iconSize = 16.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalSearchSubscriptionRow(
    subscription: SubscriptionEntity,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StudioArtworkBox(
            artworkUrl = subscription.artworkUrl,
            contentDescription = subscription.title,
            cornerRadius = 8.dp,
            fallbackIconSize = 18.dp,
            decodeSizePx = 140,
            modifier = Modifier.size(40.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = subscription.title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (subscription.sourceType == SourceType.RADIO) {
                    StudioLiveBadge(text = stringResource(R.string.badge_live))
                }
                Text(
                    text = subscriptionSubtitle(subscription),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SkipBoundsDialog(
    initialIntroSec: Int,
    initialOutroSec: Int,
    subscriptionId: Long,
    onConfirm: (introSec: Int, outroSec: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var introSec by remember(subscriptionId, initialIntroSec) {
        mutableIntStateOf(EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(initialIntroSec))
    }
    var outroSec by remember(subscriptionId, initialOutroSec) {
        mutableIntStateOf(EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(initialOutroSec))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        titleContentColor = StudioColors.TextPrimary,
        textContentColor = StudioColors.TextPrimary,
        title = {
            Text(
                text = stringResource(R.string.dialog_skip_intro_outro_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.dialog_skip_intro_outro_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
                SkipBoundsSection(
                    label = stringResource(R.string.label_skip_intro),
                    seconds = introSec,
                    onSecondsChange = { introSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(it) },
                )
                StudioHairlineDivider()
                SkipBoundsSection(
                    label = stringResource(R.string.label_skip_outro),
                    seconds = outroSec,
                    onSecondsChange = { outroSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(it) },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(introSec, outroSec) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioColors.Amber,
                    contentColor = StudioColors.OnAmber,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_done),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
            ) {
                Text(stringResource(R.string.label_cancel))
            }
        },
    )
}

@Composable
private fun SkipBoundsSection(
    label: String,
    seconds: Int,
    onSecondsChange: (Int) -> Unit,
) {
    val presets = remember { listOf(0, 15, 30, 45, 60, 90, 120) }
    val scrollState = rememberScrollState()
    val valueText = if (seconds == 0) {
        stringResource(R.string.label_skip_off)
    } else {
        stringResource(R.string.label_skip_seconds_short, seconds)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            StudioUtilityPill(
                label = "-5s",
                onClick = { onSecondsChange((seconds - 5).coerceAtLeast(0)) },
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = if (seconds > 0) StudioColors.Amber else StudioColors.TextSecondary,
            )
            StudioUtilityPill(
                label = "+5s",
                onClick = {
                    onSecondsChange((seconds + 5).coerceAtMost(EpisodePlaybackBoundsPolicy.MAX_SKIP_SECONDS))
                },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .studioHorizontalFadeEdge(scrollState, StudioColors.Surface)
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { preset ->
                val chipLabel = if (preset == 0) {
                    stringResource(R.string.label_skip_off)
                } else {
                    stringResource(R.string.label_skip_seconds_short, preset)
                }
                StudioPillChip(
                    label = chipLabel,
                    selected = seconds == preset,
                    onClick = { onSecondsChange(preset) },
                )
            }
        }
    }
}

@Composable
private fun HistoryItemRow(
    item: ListeningHistoryEntity,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioArtworkBox(
            artworkUrl = item.artworkUrl,
            contentDescription = item.title,
            cornerRadius = 10.dp,
            fallbackIconSize = 20.dp,
            decodeSizePx = 160,
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.isLiveRadio) {
                    StudioLiveBadge(text = stringResource(R.string.badge_live))
                }
                val baseMeta = item.subtitle.ifBlank {
                    stringResource(if (item.isLiveRadio) R.string.label_live_radio else R.string.label_podcast)
                }
                val dateLabel = formatCompactEpisodeDate(item.playedAt)
                val metaText = if (dateLabel.isNotBlank()) "$baseMeta · $dateLabel" else baseMeta
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioCircularIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_delete_history_item),
                onClick = onDelete,
                size = 30.dp,
                iconSize = 15.dp,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = stringResource(R.string.action_play),
                onClick = onPlay,
                active = true,
            )
        }
    }
}

@Composable
private fun HomeFilterChipsRow(
    filter: HomeFilter,
    showAudiobooks: Boolean,
    onFilterChange: (HomeFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background
    Row(
        modifier = modifier
            .studioHorizontalFadeEdge(scrollState, backgroundColor)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioPillChip(
            label = stringResource(R.string.filter_all),
            selected = filter == HomeFilter.ALL,
            onClick = { onFilterChange(HomeFilter.ALL) },
        )
        StudioPillChip(
            label = stringResource(R.string.filter_favorites),
            selected = filter == HomeFilter.FAVORITES,
            onClick = { onFilterChange(HomeFilter.FAVORITES) },
        )
        StudioPillChip(
            label = stringResource(R.string.filter_radios),
            selected = filter == HomeFilter.RADIOS,
            onClick = { onFilterChange(HomeFilter.RADIOS) },
        )
        StudioPillChip(
            label = stringResource(R.string.filter_podcasts),
            selected = filter == HomeFilter.PODCASTS,
            onClick = { onFilterChange(HomeFilter.PODCASTS) },
        )
        if (showAudiobooks) {
            StudioPillChip(
                label = stringResource(R.string.filter_audiobooks),
                selected = filter == HomeFilter.AUDIOBOOKS,
                onClick = { onFilterChange(HomeFilter.AUDIOBOOKS) },
            )
        }
    }
}

@Composable
private fun HomeViewOptionsButton(
    homeLayoutMode: HomeLayoutMode,
    homeSortMode: HomeSortMode,
    isReorderMode: Boolean,
    canReorder: Boolean,
    onSetHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSetHomeSortMode: (HomeSortMode) -> Unit,
    onToggleReorderMode: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        StudioCircularIconButton(
            icon = Icons.Outlined.MoreVert,
            contentDescription = stringResource(R.string.action_view_options),
            onClick = { expanded = true },
            active = isReorderMode,
            size = 34.dp,
            iconSize = 17.dp,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = StudioColors.SurfaceElevated,
        ) {
            Text(
                text = stringResource(R.string.home_layout_title),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            HomeLayoutMode.entries.forEach { mode ->
                val selected = homeLayoutMode == mode
                val labelRes = when (mode) {
                    HomeLayoutMode.GRID -> R.string.home_layout_grid
                    HomeLayoutMode.COMPACT_GRID -> R.string.home_layout_compact
                    HomeLayoutMode.LIST -> R.string.home_layout_list
                }
                val icon = when (mode) {
                    HomeLayoutMode.GRID, HomeLayoutMode.COMPACT_GRID -> StudioIcons.GridView
                    HomeLayoutMode.LIST -> StudioIcons.ViewList
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(labelRes),
                            color = if (selected) StudioColors.Amber else StudioColors.TextPrimary,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (selected) StudioColors.Amber else StudioColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = StudioColors.Amber,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSetHomeLayoutMode(mode)
                    },
                )
            }
            StudioHairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text(
                text = stringResource(R.string.home_sort_title),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            HomeSortMode.entries.forEach { sortMode ->
                val selected = homeSortMode == sortMode
                val labelRes = when (sortMode) {
                    HomeSortMode.CUSTOM -> R.string.home_sort_custom
                    HomeSortMode.ALPHABETICAL -> R.string.home_sort_alpha
                    HomeSortMode.FAVORITES_FIRST -> R.string.home_sort_favorites
                    HomeSortMode.RECENTLY_ADDED -> R.string.home_sort_recent
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(labelRes),
                            color = if (selected) StudioColors.Amber else StudioColors.TextPrimary,
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = StudioColors.Amber,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSetHomeSortMode(sortMode)
                    },
                )
            }
            StudioHairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(if (isReorderMode) R.string.action_done else R.string.action_reorder_mode),
                        color = if (isReorderMode) StudioColors.Amber else StudioColors.TextPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = StudioIcons.DragHandle,
                        contentDescription = null,
                        tint = if (isReorderMode) StudioColors.Amber else StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                enabled = canReorder || isReorderMode,
                onClick = {
                    expanded = false
                    onToggleReorderMode()
                },
            )
        }
    }
}

@Composable
private fun HomeReorderBanner(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = StudioColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.65f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = StudioIcons.DragHandle,
                contentDescription = null,
                tint = StudioColors.Amber,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.home_reorder_banner),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = onDone,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioColors.Amber,
                    contentColor = StudioColors.OnAmber,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_done),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun OemBatteryBannerCard(
    status: BatteryRestrictionStatus,
    onOpenBatterySettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bodyRes = status.vendor.batteryGuidanceRes()
    Surface(
        color = StudioColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    color = StudioColors.AmberTint,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.35f)),
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = StudioIcons.BatterySaver,
                            contentDescription = null,
                            tint = StudioColors.Amber,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.oem_battery_banner_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = StudioColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(bodyRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextSecondary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
                    Text(
                        text = stringResource(R.string.oem_battery_action_dismiss),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Button(
                    onClick = onOpenBatterySettings,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Amber,
                        contentColor = StudioColors.OnAmber,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.oem_battery_action_fix),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.loadMoreFooter(
    key: String,
    onLoadMore: () -> Unit,
) {
    item(key = key, contentType = "load_more_footer") {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            TextButton(onClick = onLoadMore) {
                Text(stringResource(R.string.label_load_more))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SubscriptionTile(
    subscription: SubscriptionEntity,
    isLandscape: Boolean,
    isCompact: Boolean,
    isReorderMode: Boolean,
    isDragged: Boolean,
    dragHandleModifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val overlayPad = if (isCompact) 5.dp else if (isLandscape) 6.dp else 8.dp
    val scrimSize = if (isCompact) 24.dp else if (isLandscape) 28.dp else 32.dp
    val iconSize = if (isCompact) 12.dp else if (isLandscape) 14.dp else 16.dp
    val corner = if (isCompact) 12.dp else if (isLandscape) 12.dp else 14.dp
    val borderModifier = if (isReorderMode) {
        Modifier
            .clip(RoundedCornerShape(corner + 2.dp))
            .border(
                width = if (isDragged) 2.dp else 1.dp,
                color = if (isDragged) StudioColors.Amber else StudioColors.Amber.copy(alpha = 0.55f),
                shape = RoundedCornerShape(corner + 2.dp),
            )
            .padding(if (isCompact) 4.dp else 6.dp)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(borderModifier)
            .combinedClickable(
                enabled = !isReorderMode,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            StudioArtworkBox(
                artworkUrl = subscription.artworkUrl,
                contentDescription = subscription.title,
                cornerRadius = corner,
                fallbackIconSize = if (isCompact) 24.dp else if (isLandscape) 28.dp else 36.dp,
                decodeSizePx = if (isCompact) 300 else 420,
                modifier = Modifier.fillMaxSize(),
            )
            if (isReorderMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(40.dp)
                        .then(dragHandleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(scrimSize)
                            .clip(CircleShape)
                            .background(TileActionScrim),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = StudioIcons.DragHandle,
                            contentDescription = stringResource(R.string.action_reorder_mode),
                            tint = StudioColors.Amber,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(overlayPad)
                        .size(scrimSize)
                        .clip(CircleShape)
                        .background(TileActionScrim)
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (subscription.isFavorite) Icons.Outlined.Star else StudioIcons.StarBorder,
                        contentDescription = stringResource(
                            if (subscription.isFavorite) R.string.action_favorite_remove else R.string.action_favorite_add,
                        ),
                        tint = if (subscription.isFavorite) {
                            StudioColors.Amber
                        } else {
                            Color.White
                        },
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
            if (subscription.sourceType == SourceType.RADIO && !isReorderMode) {
                StudioLiveBadge(
                    text = stringResource(R.string.badge_live),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(overlayPad),
                )
            }
            if (subscription.isPrivate) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(overlayPad)
                        .size(if (isCompact) 22.dp else 24.dp)
                        .clip(CircleShape)
                        .background(TileActionScrim),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = StudioIcons.Lock,
                        contentDescription = stringResource(R.string.label_private_feed),
                        tint = Color.White,
                        modifier = Modifier.size(if (isCompact) 11.dp else 13.dp),
                    )
                }
            }
            if (!isReorderMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(overlayPad),
                ) {
                    Box(
                        modifier = Modifier
                            .size(scrimSize)
                            .clip(CircleShape)
                            .background(TileActionScrim)
                            .clickable { menuExpanded = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.action_more_options),
                            tint = Color.White,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                    SubscriptionOptionsMenu(
                        expanded = menuExpanded,
                        isFavorite = subscription.isFavorite,
                        onDismissRequest = { menuExpanded = false },
                        onToggleFavorite = onToggleFavorite,
                        onRequestUnsubscribe = onRequestUnsubscribe,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(if (isCompact) 6.dp else 8.dp))
        Text(
            text = subscription.title,
            style = if (isCompact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subscriptionSubtitle(subscription),
            style = if (isCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SubscriptionListRow(
    subscription: SubscriptionEntity,
    isReorderMode: Boolean,
    isDragged: Boolean,
    dragHandleModifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val borderStroke = if (isReorderMode) {
        BorderStroke(
            width = if (isDragged) 1.5.dp else 1.dp,
            color = if (isDragged) StudioColors.Amber else StudioColors.Amber.copy(alpha = 0.55f),
        )
    } else {
        BorderStroke(1.dp, StudioColors.Border)
    }

    Surface(
        color = if (isDragged) StudioColors.SurfaceElevated else StudioColors.Surface,
        shape = shape,
        border = borderStroke,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                enabled = !isReorderMode,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StudioArtworkBox(
                artworkUrl = subscription.artworkUrl,
                contentDescription = subscription.title,
                cornerRadius = 10.dp,
                fallbackIconSize = 22.dp,
                decodeSizePx = 160,
                modifier = Modifier.size(48.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = subscription.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = StudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (subscription.isPrivate) {
                        Icon(
                            imageVector = StudioIcons.Lock,
                            contentDescription = stringResource(R.string.label_private_feed),
                            tint = StudioColors.Amber,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (subscription.sourceType == SourceType.RADIO) {
                        StudioLiveBadge(text = stringResource(R.string.badge_live))
                    }
                    Text(
                        text = subscriptionSubtitle(subscription),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isReorderMode) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .then(dragHandleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = StudioIcons.DragHandle,
                        contentDescription = stringResource(R.string.action_reorder_mode),
                        tint = StudioColors.Amber,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioCircularIconButton(
                        icon = if (subscription.isFavorite) Icons.Outlined.Star else StudioIcons.StarBorder,
                        contentDescription = stringResource(
                            if (subscription.isFavorite) R.string.action_favorite_remove else R.string.action_favorite_add,
                        ),
                        onClick = onToggleFavorite,
                        active = subscription.isFavorite,
                        size = 32.dp,
                        iconSize = 16.dp,
                    )
                    Box {
                        StudioCircularIconButton(
                            icon = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.action_more_options),
                            onClick = { menuExpanded = true },
                            size = 32.dp,
                            iconSize = 16.dp,
                        )
                        SubscriptionOptionsMenu(
                            expanded = menuExpanded,
                            isFavorite = subscription.isFavorite,
                            onDismissRequest = { menuExpanded = false },
                            onToggleFavorite = onToggleFavorite,
                            onRequestUnsubscribe = onRequestUnsubscribe,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionOptionsMenu(
    expanded: Boolean,
    isFavorite: Boolean,
    onDismissRequest: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        containerColor = StudioColors.SurfaceElevated,
    ) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isFavorite) {
                            R.string.action_favorite_remove
                        } else {
                            R.string.action_favorite_add
                        },
                    ),
                )
            },
            onClick = {
                onDismissRequest()
                onToggleFavorite()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_unsubscribe)) },
            onClick = {
                onDismissRequest()
                onRequestUnsubscribe()
            },
        )
    }
}

@Composable
private fun subscriptionSubtitle(subscription: SubscriptionEntity): String {
    val typeLabel = stringResource(
        when (subscription.sourceType) {
            SourceType.RADIO -> R.string.label_live_radio
            SourceType.AUDIOBOOK -> R.string.label_audiobook
            SourceType.PODCAST -> R.string.label_podcast
        },
    )
    return when {
        subscription.sourceType == SourceType.AUDIOBOOK && subscription.author.isNotBlank() ->
            "$typeLabel · ${subscription.author}"
        else -> subscription.author.ifBlank { typeLabel }
    }
}

@Composable
private fun EpisodeRow(
    episode: EpisodeSummary,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onUseAsAlarm: () -> Unit,
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    downloadProgress: ActiveDownloadProgress? = null,
    onCancelDownload: () -> Unit = {},
    onTogglePlayed: () -> Unit = {},
    showTitle: String? = null,
) {
    var queueMenuExpanded by remember { mutableStateOf(false) }
    val metadata = formatEpisodeMetadata(episode)
    val hasActiveProgress = episode.playbackPositionMs > 0L && episode.durationMs > 0L && !episode.isPlayed

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (episode.isPlayed) StudioColors.TextSecondary else StudioColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!showTitle.isNullOrBlank()) {
                Text(
                    text = showTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (metadata != null) {
                Text(
                    text = metadata,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasActiveProgress) {
                val progress = (episode.playbackPositionMs.toFloat() / episode.durationMs.toFloat())
                    .coerceIn(0f, 1f)
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp)),
                    color = StudioColors.Amber,
                    trackColor = StudioColors.Divider,
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isDownloading -> {
                    val cancelLabel = stringResource(R.string.action_cancel_download)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClickLabel = cancelLabel, onClick = onCancelDownload),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (downloadProgress != null && downloadProgress.bytesTotal > 0L) {
                            val progress = (downloadProgress.bytesDownloaded.toFloat() / downloadProgress.bytesTotal.toFloat())
                                .coerceIn(0f, 1f)
                            CircularProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = StudioColors.Amber,
                                trackColor = StudioColors.Border,
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = StudioColors.Amber,
                                trackColor = StudioColors.Border,
                            )
                        }
                    }
                }
                isDownloaded -> {
                    StudioCircularIconButton(
                        icon = StudioIcons.DownloadDone,
                        contentDescription = stringResource(R.string.action_delete_download),
                        onClick = onDeleteDownload,
                        active = true,
                    )
                }
                else -> {
                    StudioCircularIconButton(
                        icon = StudioIcons.Download,
                        contentDescription = stringResource(R.string.action_download),
                        onClick = onDownload,
                    )
                }
            }
            Box {
                StudioCircularIconButton(
                    icon = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.action_more_options),
                    onClick = { queueMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = queueMenuExpanded,
                    onDismissRequest = { queueMenuExpanded = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_play_next)) },
                        onClick = {
                            queueMenuExpanded = false
                            onPlayNext()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_add_to_queue)) },
                        onClick = {
                            queueMenuExpanded = false
                            onAddToQueue()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (episode.isPlayed) R.string.action_mark_unplayed else R.string.action_mark_played,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = if (episode.isPlayed) StudioColors.TextSecondary else StudioColors.Amber,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            queueMenuExpanded = false
                            onTogglePlayed()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_use_as_alarm)) },
                        leadingIcon = {
                            Icon(
                                imageVector = StudioIcons.AlarmAdd,
                                contentDescription = null,
                                tint = StudioColors.Amber,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            queueMenuExpanded = false
                            onUseAsAlarm()
                        },
                    )
                }
            }
            StudioCircularIconButton(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = stringResource(R.string.action_play),
                onClick = onPlay,
            )
        }
    }
}

@Composable
private fun ActiveDownloadsSection(
    activeDownloads: Map<Long, ActiveDownloadProgress>,
    episodeTitles: Map<Long, String>,
    onCancelDownload: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = StudioColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioColors.Border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.downloads_active_section),
                style = MaterialTheme.typography.labelLarge,
                color = StudioColors.Amber,
            )
            activeDownloads.values.forEach { progress ->
                val title = episodeTitles[progress.episodeId]
                val percent = computeDownloadPercent(progress.bytesDownloaded, progress.bytesTotal)
                val statusText = when {
                    percent != null -> {
                        if (progress.bytesPerSecond > 0L) {
                            stringResource(
                                R.string.downloads_progress_speed,
                                percent,
                                formatSpeedBytesPerSec(progress.bytesPerSecond),
                            )
                        } else {
                            stringResource(R.string.downloads_progress_only, percent)
                        }
                    }
                    else -> stringResource(R.string.downloads_starting)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!title.isNullOrBlank()) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (progress.bytesTotal > 0L) {
                            val fraction = (progress.bytesDownloaded.toFloat() / progress.bytesTotal.toFloat())
                                .coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = StudioColors.Amber,
                                trackColor = StudioColors.Divider,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = StudioColors.Amber,
                                trackColor = StudioColors.Divider,
                            )
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StudioCircularIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_cancel_download),
                        onClick = { onCancelDownload(progress.episodeId) },
                        size = 28.dp,
                        iconSize = 14.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadsAlarmTipCard() {
    Surface(
        color = StudioColors.AmberTint,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = StudioIcons.AlarmAdd,
                contentDescription = null,
                tint = StudioColors.Amber,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.downloads_alarm_tip),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DownloadedEpisodeRow(
    item: DownloadedEpisodeItem,
    onPlay: () -> Unit,
    onExportAsAlarm: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.episode.title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val playedLabel = stringResource(R.string.meta_played)
            val statusSuffix = if (item.episode.isPlayed) " · $playedLabel" else ""
            Text(
                text = "${item.showTitle} · ${formatBytesMb(item.bytesTotal)}$statusSuffix",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioCircularIconButton(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = stringResource(R.string.action_play),
                onClick = onPlay,
            )
            StudioCircularIconButton(
                icon = StudioIcons.AlarmAdd,
                contentDescription = stringResource(R.string.action_use_as_alarm),
                onClick = onExportAsAlarm,
                size = 34.dp,
                iconSize = 16.dp,
            )
            StudioCircularIconButton(
                icon = StudioIcons.DeleteOutline,
                contentDescription = stringResource(R.string.action_delete_download),
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun EpisodeSortOrder.displayLabel(): String = when (this) {
    EpisodeSortOrder.NEWEST -> stringResource(R.string.sort_newest)
    EpisodeSortOrder.OLDEST -> stringResource(R.string.sort_oldest)
    EpisodeSortOrder.SHORTEST -> stringResource(R.string.sort_shortest)
    EpisodeSortOrder.UNPLAYED_FIRST -> stringResource(R.string.sort_unplayed)
}

@Composable
private fun formatEpisodeMetadata(episode: EpisodeSummary): String? {
    val dateLabel = formatCompactEpisodeDate(episode.publishedAt)
    val durationLabel = if (episode.durationMs > 0L) {
        val mins = (episode.durationMs / 60_000L).coerceAtLeast(1L)
        stringResource(R.string.meta_minutes, mins)
    } else {
        null
    }
    val statusLabel = when {
        episode.isPlayed -> stringResource(R.string.meta_played)
        episode.playbackPositionMs > 0L && episode.durationMs > episode.playbackPositionMs -> {
            val remainingMins = ((episode.durationMs - episode.playbackPositionMs) / 60_000L).coerceAtLeast(1L)
            stringResource(R.string.meta_minutes_left, remainingMins)
        }
        else -> null
    }
    return remember(dateLabel, durationLabel, statusLabel) {
        buildList {
            if (dateLabel.isNotEmpty()) add(dateLabel)
            if (durationLabel != null) add(durationLabel)
            if (statusLabel != null) add(statusLabel)
        }.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}
