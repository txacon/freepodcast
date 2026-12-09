package com.freepodcast.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.domain.model.RadioStationResult
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val hasMedia: Boolean = false,
    val episodeId: Long? = null,
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val descriptionHtml: String = "",
    val isLiveRadio: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerMode: SleepTimerMode = SleepTimerMode.Off,
)

/**
 * Single client-side bridge to [FreePodcastMediaService] via Media3 [MediaController].
 * Progress polling only runs while the UI is actively visible AND an on-demand episode is playing.
 */
class PlayerControllerHolder(
    context: Context,
    private val onPersistProgress: (episodeId: Long, positionMs: Long, durationMs: Long) -> Unit,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var isUiVisible: Boolean = false

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val controllerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncFromPlayer()
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromPlayer()
            updateProgressTicker()
            if (!isPlaying) persistCurrentPosition()
        }
        override fun onPlaybackStateChanged(playbackState: Int) = syncFromPlayer()
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = syncFromPlayer()
    }

    private val sessionListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            val mode = when (extras.getString(FreePodcastMediaService.EXTRA_SLEEP_MODE)) {
                FreePodcastMediaService.SLEEP_MODE_END_OF_EPISODE -> SleepTimerMode.EndOfEpisode
                FreePodcastMediaService.SLEEP_MODE_COUNTDOWN -> {
                    val endMs = extras.getLong(FreePodcastMediaService.EXTRA_SLEEP_END_ELAPSED_MS, 0L)
                    if (endMs > 0L) SleepTimerMode.Countdown(endMs) else SleepTimerMode.Off
                }
                else -> SleepTimerMode.Off
            }
            _uiState.update { it.copy(sleepTimerMode = mode) }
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
                    updateProgressTicker()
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

    fun playEpisode(
        episode: EpisodeEntity,
        podcastTitle: String,
        playableUri: String,
    ) {
        val mc = controller ?: return
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false)
            putLong(EXTRA_EPISODE_ID, episode.id)
            putString(EXTRA_DESCRIPTION_HTML, episode.descriptionHtml)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(podcastTitle)
            .setArtworkUri((episode.artworkUrl)?.let(Uri::parse))
            .setExtras(extras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId("ep_${episode.id}")
            .setUri(playableUri)
            .setMediaMetadata(metadata)
            .build()

        mc.setMediaItem(mediaItem, episode.playbackPositionMs.coerceAtLeast(0L))
        mc.prepare()
        mc.play()
    }

    fun playRadioStation(title: String, subtitle: String, streamUrl: String, artworkUrl: String?) {
        val mc = controller ?: return
        val extras = Bundle().apply {
            putBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, true)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle.ifBlank { "Radio en vivo" })
            .setArtworkUri(artworkUrl?.let(Uri::parse))
            .setExtras(extras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId("radio_${streamUrl.hashCode()}")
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
        if (mc.isPlaying) mc.pause() else mc.play()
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

    fun cycleSpeed() {
        val mc = controller ?: return
        if (_uiState.value.isLiveRadio) return
        val speeds = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val current = mc.playbackParameters.speed
        val next = speeds.firstOrNull { it > current + 0.05f } ?: speeds.first()
        mc.setPlaybackSpeed(next)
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
        controller?.removeListener(controllerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    private fun syncFromPlayer() {
        val mc = controller ?: return
        val item = mc.currentMediaItem
        val meta = item?.mediaMetadata
        val extras = meta?.extras
        val isLive = extras?.getBoolean(FreePodcastMediaService.EXTRA_IS_LIVE_RADIO, false) == true
        val episodeId = extras?.getLong(EXTRA_EPISODE_ID, -1L)?.takeIf { it > 0L }

        _uiState.update { current ->
            current.copy(
                hasMedia = item != null,
                episodeId = episodeId,
                title = meta?.title?.toString().orEmpty(),
                subtitle = meta?.artist?.toString().orEmpty(),
                artworkUrl = meta?.artworkUri?.toString(),
                descriptionHtml = extras?.getString(EXTRA_DESCRIPTION_HTML).orEmpty(),
                isLiveRadio = isLive,
                isPlaying = mc.isPlaying,
                isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                positionMs = if (isLive) 0L else mc.currentPosition.coerceAtLeast(0L),
                durationMs = if (isLive) 0L else mc.duration.coerceAtLeast(0L),
                playbackSpeed = mc.playbackParameters.speed,
            )
        }
    }

    private fun updateProgressTicker() {
        progressJob?.cancel()
        val mc = controller ?: return
        if (!isUiVisible || !mc.isPlaying || _uiState.value.isLiveRadio) return

        progressJob = scope.launch {
            var ticks = 0
            while (true) {
                syncFromPlayer()
                if (++ticks % 10 == 0) persistCurrentPosition()
                delay(1_000L)
            }
        }
    }

    private fun persistCurrentPosition() {
        val state = _uiState.value
        val epId = state.episodeId ?: return
        if (!state.isLiveRadio && state.durationMs > 0L) {
            onPersistProgress(epId, state.positionMs, state.durationMs)
        }
    }

    companion object {
        private const val EXTRA_EPISODE_ID = "episode_id"
        private const val EXTRA_DESCRIPTION_HTML = "description_html"
    }
}
