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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import com.freepodcast.R
import com.freepodcast.core.security.FeedAuthCredential
import com.freepodcast.core.security.FeedAuthType
import com.freepodcast.data.remote.directory.SourceLoadStage
import com.freepodcast.data.remote.directory.UnifiedSearchResult
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioAudioQuality
import com.freepodcast.domain.model.RadioQualityFilter
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.domain.model.matchesQuality
import com.freepodcast.ui.components.ContentLanguagesDialog
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.components.formatCompactEpisodeDate
import com.freepodcast.ui.components.studioHorizontalFadeEdge
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale

enum class ExploreFilter {
    ALL,
    PODCASTS,
    RADIO,
    AUDIOBOOKS,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(
    query: String,
    filter: ExploreFilter,
    selectedPodcastFilter: PodcastQuickFilter,
    selectedRadioFilter: RadioQuickFilter,
    selectedRadioQuality: RadioQualityFilter,
    selectedContentLanguages: Set<String>,
    isUsingAllLanguagesTemp: Boolean,
    results: UnifiedSearchResult,
    subscribedUrls: Set<String>,
    isSearching: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    pendingSources: List<SourceLoadStage>,
    isShowingCachedCatalog: Boolean,
    isSubscribing: Boolean,
    hasSubscriptionsToExport: Boolean,
    privatePodcastCount: Int,
    previewPodcast: PodcastSearchResult?,
    previewAudiobook: AudiobookSearchResult?,
    previewFeed: ParsedFeed?,
    isLoadingPreview: Boolean,
    canLoadMorePreviewEpisodes: Boolean,
    previewError: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ExploreFilter) -> Unit,
    onSelectPodcastFilter: (PodcastQuickFilter) -> Unit,
    onSelectRadioFilter: (RadioQuickFilter) -> Unit,
    onSelectRadioQuality: (RadioQualityFilter) -> Unit,
    onUpdateContentLanguages: (Set<String>) -> Unit,
    onSearchAllLanguagesTemp: () -> Unit,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPodcastPreview: (PodcastSearchResult) -> Unit,
    onOpenAudiobookPreview: (AudiobookSearchResult) -> Unit,
    onDismissPodcastPreview: () -> Unit,
    onRetryPodcastPreview: () -> Unit,
    onLoadMorePreviewEpisodes: () -> Unit,
    onPlayPreviewEpisode: (ParsedEpisode, showTitle: String, fallbackArtworkUrl: String?) -> Unit,
    onSubscribePodcast: (PodcastSearchResult) -> Unit,
    onSubscribeAudiobook: (AudiobookSearchResult) -> Unit,
    onPlayRadio: (RadioStationResult) -> Unit,
    onToggleRadioSubscription: (RadioStationResult) -> Unit,
    onAddRssUrl: (String, FeedAuthCredential?) -> Unit,
    onAddManualRadio: (title: String, streamUrl: String) -> Unit,
    onImportOpml: (android.net.Uri) -> Unit,
    onExportOpmlToDownloads: (includePrivate: Boolean) -> Unit,
    onShareOpml: (includePrivate: Boolean) -> Unit,
    onExportOpmlSaf: (android.net.Uri, includePrivate: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddSourceDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showContentLanguagesDialog by remember { mutableStateOf(false) }
    var pendingExportIncludePrivate by remember { mutableStateOf(false) }

    val importOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportOpml) }

    val exportOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml"),
    ) { uri -> uri?.let { onExportOpmlSaf(it, pendingExportIncludePrivate) } }

    val visiblePodcasts = remember(results.podcasts, filter) {
        if (filter == ExploreFilter.ALL || filter == ExploreFilter.PODCASTS) results.podcasts else emptyList()
    }
    val visibleStations = remember(results.stations, filter, selectedRadioQuality) {
        if (filter == ExploreFilter.ALL || filter == ExploreFilter.RADIO) {
            results.stations.filter { it.matchesQuality(selectedRadioQuality) }
        } else {
            emptyList()
        }
    }
    val visibleAudiobooks = remember(results.audiobooks, filter) {
        if (filter == ExploreFilter.ALL || filter == ExploreFilter.AUDIOBOOKS) results.audiobooks else emptyList()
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
                    selectedContentLanguages = selectedContentLanguages,
                    isUsingAllLanguagesTemp = isUsingAllLanguagesTemp,
                    onOpenLanguageDialog = { showContentLanguagesDialog = true },
                )
                ExploreUtilityPillsRow(
                    onAddUrl = { showAddSourceDialog = true },
                    onImport = { importOpmlLauncher.launch(arrayOf("*/*")) },
                    onExport = { showExportDialog = true },
                )
            }
            ExploreCategorySubFilterRow(
                filter = filter,
                selectedPodcastFilter = selectedPodcastFilter,
                selectedRadioFilter = selectedRadioFilter,
                selectedRadioQuality = selectedRadioQuality,
                onSelectPodcastFilter = onSelectPodcastFilter,
                onSelectRadioFilter = onSelectRadioFilter,
                onSelectRadioQuality = onSelectRadioQuality,
                topSpacing = 6.dp,
            )
            Spacer(modifier = Modifier.height(6.dp))
        } else {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExploreSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onClearSearch = onClearSearch,
                    onSearch = { onSearch(query) },
                    modifier = Modifier.weight(1f),
                )
                ExploreSourcesMenuButton(
                    languageSummary = formatCompactLanguageBadge(
                        selectedContentLanguages = selectedContentLanguages,
                        isUsingAllLanguagesTemp = isUsingAllLanguagesTemp,
                        allLabel = stringResource(R.string.content_languages_all_short),
                    ),
                    hasLanguageFilter = selectedContentLanguages.isNotEmpty() && !isUsingAllLanguagesTemp,
                    onOpenLanguageDialog = { showContentLanguagesDialog = true },
                    onAddUrl = { showAddSourceDialog = true },
                    onImport = { importOpmlLauncher.launch(arrayOf("*/*")) },
                    onExport = { showExportDialog = true },
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            ExploreFilterChipsRow(
                filter = filter,
                onFilterChange = onFilterChange,
                selectedContentLanguages = selectedContentLanguages,
                isUsingAllLanguagesTemp = isUsingAllLanguagesTemp,
                onOpenLanguageDialog = { showContentLanguagesDialog = true },
                showLanguagePill = false,
                modifier = Modifier.fillMaxWidth(),
            )
            ExploreCategorySubFilterRow(
                filter = filter,
                selectedPodcastFilter = selectedPodcastFilter,
                selectedRadioFilter = selectedRadioFilter,
                selectedRadioQuality = selectedRadioQuality,
                onSelectPodcastFilter = onSelectPodcastFilter,
                onSelectRadioFilter = onSelectRadioFilter,
                onSelectRadioQuality = onSelectRadioQuality,
                topSpacing = 8.dp,
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        StudioHairlineDivider()

        if (isSearching || isSubscribing || isLoadingMore || pendingSources.isNotEmpty()) {
            LinearProgressIndicator(
                color = StudioColors.Amber,
                trackColor = StudioColors.Divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        if (isUsingAllLanguagesTemp) {
            Text(
                text = stringResource(R.string.explore_showing_all_languages_temp),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.Amber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp),
            )
        }

        if (pendingSources.isNotEmpty()) {
            val sourceNames = remember(pendingSources) {
                pendingSources.joinToString(", ") { it.readableName() }
            }
            Text(
                text = stringResource(
                    if (isShowingCachedCatalog) {
                        R.string.explore_cached_refreshing
                    } else {
                        R.string.explore_loading_sources
                    },
                    sourceNames,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp),
            )
        }

        if (!isSearching &&
            pendingSources.isEmpty() &&
            visiblePodcasts.isEmpty() &&
            visibleStations.isEmpty() &&
            visibleAudiobooks.isEmpty()
        ) {
            val hasActiveLanguageFilter =
                selectedContentLanguages.isNotEmpty() && !isUsingAllLanguagesTemp
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val formattedLanguages = remember(selectedContentLanguages) {
                        selectedContentLanguages.sorted().joinToString(", ") {
                            it.uppercase(Locale.ROOT)
                        }
                    }
                    Text(
                        text = if (hasActiveLanguageFilter) {
                            stringResource(
                                R.string.explore_empty_for_languages,
                                formattedLanguages,
                            )
                        } else {
                            stringResource(R.string.empty_search_results)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(
                            10.dp,
                            Alignment.CenterHorizontally,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasActiveLanguageFilter) {
                            StudioUtilityPill(
                                label = stringResource(R.string.explore_search_all_languages),
                                leadingIcon = StudioIcons.Language,
                                highlighted = true,
                                onClick = onSearchAllLanguagesTemp,
                            )
                        }
                        StudioUtilityPill(
                            label = stringResource(R.string.label_retry),
                            leadingIcon = Icons.Outlined.Refresh,
                            onClick = onRetry,
                        )
                    }
                }
            }
        } else {
            val listState = rememberLazyListState()
            var pullUpOffsetPx by remember { mutableFloatStateOf(0f) }
            val pullThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
            val currentIsLoadingMore by rememberUpdatedState(isLoadingMore)
            val currentCanLoadMore by rememberUpdatedState(canLoadMore)
            val currentOnLoadMore by rememberUpdatedState(onLoadMore)

            LaunchedEffect(isLoadingMore, canLoadMore) {
                if (isLoadingMore || !canLoadMore) {
                    pullUpOffsetPx = 0f
                }
            }

            val nestedScrollConnection = remember(listState, pullThresholdPx) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f && pullUpOffsetPx > 0f) {
                            val next = (pullUpOffsetPx - available.y * 0.5f).coerceAtLeast(0f)
                            val consumedY = (pullUpOffsetPx - next) * 2f
                            pullUpOffsetPx = next
                            return Offset(0f, consumedY)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source == NestedScrollSource.UserInput &&
                            !currentIsLoadingMore &&
                            currentCanLoadMore &&
                            !listState.canScrollForward
                        ) {
                            if (available.y < 0f) {
                                pullUpOffsetPx = (pullUpOffsetPx + (-available.y) * 0.5f)
                                    .coerceIn(0f, pullThresholdPx * 1.4f)
                                return Offset(0f, available.y)
                            } else if (available.y > 0f && pullUpOffsetPx > 0f) {
                                pullUpOffsetPx = (pullUpOffsetPx - available.y * 0.5f).coerceAtLeast(0f)
                                return Offset(0f, available.y)
                            }
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (pullUpOffsetPx >= pullThresholdPx &&
                            currentCanLoadMore &&
                            !currentIsLoadingMore
                        ) {
                            currentOnLoadMore()
                        }
                        pullUpOffsetPx = 0f
                        return Velocity.Zero
                    }

                    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                        if (pullUpOffsetPx >= pullThresholdPx &&
                            currentCanLoadMore &&
                            !currentIsLoadingMore
                        ) {
                            currentOnLoadMore()
                        }
                        pullUpOffsetPx = 0f
                        return Velocity.Zero
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    state = listState,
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
                        item(key = "hdr_podcasts", contentType = "section_header") {
                            StudioSectionLabel(
                                text = stringResource(
                                    if (query.isBlank()) R.string.section_recommended_podcasts else R.string.section_podcasts,
                                ),
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                            )
                        }
                        itemsIndexed(
                            items = visiblePodcasts,
                            key = { _, it -> "pod_${it.feedUrl}" },
                            contentType = { _, _ -> "podcast_row" },
                        ) { index, podcast ->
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
                        item(key = "hdr_radios", contentType = "section_header") {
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
                        itemsIndexed(
                            items = visibleStations,
                            key = { _, it -> "rad_${it.streamUrl}" },
                            contentType = { _, _ -> "radio_row" },
                        ) { index, station ->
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

                    if (visibleAudiobooks.isNotEmpty()) {
                        item(key = "hdr_audiobooks", contentType = "section_header") {
                            StudioSectionLabel(
                                text = stringResource(R.string.section_audiobooks),
                                modifier = Modifier.padding(
                                    top = if (visiblePodcasts.isNotEmpty() || visibleStations.isNotEmpty()) 14.dp else 4.dp,
                                    bottom = 4.dp,
                                ),
                            )
                        }
                        itemsIndexed(
                            items = visibleAudiobooks,
                            key = { index, it -> "book_${it.feedUrl}_${it.archiveIdentifier.orEmpty()}_$index" },
                            contentType = { _, _ -> "audiobook_row" },
                        ) { index, book ->
                            AudiobookResultRow(
                                book = book,
                                isSubscribed = book.feedUrl in subscribedUrls,
                                onOpenPreview = { onOpenAudiobookPreview(book) },
                                onSubscribe = { onSubscribeAudiobook(book) },
                            )
                            if (index < visibleAudiobooks.lastIndex) {
                                StudioHairlineDivider()
                            }
                        }
                    }

                    val hasVisibleItems = visiblePodcasts.isNotEmpty() ||
                        visibleStations.isNotEmpty() ||
                        visibleAudiobooks.isNotEmpty()
                    if (hasVisibleItems) {
                        item(key = "explore_load_more_footer", contentType = "load_more_footer") {
                            ExploreLoadMoreFooter(
                                isLoadingMore = isLoadingMore,
                                canLoadMore = canLoadMore,
                                pullProgress = (pullUpOffsetPx / pullThresholdPx).coerceIn(0f, 1f),
                                isReadyToRelease = pullUpOffsetPx >= pullThresholdPx,
                                onLoadMore = onLoadMore,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSourceDialog) {
        AddSourceDialog(
            onDismiss = { showAddSourceDialog = false },
            onAddPodcast = { url, credential ->
                onAddRssUrl(url, credential)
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
            privatePodcastCount = privatePodcastCount,
            onDismiss = { showExportDialog = false },
            onExportToDownloads = { includePrivate ->
                onExportOpmlToDownloads(includePrivate)
                showExportDialog = false
            },
            onShareOpml = { includePrivate ->
                onShareOpml(includePrivate)
                showExportDialog = false
            },
            onChooseFolder = { includePrivate ->
                pendingExportIncludePrivate = includePrivate
                exportOpmlLauncher.launch("freepodcast.opml")
                showExportDialog = false
            },
        )
    }

    if (showContentLanguagesDialog) {
        ContentLanguagesDialog(
            selectedLanguages = selectedContentLanguages,
            onDismiss = { showContentLanguagesDialog = false },
            onApply = onUpdateContentLanguages,
        )
    }

    val activePreview = previewPodcast ?: previewAudiobook
    if (activePreview != null) {
        val isAudiobook = previewPodcast == null && previewAudiobook != null
        val previewFeedUrl = previewPodcast?.feedUrl ?: previewAudiobook?.feedUrl.orEmpty()
        PodcastPreviewSheet(
            title = activePreview.title,
            subtitle = activePreview.subtitle,
            artworkUrl = activePreview.artworkUrl,
            isAudiobook = isAudiobook,
            feed = previewFeed,
            isLoading = isLoadingPreview,
            hasError = previewError,
            isSubscribed = previewFeedUrl in subscribedUrls,
            isSubscribing = isSubscribing,
            canLoadMoreEpisodes = !isAudiobook && canLoadMorePreviewEpisodes,
            onLoadMoreEpisodes = onLoadMorePreviewEpisodes,
            onDismiss = onDismissPodcastPreview,
            onRetry = onRetryPodcastPreview,
            onSubscribe = {
                if (previewPodcast != null) {
                    onSubscribePodcast(previewPodcast)
                } else if (previewAudiobook != null) {
                    onSubscribeAudiobook(previewAudiobook)
                }
            },
            onPlayEpisode = { episode ->
                val showTitle = previewFeed?.title?.takeIf { it.isNotBlank() } ?: activePreview.title
                val fallbackArt = previewFeed?.artworkUrl ?: activePreview.artworkUrl
                onPlayPreviewEpisode(episode, showTitle, fallbackArt)
            },
        )
    }
}

@Composable
private fun ExploreLoadMoreFooter(
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    pullProgress: Float,
    isReadyToRelease: Boolean,
    onLoadMore: () -> Unit,
) {
    when {
        isLoadingMore -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = StudioColors.Amber,
                )
                Text(
                    text = stringResource(R.string.explore_loading_more),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.TextSecondary,
                )
            }
        }
        canLoadMore -> {
            Surface(
                onClick = onLoadMore,
                color = StudioColors.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (isReadyToRelease) StudioColors.Amber else StudioColors.Border,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (pullProgress > 0f) {
                        LinearProgressIndicator(
                            progress = { pullProgress },
                            color = StudioColors.Amber,
                            trackColor = StudioColors.Divider,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(CircleShape),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    Text(
                        text = stringResource(
                            if (isReadyToRelease) {
                                R.string.explore_release_to_load_more
                            } else {
                                R.string.explore_pull_to_load_more
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isReadyToRelease) StudioColors.Amber else StudioColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        else -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.explore_no_more_results),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun SourceLoadStage.readableName(): String = when (this) {
    SourceLoadStage.APPLE_PODCASTS -> "Apple Podcasts"
    SourceLoadStage.ITUNES -> "iTunes"
    SourceLoadStage.FYYD -> "fyyd"
    SourceLoadStage.GPODDER -> "gPodder"
    SourceLoadStage.RADIO_BROWSER -> "Radio-Browser"
    SourceLoadStage.SOMAFM -> "SomaFM"
    SourceLoadStage.RADIO_GARDEN -> "Radio Garden"
    SourceLoadStage.LIBRIVOX -> "LibriVox"
    SourceLoadStage.INTERNET_ARCHIVE -> "Internet Archive"
}

@Composable
private fun ExploreSourcesMenuButton(
    languageSummary: String,
    hasLanguageFilter: Boolean,
    onOpenLanguageDialog: () -> Unit,
    onAddUrl: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        StudioCircularIconButton(
            icon = Icons.Outlined.MoreVert,
            contentDescription = stringResource(R.string.action_sources_menu),
            onClick = { menuExpanded = true },
            size = 42.dp,
            iconSize = 20.dp,
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = StudioColors.SurfaceElevated,
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "${stringResource(R.string.content_languages_title)} ($languageSummary)",
                        color = StudioColors.TextPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = StudioIcons.Language,
                        contentDescription = null,
                        tint = if (hasLanguageFilter) StudioColors.Amber else StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onOpenLanguageDialog()
                },
            )
            StudioHairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_add_url)) },
                leadingIcon = {
                    Icon(
                        imageVector = StudioIcons.RssFeed,
                        contentDescription = null,
                        tint = StudioColors.Amber,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onAddUrl()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_import)) },
                leadingIcon = {
                    Icon(
                        imageVector = StudioIcons.Download,
                        contentDescription = null,
                        tint = StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onImport()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_export)) },
                leadingIcon = {
                    Icon(
                        imageVector = StudioIcons.Upload,
                        contentDescription = null,
                        tint = StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onExport()
                },
            )
        }
    }
}

@Composable
private fun ExploreCategorySubFilterRow(
    filter: ExploreFilter,
    selectedPodcastFilter: PodcastQuickFilter,
    selectedRadioFilter: RadioQuickFilter,
    selectedRadioQuality: RadioQualityFilter,
    onSelectPodcastFilter: (PodcastQuickFilter) -> Unit,
    onSelectRadioFilter: (RadioQuickFilter) -> Unit,
    onSelectRadioQuality: (RadioQualityFilter) -> Unit,
    topSpacing: Dp,
) {
    when (filter) {
        ExploreFilter.PODCASTS -> {
            Spacer(modifier = Modifier.height(topSpacing))
            PodcastQuickFilterRow(
                selected = selectedPodcastFilter,
                onSelect = onSelectPodcastFilter,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ExploreFilter.RADIO -> {
            Spacer(modifier = Modifier.height(topSpacing))
            RadioQuickFilterRow(
                selected = selectedRadioFilter,
                selectedQuality = selectedRadioQuality,
                onSelect = onSelectRadioFilter,
                onSelectQuality = onSelectRadioQuality,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ExploreFilter.ALL, ExploreFilter.AUDIOBOOKS -> Unit
    }
}

@Composable
private fun PodcastQuickFilterRow(
    selected: PodcastQuickFilter,
    onSelect: (PodcastQuickFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background

    Row(
        modifier = modifier
            .studioHorizontalFadeEdge(scrollState, backgroundColor)
            .horizontalScroll(scrollState),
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
    selectedQuality: RadioQualityFilter,
    onSelect: (RadioQuickFilter) -> Unit,
    onSelectQuality: (RadioQualityFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    var qualityMenuExpanded by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background

    Row(
        modifier = modifier
            .studioHorizontalFadeEdge(scrollState, backgroundColor)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            StudioPillChip(
                label = stringResource(selectedQuality.labelRes()),
                selected = selectedQuality != RadioQualityFilter.ALL,
                onClick = { qualityMenuExpanded = true },
            )
            DropdownMenu(
                expanded = qualityMenuExpanded,
                onDismissRequest = { qualityMenuExpanded = false },
                containerColor = StudioColors.SurfaceElevated,
            ) {
                RadioQualityFilter.entries.forEach { quality ->
                    val isCurrent = quality == selectedQuality
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(quality.labelRes()),
                                color = if (isCurrent) StudioColors.Amber else StudioColors.TextPrimary,
                            )
                        },
                        trailingIcon = if (isCurrent) {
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
                            qualityMenuExpanded = false
                            onSelectQuality(quality)
                        },
                    )
                }
            }
        }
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

private fun RadioQualityFilter.labelRes(): Int = when (this) {
    RadioQualityFilter.ALL -> R.string.radio_quality_all
    RadioQualityFilter.HQ_128 -> R.string.radio_quality_hq
    RadioQualityFilter.HIFI_192 -> R.string.radio_quality_hifi
    RadioQualityFilter.MODERN_CODEC -> R.string.radio_quality_modern
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PodcastPreviewSheet(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    isAudiobook: Boolean,
    feed: ParsedFeed?,
    isLoading: Boolean,
    hasError: Boolean,
    isSubscribed: Boolean,
    isSubscribing: Boolean,
    canLoadMoreEpisodes: Boolean,
    onLoadMoreEpisodes: () -> Unit,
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
                        artworkUrl = feed?.artworkUrl ?: artworkUrl,
                        contentDescription = title,
                        fallbackIcon = if (isAudiobook) StudioIcons.MenuBook else StudioIcons.Radio,
                        cornerRadius = 12.dp,
                        fallbackIconSize = 22.dp,
                        decodeSizePx = 220,
                        modifier = Modifier.size(60.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = feed?.title?.takeIf { it.isNotBlank() } ?: title,
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val authorLabel = feed?.author?.takeIf { it.isNotBlank() } ?: subtitle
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

                if (isLoading && feed != null) {
                    LinearProgressIndicator(
                        color = StudioColors.Amber,
                        trackColor = StudioColors.Divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }

                when {
                    isLoading && feed == null -> {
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
                            text = stringResource(
                                if (isAudiobook) R.string.audiobook_chapters_count else R.string.preview_episodes_count,
                                feed.episodes.size,
                            ),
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
                                contentType = { _, _ -> "preview_episode_row" },
                            ) { index, ep ->
                                PreviewEpisodeRow(
                                    episode = ep,
                                    onPlay = { onPlayEpisode(ep) },
                                )
                                if (index < feed.episodes.lastIndex) {
                                    StudioHairlineDivider()
                                }
                            }
                            if (canLoadMoreEpisodes && !isLoading) {
                                item(key = "preview_load_more_episodes", contentType = "preview_load_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TextButton(onClick = onLoadMoreEpisodes) {
                                            Text(
                                                text = stringResource(R.string.preview_load_more_episodes),
                                                color = StudioColors.Amber,
                                            )
                                        }
                                    }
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
    val dateLabel = formatCompactEpisodeDate(episode.publishedAt).takeIf { it.isNotEmpty() }
    val durationLabel = if (episode.durationMs > 0L) {
        val mins = (episode.durationMs / 60_000L).toInt().coerceAtLeast(1)
        stringResource(R.string.meta_minutes, mins)
    } else {
        null
    }
    val metaLine = remember(dateLabel, durationLabel) {
        listOfNotNull(dateLabel, durationLabel).joinToString(" · ")
    }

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
            if (metaLine.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

private fun formatCompactLanguageBadge(
    selectedContentLanguages: Set<String>,
    isUsingAllLanguagesTemp: Boolean,
    allLabel: String,
): String {
    if (selectedContentLanguages.isEmpty() || isUsingAllLanguagesTemp) return allLabel
    val sorted = selectedContentLanguages.sorted()
    val head = sorted.take(2).joinToString("·") { it.uppercase(Locale.ROOT) }
    return if (sorted.size > 2) "$head+${sorted.size - 2}" else head
}

@Composable
private fun ExploreFilterChipsRow(
    filter: ExploreFilter,
    onFilterChange: (ExploreFilter) -> Unit,
    selectedContentLanguages: Set<String>,
    isUsingAllLanguagesTemp: Boolean,
    onOpenLanguageDialog: () -> Unit,
    showLanguagePill: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val allLanguagesShortLabel = stringResource(R.string.content_languages_all_short)
    val languageChipLabel = remember(
        showLanguagePill,
        selectedContentLanguages,
        isUsingAllLanguagesTemp,
        allLanguagesShortLabel,
    ) {
        if (showLanguagePill) {
            formatCompactLanguageBadge(
                selectedContentLanguages = selectedContentLanguages,
                isUsingAllLanguagesTemp = isUsingAllLanguagesTemp,
                allLabel = allLanguagesShortLabel,
            )
        } else {
            ""
        }
    }

    val scrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background

    Row(
        modifier = modifier
            .studioHorizontalFadeEdge(scrollState, backgroundColor)
            .horizontalScroll(scrollState),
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
        StudioPillChip(
            label = stringResource(R.string.filter_audiobooks),
            selected = filter == ExploreFilter.AUDIOBOOKS,
            onClick = { onFilterChange(ExploreFilter.AUDIOBOOKS) },
        )
        if (showLanguagePill) {
            StudioUtilityPill(
                label = languageChipLabel,
                leadingIcon = StudioIcons.Language,
                highlighted = selectedContentLanguages.isNotEmpty() && !isUsingAllLanguagesTemp,
                onClick = onOpenLanguageDialog,
            )
        }
    }
}

@Composable
private fun ExploreUtilityPillsRow(
    onAddUrl: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val backgroundColor = MaterialTheme.colorScheme.background

    Row(
        modifier = modifier
            .studioHorizontalFadeEdge(scrollState, backgroundColor)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioUtilityPill(
            label = stringResource(R.string.action_add_url),
            leadingIcon = StudioIcons.RssFeed,
            onClick = onAddUrl,
        )
        StudioUtilityPill(
            label = stringResource(R.string.action_import),
            leadingIcon = StudioIcons.Download,
            onClick = onImport,
        )
        StudioUtilityPill(
            label = stringResource(R.string.action_export),
            leadingIcon = StudioIcons.Upload,
            onClick = onExport,
        )
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onAddPodcast: (String, FeedAuthCredential?) -> Unit,
    onAddRadio: (title: String, streamUrl: String) -> Unit,
) {
    var sourceType by remember { mutableStateOf(AddSourceType.PODCAST) }
    var urlInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf(false) }
    var showAuthSection by remember { mutableStateOf(false) }
    var authType by remember { mutableStateOf(FeedAuthType.NONE) }
    var authUsername by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var authToken by remember { mutableStateOf("") }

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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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

                if (sourceType == AddSourceType.PODCAST) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showAuthSection = !showAuthSection }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = StudioIcons.Lock,
                            contentDescription = null,
                            tint = if (showAuthSection || authType != FeedAuthType.NONE) {
                                StudioColors.Amber
                            } else {
                                StudioColors.TextSecondary
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.private_feed_auth_toggle),
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextSecondary,
                        )
                    }

                    if (showAuthSection) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StudioPillChip(
                                label = stringResource(R.string.private_feed_auth_none),
                                selected = authType == FeedAuthType.NONE,
                                onClick = { authType = FeedAuthType.NONE },
                            )
                            StudioPillChip(
                                label = stringResource(R.string.private_feed_auth_basic),
                                selected = authType == FeedAuthType.BASIC,
                                onClick = { authType = FeedAuthType.BASIC },
                            )
                            StudioPillChip(
                                label = stringResource(R.string.private_feed_auth_bearer),
                                selected = authType == FeedAuthType.BEARER,
                                onClick = { authType = FeedAuthType.BEARER },
                            )
                        }

                        when (authType) {
                            FeedAuthType.NONE -> Unit
                            FeedAuthType.BASIC -> {
                                OutlinedTextField(
                                    value = authUsername,
                                    onValueChange = { authUsername = it },
                                    label = { Text(stringResource(R.string.hint_auth_username)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = dialogFieldColors,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = authPassword,
                                    onValueChange = { authPassword = it },
                                    label = { Text(stringResource(R.string.hint_auth_password)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = dialogFieldColors,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            FeedAuthType.BEARER -> {
                                OutlinedTextField(
                                    value = authToken,
                                    onValueChange = { authToken = it },
                                    label = { Text(stringResource(R.string.hint_auth_bearer)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = dialogFieldColors,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.private_feed_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                    }
                } else {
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
                        AddSourceType.PODCAST -> {
                            val credential = when (authType) {
                                FeedAuthType.NONE -> null
                                FeedAuthType.BASIC -> {
                                    val user = authUsername.trim()
                                    if (user.isBlank() && authPassword.isBlank()) {
                                        null
                                    } else {
                                        FeedAuthCredential(
                                            type = FeedAuthType.BASIC,
                                            username = user,
                                            secret = authPassword,
                                        )
                                    }
                                }
                                FeedAuthType.BEARER -> {
                                    val token = authToken.trim()
                                    if (token.isBlank()) {
                                        null
                                    } else {
                                        FeedAuthCredential(
                                            type = FeedAuthType.BEARER,
                                            secret = token,
                                        )
                                    }
                                }
                            }
                            onAddPodcast(trimmedUrl, credential)
                        }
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
    privatePodcastCount: Int,
    onDismiss: () -> Unit,
    onExportToDownloads: (includePrivate: Boolean) -> Unit,
    onShareOpml: (includePrivate: Boolean) -> Unit,
    onChooseFolder: (includePrivate: Boolean) -> Unit,
) {
    var includePrivate by remember { mutableStateOf(false) }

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
                    if (privatePodcastCount > 0) {
                        Text(
                            text = stringResource(R.string.opml_private_excluded_note, privatePodcastCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { includePrivate = !includePrivate }
                                .padding(vertical = 2.dp),
                        ) {
                            Checkbox(
                                checked = includePrivate,
                                onCheckedChange = { includePrivate = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = StudioColors.Amber,
                                    uncheckedColor = StudioColors.TextSecondary,
                                    checkmarkColor = StudioColors.OnAmber,
                                ),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.opml_include_private),
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                            )
                        }
                    }
                    Button(
                        onClick = { onExportToDownloads(includePrivate) },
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
                        onClick = { onShareOpml(includePrivate) },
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
                        onClick = { onChooseFolder(includePrivate) },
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
            decodeSizePx = 160,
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
    val qualityTag = remember(station.codec, station.bitrateKbps, station.isHls) {
        RadioAudioQuality.formatBadge(station.codec, station.bitrateKbps, station.isHls)
    }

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
            decodeSizePx = 160,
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (qualityTag != null) {
                    Surface(
                        color = StudioColors.SurfaceElevated,
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, StudioColors.Border),
                    ) {
                        Text(
                            text = qualityTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.TextSecondary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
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

@Composable
private fun AudiobookResultRow(
    book: AudiobookSearchResult,
    isSubscribed: Boolean,
    onOpenPreview: () -> Unit,
    onSubscribe: () -> Unit,
) {
    val metadata = remember(book.subtitle, book.language, book.totalTime) {
        listOfNotNull(
            book.subtitle.takeIf { it.isNotBlank() },
            book.language.takeIf { it.isNotBlank() },
            book.totalTime.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPreview)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioArtworkBox(
            artworkUrl = book.artworkUrl,
            contentDescription = book.title,
            fallbackIcon = StudioIcons.MenuBook,
            cornerRadius = 10.dp,
            fallbackIconSize = 22.dp,
            decodeSizePx = 160,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = metadata.ifBlank { stringResource(R.string.label_audiobook) },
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
