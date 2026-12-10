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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSummary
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    subscriptions: List<SubscriptionEntity>,
    recentEpisodes: List<EpisodeSummary>,
    downloadedItems: List<DownloadedEpisodeItem>,
    downloadedEpisodeIds: Set<Long>,
    selectedSubscription: SubscriptionEntity?,
    selectedEpisodes: List<EpisodeSummary>,
    onSubscriptionClick: (SubscriptionEntity) -> Unit,
    onToggleFavorite: (SubscriptionEntity) -> Unit,
    onToggleAutoCleanup: () -> Unit,
    onDismissSubscription: () -> Unit,
    onUnsubscribe: (Long) -> Unit,
    onPlayEpisode: (EpisodeSummary, String?) -> Unit,
    onDownloadEpisode: (EpisodeSummary) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onDeletePlayedDownloads: () -> Unit,
    onDeleteAllDownloads: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var quickSheet by remember { mutableStateOf(HomeQuickSheet.NONE) }
    var filter by remember { mutableStateOf(HomeFilter.ALL) }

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
                onClick = { quickSheet = HomeQuickSheet.NEW_EPISODES },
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = selectedSubscription.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = selectedSubscription.autoCleanupPlayed,
                        onClick = onToggleAutoCleanup,
                        label = { Text("Auto-limpieza", style = MaterialTheme.typography.labelSmall) },
                    )
                    IconButton(onClick = { onUnsubscribe(selectedSubscription.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar suscripción")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(selectedEpisodes, key = { it.id }) { episode ->
                        val isDownloaded = episode.id in downloadedEpisodeIds
                        EpisodeRow(
                            episode = episode,
                            isDownloaded = isDownloaded,
                            onPlay = {
                                onPlayEpisode(episode, selectedSubscription.title)
                                onDismissSubscription()
                            },
                            onDownload = { onDownloadEpisode(episode) },
                            onDeleteDownload = { onDeleteDownload(episode.id) },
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
                        items(recentEpisodes, key = { it.id }) { episode ->
                            val isDownloaded = episode.id in downloadedEpisodeIds
                            EpisodeRow(
                                episode = episode,
                                isDownloaded = isDownloaded,
                                onPlay = {
                                    onPlayEpisode(episode, null)
                                    quickSheet = HomeQuickSheet.NONE
                                },
                                onDownload = { onDownloadEpisode(episode) },
                                onDeleteDownload = { onDeleteDownload(episode.id) },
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
                            TextButton(onClick = onDeleteAllDownloads) {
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
}

@Composable
private fun SubscriptionTile(
    subscription: SubscriptionEntity,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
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
                    .size(32.dp),
            ) {
                Icon(
                    imageVector = if (subscription.isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = "Favorita",
                    tint = if (subscription.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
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
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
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
                text = episode.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (episode.durationMs > 0L) {
                val mins = (episode.durationMs / 60_000L).coerceAtLeast(1L)
                Text(
                    text = if (episode.isPlayed) "$mins min · Escuchado" else "$mins min",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (isDownloaded) {
            IconButton(onClick = onDeleteDownload) {
                Icon(Icons.Outlined.DownloadDone, contentDescription = "Eliminar descarga")
            }
        } else {
            IconButton(onClick = onDownload) {
                Icon(Icons.Outlined.Download, contentDescription = "Descargar")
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

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
