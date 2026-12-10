package com.freepodcast.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.playback.PlayerUiState
import com.freepodcast.playback.SleepTimerMode
import com.freepodcast.ui.components.StudioArtworkBox
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioLiveBadge
import com.freepodcast.ui.components.StudioSegmentedControl
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale

@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.hasMedia) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Surface(
            onClick = onExpand,
            color = StudioColors.Surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioArtworkBox(
                        artworkUrl = state.artworkUrl,
                        contentDescription = state.title,
                        cornerRadius = 8.dp,
                        fallbackIconSize = 20.dp,
                        modifier = Modifier.size(40.dp),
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
                        Text(
                            text = if (state.isLiveRadio) "EN VIVO · ${state.subtitle}" else state.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.isLiveRadio) StudioColors.Amber else StudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pausar" else "Reproducir",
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
                    val progress = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = StudioColors.Amber,
                        trackColor = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun FullPlayerScreen(
    state: PlayerUiState,
    queueItems: List<QueueEpisodeItem>,
    onTogglePlayPause: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onPlayQueueAt: (Int) -> Unit,
    onResumeQueue: () -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Long, Int) -> Unit,
    onClearQueue: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioColors.OledBlack),
    ) {
        StudioSegmentedControl(
            labels = listOf("Reproductor", "Cola (${queueItems.size})", "Notas"),
            selectedIndex = activeTab,
            onSelect = { activeTab = it },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )

        when (activeTab) {
            0 -> PlayerControlsPane(
                state = state,
                queueCount = queueItems.size,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBack = onSeekBack,
                onSeekForward = onSeekForward,
                onSeekTo = onSeekTo,
                onCycleSpeed = onCycleSpeed,
                onSetSleepTimerMinutes = onSetSleepTimerMinutes,
                onSetSleepTimerEndOfEpisode = onSetSleepTimerEndOfEpisode,
                onCancelSleepTimer = onCancelSleepTimer,
                onResumeQueue = onResumeQueue,
                onClearError = onClearError,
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

            else -> EpisodeNotesPane(
                hasMedia = state.hasMedia,
                descriptionHtml = state.descriptionHtml,
            )
        }
    }
}

