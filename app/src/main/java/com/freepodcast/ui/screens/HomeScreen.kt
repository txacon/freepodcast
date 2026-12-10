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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSortOrder
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.dao.RecentEpisodeItem
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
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

private val TileActionScrim = Color.Black.copy(alpha = 0.55f)
private val FavoriteStarTint = Color(0xFFFFD54F)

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
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    onOpenRecentEpisodes()
                    quickSheet = HomeQuickSheet.NEW_EPISODES
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.NewReleases, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Episodios nuevos", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = {
                    onOpenDownloads()
                    quickSheet = HomeQuickSheet.DOWNLOADS
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Descargas (${downloadedItems.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == HomeFilter.ALL,
                onClick = { filter = HomeFilter.ALL },
                label = { Text("Todas") },
            )
            FilterChip(
                selected = filter == HomeFilter.FAVORITES,
                onClick = { filter = HomeFilter.FAVORITES },
                leadingIcon = {
                    Icon(Icons.Outlined.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Favoritas") },
            )
            FilterChip(
                selected = filter == HomeFilter.RADIOS,
                onClick = { filter = HomeFilter.RADIOS },
                label = { Text("Radios") },
            )
            FilterChip(
                selected = filter == HomeFilter.PODCASTS,
                onClick = { filter = HomeFilter.PODCASTS },
                label = { Text("Podcasts") },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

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
                columns = GridCells.Adaptive(minSize = 140.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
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
        ModalBottomSheet(onDismissRequest = onDismissSubscription) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = selectedSubscription.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRefreshSelectedFeed) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Actualizar feed")
                    }
                    FilterChip(
                        selected = selectedSubscription.autoCleanupPlayed,
                        onClick = onToggleAutoCleanup,
                        label = { Text("Auto-limpieza", style = MaterialTheme.typography.labelSmall) },
                    )
                    IconButton(onClick = { pendingUnsubscribe = selectedSubscription }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar suscripción")
                    }
                }
                if (isRefreshingFeed) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EpisodeSortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = episodeSortOrder == order,
                            onClick = { onSelectSortOrder(order) },
                            label = { Text(order.displayLabel()) },
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(selectedEpisodes, key = { it.id }) { episode ->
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
        ModalBottomSheet(onDismissRequest = { quickSheet = HomeQuickSheet.NONE }) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text(text = "Episodios nuevos", style = MaterialTheme.typography.titleMedium)
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                if (recentEpisodes.isEmpty()) {
                    Text(
                        text = "No hay episodios pendientes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(recentEpisodes, key = { it.episode.id }) { item ->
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
        ModalBottomSheet(onDismissRequest = { quickSheet = HomeQuickSheet.NONE }) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(text = "Descargas", style = MaterialTheme.typography.titleMedium)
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
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                if (downloadedItems.isEmpty()) {
                    Text(
                        text = "No hay episodios descargados.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(downloadedItems, key = { it.episode.id }) { item ->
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
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!subscription.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = subscription.artworkUrl,
                    contentDescription = subscription.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Radio,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(TileActionScrim),
            ) {
                Icon(
                    imageVector = if (subscription.isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (subscription.isFavorite) "Quitar de favoritas" else "Marcar favorita",
                    tint = if (subscription.isFavorite) FavoriteStarTint else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (subscription.sourceType == SourceType.RADIO) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Text(
                        text = "RADIO",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
            ) {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(TileActionScrim),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Opciones de suscripción",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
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
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subscription.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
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
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.title,
                style = MaterialTheme.typography.bodyMedium,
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
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
            }
        }
        when {
            isDownloading -> {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            isDownloaded -> {
                IconButton(onClick = onDeleteDownload) {
                    Icon(Icons.Outlined.DownloadDone, contentDescription = "Eliminar descarga")
                }
            }
            else -> {
                IconButton(onClick = onDownload) {
                    Icon(Icons.Outlined.Download, contentDescription = "Descargar")
                }
            }
        }
        Box {
            IconButton(onClick = { queueMenuExpanded = true }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "Opciones de cola")
            }
            DropdownMenu(
                expanded = queueMenuExpanded,
                onDismissRequest = { queueMenuExpanded = false },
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
        IconButton(onClick = onPlay) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = "Reproducir")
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
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.episode.title,
                style = MaterialTheme.typography.bodyMedium,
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
        IconButton(onClick = onPlay) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = "Reproducir")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Borrar archivo")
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
