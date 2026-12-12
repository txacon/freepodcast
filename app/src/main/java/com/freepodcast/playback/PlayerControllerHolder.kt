package com.freepodcast.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.freepodcast.core.diagnostics.DiagnosticLogBuffer
import com.freepodcast.core.diagnostics.UserErrorKind
import com.freepodcast.core.diagnostics.UserErrorMapper
import com.freepodcast.core.security.CryptoHash
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.repository.PlayableEpisodePayload
import com.freepodcast.domain.model.RadioStationResult
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LiveStreamMetadata(
    val nowPlaying: String = "",
    val stationName: String = "",
    val genre: String = "",
    val icyUrl: String = "",
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val streamUrl: String = "",
)

data class PlayerUiState(
    val hasMedia: Boolean = false,
    val episodeId: Long? = null,
    val subscriptionId: Long? = null,
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val descriptionHtml: String = "",
    val chaptersUrl: String? = null,
    val id3ChaptersJson: String = "",
    val isLiveRadio: Boolean = false,
    val isLocalFile: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerMode: SleepTimerMode = SleepTimerMode.Off,
    val liveMetadata: LiveStreamMetadata = LiveStreamMetadata(),
    val errorMessage: String? = null,
    val errorKind: UserErrorKind? = null,
)

/**
 * Single client-side bridge to [FreePodcastMediaService] via Media3 [MediaController].
 * Progress polling only runs while the UI is actively visible AND an on-demand episode is playing.
 */
