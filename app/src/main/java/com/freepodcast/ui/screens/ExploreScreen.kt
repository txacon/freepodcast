package com.freepodcast.ui.screens

import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RssFeed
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freepodcast.R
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
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = if (isLandscape) 20.dp else 16.dp),
    ) {
        if (isLandscape) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactLandscapeSearchPill(
                    query = query,
                    onQueryChange = { query = it },
                    onClearSearch = {
                        query = ""
                        onClearSearch()
                    },
                    onSearch = { onSearch(query) },
                    modifier = Modifier.weight(1f),
                )
                ExploreFilterChipsRow(
                    filter = filter,
                    onFilterChange = { filter = it },
                )
                ExploreUtilityPillsRow(
                    onAddUrl = { showAddSourceDialog = true },
                    onImport = { importOpmlLauncher.launch(arrayOf("*/*")) },
                    onExport = { showExportDialog = true },
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        } else {
            Spacer(modifier = Modifier.height(12.dp))
            ExploreSearchField(
                query = query,
                onQueryChange = { query = it },
                onClearSearch = {
                    query = ""
                    onClearSearch()
                },
                onSearch = { onSearch(query) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExploreFilterChipsRow(
                filter = filter,
                onFilterChange = { filter = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            ExploreUtilityPillsRow(
                onAddUrl = { showAddSourceDialog = true },
                onImport = { importOpmlLauncher.launch(arrayOf("*/*")) },
                onExport = { showExportDialog = true },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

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
                        text = stringResource(R.string.empty_search_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.TextSecondary,
                    )
                    StudioUtilityPill(
                        label = stringResource(R.string.label_retry),
                        leadingIcon = Icons.Outlined.Refresh,
                        onClick = onRetry,
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = if (isLandscape) {
                        Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxWidth()
                    } else {
                        Modifier.fillMaxSize()
                    },
                    contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
                ) {
                    if (visiblePodcasts.isNotEmpty()) {
                        item(key = "hdr_podcasts") {
                            StudioSectionLabel(
                                text = stringResource(
                                    if (query.isBlank()) R.string.section_recommended_podcasts else R.string.section_podcasts,
                                ),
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
                                text = stringResource(
                                    if (query.isBlank()) R.string.section_popular_radios else R.string.section_live_radio,
                                ),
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
private fun CompactLandscapeSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(StudioColors.Surface)
            .border(1.dp, StudioColors.Border, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = StudioColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_placeholder),
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = StudioColors.TextPrimary),
                cursorBrush = SolidColor(StudioColors.Amber),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_clear_search),
                tint = StudioColors.TextSecondary,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onClearSearch),
            )
        }
    }
}

@Composable
private fun ExploreSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
            Text(
                text = stringResource(R.string.search_placeholder),
                color = StudioColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
                IconButton(onClick = onClearSearch) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_clear_search),
                        tint = StudioColors.TextSecondary,
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier,
    )
}

@Composable
private fun ExploreFilterChipsRow(
    filter: ExploreFilter,
    onFilterChange: (ExploreFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioPillChip(
            label = stringResource(R.string.filter_all),
            selected = filter == ExploreFilter.ALL,
            onClick = { onFilterChange(ExploreFilter.ALL) },
        )
        StudioPillChip(
            label = stringResource(R.string.filter_podcasts),
            selected = filter == ExploreFilter.PODCASTS,
            onClick = { onFilterChange(ExploreFilter.PODCASTS) },
        )
        StudioPillChip(
            label = stringResource(R.string.filter_radios),
            selected = filter == ExploreFilter.RADIO,
            onClick = { onFilterChange(ExploreFilter.RADIO) },
        )
    }
}

@Composable
private fun ExploreUtilityPillsRow(
    onAddUrl: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioUtilityPill(
            label = stringResource(R.string.action_add_url),
            leadingIcon = Icons.Outlined.RssFeed,
            onClick = onAddUrl,
        )
        StudioUtilityPill(
            label = stringResource(R.string.action_import),
            leadingIcon = Icons.Outlined.Download,
            onClick = onImport,
        )
        StudioUtilityPill(
            label = stringResource(R.string.action_export),
            leadingIcon = Icons.Outlined.Upload,
            onClick = onExport,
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
    var urlError by remember { mutableStateOf(false) }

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
                text = stringResource(R.string.dialog_add_source_title),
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
                        label = stringResource(R.string.source_type_podcast_rss),
                        selected = sourceType == AddSourceType.PODCAST,
                        onClick = {
                            sourceType = AddSourceType.PODCAST
                            urlError = false
                        },
                    )
                    StudioPillChip(
                        label = stringResource(R.string.source_type_radio_stream),
                        selected = sourceType == AddSourceType.RADIO,
                        onClick = {
                            sourceType = AddSourceType.RADIO
                            urlError = false
                        },
                    )
                }

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        if (urlError) urlError = false
                    },
                    placeholder = {
                        Text(
                            text = stringResource(
                                if (sourceType == AddSourceType.PODCAST) R.string.hint_rss_url else R.string.hint_stream_url,
                            ),
                            color = StudioColors.TextSecondary,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogFieldColors,
                    isError = urlError,
                    supportingText = if (urlError) {
                        { Text(stringResource(R.string.error_invalid_http_url)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (sourceType == AddSourceType.RADIO) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text(stringResource(R.string.hint_station_name_optional)) },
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
                        urlError = true
                        return@TextButton
                    }
                    when (sourceType) {
                        AddSourceType.PODCAST -> onAddPodcast(trimmedUrl)
                        AddSourceType.RADIO -> onAddRadio(nameInput.trim(), trimmedUrl)
                    }
                },
                colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.Amber),
            ) {
                Text(stringResource(R.string.label_add))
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
                text = stringResource(R.string.dialog_export_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            if (!hasSubscriptionsToExport) {
                Text(
                    text = stringResource(R.string.export_empty_message),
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
                            text = stringResource(R.string.export_save_downloads),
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
                            text = stringResource(R.string.export_share_file),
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
                            text = stringResource(R.string.export_choose_folder),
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
                    Text(stringResource(R.string.label_close))
                }
            }
        },
        dismissButton = if (hasSubscriptionsToExport) {
            {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
                    Text(stringResource(R.string.label_cancel))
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
            contentDescription = stringResource(
                if (isSubscribed) R.string.action_subscribed else R.string.action_subscribe,
            ),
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
                text = if (station.subtitle.isBlank()) {
                    stringResource(R.string.label_live_radio)
                } else {
                    station.subtitle
                },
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
                contentDescription = stringResource(R.string.action_listen),
                onClick = onPlay,
            )
            StudioCircularIconButton(
                icon = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = stringResource(
                    if (isSubscribed) R.string.action_unsubscribe else R.string.action_subscribe,
                ),
                onClick = onToggleSubscription,
                active = isSubscribed,
            )
        }
    }
}
