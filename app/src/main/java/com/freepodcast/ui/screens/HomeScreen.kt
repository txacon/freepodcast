package com.freepodcast.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freepodcast.R
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.StudioLiveBadge
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale

private enum class HomeQuickSheet {
    NONE,
    NEW_EPISODES,
    HISTORY,
    DOWNLOADS,
}

enum class HomeFilter {
    ALL,
    FAVORITES,
    PODCASTS,
    RADIOS,
}

private val TileActionScrim = Color.Black.copy(alpha = 0.65f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    subscriptions: List<SubscriptionEntity>,
    filter: HomeFilter,
    onFilterChange: (HomeFilter) -> Unit,
    openRecentTrigger: Int,
    recentEpisodes: List<RecentEpisodeItem>,
    hasMoreRecentEpisodes: Boolean,
    historyItems: List<ListeningHistoryEntity>,
    downloadedItems: List<DownloadedEpisodeItem>,
    downloadedEpisodeIds: Set<Long>,
    activeDownloadEpisodeIds: Set<Long>,
    selectedSubscription: SubscriptionEntity?,
    selectedEpisodes: List<EpisodeSummary>,
    episodeSortOrder: EpisodeSortOrder,
    hasMoreSelectedEpisodes: Boolean,
    isRefreshingFeed: Boolean,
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
    onDeleteDownload: (Long) -> Unit,
    onDeletePlayedDownloads: () -> Unit,
    onDeleteAllDownloads: () -> Unit,
    onExportDownloadAsAlarm: (DownloadedEpisodeItem, openClock: Boolean) -> Unit,
    downloadsFeedbackMessage: String?,
    onDismissDownloadsFeedback: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var quickSheet by remember { mutableStateOf(HomeQuickSheet.NONE) }
    var pendingUnsubscribe by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var pendingAlarmExport by remember { mutableStateOf<DownloadedEpisodeItem?>(null) }
    var pendingDownloadForAlarm by remember { mutableStateOf<EpisodeSummary?>(null) }
    var showConfirmClearDownloads by remember { mutableStateOf(false) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    androidx.compose.runtime.LaunchedEffect(openRecentTrigger) {
        if (openRecentTrigger > 0) {
            onOpenRecentEpisodes()
            quickSheet = HomeQuickSheet.NEW_EPISODES
        }
    }

    val filteredSubscriptions = remember(subscriptions, filter) {
        when (filter) {
            HomeFilter.ALL -> subscriptions
            HomeFilter.FAVORITES -> subscriptions.filter { it.isFavorite }
            HomeFilter.PODCASTS -> subscriptions.filter { it.sourceType == SourceType.PODCAST }
            HomeFilter.RADIOS -> subscriptions.filter { it.sourceType == SourceType.RADIO }
        }
    }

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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                    onFilterChange = onFilterChange,
                    modifier = Modifier.weight(1f),
                )
                HomeUtilityPillsRow(
                    downloadedCount = downloadedItems.size,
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
                    downloadedCount = downloadedItems.size,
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
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            HomeFilterChipsRow(
                filter = filter,
                onFilterChange = onFilterChange,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(16.dp))
        }

        if (filteredSubscriptions.isEmpty()) {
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
        } else {
            LazyVerticalGrid(
                columns = if (isLandscape) {
                    GridCells.Adaptive(minSize = 114.dp)
                } else {
                    GridCells.Fixed(2)
                },
                contentPadding = PaddingValues(bottom = if (isLandscape) 8.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredSubscriptions, key = { it.id }) { sub ->
                    SubscriptionTile(
                        subscription = sub,
                        isLandscape = isLandscape,
                        onClick = { onSubscriptionClick(sub) },
                        onToggleFavorite = { onToggleFavorite(sub) },
                        onRequestUnsubscribe = { pendingUnsubscribe = sub },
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                DownloadsFeedbackBanner(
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
                }
                if (isRefreshingFeed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = StudioColors.Amber,
                        trackColor = StudioColors.Border,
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
                    itemsIndexed(selectedEpisodes, key = { _, ep -> ep.id }) { index, episode ->
                        if (index > 0) {
                            StudioHairlineDivider()
                        }
                        EpisodeRow(
                            episode = episode,
                            isDownloaded = episode.id in downloadedEpisodeIds,
                            isDownloading = episode.id in activeDownloadEpisodeIds,
                            onPlay = {
                                onPlayEpisode(episode, selectedSubscription.title)
                                onDismissSubscription()
                            },
                            onPlayNext = { onPlayNextEpisode(episode) },
                            onAddToQueue = { onAddToQueue(episode) },
                            onUseAsAlarm = {
                                val downloaded = downloadedItems.firstOrNull { it.episode.id == episode.id }
                                if (downloaded != null) {
                                    pendingAlarmExport = downloaded
                                } else {
                                    pendingDownloadForAlarm = episode
                                }
                            },
                            onDownload = { onDownloadEpisode(episode) },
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                DownloadsFeedbackBanner(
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
                        itemsIndexed(recentEpisodes, key = { _, item -> item.episode.id }) { index, item ->
                            if (index > 0) {
                                StudioHairlineDivider()
                            }
                            EpisodeRow(
                                episode = item.episode,
                                showTitle = item.showTitle,
                                isDownloaded = item.episode.id in downloadedEpisodeIds,
                                isDownloading = item.episode.id in activeDownloadEpisodeIds,
                                onPlay = {
                                    onPlayEpisode(item.episode, item.showTitle)
                                    quickSheet = HomeQuickSheet.NONE
                                },
                                onPlayNext = { onPlayNextEpisode(item.episode) },
                                onAddToQueue = { onAddToQueue(item.episode) },
                                onUseAsAlarm = {
                                    val downloaded = downloadedItems.firstOrNull { it.episode.id == item.episode.id }
                                    if (downloaded != null) {
                                        pendingAlarmExport = downloaded
                                    } else {
                                        pendingDownloadForAlarm = item.episode
                                    }
                                },
                                onDownload = { onDownloadEpisode(item.episode) },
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
                            )
                        }
                    }
                }
            }
        }
    }

    if (quickSheet == HomeQuickSheet.DOWNLOADS) {
        val totalBytes = remember(downloadedItems) {
            downloadedItems.sumOf { it.bytesTotal.coerceAtLeast(0L) }
        }
        ModalBottomSheet(
            onDismissRequest = {
                onDismissDownloadsFeedback()
                quickSheet = HomeQuickSheet.NONE
            },
            containerColor = StudioColors.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                DownloadsFeedbackBanner(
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
                            text = stringResource(R.string.home_downloads_count, downloadedItems.size),
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                        Text(
                            text = stringResource(
                                R.string.meta_downloads_summary,
                                downloadedItems.size,
                                formatBytes(totalBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (downloadedItems.isNotEmpty()) {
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
                if (downloadedItems.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_downloads),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(downloadedItems, key = { _, item -> item.episode.id }) { index, item ->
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
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .horizontalScroll(rememberScrollState()),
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
            icon = Icons.Outlined.Settings,
            contentDescription = stringResource(R.string.action_settings),
            onClick = onOpenSettings,
            size = 34.dp,
            iconSize = 17.dp,
        )
    }
}

@Composable
private fun HistoryItemRow(
    item: ListeningHistoryEntity,
    onPlay: () -> Unit,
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
                val metaText = item.subtitle.ifBlank {
                    stringResource(if (item.isLiveRadio) R.string.label_live_radio else R.string.label_podcast)
                }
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
        StudioCircularIconButton(
            icon = Icons.Outlined.PlayArrow,
            contentDescription = stringResource(R.string.action_play),
            onClick = onPlay,
            active = true,
        )
    }
}

@Composable
private fun HomeFilterChipsRow(
    filter: HomeFilter,
    onFilterChange: (HomeFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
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
    }
}

private fun LazyListScope.loadMoreFooter(
    key: String,
    onLoadMore: () -> Unit,
) {
    item(key = key) {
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

@Composable
private fun SubscriptionTile(
    subscription: SubscriptionEntity,
    isLandscape: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val overlayPad = if (isLandscape) 6.dp else 8.dp
    val scrimSize = if (isLandscape) 28.dp else 32.dp
    val corner = if (isLandscape) 12.dp else 14.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                fallbackIconSize = if (isLandscape) 28.dp else 36.dp,
                decodeSizePx = 420,
                modifier = Modifier.fillMaxSize(),
            )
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
                        Color(0xFFF2A65A)
                    } else {
                        Color.White
                    },
                    modifier = Modifier.size(if (isLandscape) 14.dp else 16.dp),
                )
            }
            if (subscription.sourceType == SourceType.RADIO) {
                StudioLiveBadge(
                    text = stringResource(R.string.badge_live),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(overlayPad),
                )
            }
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
                        modifier = Modifier.size(if (isLandscape) 14.dp else 16.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (subscription.isFavorite) {
                                        R.string.action_favorite_remove
                                    } else {
                                        R.string.action_favorite_add
                                    },
                                ),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_unsubscribe)) },
                        onClick = {
                            menuExpanded = false
                            onRequestUnsubscribe()
                        },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subscription.title,
            style = MaterialTheme.typography.bodyLarge,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subscription.author.ifBlank {
                stringResource(
                    if (subscription.sourceType == SourceType.RADIO) {
                        R.string.label_live_radio
                    } else {
                        R.string.label_podcast
                    },
                )
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
                color = StudioColors.TextPrimary,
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
                    trackColor = StudioColors.Border,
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
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = StudioColors.Amber,
                            trackColor = StudioColors.Border,
                        )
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
private fun DownloadsFeedbackBanner(
    message: String?,
    onDismiss: () -> Unit,
) {
    if (message.isNullOrBlank()) return
    Surface(
        color = StudioColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.65f)),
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
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = StudioColors.Amber,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.label_close),
                onClick = onDismiss,
                size = 26.dp,
                iconSize = 14.dp,
            )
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
                text = "${item.showTitle} · ${formatBytes(item.bytesTotal)}$statusSuffix",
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
    val parts = mutableListOf<String>()
    if (episode.durationMs > 0L) {
        val mins = (episode.durationMs / 60_000L).coerceAtLeast(1L)
        parts.add(stringResource(R.string.meta_minutes, mins))
    }
    when {
        episode.isPlayed -> parts.add(stringResource(R.string.meta_played))
        episode.playbackPositionMs > 0L && episode.durationMs > episode.playbackPositionMs -> {
            val remainingMins = ((episode.durationMs - episode.playbackPositionMs) / 60_000L).coerceAtLeast(1L)
            parts.add(stringResource(R.string.meta_minutes_left, remainingMins))
        }
    }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
