package com.freepodcast.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.freepodcast.data.local.db.dao.QueueEpisodeItem
import com.freepodcast.playback.PlayerUiState
import com.freepodcast.playback.SleepTimerMode
import java.util.Locale

@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.hasMedia) return

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand),
    ) {
        Column {
            if (state.isBuffering) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!state.artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = state.artworkUrl,
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Outlined.Radio, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.isLiveRadio) "EN VIVO · ${state.subtitle}" else state.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pausar" else "Reproducir",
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

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = activeTab) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Reproductor") })
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Cola (${queueItems.size})") })
            Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Notas") })
        }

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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (queueCount > 0) {
                Spacer(modifier = Modifier.height(16.dp))
                FilledTonalButton(onClick = onResumeQueue) {
                    Text("Reanudar cola ($queueCount)")
                }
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
            .padding(24.dp),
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

        val artWidthFraction = if (state.errorMessage != null) 0.56f else 0.72f
        Box(
            modifier = Modifier
                .fillMaxWidth(artWidthFraction)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!state.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = state.artworkUrl,
                    contentDescription = state.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Outlined.Radio, contentDescription = null, modifier = Modifier.size(64.dp))
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }

        if (state.isLiveRadio) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = if (state.isBuffering) "CONECTANDO…" else "EMISIÓN EN VIVO",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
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
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formatDuration(displayedPositionMs), style = MaterialTheme.typography.labelSmall)
                    Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.isLiveRadio) {
                TextButton(onClick = onSeekBack) {
                    Text("-15s", style = MaterialTheme.typography.titleMedium)
                }
            }
            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(64.dp),
            ) {
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pausar" else "Reproducir",
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            if (!state.isLiveRadio) {
                TextButton(onClick = onSeekForward) {
                    Text("+30s", style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.isLiveRadio) {
                TextButton(onClick = onCycleSpeed) {
                    Text("${String.format(Locale.US, "%.2g", state.playbackSpeed)}x")
                }
            }

            Box {
                TextButton(onClick = { showTimerMenu = true }) {
                    Icon(Icons.Outlined.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    val label = when (val mode = state.sleepTimerMode) {
                        SleepTimerMode.Off -> "Temporizador"
                        SleepTimerMode.EndOfEpisode -> "Fin del episodio"
                        is SleepTimerMode.Countdown -> "${(mode.remainingSeconds() / 60L).coerceAtLeast(1L)} min"
                    }
                    Text(label)
                }
                DropdownMenu(
                    expanded = showTimerMenu,
                    onDismissRequest = { showTimerMenu = false },
                ) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        DropdownMenuItem(
                            text = { Text("$mins minutos") },
                            onClick = {
                                onSetSleepTimerMinutes(mins)
                                showTimerMenu = false
                            },
                        )
                    }
                    if (!state.isLiveRadio) {
                        DropdownMenuItem(
                            text = { Text("Fin del episodio") },
                            onClick = {
                                onSetSleepTimerEndOfEpisode()
                                showTimerMenu = false
                            },
                        )
                    }
                    if (state.sleepTimerMode != SleepTimerMode.Off) {
                        DropdownMenuItem(
                            text = { Text("Cancelar temporizador") },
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
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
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
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                TextButton(onClick = onRetry) {
                    Text(
                        text = "Reintentar",
                        color = MaterialTheme.colorScheme.onErrorContainer,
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
    Column(modifier = Modifier.fillMaxSize()) {
        if (state.isLiveRadio && queueItems.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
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
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    FilledTonalButton(onClick = onResumeQueue) {
                        Text("Reanudar cola")
                    }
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
                style = MaterialTheme.typography.titleSmall,
            )
            if (queueItems.isNotEmpty()) {
                TextButton(onClick = onClearQueue) {
                    Text("Vaciar")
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val titleColor = if (isCurrent) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaColor = if (isCurrent) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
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
        IconButton(
            onClick = onMoveUp,
            enabled = canMoveUp,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowUp,
                contentDescription = "Subir",
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = canMoveDown,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = "Bajar",
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Quitar de la cola",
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
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "Sin notas activas.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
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
