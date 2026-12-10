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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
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

private enum class AddSourceType {
    PODCAST,
    RADIO,
}

@Composable
fun ExploreScreen(
    results: UnifiedSearchResult,
    subscribedUrls: Set<String>,
    isSearching: Boolean,
    isSubscribing: Boolean,
    hasSubscriptionsToExport: Boolean,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onRetry: () -> Unit,
    onSubscribePodcast: (PodcastSearchResult) -> Unit,
    onPlayRadio: (RadioStationResult) -> Unit,
    onToggleRadioSubscription: (RadioStationResult) -> Unit,
    onAddRssUrl: (String) -> Unit,
    onAddManualRadio: (title: String, streamUrl: String) -> Unit,
    onImportOpml: (android.net.Uri) -> Unit,
    onExportOpmlToDownloads: () -> Unit,
    onShareOpml: () -> Unit,
    onExportOpmlSaf: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ExploreFilter.ALL) }
    var showAddSourceDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    val importOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportOpml) }

    val exportOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml"),
    ) { uri -> uri?.let(onExportOpmlSaf) }

    val visiblePodcasts = remember(results.podcasts, filter) {
        if (filter == ExploreFilter.RADIO) emptyList() else results.podcasts
    }
    val visibleStations = remember(results.stations, filter) {
        if (filter == ExploreFilter.PODCASTS) emptyList() else results.stations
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
            trailingIcon = if (query.isNotEmpty()) {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                query = ""
                                onClearSearch()
                            },
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Limpiar búsqueda")
                        }
                        IconButton(onClick = { onSearch(query) }) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Buscar")
                        }
                    }
                }
            } else {
                null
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
                selected = filter == ExploreFilter.ALL,
                onClick = { filter = ExploreFilter.ALL },
                label = { Text("Todo") },
            )
            FilterChip(
                selected = filter == ExploreFilter.PODCASTS,
                onClick = { filter = ExploreFilter.PODCASTS },
                label = { Text("Podcasts") },
            )
            FilterChip(
                selected = filter == ExploreFilter.RADIO,
                onClick = { filter = ExploreFilter.RADIO },
                label = { Text("Radios") },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { showAddSourceDialog = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Outlined.RssFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Añadir URL", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Importar OPML", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = { showExportDialog = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Exportar", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (isSearching || isSubscribing) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (!isSearching && visiblePodcasts.isEmpty() && visibleStations.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "No se encontraron resultados.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onRetry) {
                        Text("Reintentar")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (visiblePodcasts.isNotEmpty()) {
                    item(key = "hdr_podcasts") {
                        Text(
                            text = if (query.isBlank()) "Podcasts recomendados" else "Podcasts",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    items(visiblePodcasts, key = { "pod_${it.feedUrl}" }) { podcast ->
                        PodcastDirectoryRow(
                            podcast = podcast,
                            isSubscribed = podcast.feedUrl in subscribedUrls,
                            onSubscribe = { onSubscribePodcast(podcast) },
                        )
                    }
                }

                if (visibleStations.isNotEmpty()) {
                    item(key = "hdr_radios") {
                        Text(
                            text = if (query.isBlank()) "Radios populares" else "Radio en vivo",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(visibleStations, key = { "rad_${it.streamUrl}" }) { station ->
                        RadioDirectoryRow(
                            station = station,
                            isSubscribed = station.streamUrl in subscribedUrls,
                            onPlay = { onPlayRadio(station) },
                            onToggleSubscription = { onToggleRadioSubscription(station) },
                        )
                    }
                }
            }
        }
    }

    if (showAddSourceDialog) {
        AddSourceDialog(
            onDismiss = { showAddSourceDialog = false },
            onAddPodcast = { url ->
                onAddRssUrl(url)
                showAddSourceDialog = false
            },
            onAddRadio = { title, url ->
                onAddManualRadio(title, url)
                showAddSourceDialog = false
            },
        )
    }

    if (showExportDialog) {
        ExportOpmlDialog(
            hasSubscriptionsToExport = hasSubscriptionsToExport,
            onDismiss = { showExportDialog = false },
            onExportToDownloads = {
                onExportOpmlToDownloads()
                showExportDialog = false
            },
            onShareOpml = {
                onShareOpml()
                showExportDialog = false
            },
            onChooseFolder = {
                exportOpmlLauncher.launch("freepodcast.opml")
                showExportDialog = false
            },
        )
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onAddPodcast: (String) -> Unit,
    onAddRadio: (title: String, streamUrl: String) -> Unit,
) {
    var sourceType by remember { mutableStateOf(AddSourceType.PODCAST) }
    var urlInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir fuente") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = sourceType == AddSourceType.PODCAST,
                        onClick = {
                            sourceType = AddSourceType.PODCAST
                            urlError = null
                        },
                        label = { Text("Podcast (RSS)") },
                    )
                    FilterChip(
                        selected = sourceType == AddSourceType.RADIO,
                        onClick = {
                            sourceType = AddSourceType.RADIO
                            urlError = null
                        },
                        label = { Text("Radio (Stream)") },
                    )
                }

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        if (urlError != null) urlError = null
                    },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = urlError?.let { error -> { Text(error) } },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (sourceType == AddSourceType.RADIO) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Nombre (opcional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmedUrl = urlInput.trim()
                    val isValidUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
                        trimmedUrl.startsWith("https://", ignoreCase = true)
                    if (!isValidUrl) {
                        urlError = "La URL debe empezar por http:// o https://"
                        return@TextButton
                    }
                    when (sourceType) {
                        AddSourceType.PODCAST -> onAddPodcast(trimmedUrl)
                        AddSourceType.RADIO -> onAddRadio(nameInput.trim(), trimmedUrl)
                    }
                },
            ) {
                Text("Añadir")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun ExportOpmlDialog(
    hasSubscriptionsToExport: Boolean,
    onDismiss: () -> Unit,
    onExportToDownloads: () -> Unit,
    onShareOpml: () -> Unit,
    onChooseFolder: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar OPML") },
        text = {
            if (!hasSubscriptionsToExport) {
                Text("No tienes podcasts suscritos para exportar.")
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = onExportToDownloads,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Guardar en Descargas")
                    }
                    OutlinedButton(
                        onClick = onShareOpml,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Compartir archivo OPML")
                    }
                    TextButton(
                        onClick = onChooseFolder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Elegir carpeta manualmente")
                    }
                }
            }
        },
        confirmButton = {
            if (!hasSubscriptionsToExport) {
                TextButton(onClick = onDismiss) {
                    Text("Cerrar")
                }
            }
        },
        dismissButton = if (hasSubscriptionsToExport) {
            {
                TextButton(onClick = onDismiss) {
                    Text("Cancelar")
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun PodcastDirectoryRow(
    podcast: PodcastSearchResult,
    isSubscribed: Boolean,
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
        IconButton(
            onClick = onSubscribe,
            enabled = !isSubscribed,
        ) {
            Icon(
                imageVector = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = if (isSubscribed) "Suscrito" else "Suscribirse",
                tint = if (isSubscribed) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }
}

@Composable
private fun RadioDirectoryRow(
    station: RadioStationResult,
    isSubscribed: Boolean,
    onPlay: () -> Unit,
    onToggleSubscription: () -> Unit,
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
        IconButton(onClick = onPlay) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = "Escuchar")
        }
        IconButton(onClick = onToggleSubscription) {
            Icon(
                imageVector = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = if (isSubscribed) "Quitar de suscripciones" else "Suscribirse",
                tint = if (isSubscribed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
