package com.freepodcast.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult

private enum class ExploreFilter {
    ALL,
    PODCASTS,
    RADIO,
}

@Composable
fun ExploreScreen(
    results: UnifiedSearchResult,
    favoriteRadioUrls: Set<String>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onSubscribePodcast: (PodcastSearchResult) -> Unit,
    onPlayRadio: (RadioStationResult) -> Unit,
    onToggleRadioFavorite: (RadioStationResult) -> Unit,
    onAddRssUrl: (String) -> Unit,
    onImportOpml: (android.net.Uri) -> Unit,
    onExportOpml: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ExploreFilter.ALL) }
    var onlyFavoriteRadios by remember { mutableStateOf(false) }
    var showRssDialog by remember { mutableStateOf(false) }

    val importOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportOpml) }

    val exportOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-opml"),
    ) { uri -> uri?.let(onExportOpml) }

    val displayedStations = remember(results.stations, favoriteRadioUrls, onlyFavoriteRadios) {
        if (onlyFavoriteRadios) {
            results.stations.filter { it.streamUrl in favoriteRadioUrls }
        } else {
            results.stations
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Buscar podcasts o radios...") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { onSearch(query) }) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Buscar")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = filter == ExploreFilter.ALL && !onlyFavoriteRadios,
                onClick = {
                    filter = ExploreFilter.ALL
                    onlyFavoriteRadios = false
                },
                label = { Text("Todo") },
            )
            FilterChip(
                selected = filter == ExploreFilter.PODCASTS,
                onClick = {
                    filter = ExploreFilter.PODCASTS
                    onlyFavoriteRadios = false
                },
                label = { Text("Podcasts") },
            )
            FilterChip(
                selected = filter == ExploreFilter.RADIO && !onlyFavoriteRadios,
                onClick = {
                    filter = ExploreFilter.RADIO
                    onlyFavoriteRadios = false
                },
                label = { Text("Radios") },
            )
            FilterChip(
                selected = onlyFavoriteRadios,
                onClick = {
                    onlyFavoriteRadios = !onlyFavoriteRadios
                    if (onlyFavoriteRadios) filter = ExploreFilter.RADIO
                },
                leadingIcon = {
                    Icon(Icons.Outlined.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Radios fav.") },
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedButton(
                onClick = { showRssDialog = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Outlined.RssFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("URL RSS", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Importar OPML", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = { exportOpmlLauncher.launch("freepodcast.opml") },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Exportar", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (isSearching) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filter != ExploreFilter.RADIO && !onlyFavoriteRadios && results.podcasts.isNotEmpty()) {
                item(key = "hdr_podcasts") {
                    Text(
                        text = if (query.isBlank()) "Podcasts recomendados" else "Podcasts",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(results.podcasts, key = { "pod_${it.feedUrl}" }) { podcast ->
                    PodcastDirectoryRow(
                        podcast = podcast,
                        onSubscribe = { onSubscribePodcast(podcast) },
                    )
                }
            }

            if (filter != ExploreFilter.PODCASTS && displayedStations.isNotEmpty()) {
                item(key = "hdr_radios") {
                    Text(
                        text = when {
                            onlyFavoriteRadios -> "Radios favoritas"
                            query.isBlank() -> "Radios populares"
                            else -> "Radio en vivo"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(displayedStations, key = { "rad_${it.streamUrl}" }) { station ->
                    val isFav = station.streamUrl in favoriteRadioUrls
                    RadioDirectoryRow(
                        station = station,
                        isFavorite = isFav,
                        onToggleFavorite = { onToggleRadioFavorite(station) },
                        onPlay = { onPlayRadio(station) },
                    )
                }
            }
        }
    }

    if (showRssDialog) {
        var urlInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRssDialog = false },
            title = { Text("Añadir feed RSS") },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("https://ejemplo.com/feed.xml") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (urlInput.isNotBlank()) onAddRssUrl(urlInput)
                        showRssDialog = false
                    },
                ) { Text("Añadir") }
            },
            dismissButton = {
                TextButton(onClick = { showRssDialog = false }) { Text("Cancelar") }
            },
        )
    }
}

@Composable
private fun PodcastDirectoryRow(
    podcast: PodcastSearchResult,
    onSubscribe: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DirectoryArtwork(artworkUrl = podcast.artworkUrl, contentDescription = podcast.title)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = podcast.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${podcast.subtitle} · ${podcast.provider.name}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onSubscribe) {
            Icon(Icons.Outlined.Add, contentDescription = "Suscribirse")
        }
    }
}

@Composable
private fun RadioDirectoryRow(
    station: RadioStationResult,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onPlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DirectoryArtwork(artworkUrl = station.artworkUrl, contentDescription = station.title)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = station.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = station.subtitle.ifBlank { "Stream en vivo" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                contentDescription = if (isFavorite) "Quitar de favoritas" else "Marcar favorita",
                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onPlay) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = "Escuchar")
        }
    }
}

@Composable
private fun DirectoryArtwork(
    artworkUrl: String?,
    contentDescription: String,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Outlined.Radio, contentDescription = null, modifier = Modifier.size(22.dp))
        }
    }
}
