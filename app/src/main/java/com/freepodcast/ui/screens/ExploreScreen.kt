package com.freepodcast.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors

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
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    text = "Buscar podcasts o radios...",
                    color = StudioColors.TextSecondary,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = StudioColors.Surface,
                unfocusedContainerColor = StudioColors.Surface,
                focusedBorderColor = StudioColors.Amber,
                unfocusedBorderColor = StudioColors.Border,
                cursorColor = StudioColors.Amber,
                focusedTextColor = StudioColors.TextPrimary,
                unfocusedTextColor = StudioColors.TextPrimary,
            ),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = StudioColors.TextSecondary,
                )
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(
                        onClick = {
                            query = ""
                            onClearSearch()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Limpiar búsqueda",
                            tint = StudioColors.TextSecondary,
                        )
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioPillChip(
                label = "Todo",
                selected = filter == ExploreFilter.ALL,
                onClick = { filter = ExploreFilter.ALL },
            )
            StudioPillChip(
                label = "Podcasts",
                selected = filter == ExploreFilter.PODCASTS,
                onClick = { filter = ExploreFilter.PODCASTS },
            )
            StudioPillChip(
                label = "Radios",
                selected = filter == ExploreFilter.RADIO,
                onClick = { filter = ExploreFilter.RADIO },
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioUtilityPill(
                label = "+ URL",
                leadingIcon = Icons.Outlined.Add,
                onClick = { showAddSourceDialog = true },
            )
            StudioUtilityPill(
                label = "Importar",
                leadingIcon = Icons.Outlined.Download,
                onClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
            )
            StudioUtilityPill(
                label = "Exportar",
                leadingIcon = Icons.Outlined.Upload,
                onClick = { showExportDialog = true },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        StudioHairlineDivider()

        if (isSearching || isSubscribing) {
            LinearProgressIndicator(
                color = StudioColors.Amber,
                trackColor = StudioColors.Divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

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
                        color = StudioColors.TextSecondary,
                    )
                    StudioUtilityPill(
                        label = "Reintentar",
                        leadingIcon = Icons.Outlined.Refresh,
                        onClick = onRetry,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
            ) {
                if (visiblePodcasts.isNotEmpty()) {
                    item(key = "hdr_podcasts") {
                        StudioSectionLabel(
                            text = if (query.isBlank()) "Podcasts recomendados" else "Podcasts",
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(visiblePodcasts, key = { _, it -> "pod_${it.feedUrl}" }) { index, podcast ->
                        PodcastDirectoryRow(
                            podcast = podcast,
                            isSubscribed = podcast.feedUrl in subscribedUrls,
                            onSubscribe = { onSubscribePodcast(podcast) },
                        )
                        if (index < visiblePodcasts.lastIndex) {
                            StudioHairlineDivider()
                        }
                    }
                }

                if (visibleStations.isNotEmpty()) {
                    item(key = "hdr_radios") {
                        StudioSectionLabel(
                            text = if (query.isBlank()) "Radios populares" else "Radio en vivo",
                            modifier = Modifier.padding(
                                top = if (visiblePodcasts.isNotEmpty()) 14.dp else 4.dp,
                                bottom = 4.dp,
                            ),
                        )
                    }
                    itemsIndexed(visibleStations, key = { _, it -> "rad_${it.streamUrl}" }) { index, station ->
                        RadioDirectoryRow(
                            station = station,
                            isSubscribed = station.streamUrl in subscribedUrls,
                            onPlay = { onPlayRadio(station) },
                            onToggleSubscription = { onToggleRadioSubscription(station) },
                        )
                        if (index < visibleStations.lastIndex) {
                            StudioHairlineDivider()
                        }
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

    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = StudioColors.SurfaceElevated,
        unfocusedContainerColor = StudioColors.OledBlack,
        focusedBorderColor = StudioColors.Amber,
        unfocusedBorderColor = StudioColors.Border,
        cursorColor = StudioColors.Amber,
        focusedTextColor = StudioColors.TextPrimary,
        unfocusedTextColor = StudioColors.TextPrimary,
        focusedLabelColor = StudioColors.Amber,
        unfocusedLabelColor = StudioColors.TextSecondary,
        errorBorderColor = StudioColors.ErrorText,
        errorSupportingTextColor = StudioColors.ErrorText,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        titleContentColor = StudioColors.TextPrimary,
        textContentColor = StudioColors.TextPrimary,
        title = {
            Text(
                text = "Añadir fuente",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioPillChip(
                        label = "Podcast (RSS)",
                        selected = sourceType == AddSourceType.PODCAST,
                        onClick = {
                            sourceType = AddSourceType.PODCAST
                            urlError = null
                        },
                    )
                    StudioPillChip(
                        label = "Radio (Stream)",
                        selected = sourceType == AddSourceType.RADIO,
                        onClick = {
                            sourceType = AddSourceType.RADIO
                            urlError = null
                        },
                    )
                }

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        if (urlError != null) urlError = null
                    },
                    placeholder = {
                        Text(
                            text = "https://...",
                            color = StudioColors.TextSecondary,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogFieldColors,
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
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogFieldColors,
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
                colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.Amber),
            ) {
                Text("Añadir")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
            ) {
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
        containerColor = StudioColors.Surface,
        titleContentColor = StudioColors.TextPrimary,
        textContentColor = StudioColors.TextPrimary,
        title = {
            Text(
                text = "Exportar OPML",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            if (!hasSubscriptionsToExport) {
                Text(
                    text = "No tienes podcasts suscritos para exportar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                )
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onExportToDownloads,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioColors.Amber,
                            contentColor = StudioColors.OnAmber,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Guardar en Descargas",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    OutlinedButton(
                        onClick = onShareOpml,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, StudioColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StudioColors.SurfaceElevated,
                            contentColor = StudioColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Compartir archivo OPML",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    OutlinedButton(
                        onClick = onChooseFolder,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, StudioColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StudioColors.SurfaceElevated,
                            contentColor = StudioColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Elegir carpeta manualmente",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!hasSubscriptionsToExport) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.Amber),
                ) {
                    Text("Cerrar")
                }
            }
        },
        dismissButton = if (hasSubscriptionsToExport) {
            {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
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
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioArtworkBox(
            artworkUrl = podcast.artworkUrl,
            contentDescription = podcast.title,
            cornerRadius = 10.dp,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = podcast.title,
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${podcast.subtitle} · ${podcast.provider.name}",
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        StudioCircularIconButton(
            icon = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
            contentDescription = if (isSubscribed) "Suscrito" else "Suscribirse",
            onClick = onSubscribe,
            active = isSubscribed,
            enabled = !isSubscribed,
        )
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
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioArtworkBox(
            artworkUrl = station.artworkUrl,
            contentDescription = station.title,
            cornerRadius = 10.dp,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = station.title,
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = station.subtitle.ifBlank { "Stream en vivo" },
                style = MaterialTheme.typography.labelMedium,
                color = StudioColors.TextSecondary,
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
                contentDescription = "Escuchar",
                onClick = onPlay,
            )
            StudioCircularIconButton(
                icon = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = if (isSubscribed) "Quitar de suscripciones" else "Suscribirse",
                onClick = onToggleSubscription,
                active = isSubscribed,
            )
        }
    }
}
