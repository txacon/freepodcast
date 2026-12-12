package com.freepodcast.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freepodcast.R
import com.freepodcast.core.diagnostics.UserErrorMapper
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.domain.model.ChapterTimeline
import com.freepodcast.domain.model.RadioAudioQuality
import com.freepodcast.domain.model.RadioQualityTier
import com.freepodcast.playback.LiveStreamMetadata
import com.freepodcast.playback.MediaSessionAccessPolicy
import com.freepodcast.playback.PlayerUiState
import com.freepodcast.playback.SleepTimerMode
import com.freepodcast.playback.SleepTimerPreferencePolicy
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.StudioLiveBadge
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.StudioSegmentedControl
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs

@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    positionMsFlow: StateFlow<Long>,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.hasMedia) return

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(
                horizontal = if (isLandscape) 16.dp else 12.dp,
                vertical = if (isLandscape) 3.dp else 8.dp,
            ),
    ) {
        Surface(
            onClick = onExpand,
            color = StudioColors.Surface,
            shape = RoundedCornerShape(if (isLandscape) 12.dp else 14.dp),
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isLandscape) 10.dp else 12.dp,
                            vertical = if (isLandscape) 3.dp else 10.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioArtworkBox(
                        artworkUrl = state.artworkUrl,
                        contentDescription = state.title,
                        cornerRadius = 8.dp,
                        fallbackIconSize = if (isLandscape) 16.dp else 20.dp,
                        decodeSizePx = 128,
                        modifier = Modifier.size(if (isLandscape) 32.dp else 40.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = StudioColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val liveBadge = stringResource(R.string.badge_live)
                        val subtitleText = when {
                            state.isLiveRadio && state.liveMetadata.nowPlaying.isNotBlank() ->
                                "$liveBadge · ${state.liveMetadata.nowPlaying}"
                            state.isLiveRadio ->
                                "$liveBadge · ${state.subtitle}"
                            else -> state.subtitle
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.isLiveRadio) StudioColors.Amber else StudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (state.isPlaying) StudioIcons.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(
                                if (state.isPlaying) R.string.action_pause else R.string.action_play,
                            ),
                            tint = StudioColors.TextPrimary,
                        )
                    }
                }
                if (state.isBuffering) {
                    LinearProgressIndicator(
                        color = StudioColors.Amber,
                        trackColor = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                } else if (!state.isLiveRadio && state.durationMs > 0L) {
                    MiniPlayerProgressBar(
                        durationMs = state.durationMs,
                        positionMsFlow = positionMsFlow,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    durationMs: Long,
    positionMsFlow: StateFlow<Long>,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val progress = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    LinearProgressIndicator(
        progress = { progress },
        color = StudioColors.Amber,
        trackColor = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
    )
}

@Composable
fun FullPlayerScreen(
    state: PlayerUiState,
    positionMsFlow: StateFlow<Long>,
    timerTickFlow: StateFlow<Long>,
    activeTab: Int,
    onActiveTabChange: (Int) -> Unit,
    queueItems: List<QueueEpisodeItem>,
    bookmarks: List<BookmarkEntity>,
    chapterTimeline: ChapterTimeline,
    skipSilenceEnabled: Boolean,
    voiceBoostEnabled: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit,
    onSetVoiceBoostEnabled: (Boolean) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onExtendSleepTimerMinutes: (Int) -> Unit = {},
    lastSleepTimerMinutes: Int = SleepTimerPreferencePolicy.DEFAULT_MINUTES,
    onPlayQueueAt: (Int) -> Unit,
    onResumeQueue: () -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Long, Int) -> Unit,
    onClearQueue: () -> Unit,
    onAddBookmark: (positionMs: Long, note: String) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onClearError: () -> Unit,
    seekBackSeconds: Int = 15,
    seekForwardSeconds: Int = 30,
    modifier: Modifier = Modifier,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioColors.OledBlack)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 20.dp,
                    vertical = if (isLandscape) 6.dp else 12.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val tabPlayerLabel = stringResource(R.string.tab_player)
            val tabQueueLabel = stringResource(R.string.tab_queue, queueItems.size)
            val tabInfoLabel = stringResource(R.string.tab_info)
            val tabLabels = remember(tabPlayerLabel, tabQueueLabel, tabInfoLabel) {
                listOf(tabPlayerLabel, tabQueueLabel, tabInfoLabel)
            }
            StudioSegmentedControl(
                labels = tabLabels,
                selectedIndex = activeTab,
                onSelect = onActiveTabChange,
                modifier = if (isLandscape) Modifier.widthIn(max = 520.dp) else Modifier.fillMaxWidth(),
            )
        }

        when (activeTab) {
            0 -> PlayerControlsPane(
                state = state,
                positionMsFlow = positionMsFlow,
                timerTickFlow = timerTickFlow,
                queueCount = queueItems.size,
                skipSilenceEnabled = skipSilenceEnabled,
                voiceBoostEnabled = voiceBoostEnabled,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBack = onSeekBack,
                onSeekForward = onSeekForward,
                onSeekTo = onSeekTo,
                onSetPlaybackSpeed = onSetPlaybackSpeed,
                onSetSkipSilenceEnabled = onSetSkipSilenceEnabled,
                onSetVoiceBoostEnabled = onSetVoiceBoostEnabled,
                onSetSleepTimerMinutes = onSetSleepTimerMinutes,
                onSetSleepTimerEndOfEpisode = onSetSleepTimerEndOfEpisode,
                onCancelSleepTimer = onCancelSleepTimer,
                onExtendSleepTimerMinutes = onExtendSleepTimerMinutes,
                lastSleepTimerMinutes = lastSleepTimerMinutes,
                onResumeQueue = onResumeQueue,
                onClearError = onClearError,
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
            )

            1 -> PlaybackQueuePane(
                state = state,
                queueItems = queueItems,
                onPlayQueueAt = onPlayQueueAt,
                onResumeQueue = onResumeQueue,
                onMoveQueueItem = onMoveQueueItem,
                onRemoveQueueItem = onRemoveQueueItem,
                onClearQueue = onClearQueue,
            )

            else -> UnifiedInfoPane(
                state = state,
                positionMsFlow = positionMsFlow,
                bookmarks = bookmarks,
                chapterTimeline = chapterTimeline,
                onSeekTo = onSeekTo,
                onAddBookmark = onAddBookmark,
                onDeleteBookmark = onDeleteBookmark,
            )
        }
    }
}