@Composable
private fun PlayerControlsPane(
    state: PlayerUiState,
    queueCount: Int,
    onTogglePlayPause: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfEpisode: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onResumeQueue: () -> Unit,
    onClearError: () -> Unit,
) {
    if (!state.hasMedia) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (state.errorMessage != null) {
                PlaybackErrorBanner(
                    message = state.errorMessage,
                    onRetry = {
                        onClearError()
                        onTogglePlayPause()
                    },
                    onDismiss = onClearError,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
            Text(
                text = "Nada en reproducción",
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextSecondary,
            )
            if (queueCount > 0) {
                Spacer(modifier = Modifier.height(16.dp))
                StudioUtilityPill(
                    label = "Reanudar cola ($queueCount)",
                    onClick = onResumeQueue,
                    highlighted = true,
                )
            }
        }
        return
    }

    var showTimerMenu by remember { mutableStateOf(false) }
    var isDragging by remember(state.episodeId) { mutableStateOf(false) }
    var dragPositionMs by remember(state.episodeId) { mutableLongStateOf(0L) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (state.errorMessage != null) {
            PlaybackErrorBanner(
                message = state.errorMessage,
                onRetry = {
                    onClearError()
                    onTogglePlayPause()
                },
                onDismiss = onClearError,
            )
        }

        val artWidthFraction = if (state.errorMessage != null) 0.56f else 0.70f
        Box(
            modifier = Modifier
                .fillMaxWidth(artWidthFraction)
                .aspectRatio(1f)
                .drawBehind {
                    val glowRadius = size.maxDimension * 0.72f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                StudioColors.Amber.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = glowRadius,
                        ),
                        radius = glowRadius,
                        center = center,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            StudioArtworkBox(
                artworkUrl = state.artworkUrl,
                contentDescription = state.title,
                cornerRadius = 18.dp,
                fallbackIconSize = 56.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 8.dp),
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
        }

        if (state.isLiveRadio) {
            StudioLiveBadge(
                text = if (state.isBuffering) "CONECTANDO…" else "EMISIÓN EN VIVO",
            )
        } else {
            val maxDur = state.durationMs.coerceAtLeast(1L).toFloat()
            val displayedPositionMs = if (isDragging) {
                dragPositionMs
            } else {
                state.positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(0L))
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = displayedPositionMs.toFloat(),
                    onValueChange = {
                        isDragging = true
                        dragPositionMs = it.toLong()
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        onSeekTo(dragPositionMs)
                    },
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
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "-15s",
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
                modifier = Modifier.size(68.dp),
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
                            imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pausar" else "Reproducir",
                            tint = StudioColors.OnAmber,
                            modifier = Modifier.size(32.dp),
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
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "+30s",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.isLiveRadio) {
                val formattedSpeed = String.format(Locale.US, "%.2g", state.playbackSpeed)
                StudioUtilityPill(
                    label = "${formattedSpeed}x",
                    leadingIcon = Icons.Outlined.Speed,
                    highlighted = state.playbackSpeed != 1.0f,
                    onClick = onCycleSpeed,
                )
            }

            Box {
                val timerLabel = when (val mode = state.sleepTimerMode) {
                    SleepTimerMode.Off -> "Temporizador"
                    SleepTimerMode.EndOfEpisode -> "Fin del episodio"
                    is SleepTimerMode.Countdown -> "${(mode.remainingSeconds() / 60L).coerceAtLeast(1L)} min"
                }
                StudioUtilityPill(
                    label = timerLabel,
                    leadingIcon = Icons.Outlined.Bedtime,
                    highlighted = state.sleepTimerMode != SleepTimerMode.Off,
                    onClick = { showTimerMenu = true },
                )
                DropdownMenu(
                    expanded = showTimerMenu,
                    onDismissRequest = { showTimerMenu = false },
                    containerColor = StudioColors.SurfaceElevated,
                ) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        DropdownMenuItem(
                            text = { Text("$mins minutos", color = StudioColors.TextPrimary) },
                            onClick = {
                                onSetSleepTimerMinutes(mins)
                                showTimerMenu = false
                            },
                        )
                    }
                    if (!state.isLiveRadio) {
                        DropdownMenuItem(
                            text = { Text("Fin del episodio", color = StudioColors.TextPrimary) },
                            onClick = {
                                onSetSleepTimerEndOfEpisode()
                                showTimerMenu = false
                            },
                        )
                    }
                    if (state.sleepTimerMode != SleepTimerMode.Off) {
                        DropdownMenuItem(
                            text = { Text("Cancelar temporizador", color = StudioColors.Amber) },
                            onClick = {
                                onCancelSleepTimer()
                                showTimerMenu = false
                            },
                        )
                    }
                }
            }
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
                        text = "Cerrar",
                        color = StudioColors.ErrorText,
                    )
                }
                TextButton(onClick = onRetry) {
                    Text(
                        text = "Reintentar",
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
                        text = "Radio en vivo activa · Tu cola está pausada",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    StudioUtilityPill(
                        label = "Reanudar cola",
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
                text = "Cola de episodios",
                style = MaterialTheme.typography.titleMedium,
                color = StudioColors.TextPrimary,
            )
            if (queueItems.isNotEmpty()) {
                TextButton(onClick = onClearQueue) {
                    Text(
                        text = "Vaciar",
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
                    text = "La cola está vacía.\nAñade episodios desde Inicio.",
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
                contentDescription = "Subir",
                onClick = onMoveUp,
                size = 32.dp,
                iconSize = 16.dp,
                enabled = canMoveUp,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.KeyboardArrowDown,
                contentDescription = "Bajar",
                onClick = onMoveDown,
                size = 32.dp,
                iconSize = 16.dp,
                enabled = canMoveDown,
            )
            StudioCircularIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = "Quitar de la cola",
                onClick = onRemove,
                size = 32.dp,
                iconSize = 16.dp,
            )
        }
    }
}

@Composable
private fun EpisodeNotesPane(
    hasMedia: Boolean,
    descriptionHtml: String,
) {
    if (!hasMedia) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioColors.OledBlack),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Sin notas activas.",
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.TextSecondary,
            )
        }
        return
    }

    val parsedText = remember(descriptionHtml) {
        if (descriptionHtml.isBlank()) {
            AnnotatedString("Sin descripción disponible.")
        } else {
            runCatching { AnnotatedString.fromHtml(descriptionHtml) }
                .getOrElse { AnnotatedString(descriptionHtml) }
        }
    }

    Text(
        text = parsedText,
        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
        color = StudioColors.TextPrimary,
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.OledBlack)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    )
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
