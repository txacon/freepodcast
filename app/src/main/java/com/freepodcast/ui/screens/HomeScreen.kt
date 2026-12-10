package com.freepodcast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioLiveBadge
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale

private enum class HomeQuickSheet {
    NONE,
    NEW_EPISODES,
    DOWNLOADS,
}

private enum class HomeFilter {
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
    recentEpisodes: List<RecentEpisodeItem>,
    hasMoreRecentEpisodes: Boolean,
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
    onRefreshSelectedFeed: () -> Unit,
    onSelectSortOrder: (EpisodeSortOrder) -> Unit,
    onLoadMoreSelectedEpisodes: () -> Unit,
    onOpenRecentEpisodes: () -> Unit,
    onLoadMoreRecentEpisodes: () -> Unit,
    onDismissSubscription: () -> Unit,
    onUnsubscribe: (Long) -> Unit,
    onPlayEpisode: (EpisodeSummary, String?) -> Unit,
    onPlayNextEpisode: (EpisodeSummary) -> Unit,
    onAddToQueue: (EpisodeSummary) -> Unit,
    onDownloadEpisode: (EpisodeSummary) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onDeletePlayedDownloads: () -> Unit,
    onDeleteAllDownloads: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var quickSheet by remember { mutableStateOf(HomeQuickSheet.NONE) }
    var filter by remember { mutableStateOf(HomeFilter.ALL) }
    var pendingUnsubscribe by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var showConfirmClearDownloads by remember { mutableStateOf(false) }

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
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Inicio",
                style = MaterialTheme.typography.headlineSmall,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioUtilityPill(
                    label = "Nuevos",
                    onClick = {
                        onOpenRecentEpisodes()
                        quickSheet = HomeQuickSheet.NEW_EPISODES
                    },
                    highlighted = quickSheet == HomeQuickSheet.NEW_EPISODES,
                )
                StudioUtilityPill(
                    label = "Descargas (${downloadedItems.size})",
                    onClick = {
                        onOpenDownloads()
                        quickSheet = HomeQuickSheet.DOWNLOADS
                    },
                    highlighted = quickSheet == HomeQuickSheet.DOWNLOADS,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioPillChip(
                label = "Todas",
                selected = filter == HomeFilter.ALL,
                onClick = { filter = HomeFilter.ALL },
            )
            StudioPillChip(
                label = "Favoritas",
                selected = filter == HomeFilter.FAVORITES,
                onClick = { filter = HomeFilter.FAVORITES },
            )
            StudioPillChip(
                label = "Radios",
                selected = filter == HomeFilter.RADIOS,
                onClick = { filter = HomeFilter.RADIOS },
            )
            StudioPillChip(
                label = "Podcasts",
                selected = filter == HomeFilter.PODCASTS,
                onClick = { filter = HomeFilter.PODCASTS },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (filteredSubscriptions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (filter == HomeFilter.FAVORITES) {
                        "Sin emisoras o podcasts favoritos.\nToca la estrella en Explorar o Inicio."
                    } else {
                        "Sin suscripciones.\nUsa Explorar para buscar podcasts o radios."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredSubscriptions, key = { it.id }) { sub ->
                    SubscriptionTile(
                        subscription = sub,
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
            onDismissRequest = onDismissSubscription,
            containerColor = StudioColors.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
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
                        contentDescription = "Actualizar feed",
                        onClick = onRefreshSelectedFeed,
                    )
                    StudioPillChip(
                        label = "Auto-limpieza",
                        selected = selectedSubscription.autoCleanupPlayed,
                        onClick = onToggleAutoCleanup,
                    )
                    StudioCircularIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = "Eliminar suscripción",
                        onClick = { pendingUnsubscribe = selectedSubscription },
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
            onDismissRequest = { quickSheet = HomeQuickSheet.NONE },
            containerColor = StudioColors.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "Episodios nuevos",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                if (recentEpisodes.isEmpty()) {
                    Text(
                        text = "No hay episodios pendientes.",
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

    if (quickSheet == HomeQuickSheet.DOWNLOADS) {
        val totalBytes = remember(downloadedItems) {
            downloadedItems.sumOf { it.bytesTotal.coerceAtLeast(0L) }
        }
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
                    Column {
                        Text(
                            text = "Descargas",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                        Text(
                            text = "${downloadedItems.size} archivos · ${formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (downloadedItems.isNotEmpty()) {
                        Row {
                            TextButton(onClick = onDeletePlayedDownloads) {
                                Text("Limpiar escuchados", style = MaterialTheme.typography.labelMedium)
                            }
                            TextButton(onClick = { showConfirmClearDownloads = true }) {
                                Text("Vaciar", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                StudioHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                if (downloadedItems.isEmpty()) {
                    Text(
                        text = "No hay episodios descargados.",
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
                                onDelete = { onDeleteDownload(item.episode.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingUnsubscribe?.let { sub ->
        AlertDialog(
            onDismissRequest = { pendingUnsubscribe = null },
            containerColor = StudioColors.Surface,
            title = { Text("¿Eliminar suscripción?") },
            text = { Text("Se quitará «${sub.title}» de tu biblioteca.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUnsubscribe(sub.id)
                        pendingUnsubscribe = null
                    },
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnsubscribe = null }) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (showConfirmClearDownloads) {
        AlertDialog(
            onDismissRequest = { showConfirmClearDownloads = false },
            containerColor = StudioColors.Surface,
            title = { Text("¿Vaciar todas las descargas?") },
            text = { Text("Se borrarán los archivos locales descargados.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAllDownloads()
                        showConfirmClearDownloads = false
                    },
                ) {
                    Text("Vaciar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmClearDownloads = false }) {
                    Text("Cancelar")
                }
            },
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
                Text("Cargar más")
            }
        }
    }
}

@Composable
private fun SubscriptionTile(
    subscription: SubscriptionEntity,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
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
                cornerRadius = 14.dp,
                fallbackIconSize = 36.dp,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(TileActionScrim)
                    .clickable(onClick = onToggleFavorite),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (subscription.isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (subscription.isFavorite) "Quitar de favoritas" else "Marcar favorita",
                    tint = if (subscription.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        StudioColors.TextPrimary
                    },
                    modifier = Modifier.size(16.dp),
                )
            }
            if (subscription.sourceType == SourceType.RADIO) {
                StudioLiveBadge(
                    text = "EN VIVO",
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(TileActionScrim)
                        .clickable { menuExpanded = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Opciones de suscripción",
                        tint = StudioColors.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(if (subscription.isFavorite) "Quitar de favoritas" else "Marcar favorita")
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Eliminar suscripción") },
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
                if (subscription.sourceType == SourceType.RADIO) "Radio en vivo" else "Podcast"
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
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    showTitle: String? = null,
) {
    var queueMenuExpanded by remember { mutableStateOf(false) }
    val metadata = remember(episode.durationMs, episode.playbackPositionMs, episode.isPlayed) {
        formatEpisodeMetadata(episode)
    }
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
                        icon = Icons.Outlined.DownloadDone,
                        contentDescription = "Eliminar descarga",
                        onClick = onDeleteDownload,
                        active = true,
                    )
                }
                else -> {
                    StudioCircularIconButton(
                        icon = Icons.Outlined.Download,
                        contentDescription = "Descargar",
                        onClick = onDownload,
                    )
                }
            }
            Box {
                StudioCircularIconButton(
                    icon = Icons.Outlined.MoreVert,
                    contentDescription = "Opciones de cola",
                    onClick = { queueMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = queueMenuExpanded,
                    onDismissRequest = { queueMenuExpanded = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    DropdownMenuItem(
                        text = { Text("Reproducir siguiente") },
                        onClick = {
                            queueMenuExpanded = false
                            onPlayNext()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Añadir a la cola") },
                        onClick = {
                            queueMenuExpanded = false
                            onAddToQueue()
                        },
                    )
                }
            }
            StudioCircularIconButton(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = "Reproducir",
                onClick = onPlay,
            )
        }
    }
}

@Composable
private fun DownloadedEpisodeRow(
    item: DownloadedEpisodeItem,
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
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.episode.title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val statusSuffix = if (item.episode.isPlayed) " · Escuchado" else ""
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
                contentDescription = "Reproducir",
                onClick = onPlay,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.DeleteOutline,
                contentDescription = "Borrar archivo",
                onClick = onDelete,
            )
        }
    }
}

private fun EpisodeSortOrder.displayLabel(): String = when (this) {
    EpisodeSortOrder.NEWEST -> "Recientes"
    EpisodeSortOrder.OLDEST -> "Antiguos"
    EpisodeSortOrder.SHORTEST -> "Más cortos"
    EpisodeSortOrder.UNPLAYED_FIRST -> "Sin escuchar"
}

private fun formatEpisodeMetadata(episode: EpisodeSummary): String? {
    val parts = mutableListOf<String>()
    if (episode.durationMs > 0L) {
        val mins = (episode.durationMs / 60_000L).coerceAtLeast(1L)
        parts.add("$mins min")
    }
    when {
        episode.isPlayed -> parts.add("Escuchado")
        episode.playbackPositionMs > 0L && episode.durationMs > episode.playbackPositionMs -> {
            val remainingMins = ((episode.durationMs - episode.playbackPositionMs) / 60_000L).coerceAtLeast(1L)
            parts.add("$remainingMins min restantes")
        }
    }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