class PlayerControllerHolder(
    context: Context,
    private val onPersistProgress: (episodeId: Long, positionMs: Long, durationMs: Long) -> Unit,
    private val onConnected: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var isUiVisible: Boolean = false

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _timerTick = MutableStateFlow(0L)
    val timerTick: StateFlow<Long> = _timerTick.asStateFlow()

    private val controllerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncFromPlayer()
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromPlayer()
            updateProgressTicker()
            if (!isPlaying) persistCurrentPosition()
        }
        override fun onPlaybackStateChanged(playbackState: Int) = syncFromPlayer()
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = syncFromPlayer()
        override fun onPlayerError(error: PlaybackException) {
            val kind = UserErrorMapper.classifyPlaybackError(error.errorCode)
            DiagnosticLogBuffer.getInstance(appContext).record(
                "PLAYER",
                error.errorCodeName,
                error.cause?.javaClass?.simpleName.orEmpty(),
            )
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorKind = kind,
                    errorMessage = null,
                )
            }
        }
    }

    private val sessionListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            applySessionExtras(extras)
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(appContext, ComponentName(appContext, FreePodcastMediaService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(sessionListener)
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.getOrNull()?.let { mc ->
                    controller = mc
                    mc.addListener(controllerListener)
                    syncFromPlayer()
                    applySessionExtras(mc.sessionExtras)
                    updateProgressTicker()
                    onConnected()
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun setUiVisible(visible: Boolean) {
        isUiVisible = visible
        updateProgressTicker()
        if (visible) syncFromPlayer()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null, errorKind = null) }
    }

    fun playEpisode(
        episode: EpisodeEntity,
        podcastTitle: String,
        playableUri: String,
        skipIntroSec: Int = 0,
        skipOutroSec: Int = 0,
    ) {
        val mc = controller ?: return
        _uiState.update { it.copy(errorMessage = null, errorKind = null) }
        val mediaItem = buildEpisodeMediaItem(
            PlayableEpisodePayload(
                episode = episode,
                showTitle = podcastTitle,
                playableUri = playableUri,
                skipIntroSec = skipIntroSec,
                skipOutroSec = skipOutroSec,
            ),
        )
        val startPos = EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
            savedPositionMs = episode.playbackPositionMs,
            durationMs = episode.durationMs,
            skipIntroSeconds = skipIntroSec,
        )
        mc.setMediaItem(mediaItem, startPos)
        mc.prepare()
        mc.play()
    }

    fun playPreviewEpisode(
        title: String,
        showTitle: String,
        audioUrl: String,
        artworkUrl: String?,
        descriptionHtml: String,
        defaultSpeed: Float = 1.0f,
        chaptersUrl: String? = null,
    ) {
        val mc = controller ?: return
        _uiState.update { it.copy(errorMessage = null, errorKind = null) }
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false)
            putString(FreePodcastMediaService.EXTRA_DESCRIPTION_HTML, descriptionHtml)
            putString(FreePodcastMediaService.EXTRA_STREAM_URL, audioUrl)
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false)
            chaptersUrl?.let { putString(FreePodcastMediaService.EXTRA_CHAPTERS_URL, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(showTitle)
            .setAlbumTitle(showTitle)
            .setArtworkUri(artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId("preview_${CryptoHash.sha256Hex(audioUrl, maxHexChars = 16)}")
            .setUri(audioUrl)
            .setMediaMetadata(metadata)
            .build()

        mc.setMediaItem(mediaItem)
        mc.setPlaybackSpeed(defaultSpeed.coerceIn(0.5f, 2.5f))
        mc.prepare()
        mc.play()
    }

    fun playQueue(
        payloads: List<PlayableEpisodePayload>,
        startIndex: Int = 0,
        playbackSpeed: Float? = null,
    ) {
        val mc = controller ?: return
        if (payloads.isEmpty()) return
        _uiState.update { it.copy(errorMessage = null, errorKind = null) }
        val safeIndex = startIndex.coerceIn(0, payloads.lastIndex)
        val items = payloads.map(::buildEpisodeMediaItem)
        val target = payloads[safeIndex]
        val startPos = EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
            savedPositionMs = target.episode.playbackPositionMs,
            durationMs = target.episode.durationMs,
            skipIntroSeconds = target.skipIntroSec,
        )
        mc.setMediaItems(items, safeIndex, startPos)
        if (playbackSpeed != null) {
            mc.setPlaybackSpeed(playbackSpeed.coerceIn(0.5f, 2.5f))
        }
        mc.prepare()
        mc.play()
    }

    fun restoreQueueIfIdle(payloads: List<PlayableEpisodePayload>) {
        val mc = controller ?: return
        if (mc.mediaItemCount == 0 && payloads.isNotEmpty()) {
            val items = payloads.map(::buildEpisodeMediaItem)
            val target = payloads[0]
            val startPos = EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = target.episode.playbackPositionMs,
                durationMs = target.episode.durationMs,
                skipIntroSeconds = target.skipIntroSec,
            )
            mc.setMediaItems(items, 0, startPos)
            syncFromPlayer()
        }
    }

    fun appendMediaItem(payload: PlayableEpisodePayload) {
        val mc = controller ?: return
        if (_uiState.value.isLiveRadio || mc.mediaItemCount == 0) return
        val item = buildEpisodeMediaItem(payload)
        if (findMediaItemIndex(mc, item.mediaId) >= 0) return
        mc.addMediaItem(item)
    }

    fun insertNextMediaItem(payload: PlayableEpisodePayload) {
        val mc = controller ?: return
        if (_uiState.value.isLiveRadio || mc.mediaItemCount == 0) return
        val item = buildEpisodeMediaItem(payload)
        val existingIdx = findMediaItemIndex(mc, item.mediaId)
        if (existingIdx == mc.currentMediaItemIndex) return
        if (existingIdx >= 0) {
            mc.removeMediaItem(existingIdx)
        }
        val insertIndex = (mc.currentMediaItemIndex + 1).coerceAtMost(mc.mediaItemCount)
        mc.addMediaItem(insertIndex, item)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val mc = controller ?: return
        if (!_uiState.value.isLiveRadio &&
            fromIndex in 0 until mc.mediaItemCount &&
            toIndex in 0 until mc.mediaItemCount &&
            fromIndex != toIndex
        ) {
            mc.moveMediaItem(fromIndex, toIndex)
        }
    }

    fun removeQueueItem(index: Int) {
        val mc = controller ?: return
        if (!_uiState.value.isLiveRadio && index in 0 until mc.mediaItemCount) {
            mc.removeMediaItem(index)
        }
    }

    fun removeQueueItemByEpisodeId(episodeId: Long) {
        val mc = controller ?: return
        if (_uiState.value.isLiveRadio) return
        val idx = findMediaItemIndex(mc, "ep_$episodeId")
        if (idx >= 0 && idx != mc.currentMediaItemIndex) {
            mc.removeMediaItem(idx)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val mc = controller ?: return
        if (!_uiState.value.isLiveRadio && index in 0 until mc.mediaItemCount) {
            _uiState.update { it.copy(errorMessage = null, errorKind = null) }
            mc.seekToDefaultPosition(index)
            if (mc.playbackState == Player.STATE_IDLE) {
                mc.prepare()
            }
            mc.play()
        }
    }

    fun clearPodcastQueue() {
        val mc = controller ?: return
        if (!_uiState.value.isLiveRadio) {
            mc.clearMediaItems()
            syncFromPlayer()
        }
    }

    fun buildEpisodeMediaItem(payload: PlayableEpisodePayload): MediaItem {
        val scheme = Uri.parse(payload.playableUri).scheme?.lowercase()
        val isLocal = (scheme == "file" || scheme == "content")
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false)
            putLong(FreePodcastMediaService.EXTRA_EPISODE_ID, payload.episode.id)
            putLong(FreePodcastMediaService.EXTRA_SUBSCRIPTION_ID, payload.episode.subscriptionId)
            putString(FreePodcastMediaService.EXTRA_DESCRIPTION_HTML, payload.episode.descriptionHtml)
            payload.episode.chaptersUrl?.let { putString(FreePodcastMediaService.EXTRA_CHAPTERS_URL, it) }
            putString(FreePodcastMediaService.EXTRA_STREAM_URL, payload.playableUri)
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, isLocal)
            putInt(FreePodcastMediaService.EXTRA_SKIP_INTRO_SEC, payload.skipIntroSec)
            putInt(FreePodcastMediaService.EXTRA_SKIP_OUTRO_SEC, payload.skipOutroSec)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(payload.episode.title)
            .setArtist(payload.showTitle)
            .setAlbumTitle(payload.showTitle)
            .setArtworkUri(payload.episode.artworkUrl?.let(Uri::parse))
            .setDurationMs(payload.episode.durationMs.takeIf { it > 0L })
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId("ep_${payload.episode.id}")
            .setUri(payload.playableUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun findMediaItemIndex(mc: MediaController, mediaId: String): Int {
        for (i in 0 until mc.mediaItemCount) {
            if (mc.getMediaItemAt(i).mediaId == mediaId) return i
        }
        return -1
    }

    fun playRadioStation(title: String, subtitle: String, streamUrl: String, artworkUrl: String?) {
        val mc = controller ?: return
        _uiState.update { it.copy(errorMessage = null, errorKind = null) }
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, true)
            putString(FreePodcastMediaService.EXTRA_STREAM_URL, streamUrl)
            putBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle.ifBlank { "Radio en vivo" })
            .setStation(title)
            .setArtworkUri(artworkUrl?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId("radio_${CryptoHash.sha256Hex(streamUrl, maxHexChars = 16)}")
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()

        mc.setMediaItem(mediaItem)
        mc.setPlaybackSpeed(1.0f)
        mc.prepare()
        mc.play()
    }

    fun playRadioResult(station: RadioStationResult) {
        playRadioStation(station.title, station.subtitle, station.streamUrl, station.artworkUrl)
    }

    fun playSubscriptionRadio(subscription: SubscriptionEntity) {
        val url = subscription.streamUrl ?: subscription.feedUrl
        playRadioStation(subscription.title, subscription.author, url, subscription.artworkUrl)
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) {
            mc.pause()
        } else {
            _uiState.update { it.copy(errorMessage = null, errorKind = null) }
            if (mc.playbackState == Player.STATE_IDLE && mc.mediaItemCount > 0) {
                mc.prepare()
            }
            mc.play()
        }
    }

    fun seekBack() {
        controller?.seekBack()
    }

    fun seekForward() {
        controller?.seekForward()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        syncFromPlayer()
    }

    fun setPlaybackSpeed(speed: Float) {
        val mc = controller ?: return
        if (_uiState.value.isLiveRadio) return
        mc.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
    }

    fun updateActiveSkipBounds(subscriptionId: Long, skipIntroSec: Int, skipOutroSec: Int) {
        val args = Bundle().apply {
            putLong(FreePodcastMediaService.ARG_SUBSCRIPTION_ID, subscriptionId)
            putInt(
                FreePodcastMediaService.ARG_SKIP_INTRO_SEC,
                EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipIntroSec),
            )
            putInt(
                FreePodcastMediaService.ARG_SKIP_OUTRO_SEC,
                EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(skipOutroSec),
            )
        }
        controller?.sendCustomCommand(
            SessionCommand(FreePodcastMediaService.CMD_UPDATE_SKIP_BOUNDS, Bundle.EMPTY),
            args,
        )
    }

    fun setSleepTimerMinutes(minutes: Int) {
        val args = Bundle().apply {
            putInt(FreePodcastMediaService.ARG_MINUTES, minutes)
            putBoolean(FreePodcastMediaService.ARG_END_OF_EPISODE, false)
        }
        controller?.sendCustomCommand(
            SessionCommand(FreePodcastMediaService.CMD_SET_SLEEP_TIMER, Bundle.EMPTY),
            args,
        )
    }

    fun extendSleepTimerMinutes(extraMinutes: Int = SleepTimerPreferencePolicy.QUICK_EXTEND_MINUTES) {
        val args = Bundle().apply {
            putInt(FreePodcastMediaService.ARG_MINUTES, extraMinutes)
        }
        controller?.sendCustomCommand(
            SessionCommand(FreePodcastMediaService.CMD_EXTEND_SLEEP_TIMER, Bundle.EMPTY),
            args,
        )
    }

    fun setSleepTimerEndOfEpisode() {
        val args = Bundle().apply {
            putBoolean(FreePodcastMediaService.ARG_END_OF_EPISODE, true)
        }
        controller?.sendCustomCommand(
            SessionCommand(FreePodcastMediaService.CMD_SET_SLEEP_TIMER, Bundle.EMPTY),
            args,
        )
    }

    fun cancelSleepTimer() {
        controller?.sendCustomCommand(
            SessionCommand(FreePodcastMediaService.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY),
            Bundle.EMPTY,
        )
    }

    fun release() {
        progressJob?.cancel()
        persistCurrentPosition()
        scope.cancel()
        controller?.removeListener(controllerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    private fun applySessionExtras(extras: Bundle) {
        val mode = when (extras.getString(FreePodcastMediaService.EXTRA_SLEEP_MODE)) {
            FreePodcastMediaService.SLEEP_MODE_END_OF_EPISODE -> SleepTimerMode.EndOfEpisode
            FreePodcastMediaService.SLEEP_MODE_COUNTDOWN -> {
                val endMs = extras.getLong(FreePodcastMediaService.EXTRA_SLEEP_END_ELAPSED_MS, 0L)
                if (endMs > 0L) SleepTimerMode.Countdown(endMs) else SleepTimerMode.Off
            }
            else -> SleepTimerMode.Off
        }
        val isLocal = extras.getBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false)
        val extraStreamUrl = extras.getString(FreePodcastMediaService.EXTRA_STREAM_URL).orEmpty()
        val id3ChaptersJson = extras.getString(FreePodcastMediaService.EXTRA_ID3_CHAPTERS_JSON).orEmpty()
        val sleepTimerModeChanged = (_uiState.value.sleepTimerMode != mode)

        _uiState.update { current ->
            val resolvedStreamUrl = extraStreamUrl.ifBlank {
                if (current.hasMedia) current.liveMetadata.streamUrl else ""
            }
            current.copy(
                sleepTimerMode = mode,
                isLocalFile = if (current.hasMedia) isLocal else false,
                id3ChaptersJson = if (current.hasMedia) id3ChaptersJson else "",
                liveMetadata = LiveStreamMetadata(
                    nowPlaying = extras.getString(FreePodcastMediaService.EXTRA_ICY_NOW_PLAYING).orEmpty(),
                    stationName = extras.getString(FreePodcastMediaService.EXTRA_ICY_STATION_NAME).orEmpty(),
                    genre = extras.getString(FreePodcastMediaService.EXTRA_ICY_GENRE).orEmpty(),
                    icyUrl = extras.getString(FreePodcastMediaService.EXTRA_ICY_URL).orEmpty(),
                    codec = extras.getString(FreePodcastMediaService.EXTRA_AUDIO_CODEC).orEmpty(),
                    bitrateKbps = extras.getInt(FreePodcastMediaService.EXTRA_AUDIO_BITRATE_KBPS, 0),
                    sampleRateHz = extras.getInt(FreePodcastMediaService.EXTRA_AUDIO_SAMPLE_RATE_HZ, 0),
                    streamUrl = resolvedStreamUrl,
                ),
            )
        }
        if (sleepTimerModeChanged) {
            updateProgressTicker()
        }
    }

    private fun syncFromPlayer() {
        val mc = controller ?: return
        val item = mc.currentMediaItem
        val meta = item?.mediaMetadata
        val extras = meta?.extras
        val isLive = extras?.getBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false) == true
        val episodeId = extras?.getLong(FreePodcastMediaService.EXTRA_EPISODE_ID, -1L)?.takeIf { it > 0L }
        val subscriptionId = extras?.getLong(FreePodcastMediaService.EXTRA_SUBSCRIPTION_ID, -1L)?.takeIf { it > 0L }
        val chaptersUrl = extras?.getString(FreePodcastMediaService.EXTRA_CHAPTERS_URL)?.takeIf { it.isNotBlank() }
        val itemUri = item?.localConfiguration?.uri
        val scheme = itemUri?.scheme?.lowercase()
        val isLocal = !isLive && item != null && (
            extras?.getBoolean(FreePodcastMediaService.EXTRA_IS_LOCAL_FILE, false) == true ||
                scheme == "file" ||
                scheme == "content"
            )
        val streamUrl = extras?.getString(FreePodcastMediaService.EXTRA_STREAM_URL).orEmpty()
            .ifBlank { itemUri?.toString().orEmpty() }
        val posMs = if (isLive) 0L else mc.currentPosition.coerceAtLeast(0L)
        _positionMs.value = posMs

        _uiState.update { current ->
            val updatedLiveMetadata = when {
                item == null -> LiveStreamMetadata()
                streamUrl.isNotBlank() && streamUrl != current.liveMetadata.streamUrl ->
                    LiveStreamMetadata(streamUrl = streamUrl)
                else -> current.liveMetadata
            }
            current.copy(
                hasMedia = item != null,
                episodeId = episodeId,
                subscriptionId = subscriptionId,
                title = meta?.title?.toString().orEmpty(),
                subtitle = meta?.artist?.toString().orEmpty(),
                artworkUrl = meta?.artworkUri?.toString(),
                descriptionHtml = extras?.getString(FreePodcastMediaService.EXTRA_DESCRIPTION_HTML).orEmpty(),
                chaptersUrl = chaptersUrl,
                id3ChaptersJson = if (item == null) "" else current.id3ChaptersJson,
                isLiveRadio = isLive,
                isLocalFile = isLocal,
                isPlaying = mc.isPlaying,
                isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                positionMs = posMs,
                durationMs = if (isLive) 0L else mc.duration.coerceAtLeast(0L),
                playbackSpeed = mc.playbackParameters.speed,
                liveMetadata = updatedLiveMetadata,
                errorKind = if (mc.isPlaying) null else current.errorKind,
                errorMessage = if (mc.isPlaying) null else current.errorMessage,
            )
        }
    }

    private fun updateProgressTicker() {
        progressJob?.cancel()
        val mc = controller ?: return
        if (!isUiVisible) return

        if (mc.isPlaying && !_uiState.value.isLiveRadio) {
            progressJob = scope.launch {
                var ticks = 0
                while (true) {
                    delay(1_000L)
                    _positionMs.value = mc.currentPosition.coerceAtLeast(0L)
                    ticks++
                    if (ticks % 10 == 0) persistCurrentPosition()
                    if (ticks % 15 == 0 && _uiState.value.sleepTimerMode is SleepTimerMode.Countdown) {
                        _timerTick.value = _timerTick.value + 1L
                    }
                }
            }
        } else if (_uiState.value.sleepTimerMode is SleepTimerMode.Countdown) {
            progressJob = scope.launch {
                while (_uiState.value.sleepTimerMode is SleepTimerMode.Countdown) {
                    delay(15_000L)
                    if (_uiState.value.sleepTimerMode is SleepTimerMode.Countdown) {
                        _timerTick.value = _timerTick.value + 1L
                    }
                }
            }
        }
    }

    private fun persistCurrentPosition() {
        val state = _uiState.value
        val epId = state.episodeId ?: return
        if (!state.isLiveRadio && state.durationMs > 0L) {
            onPersistProgress(epId, _positionMs.value, state.durationMs)
        }
    }
}