@Composable
private fun PlayerControlsPane(
    state: PlayerUiState,
    positionMsFlow: StateFlow<Long>,
    timerTickFlow: StateFlow<Long>,
    queueCount: Int,
    skipSilenceEnabled: Boolean,
    voiceBoostEnabled: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit,
    onSetVoiceBoostEnabled: (Boolean) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onExtendSleepTimerMinutes: (Int) -> Unit,
    lastSleepTimerMinutes: Int,
    onResumeQueue: () -> Unit,
    onClearError: () -> Unit,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
) {
    val playbackErrorText = state.errorKind?.let { stringResource(UserErrorMapper.messageRes(it)) }
        ?: state.errorMessage

    if (!state.hasMedia) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (playbackErrorText != null) {
                PlaybackErrorBanner(
                    message = playbackErrorText,
                    onRetry = {
                        onClearError()
                        onTogglePlayPause()
                    },
                    onDismiss = onClearError,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
            Text(
                text = stringResource(R.string.player_nothing_playing),
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextSecondary,
            )
            if (queueCount > 0) {
                Spacer(modifier = Modifier.height(16.dp))
                StudioUtilityPill(
                    label = stringResource(R.string.action_resume_queue_count, queueCount),
                    onClick = onResumeQueue,
                    highlighted = true,
                )
            }
        }
        return
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showTimerMenu by remember { mutableStateOf(false) }
    var isDragging by remember(state.episodeId) { mutableStateOf(false) }
    var dragPositionMs by remember(state.episodeId) { mutableLongStateOf(0L) }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                PlayerArtworkWithGlow(
                    artworkUrl = state.artworkUrl,
                    contentDescription = state.title,
                    cornerRadius = 16.dp,
                    fallbackIconSize = 48.dp,
                    modifier = Modifier
                        .fillMaxHeight(0.84f)
                        .aspectRatio(1f, matchHeightConstraintsFirst = true),
                )
            }

            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (playbackErrorText != null) {
                    PlaybackErrorBanner(
                        message = playbackErrorText,
                        onRetry = {
                            onClearError()
                            onTogglePlayPause()
                        },
                        onDismiss = onClearError,
                    )
                }

                PlayerTrackMetadata(state = state)

                PlayerProgressOrLiveBadge(
                    state = state,
                    positionMsFlow = positionMsFlow,
                    isDragging = isDragging,
                    dragPositionMs = dragPositionMs,
                    onDragChange = { pos ->
                        isDragging = true
                        dragPositionMs = pos
                    },
                    onDragFinished = {
                        isDragging = false
                        onSeekTo(dragPositionMs)
                    },
                )

                PlayerTransportControls(
                    state = state,
                    playButtonSize = 56.dp,
                    playIconSize = 28.dp,
                    seekButtonSize = 44.dp,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekBack = onSeekBack,
                    onSeekForward = onSeekForward,
                    seekBackSeconds = seekBackSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                )

                PlayerUtilityPills(
                    state = state,
                    timerTickFlow = timerTickFlow,
                    showTimerMenu = showTimerMenu,
                    onShowTimerMenuChange = { showTimerMenu = it },
                    skipSilenceEnabled = skipSilenceEnabled,
                    voiceBoostEnabled = voiceBoostEnabled,
                    onSetPlaybackSpeed = onSetPlaybackSpeed,
                    onSetSkipSilenceEnabled = onSetSkipSilenceEnabled,
                    onSetVoiceBoostEnabled = onSetVoiceBoostEnabled,
                    onSetSleepTimerMinutes = onSetSleepTimerMinutes,
                    onSetSleepTimerEndOfEpisode = onSetSleepTimerEndOfEpisode,
                    onCancelSleepTimer = onCancelSleepTimer,
                    onExtendSleepTimerMinutes = onExtendSleepTimerMinutes,
                    lastSleepTimerMinutes = lastSleepTimerMinutes,
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (playbackErrorText != null) {
                PlaybackErrorBanner(
                    message = playbackErrorText,
                    onRetry = {
                        onClearError()
                        onTogglePlayPause()
                    },
                    onDismiss = onClearError,
                )
            }

            val artWidthFraction = if (playbackErrorText != null) 0.56f else 0.70f
            PlayerArtworkWithGlow(
                artworkUrl = state.artworkUrl,
                contentDescription = state.title,
                cornerRadius = 18.dp,
                fallbackIconSize = 56.dp,
                modifier = Modifier
                    .fillMaxWidth(artWidthFraction)
                    .aspectRatio(1f),
            )

            PlayerTrackMetadata(
                state = state,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            PlayerProgressOrLiveBadge(
                state = state,
                positionMsFlow = positionMsFlow,
                isDragging = isDragging,
                dragPositionMs = dragPositionMs,
                onDragChange = { pos ->
                    isDragging = true
                    dragPositionMs = pos
                },
                onDragFinished = {
                    isDragging = false
                    onSeekTo(dragPositionMs)
                },
            )

            PlayerTransportControls(
                state = state,
                playButtonSize = 68.dp,
                playIconSize = 32.dp,
                seekButtonSize = 48.dp,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBack = onSeekBack,
                onSeekForward = onSeekForward,
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
            )

            PlayerUtilityPills(
                state = state,
                timerTickFlow = timerTickFlow,
                showTimerMenu = showTimerMenu,
                onShowTimerMenuChange = { showTimerMenu = it },
                skipSilenceEnabled = skipSilenceEnabled,
                voiceBoostEnabled = voiceBoostEnabled,
                onSetPlaybackSpeed = onSetPlaybackSpeed,
                onSetSkipSilenceEnabled = onSetSkipSilenceEnabled,
                onSetVoiceBoostEnabled = onSetVoiceBoostEnabled,
                onSetSleepTimerMinutes = onSetSleepTimerMinutes,
                onSetSleepTimerEndOfEpisode = onSetSleepTimerEndOfEpisode,
                onCancelSleepTimer = onCancelSleepTimer,
                onExtendSleepTimerMinutes = onExtendSleepTimerMinutes,
                lastSleepTimerMinutes = lastSleepTimerMinutes,
            )
        }
    }
}

