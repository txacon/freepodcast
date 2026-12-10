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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.core.text.HtmlCompat
import com.freepodcast.R
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale

enum class ExploreFilter {
    ALL,
    PODCASTS,
    RADIO,
}

enum class PodcastQuickFilter {
    TOP,
    LOCAL,
    TECH,
    NEWS,
    COMEDY,
    HISTORY,
    SCIENCE,
    SOCIETY,
}

enum class RadioQuickFilter {
    TOP,
    LOCAL,
    NEWS,
    MUSIC,
    JAZZ,
    ELECTRONIC,
    CLASSICAL,
    ROCK,
}

private enum class AddSourceType {
    PODCAST,
    RADIO,
}

@Composable
fun ExploreScreen(
    query: String,
    filter: ExploreFilter,
    selectedPodcastFilter: PodcastQuickFilter,
    selectedRadioFilter: RadioQuickFilter,
    results: UnifiedSearchResult,
    subscribedUrls: Set<String>,
    isSearching: Boolean,
    isSubscribing: Boolean,
    hasSubscriptionsToExport: Boolean,
    previewPodcast: PodcastSearchResult?,
    previewFeed: ParsedFeed?,
    isLoadingPreview: Boolean,
    previewError: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ExploreFilter) -> Unit,
    onSelectPodcastFilter: (PodcastQuickFilter) -> Unit,
    onSelectRadioFilter: (RadioQuickFilter) -> Unit,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onRetry: () -> Unit,
    onOpenPodcastPreview: (PodcastSearchResult) -> Unit,
    onDismissPodcastPreview: () -> Unit,
    onRetryPodcastPreview: () -> Unit,
    onPlayPreviewEpisode: (ParsedEpisode, showTitle: String, fallbackArtworkUrl: String?) -> Unit,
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
                    onQueryChange = onQueryChange,
                    onClearSearch = onClearSearch,
                    onSearch = { onSearch(query) },
                    modifier = Modifier.weight(1f),
                )
                ExploreFilterChipsRow(
                    filter = filter,
                    onFilterChange = onFilterChange,
                )
                ExploreUtilityPillsRow(
                    onAddUrl = { showAddSourceDialog = true },
                    onImport = { importOpmlLauncher.launch(arrayOf("*/*")) },
                    onExport = { showExportDialog = true },
                )
            }
            if (filter == ExploreFilter.PODCASTS) {
                Spacer(modifier = Modifier.height(6.dp))
                PodcastQuickFilterRow(
                    selected = selectedPodcastFilter,
                    onSelect = onSelectPodcastFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (filter == ExploreFilter.RADIO) {
                Spacer(modifier = Modifier.height(6.dp))
                RadioQuickFilterRow(
                    selected = selectedRadioFilter,
                    onSelect = onSelectRadioFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        } else {
            Spacer(modifier = Modifier.height(12.dp))
            ExploreSearchField(
                query = query,
                onQueryChange = onQueryChange,
                onClearSearch = onClearSearch,
                onSearch = { onSearch(query) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExploreFilterChipsRow(
                filter = filter,
                onFilterChange = onFilterChange,
                modifier = Modifier.fillMaxWidth(),
            )
            if (filter == ExploreFilter.PODCASTS) {
                Spacer(modifier = Modifier.height(8.dp))
                PodcastQuickFilterRow(
                    selected = selectedPodcastFilter,
                    onSelect = onSelectPodcastFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (filter == ExploreFilter.RADIO) {
                Spacer(modifier = Modifier.height(8.dp))
                RadioQuickFilterRow(
                    selected = selectedRadioFilter,
                    onSelect = onSelectRadioFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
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
                                onOpenPreview = { onOpenPodcastPreview(podcast) },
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

    if (previewPodcast != null) {
        PodcastPreviewSheet(
            podcast = previewPodcast,
            feed = previewFeed,
            isLoading = isLoadingPreview,
            hasError = previewError,
            isSubscribed = previewPodcast.feedUrl in subscribedUrls,
            isSubscribing = isSubscribing,
            onDismiss = onDismissPodcastPreview,
            onRetry = onRetryPodcastPreview,
            onSubscribe = { onSubscribePodcast(previewPodcast) },
            onPlayEpisode = { episode ->
                val showTitle = previewFeed?.title?.takeIf { it.isNotBlank() } ?: previewPodcast.title
                val fallbackArt = previewFeed?.artworkUrl ?: previewPodcast.artworkUrl
                onPlayPreviewEpisode(episode, showTitle, fallbackArt)
            },
        )
    }
}

@Composable
private fun PodcastQuickFilterRow(
    selected: PodcastQuickFilter,
    onSelect: (PodcastQuickFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioPillChip(
            label = stringResource(R.string.podcast_filter_top),
            selected = selected == PodcastQuickFilter.TOP,
            onClick = { onSelect(PodcastQuickFilter.TOP) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_filter_local),
            selected = selected == PodcastQuickFilter.LOCAL,
            onClick = { onSelect(PodcastQuickFilter.LOCAL) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_tech),
            selected = selected == PodcastQuickFilter.TECH,
            onClick = { onSelect(PodcastQuickFilter.TECH) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_news),
            selected = selected == PodcastQuickFilter.NEWS,
            onClick = { onSelect(PodcastQuickFilter.NEWS) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_comedy),
            selected = selected == PodcastQuickFilter.COMEDY,
            onClick = { onSelect(PodcastQuickFilter.COMEDY) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_history),
            selected = selected == PodcastQuickFilter.HISTORY,
            onClick = { onSelect(PodcastQuickFilter.HISTORY) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_science),
            selected = selected == PodcastQuickFilter.SCIENCE,
            onClick = { onSelect(PodcastQuickFilter.SCIENCE) },
        )
        StudioPillChip(
            label = stringResource(R.string.podcast_tag_society),
            selected = selected == PodcastQuickFilter.SOCIETY,
            onClick = { onSelect(PodcastQuickFilter.SOCIETY) },
        )
    }
}

@Composable
private fun RadioQuickFilterRow(
    selected: RadioQuickFilter,
    onSelect: (RadioQuickFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioPillChip(
            label = stringResource(R.string.radio_filter_top),
            selected = selected == RadioQuickFilter.TOP,
            onClick = { onSelect(RadioQuickFilter.TOP) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_filter_my_country),
            selected = selected == RadioQuickFilter.LOCAL,
            onClick = { onSelect(RadioQuickFilter.LOCAL) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_news),
            selected = selected == RadioQuickFilter.NEWS,
            onClick = { onSelect(RadioQuickFilter.NEWS) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_music),
            selected = selected == RadioQuickFilter.MUSIC,
            onClick = { onSelect(RadioQuickFilter.MUSIC) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_jazz),
            selected = selected == RadioQuickFilter.JAZZ,
            onClick = { onSelect(RadioQuickFilter.JAZZ) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_electronic),
            selected = selected == RadioQuickFilter.ELECTRONIC,
            onClick = { onSelect(RadioQuickFilter.ELECTRONIC) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_classical),
            selected = selected == RadioQuickFilter.CLASSICAL,
            onClick = { onSelect(RadioQuickFilter.CLASSICAL) },
        )
        StudioPillChip(
            label = stringResource(R.string.radio_tag_rock),
            selected = selected == RadioQuickFilter.ROCK,
            onClick = { onSelect(RadioQuickFilter.ROCK) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PodcastPreviewSheet(
    podcast: PodcastSearchResult,
    feed: ParsedFeed?,
    isLoading: Boolean,
    hasError: Boolean,
    isSubscribed: Boolean,
    isSubscribing: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSubscribe: () -> Unit,
    onPlayEpisode: (ParsedEpisode) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val plainDescription = remember(feed?.description) {
        feed?.description
            ?.takeIf { it.isNotBlank() }
            ?.let {
                HtmlCompat.fromHtml(it, HtmlCompat.FROM_HTML_MODE_COMPACT)
                    .toString()
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .orEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Surface,
        contentColor = StudioColors.TextPrimary,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioArtworkBox(
                        artworkUrl = feed?.artworkUrl ?: podcast.artworkUrl,
                        contentDescription = podcast.title,
                        cornerRadius = 12.dp,
                        modifier = Modifier.size(60.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = feed?.title?.takeIf { it.isNotBlank() } ?: podcast.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val authorLabel = feed?.author?.takeIf { it.isNotBlank() } ?: podcast.subtitle
                        if (authorLabel.isNotBlank()) {
                            Text(
                                text = authorLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = onSubscribe,
                        enabled = !isSubscribed && !isSubscribing,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSubscribed) StudioColors.SurfaceElevated else StudioColors.Amber,
                            contentColor = if (isSubscribed) StudioColors.Amber else StudioColors.OnAmber,
                            disabledContainerColor = StudioColors.SurfaceElevated,
                            disabledContentColor = StudioColors.Amber,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isSubscribed) Icons.Outlined.Check else Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (isSubscribed) R.string.action_subscribed else R.string.action_subscribe,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                if (plainDescription.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = plainDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                StudioHairlineDivider()

                when {
                    isLoading -> {
                        LinearProgressIndicator(
                            color = StudioColors.Amber,
                            trackColor = StudioColors.Divider,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.preview_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                            )
                        }
                    }
                    hasError -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.preview_error),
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
                    feed != null && feed.episodes.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.preview_no_episodes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioColors.TextSecondary,
                            )
                        }
                    }
                    feed != null -> {
                        StudioSectionLabel(
                            text = stringResource(R.string.preview_episodes_count, feed.episodes.size),
                            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            itemsIndexed(
                                items = feed.episodes,
                                key = { index, ep -> "${ep.guid}_${ep.audioUrl}_$index" },
                            ) { index, ep ->
                                PreviewEpisodeRow(
                                    episode = ep,
                                    onPlay = { onPlayEpisode(ep) },
                                )
                                if (index < feed.episodes.lastIndex) {
                                    StudioHairlineDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewEpisodeRow(
    episode: ParsedEpisode,
    onPlay: () -> Unit,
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
                text = episode.title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (episode.durationMs > 0L) {
                val mins = (episode.durationMs / 60_000L).toInt().coerceAtLeast(1)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.meta_minutes, mins),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        StudioCircularIconButton(
            icon = Icons.Outlined.PlayArrow,
            contentDescription = stringResource(R.string.action_play),
            onClick = onPlay,
            active = true,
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
    onOpenPreview: () -> Unit,
    onSubscribe: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPreview)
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
