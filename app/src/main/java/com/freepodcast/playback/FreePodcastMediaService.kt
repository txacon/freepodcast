package com.freepodcast.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.freepodcast.MainActivity
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Battery-optimized [MediaSessionService] using a **single** long-lived [ExoPlayer]
 * and [AdaptiveBatteryLoadControl] so transitioning between local files and remote streams
 * never tears down or duplicates threads, codecs, or MediaSession bindings.
 */
@OptIn(UnstableApi::class)
class FreePodcastMediaService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serviceIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var player: ExoPlayer
    private lateinit var loadControl: AdaptiveBatteryLoadControl
    private var activeProfile: PlaybackProfile = PlaybackProfile.LOCAL_FILE
    private var activeContentKind: AudioContentKind = AudioContentKind.PODCAST_SPEECH
    private var mediaSession: MediaSession? = null

    private var lastEpisodeId: Long? = null
    private var lastPositionMs: Long = 0L
    private var lastDurationMs: Long = 0L
    private var lastIsLive: Boolean = false

    private lateinit var sleepTimerController: SleepTimerController

    private val playerListener = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val oldEpisodeId = oldPosition.mediaItem?.mediaMetadata?.extras
                ?.getLong(EXTRA_EPISODE_ID, -1L)
                ?.takeIf { it > 0L }
            if (oldEpisodeId != null && oldEpisodeId == lastEpisodeId && !lastIsLive) {
                lastPositionMs = oldPosition.positionMs.coerceAtLeast(0L)
            }
            val newEpisodeId = newPosition.mediaItem?.mediaMetadata?.extras
                ?.getLong(EXTRA_EPISODE_ID, -1L)
                ?.takeIf { it > 0L }
            if (newEpisodeId != null && newEpisodeId == lastEpisodeId && !lastIsLive) {
                lastPositionMs = newPosition.positionMs.coerceAtLeast(0L)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            persistLastTrackedProgress()
            if (mediaItem == null) {
                lastEpisodeId = null
                lastPositionMs = 0L
                lastDurationMs = 0L
                lastIsLive = false
                return
            }
            val extras = mediaItem.mediaMetadata.extras
            val isLiveRadio = extras?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
            val newEpisodeId = extras?.getLong(EXTRA_EPISODE_ID, -1L)?.takeIf { it > 0L }
            lastEpisodeId = newEpisodeId
            lastIsLive = isLiveRadio
            lastPositionMs = if (isLiveRadio) 0L else player.currentPosition.coerceAtLeast(0L)
            val duration = player.duration
            lastDurationMs = if (!isLiveRadio && duration != C.TIME_UNSET && duration > 0L) duration else 0L

            if (isLiveRadio && sleepTimerController.mode.value == SleepTimerMode.EndOfEpisode) {
                sleepTimerController.cancel()
            }
            updateRoutingForMediaItem(mediaItem)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            // Avoid vendor HAL issues where audio offload locks speed at 1.0x during 1.25x..2.0x playback.
            val targetOffloadMode = if (playbackParameters.speed == 1.0f) {
                AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
            } else {
                AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
            }
            val currentMode = player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode
            if (currentMode != targetOffloadMode) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setAudioOffloadPreferences(
                        AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(targetOffloadMode)
                            .setIsGaplessSupportRequired(false)
                            .setIsSpeedChangeSupportRequired(true)
                            .build(),
                    )
                    .build()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            snapshotCurrentTrack()
            if (!isPlaying) {
                persistLastTrackedProgress()
            }
            updateWakeMode(isPlaying = isPlaying, playbackState = player.playbackState)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            snapshotCurrentTrack()
            if (playbackState == Player.STATE_ENDED) {
                persistLastTrackedProgress()
                sleepTimerController.onEpisodeEnded()
            }
            updateWakeMode(isPlaying = player.isPlaying, playbackState = playbackState)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    sleepTimerController.mode.value == SleepTimerMode.EndOfEpisode
                ) {
                    sleepTimerController.onEpisodeEnded()
                }
                // Immediately drop WakeLocks on pause or end-of-episode stop.
                player.setWakeMode(C.WAKE_MODE_NONE)
            } else {
                updateWakeMode(isPlaying = player.isPlaying, playbackState = player.playbackState)
            }
        }
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(CMD_SET_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_SET_SLEEP_TIMER -> {
                    val endOfEpisode = args.getBoolean(ARG_END_OF_EPISODE, false)
                    if (endOfEpisode) {
                        val isLive = player.currentMediaItem?.mediaMetadata?.extras
                            ?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
                        if (!isLive) sleepTimerController.startEndOfEpisode()
                    } else {
                        val minutes = args.getInt(ARG_MINUTES, 30)
                        if (minutes > 0) sleepTimerController.startMinutes(minutes)
                    }
                }
                CMD_CANCEL_SLEEP_TIMER -> sleepTimerController.cancel()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onCreate() {
        super.onCreate()

        val bundle = PlaybackEngineFactory.createSinglePlayerBundle(this)
        player = bundle.player.apply { addListener(playerListener) }
        loadControl = bundle.loadControl

        sleepTimerController = SleepTimerController(
            context = this,
            scope = serviceScope,
            setPlayerVolume = { volume -> player.volume = volume },
            setPauseAtEndOfMediaItem = { pauseAtEnd -> player.pauseAtEndOfMediaItems = pauseAtEnd },
            onTimerExpired = {
                player.pause()
                player.setWakeMode(C.WAKE_MODE_NONE)
            },
        )

        val launchIntent = Intent(this, MainActivity::class.java)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .setCallback(sessionCallback)
            .build()

        serviceScope.launch {
            sleepTimerController.mode.collect { mode ->
                val extras = Bundle().apply {
                    when (mode) {
                        SleepTimerMode.Off -> putString(EXTRA_SLEEP_MODE, SLEEP_MODE_OFF)
                        SleepTimerMode.EndOfEpisode -> putString(EXTRA_SLEEP_MODE, SLEEP_MODE_END_OF_EPISODE)
                        is SleepTimerMode.Countdown -> {
                            putString(EXTRA_SLEEP_MODE, SLEEP_MODE_COUNTDOWN)
                            putLong(EXTRA_SLEEP_END_ELAPSED_MS, mode.endElapsedRealtimeMs)
                        }
                    }
                }
                mediaSession?.setSessionExtras(extras)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        snapshotCurrentTrack()
        persistLastTrackedProgress()
        val currentPlayer = mediaSession?.player
        if (currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        snapshotCurrentTrack()
        persistLastTrackedProgress()
        sleepTimerController.release()
        serviceScope.cancel()
        mediaSession?.run {
            player.removeListener(playerListener)
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun snapshotCurrentTrack() {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem ?: return
        val extras = item.mediaMetadata.extras
        val isLive = extras?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
        val episodeId = extras?.getLong(EXTRA_EPISODE_ID, -1L)?.takeIf { it > 0L }
        lastEpisodeId = episodeId
        lastIsLive = isLive
        if (!isLive && episodeId != null) {
            lastPositionMs = player.currentPosition.coerceAtLeast(0L)
            val duration = player.duration
            if (duration != C.TIME_UNSET && duration > 0L) {
                lastDurationMs = duration
            }
        } else {
            lastPositionMs = 0L
            lastDurationMs = 0L
        }
    }

    private fun persistLastTrackedProgress() {
        val episodeId = lastEpisodeId ?: return
        if (lastIsLive) return
        val durationMs = lastDurationMs
        if (durationMs <= 0L) return
        val positionMs = lastPositionMs.coerceAtLeast(0L)
        val isPlayed = positionMs >= (durationMs * 0.95).toLong()
        val playedAt = System.currentTimeMillis()
        val appContext = applicationContext

        serviceIoScope.launch {
            val db = FreePodcastDatabase.getInstance(appContext)
            db.episodeDao().updateProgress(
                episodeId = episodeId,
                positionMs = positionMs,
                durationMs = durationMs,
                isPlayed = isPlayed,
                playedAt = playedAt,
            )
            if (isPlayed) {
                db.playbackQueueDao().deleteByEpisodeId(episodeId)
            }
        }
    }

    private fun updateRoutingForMediaItem(mediaItem: MediaItem) {
        val uri = mediaItem.localConfiguration?.uri
        val targetProfile = PlaybackEngineFactory.profileForUri(uri)
        val isRadio = mediaItem.mediaMetadata.extras?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
        val targetKind = if (isRadio) AudioContentKind.RADIO_MUSIC else AudioContentKind.PODCAST_SPEECH

        activeProfile = targetProfile
        loadControl.isLocalPlayback = (targetProfile == PlaybackProfile.LOCAL_FILE)

        if (targetKind != activeContentKind) {
            activeContentKind = targetKind
            player.setAudioAttributes(
                PlaybackEngineFactory.createAudioAttributes(targetKind),
                /* handleAudioFocus= */ true,
            )
        }
        updateWakeMode(isPlaying = player.isPlaying, playbackState = player.playbackState)
    }

    private fun updateWakeMode(isPlaying: Boolean, playbackState: Int) {
        val shouldHoldWakeLock = isPlaying || (player.playWhenReady && playbackState == Player.STATE_BUFFERING)
        val wakeMode = if (!shouldHoldWakeLock) {
            C.WAKE_MODE_NONE
        } else {
            when (activeProfile) {
                PlaybackProfile.LOCAL_FILE -> C.WAKE_MODE_LOCAL
                PlaybackProfile.NETWORK_STREAM -> C.WAKE_MODE_NETWORK
            }
        }
        player.setWakeMode(wakeMode)
    }

    companion object {
        const val CMD_SET_SLEEP_TIMER = "com.freepodcast.CMD_SET_SLEEP_TIMER"
        const val CMD_CANCEL_SLEEP_TIMER = "com.freepodcast.CMD_CANCEL_SLEEP_TIMER"
        const val ARG_MINUTES = "minutes"
        const val ARG_END_OF_EPISODE = "end_of_episode"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_IS_LIVE_RADIO = "is_live_radio"
        const val EXTRA_SLEEP_MODE = "sleep_mode"
        const val EXTRA_SLEEP_END_ELAPSED_MS = "sleep_end_elapsed_ms"
        const val SLEEP_MODE_OFF = "off"
        const val SLEEP_MODE_COUNTDOWN = "countdown"
        const val SLEEP_MODE_END_OF_EPISODE = "end_of_episode"
    }
}