@Composable
private fun PlayerArtworkWithGlow(
    artworkUrl: String?,
    contentDescription: String,
    cornerRadius: Dp,
    fallbackIconSize: Dp,
    modifier: Modifier = Modifier,
) {
    val glowColor = StudioColors.Amber.copy(alpha = 0.14f)
    Box(
        modifier = modifier.drawWithCache {
            val glowRadius = size.maxDimension * 0.72f
            val glowCenter = Offset(size.width / 2f, size.height / 2f)
            val brush = Brush.radialGradient(
                colors = listOf(
                    glowColor,
                    Color.Transparent,
                ),
                center = glowCenter,
                radius = glowRadius,
            )
            onDrawBehind {
                drawCircle(
                    brush = brush,
                    radius = glowRadius,
                    center = glowCenter,
                )
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        StudioArtworkBox(
            artworkUrl = artworkUrl,
            contentDescription = contentDescription,
            cornerRadius = cornerRadius,
            fallbackIconSize = fallbackIconSize,
            decodeSizePx = 640,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PlayerTrackMetadata(
    state: PlayerUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Text(
            text = state.title,
            style = MaterialTheme.typography.headlineSmall,
            color = StudioColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = state.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = StudioColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (state.isLiveRadio && state.liveMetadata.nowPlaying.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.liveMetadata.nowPlaying,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.Amber,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PlayerProgressOrLiveBadge(
    state: PlayerUiState,
    positionMsFlow: StateFlow<Long>,
    isDragging: Boolean,
    dragPositionMs: Long,
    onDragChange: (Long) -> Unit,
    onDragFinished: () -> Unit,
) {
    if (state.isLiveRadio) {
        StudioLiveBadge(
            text = stringResource(
                if (state.isBuffering) R.string.player_connecting else R.string.player_live_broadcast,
            ),
        )
    } else {
        val positionMs by positionMsFlow.collectAsStateWithLifecycle()
        val maxDur = state.durationMs.coerceAtLeast(1L).toFloat()
        val displayedPositionMs = if (isDragging) {
            dragPositionMs
        } else {
            positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(0L))
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = displayedPositionMs.toFloat(),
                onValueChange = { onDragChange(it.toLong()) },
                onValueChangeFinished = onDragFinished,
                valueRange = 0f..maxDur,
                colors = SliderDefaults.colors(
                    thumbColor = StudioColors.Amber,
                    activeTrackColor = StudioColors.Amber,
                    inactiveTrackColor = StudioColors.Border,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDuration(displayedPositionMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = StudioColors.TextSecondary,
                )
                Text(
                    text = formatDuration(state.durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = StudioColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun PlayerTransportControls(
    state: PlayerUiState,
    playButtonSize: Dp,
    playIconSize: Dp,
    seekButtonSize: Dp,
    onTogglePlayPause: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!state.isLiveRadio) {
            Surface(
                onClick = onSeekBack,
                shape = CircleShape,
                color = StudioColors.Surface,
                contentColor = StudioColors.TextPrimary,
                border = BorderStroke(1.dp, StudioColors.Border),
                modifier = Modifier.size(seekButtonSize),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "-${seekBackSeconds}s",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        Surface(
            onClick = onTogglePlayPause,
            shape = CircleShape,
            color = StudioColors.Amber,
            contentColor = StudioColors.OnAmber,
            modifier = Modifier.size(playButtonSize),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = StudioColors.OnAmber,
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) StudioIcons.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = stringResource(
                            if (state.isPlaying) R.string.action_pause else R.string.action_play,
                        ),
                        tint = StudioColors.OnAmber,
                        modifier = Modifier.size(playIconSize),
                    )
                }
            }
        }

        if (!state.isLiveRadio) {
            Surface(
                onClick = onSeekForward,
                shape = CircleShape,
                color = StudioColors.Surface,
                contentColor = StudioColors.TextPrimary,
                border = BorderStroke(1.dp, StudioColors.Border),
                modifier = Modifier.size(seekButtonSize),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "+${seekForwardSeconds}s",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerUtilityPills(
    state: PlayerUiState,
    timerTickFlow: StateFlow<Long>,
    showTimerMenu: Boolean,
    onShowTimerMenuChange: (Boolean) -> Unit,
    skipSilenceEnabled: Boolean,
    voiceBoostEnabled: Boolean,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit,
    onSetVoiceBoostEnabled: (Boolean) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onExtendSleepTimerMinutes: (Int) -> Unit = {},
    lastSleepTimerMinutes: Int = SleepTimerPreferencePolicy.DEFAULT_MINUTES,
) {
    var showAudioMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!state.isLiveRadio) {
            Box {
                val formattedSpeed = String.format(Locale.US, "%.2g", state.playbackSpeed)
                val audioActive = abs(state.playbackSpeed - 1.0f) > 0.02f || skipSilenceEnabled || voiceBoostEnabled
                StudioUtilityPill(
                    label = "${formattedSpeed}x · ${stringResource(R.string.player_audio_options)}",
                    leadingIcon = StudioIcons.Tune,
                    highlighted = audioActive,
                    onClick = { showAudioMenu = true },
                )
                DropdownMenu(
                    expanded = showAudioMenu,
                    onDismissRequest = { showAudioMenu = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 250.dp, max = 300.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                                val lbl = String.format(Locale.US, "%.2gx", spd)
                                StudioPillChip(
                                    label = lbl,
                                    selected = abs(state.playbackSpeed - spd) < 0.03f,
                                    onClick = { onSetPlaybackSpeed(spd) },
                                )
                            }
                        }
                        if (state.subscriptionId != null) {
                            Text(
                                text = stringResource(R.string.player_speed_saved_for_show),
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioColors.TextSecondary,
                            )
                        }
                        StudioHairlineDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_skip_silence_title),
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )
                            Switch(
                                checked = skipSilenceEnabled,
                                onCheckedChange = onSetSkipSilenceEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = StudioColors.OnAmber,
                                    checkedTrackColor = StudioColors.Amber,
                                    uncheckedThumbColor = StudioColors.TextSecondary,
                                    uncheckedTrackColor = StudioColors.Surface,
                                    uncheckedBorderColor = StudioColors.Border,
                                ),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_voice_boost_title),
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )
                            Switch(
                                checked = voiceBoostEnabled,
                                onCheckedChange = onSetVoiceBoostEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = StudioColors.OnAmber,
                                    checkedTrackColor = StudioColors.Amber,
                                    uncheckedThumbColor = StudioColors.TextSecondary,
                                    uncheckedTrackColor = StudioColors.Surface,
                                    uncheckedBorderColor = StudioColors.Border,
                                ),
                            )
                        }
                    }
                }
            }
        }

        PlayerTimerPill(
            sleepTimerMode = state.sleepTimerMode,
            isLiveRadio = state.isLiveRadio,
            timerTickFlow = timerTickFlow,
            showTimerMenu = showTimerMenu,
            onShowTimerMenuChange = onShowTimerMenuChange,
            onSetSleepTimerMinutes = onSetSleepTimerMinutes,
            onSetSleepTimerEndOfEpisode = onSetSleepTimerEndOfEpisode,
            onCancelSleepTimer = onCancelSleepTimer,
            onExtendSleepTimerMinutes = onExtendSleepTimerMinutes,
            lastSleepTimerMinutes = lastSleepTimerMinutes,
        )
    }
}

@Composable
private fun PlayerTimerPill(
    sleepTimerMode: SleepTimerMode,
    isLiveRadio: Boolean,
    timerTickFlow: StateFlow<Long>,
    showTimerMenu: Boolean,
    onShowTimerMenuChange: (Boolean) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onExtendSleepTimerMinutes: (Int) -> Unit = {},
    lastSleepTimerMinutes: Int = SleepTimerPreferencePolicy.DEFAULT_MINUTES,
) {
    val timerTick by timerTickFlow.collectAsStateWithLifecycle()
    val rememberedMinutes = SleepTimerPreferencePolicy.normalizeMinutes(lastSleepTimerMinutes)
    val menuPresets = remember(rememberedMinutes) {
        SleepTimerPreferencePolicy.buildMenuPresets(rememberedMinutes)
    }
    Box {
        val remainingMins = remember(sleepTimerMode, timerTick) {
            when (sleepTimerMode) {
                is SleepTimerMode.Countdown -> ((sleepTimerMode.remainingSeconds() + 59L) / 60L).coerceAtLeast(1L).toInt()
                else -> 0
            }
        }
        val timerLabel = when (sleepTimerMode) {
            SleepTimerMode.Off -> stringResource(R.string.player_timer)
            SleepTimerMode.EndOfEpisode -> stringResource(R.string.player_timer_end_of_episode)
            is SleepTimerMode.Countdown -> stringResource(
                R.string.player_timer_minutes,
                remainingMins,
            )
        }
        StudioUtilityPill(
            label = timerLabel,
            leadingIcon = StudioIcons.Bedtime,
            highlighted = sleepTimerMode != SleepTimerMode.Off,
            onClick = { onShowTimerMenuChange(true) },
            onLongClick = {
                if (sleepTimerMode == SleepTimerMode.Off) {
                    onSetSleepTimerMinutes(rememberedMinutes)
                } else {
                    onCancelSleepTimer()
                }
            },
        )
        DropdownMenu(
            expanded = showTimerMenu,
            onDismissRequest = { onShowTimerMenuChange(false) },
            containerColor = StudioColors.SurfaceElevated,
        ) {
            if (sleepTimerMode == SleepTimerMode.Off) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.player_timer_repeat_last, rememberedMinutes),
                            color = StudioColors.Amber,
                        )
                    },
                    onClick = {
                        onSetSleepTimerMinutes(rememberedMinutes)
                        onShowTimerMenuChange(false)
                    },
                )
                StudioHairlineDivider()
            } else if (sleepTimerMode is SleepTimerMode.Countdown) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.player_timer_extend_five),
                            color = StudioColors.Amber,
                        )
                    },
                    onClick = {
                        onExtendSleepTimerMinutes(SleepTimerPreferencePolicy.QUICK_EXTEND_MINUTES)
                        onShowTimerMenuChange(false)
                    },
                )
                StudioHairlineDivider()
            }
            menuPresets.forEach { mins ->
                val isLastUsed = mins == rememberedMinutes
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.player_timer_minutes_option, mins),
                            color = if (isLastUsed) StudioColors.Amber else StudioColors.TextPrimary,
                        )
                    },
                    trailingIcon = if (isLastUsed) {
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
                        onSetSleepTimerMinutes(mins)
                        onShowTimerMenuChange(false)
                    },
                )
            }
            if (!isLiveRadio) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.player_timer_end_of_episode),
                            color = StudioColors.TextPrimary,
                        )
                    },
                    onClick = {
                        onSetSleepTimerEndOfEpisode()
                        onShowTimerMenuChange(false)
                    },
                )
            }
            if (sleepTimerMode != SleepTimerMode.Off) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.player_timer_cancel),
                            color = StudioColors.Amber,
                        )
                    },
                    onClick = {
                        onCancelSleepTimer()
                        onShowTimerMenuChange(false)
                    },
                )
            }
            StudioHairlineDivider()
            Text(
                text = stringResource(R.string.player_timer_shake_hint),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Text(
                text = stringResource(R.string.player_timer_quick_hint, rememberedMinutes),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun PlaybackErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = StudioColors.ErrorBg,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.ErrorText,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.label_close),
                        color = StudioColors.ErrorText,
                    )
                }
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.label_retry),
                        color = StudioColors.ErrorText,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackQueuePane(
    state: PlayerUiState,
    queueItems: List<QueueEpisodeItem>,
    onPlayQueueAt: (Int) -> Unit,
    onResumeQueue: () -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Long, Int) -> Unit,
    onClearQueue: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.OledBlack),
    ) {
        if (state.isLiveRadio && queueItems.isNotEmpty()) {
            Surface(
                color = StudioColors.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.queue_live_radio_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    StudioUtilityPill(
                        label = stringResource(R.string.action_resume_queue),
                        onClick = onResumeQueue,
                        highlighted = true,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.queue_title),
                style = MaterialTheme.typography.titleMedium,
                color = StudioColors.TextPrimary,
            )
            if (queueItems.isNotEmpty()) {
                TextButton(onClick = onClearQueue) {
                    Text(
                        text = stringResource(R.string.label_clear),
                        color = StudioColors.Amber,
                    )
                }
            }
        }

        if (queueItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                itemsIndexed(queueItems, key = { _, item -> item.episode.id }) { index, item ->
                    val isCurrent = !state.isLiveRadio && item.episode.id == state.episodeId
                    QueueEpisodeRow(
                        item = item,
                        isCurrent = isCurrent,
                        canMoveUp = index > 0,
                        canMoveDown = index < queueItems.lastIndex,
                        onPlay = { onPlayQueueAt(index) },
                        onMoveUp = { onMoveQueueItem(index, index - 1) },
                        onMoveDown = { onMoveQueueItem(index, index + 1) },
                        onRemove = { onRemoveQueueItem(item.episode.id, index) },
                    )
                    if (index < queueItems.lastIndex) {
                        StudioHairlineDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueEpisodeRow(
    item: QueueEpisodeItem,
    isCurrent: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val titleColor = if (isCurrent) StudioColors.Amber else StudioColors.TextPrimary
    val metaColor = if (isCurrent) StudioColors.Amber else StudioColors.TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.episode.title,
                style = MaterialTheme.typography.bodyMedium,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            val durationText = if (item.episode.durationMs > 0L) {
                "${item.showTitle} · ${formatDuration(item.episode.durationMs)}"
            } else {
                item.showTitle
            }
            Text(
                text = durationText,
                style = MaterialTheme.typography.labelSmall,
                color = metaColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioCircularIconButton(
                icon = Icons.Outlined.KeyboardArrowUp,
                contentDescription = stringResource(R.string.action_move_up),
                onClick = onMoveUp,
                size = 32.dp,
                iconSize = 16.dp,
                enabled = canMoveUp,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(R.string.action_move_down),
                onClick = onMoveDown,
                size = 32.dp,
                iconSize = 16.dp,
                enabled = canMoveDown,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_remove_from_queue),
                onClick = onRemove,
                size = 32.dp,
                iconSize = 16.dp,
            )
        }
    }
}

@Composable
private fun UnifiedInfoPane(
    state: PlayerUiState,
    positionMsFlow: StateFlow<Long>,
    bookmarks: List<BookmarkEntity>,
    chapterTimeline: ChapterTimeline,
    onSeekTo: (Long) -> Unit,
    onAddBookmark: (positionMs: Long, note: String) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
) {
    if (!state.hasMedia) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioColors.OledBlack),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.info_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextSecondary,
            )
        }
        return
    }

    var showBookmarkDialog by remember { mutableStateOf(false) }
    var bookmarkTargetMs by remember { mutableLongStateOf(0L) }
    var bookmarkNoteInput by remember { mutableStateOf("") }

    val qualityText = remember(state.liveMetadata, state.isLiveRadio) {
        formatAudioQuality(state.liveMetadata, isLiveRadio = state.isLiveRadio)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.OledBlack)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.isLiveRadio) {
            if (state.liveMetadata.nowPlaying.isNotBlank()) {
                InfoCard {
                    StudioLiveBadge(text = stringResource(R.string.info_now_playing))
                    Text(
                        text = state.liveMetadata.nowPlaying,
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                }
            }

            InfoCard {
                StudioSectionLabel(text = stringResource(R.string.info_station_details))
                Text(
                    text = state.liveMetadata.stationName.ifBlank { state.title },
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioColors.TextPrimary,
                )
                if (state.liveMetadata.genre.isNotBlank()) {
                    InfoDetailRow(
                        label = stringResource(R.string.info_genre),
                        value = state.liveMetadata.genre,
                    )
                }
                if (qualityText.isNotBlank()) {
                    InfoDetailRow(
                        label = stringResource(R.string.info_quality),
                        value = qualityText,
                    )
                }
                if (state.liveMetadata.streamUrl.isNotBlank()) {
                    InfoDetailRow(
                        label = stringResource(R.string.info_stream_url),
                        value = state.liveMetadata.streamUrl,
                    )
                }
            }
        } else {
            InfoCard {
                StudioSectionLabel(text = stringResource(R.string.info_episode_details))
                if (state.subtitle.isNotBlank()) {
                    Text(
                        text = state.subtitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (state.isLocalFile) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            StudioColors.SurfaceElevated
                        },
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            if (state.isLocalFile) StudioColors.Amber else StudioColors.Border,
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                if (state.isLocalFile) {
                                    R.string.info_source_local
                                } else {
                                    R.string.info_source_streaming
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.isLocalFile) StudioColors.Amber else StudioColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (state.durationMs > 0L) {
                        Text(
                            text = formatDuration(state.durationMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
                if (qualityText.isNotBlank()) {
                    InfoDetailRow(
                        label = stringResource(R.string.info_quality),
                        value = qualityText,
                    )
                }
            }

            if (!chapterTimeline.isEmpty) {
                StudioSectionLabel(text = stringResource(R.string.info_chapters))
                ChaptersInfoCard(
                    chapterTimeline = chapterTimeline,
                    positionMsFlow = positionMsFlow,
                    onSeekTo = onSeekTo,
                )
            }

            if (state.episodeId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioSectionLabel(text = stringResource(R.string.info_bookmarks))
                    StudioUtilityPill(
                        label = stringResource(R.string.action_add_bookmark),
                        leadingIcon = StudioIcons.BookmarkAdd,
                        highlighted = true,
                        onClick = {
                            bookmarkTargetMs = positionMsFlow.value.coerceAtLeast(0L)
                            bookmarkNoteInput = ""
                            showBookmarkDialog = true
                        },
                    )
                }

                if (bookmarks.isNotEmpty()) {
                    InfoCard {
                        bookmarks.forEachIndexed { index, bm ->
                            if (index > 0) {
                                StudioHairlineDivider()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSeekTo(bm.positionMs) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    color = StudioColors.AmberTint,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.45f)),
                                ) {
                                    Text(
                                        text = formatDuration(bm.positionMs),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum",
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = StudioColors.Amber,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = bm.note.ifBlank { state.title },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (bm.note.isBlank()) StudioColors.TextSecondary else StudioColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                StudioCircularIconButton(
                                    icon = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.label_delete),
                                    onClick = { onDeleteBookmark(bm.id) },
                                    size = 28.dp,
                                    iconSize = 14.dp,
                                )
                            }
                        }
                    }
                }
            }

            StudioHairlineDivider()
            StudioSectionLabel(text = stringResource(R.string.info_show_notes))

            val noNotesText = stringResource(R.string.info_no_notes)
            val timestampAccentColor = StudioColors.Amber
            val uriHandler = LocalUriHandler.current
            val linkInteractionListener = remember(uriHandler) {
                LinkInteractionListener { link ->
                    if (link is LinkAnnotation.Url &&
                        MediaSessionAccessPolicy.isAllowedShowNotesLink(link.url)
                    ) {
                        runCatching { uriHandler.openUri(link.url) }
                    }
                }
            }
            val baseHtmlAnnotated = remember(state.descriptionHtml, linkInteractionListener) {
                if (state.descriptionHtml.isBlank()) {
                    null
                } else {
                    runCatching {
                        AnnotatedString.fromHtml(
                            htmlString = state.descriptionHtml,
                            linkInteractionListener = linkInteractionListener,
                        )
                    }.getOrElse { AnnotatedString(state.descriptionHtml) }
                }
            }
            val (parsedText, hasClickableTimestamps) = remember(
                baseHtmlAnnotated,
                state.durationMs,
                noNotesText,
                timestampAccentColor,
                onSeekTo,
            ) {
                if (baseHtmlAnnotated == null) {
                    AnnotatedString(noNotesText) to false
                } else {
                    annotateClickableTimestamps(
                        base = baseHtmlAnnotated,
                        accentColor = timestampAccentColor,
                        durationMs = state.durationMs,
                        onTimestampClick = onSeekTo,
                    )
                }
            }

            if (hasClickableTimestamps) {
                Text(
                    text = stringResource(R.string.info_timestamps_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                )
            }

            Text(
                text = parsedText,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
                color = if (state.descriptionHtml.isBlank()) {
                    StudioColors.TextSecondary
                } else {
                    StudioColors.TextPrimary
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showBookmarkDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            containerColor = StudioColors.Surface,
            titleContentColor = StudioColors.TextPrimary,
            textContentColor = StudioColors.TextPrimary,
            title = {
                Text(
                    text = stringResource(R.string.dialog_bookmark_title, formatDuration(bookmarkTargetMs)),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                OutlinedTextField(
                    value = bookmarkNoteInput,
                    onValueChange = { bookmarkNoteInput = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.hint_bookmark_note),
                            color = StudioColors.TextSecondary,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = StudioColors.SurfaceElevated,
                        unfocusedContainerColor = StudioColors.OledBlack,
                        focusedBorderColor = StudioColors.Amber,
                        unfocusedBorderColor = StudioColors.Border,
                        cursorColor = StudioColors.Amber,
                        focusedTextColor = StudioColors.TextPrimary,
                        unfocusedTextColor = StudioColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddBookmark(bookmarkTargetMs, bookmarkNoteInput.trim())
                        showBookmarkDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.Amber),
                ) {
                    Text(stringResource(R.string.label_add))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBookmarkDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
                ) {
                    Text(stringResource(R.string.label_cancel))
                }
            },
        )
    }
}

@Composable
private fun ChaptersInfoCard(
    chapterTimeline: ChapterTimeline,
    positionMsFlow: StateFlow<Long>,
    onSeekTo: (Long) -> Unit,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val activeChapterIndex = remember(chapterTimeline, positionMs) {
        chapterTimeline.indexAt(positionMs)
    }
    InfoCard {
        chapterTimeline.chapters.forEachIndexed { index, chapter ->
            if (index > 0) {
                StudioHairlineDivider()
            }
            val isCurrent = index == activeChapterIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeekTo(chapter.startMs) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = if (isCurrent) StudioColors.Amber else StudioColors.SurfaceElevated,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (isCurrent) StudioColors.Amber else StudioColors.Border,
                    ),
                ) {
                    Text(
                        text = formatDuration(chapter.startMs),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (isCurrent) StudioColors.OnAmber else StudioColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrent) StudioColors.Amber else StudioColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isCurrent) {
                    StudioLiveBadge(text = stringResource(R.string.info_chapter_now))
                }
            }
        }
    }
}

@Composable
private fun InfoCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = StudioColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioColors.Border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun InfoDetailRow(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioColors.TextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = StudioColors.TextPrimary,
        )
    }
}

private fun formatAudioQuality(meta: LiveStreamMetadata, isLiveRadio: Boolean = false): String {
    val parts = buildList {
        if (meta.codec.isNotBlank()) add(meta.codec)
        if (meta.bitrateKbps > 0) add("${meta.bitrateKbps} kbps")
        if (meta.sampleRateHz > 0) {
            val formattedKhz = if (meta.sampleRateHz % 1000 == 0) {
                "${meta.sampleRateHz / 1000} kHz"
            } else {
                String.format(Locale.US, "%.1f kHz", meta.sampleRateHz / 1000.0)
            }
            add(formattedKhz)
        }
        if (isLiveRadio && isNotEmpty()) {
            val tier = RadioAudioQuality.tierFor(
                codec = meta.codec,
                bitrateKbps = meta.bitrateKbps,
                isHls = meta.streamUrl.contains(".m3u8", ignoreCase = true),
            )
            val tierLabel = when (tier) {
                RadioQualityTier.LOSSLESS -> "Lossless"
                RadioQualityTier.HIFI -> "Hi-Fi"
                RadioQualityTier.HQ -> "HQ"
                RadioQualityTier.STANDARD -> null
            }
            if (tierLabel != null) {
                add(tierLabel)
            }
        }
    }
    return parts.joinToString(" · ")
}

private val TimestampRegex = Regex("""\b(?:(\d{1,2}):)?([0-5]?\d):([0-5]\d)\b""")

private fun annotateClickableTimestamps(
    base: AnnotatedString,
    accentColor: Color,
    durationMs: Long = 0L,
    onTimestampClick: (Long) -> Unit,
): Pair<AnnotatedString, Boolean> {
    val matches = TimestampRegex.findAll(base.text).toList()
    if (matches.isEmpty()) return base to false

    var hasClickable = false
    val annotated = buildAnnotatedString {
        append(base)
        for (match in matches) {
            val hours = match.groupValues[1].toLongOrNull() ?: 0L
            val mins = match.groupValues[2].toLongOrNull() ?: continue
            val secs = match.groupValues[3].toLongOrNull() ?: continue
            val ms = (hours * 3_600L + mins * 60L + secs) * 1_000L
            if (durationMs > 0L && ms >= durationMs) continue

            hasClickable = true
            addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "ts_$ms",
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = accentColor,
                            fontWeight = FontWeight.Medium,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                    linkInteractionListener = { onTimestampClick(ms) },
                ),
                start = match.range.first,
                end = match.range.last + 1,
            )
        }
    }
    return if (hasClickable) (annotated to true) else (base to false)
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1_000L).coerceAtLeast(0L)
    val hours = totalSec / 3_600L
    val mins = (totalSec % 3_600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
