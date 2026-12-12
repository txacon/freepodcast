package com.freepodcast.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.room.withTransaction
import com.freepodcast.MainActivity
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.stats.ListeningStatsRepository
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.widget.FreePodcastWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/**
 * Battery-optimized [MediaLibraryService] using a **single** long-lived [ExoPlayer]
 * and [AdaptiveBatteryLoadControl] so transitioning between local files and remote streams
 * never tears down or duplicates threads, codecs, or MediaSession bindings.
 */
@OptIn(UnstableApi::class)
class FreePodcastMediaService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serviceIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var player: ExoPlayer
    private lateinit var loadControl: AdaptiveBatteryLoadControl
    private lateinit var libraryTreeProvider: MediaLibraryTreeProvider
    private lateinit var settingsRepository: AppSettingsRepository
    private var activeProfile: PlaybackProfile = PlaybackProfile.LOCAL_FILE
    private var activeContentKind: AudioContentKind = AudioContentKind.PODCAST_SPEECH
    private var mediaLibrarySession: MediaLibrarySession? = null

    private var hardwareOffloadEnabled: Boolean = true
    private var skipSilenceEnabled: Boolean = false
    private var voiceBoostEnabled: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var voiceEqualizer: Equalizer? = null
    private var loudnessEnhancerSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var seekBackMs: Long = 15_000L
    private var seekForwardMs: Long = 30_000L

    private var lastEpisodeId: Long? = null
    private var lastPositionMs: Long = 0L
    private var lastDurationMs: Long = 0L
    private var lastIsLive: Boolean = false

    // Smart rewind & listening stats tracking
    private var lastPausedElapsedMs: Long = 0L
    private var lastPausedMediaId: String? = null
    private var playingStartedElapsedMs: Long = 0L
    private var liveRadioPausedAtElapsedMs: Long = 0L
    private var liveRadioReleaseJob: Job? = null
    private var liveRadioRetryAttempts: Int = 0
    private var liveRadioRetryJob: Job? = null
    private var activeSkipIntroSec: Int = 0
    private var activeSkipOutroSec: Int = 0
    private var lastSkipOutroSec: Int = 0
    private var outroPlayerMessage: PlayerMessage? = null
    private var outroSkippedForMediaId: String? = null
    private var transientFocusSuppressedAtElapsedMs: Long = 0L
    private var transientFocusSuppressedMediaId: String? = null

    // Dynamic Island / Live Capsule & live ICY / track / ID3 chapter metadata
    private var icyNowPlaying: String = ""
    private var icyStationName: String = ""
    private var icyGenre: String = ""
    private var icyUrl: String = ""
    private var icyBitrateKbps: Int = 0
    private var trackCodec: String = ""
    private var trackBitrateKbps: Int = 0
    private var trackSampleRateHz: Int = 0
    private var activeStreamUrl: String = ""
    private var activeIsLocalFile: Boolean = false
    private val collectedId3Chapters = LinkedHashMap<Long, String>()
    private var id3ChaptersJson: String = ""

    private var sessionPlayer: SessionForwardingPlayer? = null
    private var timerNotificationTickerJob: Job? = null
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
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                if (outroSkippedForMediaId != null &&
                    EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(
                        currentPositionMs = newPosition.positionMs,
                        durationMs = player.duration,
                        skipOutroSeconds = activeSkipOutroSec,
                    ) != null
                ) {
                    outroSkippedForMediaId = null
                }
                scheduleOutroMessageIfEligible()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            cancelOutroMessage()
            outroSkippedForMediaId = null
            transientFocusSuppressedAtElapsedMs = 0L
            transientFocusSuppressedMediaId = null
            cancelPendingLiveRelease()
            resetLiveRadioRetry()
            liveRadioPausedAtElapsedMs = 0L
            flushListeningStatsSegment()
            persistLastTrackedProgress()
            resetLiveStreamMetadata()
            if (mediaItem == null) {
                activeSkipIntroSec = 0
                activeSkipOutroSec = 0
                lastSkipOutroSec = 0
                lastEpisodeId = null
                lastPositionMs = 0L
                lastDurationMs = 0L
                lastIsLive = false
                lastPausedElapsedMs = 0L
                lastPausedMediaId = null
                activeStreamUrl = ""
                activeIsLocalFile = false
                applySkipSilence()
                applyVoiceBoost()
                publishSessionExtras()
                sessionPlayer?.notifyMetadataAndCommandsChanged()
                pushWidgetSnapshot()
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

            activeSkipIntroSec = if (isLiveRadio) {
                0
            } else {
                EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(extras?.getInt(EXTRA_SKIP_INTRO_SEC, 0) ?: 0)
            }
            activeSkipOutroSec = if (isLiveRadio) {
                0
            } else {
                EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(extras?.getInt(EXTRA_SKIP_OUTRO_SEC, 0) ?: 0)
            }
            lastSkipOutroSec = activeSkipOutroSec

            if (!isLiveRadio &&
                activeSkipIntroSec > 0 &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                player.currentPosition < 1_500L
            ) {
                val knownDur = if (duration != C.TIME_UNSET && duration > 0L) {
                    duration
                } else {
                    mediaItem.mediaMetadata.durationMs ?: 0L
                }
                val introPos = EpisodePlaybackBoundsPolicy.resolveStartPositionMs(0L, knownDur, activeSkipIntroSec)
                if (introPos > 0L) {
                    player.seekTo(introPos)
                    lastPositionMs = introPos
                }
            }

            if (mediaItem.mediaId != lastPausedMediaId) {
                lastPausedElapsedMs = 0L
                lastPausedMediaId = null
            }
            if (player.isPlaying) {
                playingStartedElapsedMs = SystemClock.elapsedRealtime()
            }

            val uri = mediaItem.localConfiguration?.uri
            activeStreamUrl = extras?.getString(EXTRA_STREAM_URL).orEmpty()
                .ifBlank { uri?.toString().orEmpty() }
            activeIsLocalFile = !isLiveRadio && (
                extras?.getBoolean(EXTRA_IS_LOCAL_FILE, false) == true ||
                    PlaybackEngineFactory.profileForUri(uri) == PlaybackProfile.LOCAL_FILE
                )

            if (isLiveRadio && sleepTimerController.mode.value == SleepTimerMode.EndOfEpisode) {
                sleepTimerController.cancel()
            }
            updateRoutingForMediaItem(mediaItem)
            applySkipSilence()
            applyVoiceBoost()
            if (player.playbackState == Player.STATE_READY) {
                scheduleOutroMessageIfEligible()
            }
            publishSessionExtras()
            sessionPlayer?.notifyMetadataAndCommandsChanged()
            pushWidgetSnapshot()
        }

        override fun onMetadata(metadata: Metadata) {
            var changed = false
            var icyTitleChanged = false
            var id3ChaptersChanged = false
            for (i in 0 until metadata.length()) {
                when (val entry = metadata.get(i)) {
                    is IcyInfo -> {
                        val title = entry.title?.trim().orEmpty()
                        if (title.isNotEmpty() && title != icyNowPlaying) {
                            icyNowPlaying = title
                            changed = true
                            icyTitleChanged = true
                        }
                        val url = entry.url?.trim().orEmpty()
                        if (url.isNotEmpty() && url != icyUrl) {
                            icyUrl = url
                            changed = true
                        }
                    }

                    is IcyHeaders -> {
                        val name = entry.name?.trim().orEmpty()
                        if (name.isNotEmpty() && name != icyStationName) {
                            icyStationName = name
                            changed = true
                        }
                        val genre = entry.genre?.trim().orEmpty()
                        if (genre.isNotEmpty() && genre != icyGenre) {
                            icyGenre = genre
                            changed = true
                        }
                        if (entry.bitrate > 0 && entry.bitrate != icyBitrateKbps) {
                            icyBitrateKbps = entry.bitrate
                            changed = true
                        }
                        val url = entry.url?.trim().orEmpty()
                        if (url.isNotEmpty() && icyUrl.isBlank()) {
                            icyUrl = url
                            changed = true
                        }
                    }

                    is ChapterFrame -> {
                        var title = ""
                        for (j in 0 until entry.subFrameCount) {
                            val sub = entry.getSubFrame(j)
                            if (sub is TextInformationFrame && sub.id == "TIT2") {
                                title = sub.values.firstOrNull()?.trim().orEmpty()
                                if (title.isNotEmpty()) break
                            }
                        }
                        if (title.isBlank()) {
                            title = entry.chapterId.trim()
                        }
                        val startMs = entry.startTimeMs.toLong().coerceAtLeast(0L)
                        if (title.isNotEmpty() && collectedId3Chapters[startMs] != title) {
                            collectedId3Chapters[startMs] = title
                            id3ChaptersChanged = true
                        }
                    }
                }
            }
            if (id3ChaptersChanged) {
                val jsonArray = JSONArray()
                for ((startMs, title) in collectedId3Chapters.entries.sortedBy { it.key }) {
                    jsonArray.put(
                        JSONObject().apply {
                            put("startMs", startMs)
                            put("title", title)
                        },
                    )
                }
                id3ChaptersJson = jsonArray.toString()
                changed = true
            }
            if (changed) {
                publishSessionExtras()
                sessionPlayer?.notifyMetadataAndCommandsChanged()
            }
            if (icyTitleChanged) {
                pushWidgetSnapshot()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audioFormat = findSelectedAudioFormat(tracks)
            val nextCodec = if (audioFormat != null) {
                formatCodecLabel(audioFormat.sampleMimeType, audioFormat.codecs)
            } else {
                ""
            }
            val nextSampleRate = if (audioFormat != null && audioFormat.sampleRate != Format.NO_VALUE && audioFormat.sampleRate > 0) {
                audioFormat.sampleRate
            } else {
                0
            }
            val nextBitrateKbps = if (audioFormat != null) {
                resolveBitrateKbps(audioFormat)
            } else {
                0
            }

            if (nextCodec != trackCodec ||
                nextSampleRate != trackSampleRateHz ||
                nextBitrateKbps != trackBitrateKbps
            ) {
                trackCodec = nextCodec
                trackSampleRateHz = nextSampleRate
                trackBitrateKbps = nextBitrateKbps
                publishSessionExtras()
                sessionPlayer?.notifyMetadataAndCommandsChanged()
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            updateAudioOffloadPreferences(playbackParameters.speed)
            sessionPlayer?.notifyMetadataAndCommandsChanged()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            applySkipSilence()
            applyVoiceBoost()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            when (playbackSuppressionReason) {
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> {
                    if (!isCurrentLiveRadio() && player.currentMediaItem != null) {
                        transientFocusSuppressedAtElapsedMs = SystemClock.elapsedRealtime()
                        transientFocusSuppressedMediaId = player.currentMediaItem?.mediaId
                        lastPausedElapsedMs = 0L
                    }
                }
                Player.PLAYBACK_SUPPRESSION_REASON_NONE -> {
                    applyTransientFocusRewindIfPending()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            snapshotCurrentTrack()
            if (!isPlaying) {
                flushListeningStatsSegment()
                if (outroSkippedForMediaId == null || outroSkippedForMediaId != player.currentMediaItem?.mediaId) {
                    persistLastTrackedProgress()
                }
                if (!isCurrentLiveRadio()) {
                    if (player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                        lastPausedElapsedMs = SystemClock.elapsedRealtime()
                        lastPausedMediaId = player.currentMediaItem?.mediaId
                    }
                } else {
                    lastPausedElapsedMs = 0L
                    lastPausedMediaId = null
                    if (!player.playWhenReady) {
                        markLiveRadioPaused()
                    }
                }
            } else {
                if (sleepTimerController.mode.value == SleepTimerMode.Off && player.volume < 1.0f) {
                    player.volume = 1.0f
                }
                playingStartedElapsedMs = SystemClock.elapsedRealtime()
                cancelPendingLiveRelease()
                liveRadioPausedAtElapsedMs = 0L
                if (transientFocusSuppressedAtElapsedMs > 0L) {
                    applyTransientFocusRewindIfPending()
                } else if (!isCurrentLiveRadio() &&
                    player.currentMediaItem?.mediaId == lastPausedMediaId &&
                    lastPausedElapsedMs > 0L
                ) {
                    val pausedMs = (SystemClock.elapsedRealtime() - lastPausedElapsedMs)
                        .coerceAtLeast(0L)
                    lastPausedElapsedMs = 0L
                    SmartRewindPolicy.computeManualPauseTargetPositionMs(
                        currentPositionMs = player.currentPosition,
                        pausedDurationMs = pausedMs,
                        isLiveRadio = false,
                        skipIntroMs = activeSkipIntroSec * 1_000L,
                    )?.let { player.seekTo(it) }
                }
            }
            updateWakeMode(isPlaying = isPlaying, playbackState = player.playbackState)
            pushWidgetSnapshot(isPlayingOverride = isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            snapshotCurrentTrack()
            if (playbackState == Player.STATE_READY) {
                resetLiveRadioRetry()
                scheduleOutroMessageIfEligible()
            } else if (playbackState == Player.STATE_ENDED) {
                flushListeningStatsSegment()
                persistLastTrackedProgress()
                if (!isCurrentLiveRadio()) {
                    ListeningStatsRepository.getInstance(applicationContext).recordEpisodeCompleted()
                }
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
                if (isCurrentLiveRadio()) {
                    markLiveRadioPaused()
                }
                // Immediately drop WakeLocks on pause or end-of-episode stop.
                player.setWakeMode(C.WAKE_MODE_NONE)
            } else {
                updateWakeMode(isPlaying = player.isPlaying, playbackState = player.playbackState)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            player.setWakeMode(C.WAKE_MODE_NONE)
            val isTransientNetworkError = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                -> true
                else -> false
            }
            if (isCurrentLiveRadio() &&
                player.currentMediaItem != null &&
                liveRadioRetryAttempts < 1 &&
                isTransientNetworkError
            ) {
                liveRadioRetryAttempts++
                liveRadioRetryJob?.cancel()
                liveRadioRetryJob = serviceScope.launch {
                    delay(1_500L)
                    if (isCurrentLiveRadio() &&
                        player.currentMediaItem != null &&
                        player.playbackState == Player.STATE_IDLE
                    ) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                    }
                }
            }
        }
    }

    private fun classifyController(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ControllerAccessLevel = MediaSessionAccessPolicy.classifyController(
        callerPackage = controller.packageName,
        ownPackage = packageName,
        callerUid = controller.uid,
        isMediaNotification = session.isMediaNotificationController(controller),
        isAutomotive = session.isAutomotiveController(controller),
        isAutoCompanion = session.isAutoCompanionController(controller),
    )

    private val librarySessionCallback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            return when (classifyController(session, controller)) {
                ControllerAccessLevel.REJECTED -> MediaSession.ConnectionResult.reject()
                ControllerAccessLevel.INTERNAL_APP -> {
                    val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                        .buildUpon()
                        .add(SessionCommand(CMD_SET_SLEEP_TIMER, Bundle.EMPTY))
                        .add(SessionCommand(CMD_EXTEND_SLEEP_TIMER, Bundle.EMPTY))
                        .add(SessionCommand(CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                        .add(SessionCommand(CMD_SEEK_BY_MS, Bundle.EMPTY))
                        .add(SessionCommand(CMD_UPDATE_SKIP_BOUNDS, Bundle.EMPTY))
                        .build()
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(sessionCommands)
                        .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                        .setSessionExtras(buildSessionExtrasBundle(includeStreamUrl = true))
                        .build()
                }
                ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER -> {
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
                        )
                        .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                        .setSessionExtras(buildSessionExtrasBundle(includeStreamUrl = false))
                        .build()
                }
            }
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (classifyController(session, controller) != ControllerAccessLevel.INTERNAL_APP) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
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
                CMD_EXTEND_SLEEP_TIMER -> {
                    val extraMins = args.getInt(ARG_MINUTES, SleepTimerPreferencePolicy.QUICK_EXTEND_MINUTES)
                    if (extraMins > 0) sleepTimerController.addMinutes(extraMins)
                }
                CMD_CANCEL_SLEEP_TIMER -> sleepTimerController.cancel()
                CMD_SEEK_BY_MS -> {
                    val deltaMs = args.getLong(ARG_DELTA_MS, 0L)
                    seekByDeltaMs(deltaMs)
                }
                CMD_UPDATE_SKIP_BOUNDS -> {
                    val subId = args.getLong(ARG_SUBSCRIPTION_ID, -1L)
                    val intro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(
                        args.getInt(ARG_SKIP_INTRO_SEC, 0),
                    )
                    val outro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(
                        args.getInt(ARG_SKIP_OUTRO_SEC, 0),
                    )
                    val currentSubId = player.currentMediaItem?.mediaMetadata?.extras
                        ?.getLong(EXTRA_SUBSCRIPTION_ID, -1L)
                        ?: -1L
                    if (subId > 0L && !isCurrentLiveRadio() && currentSubId == subId) {
                        activeSkipIntroSec = intro
                        activeSkipOutroSec = outro
                        lastSkipOutroSec = outro
                        outroSkippedForMediaId = null
                        scheduleOutroMessageIfEligible()
                    }
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val result = runCatching {
                LibraryResult.ofItem(
                    libraryTreeProvider.rootMediaItem(),
                    libraryTreeProvider.buildRootLibraryParams(params),
                )
            }.getOrElse {
                LibraryResult.ofError(SessionError(SessionError.ERROR_UNKNOWN, "Unable to load library root"))
            }
            return Futures.immediateFuture(result)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val isInternal = classifyController(session, browser) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                if (page < 0 || pageSize < 1) {
                    return@future LibraryResult.ofError(
                        SessionError(SessionError.ERROR_BAD_VALUE, "Invalid pagination parameters"),
                    )
                }
                runCatching {
                    val children = libraryTreeProvider.getChildren(
                        parentId = parentId,
                        page = page,
                        pageSize = pageSize,
                        includePrivate = isInternal,
                    )
                    LibraryResult.ofItemList(children, params)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    LibraryResult.ofItemList(emptyList(), params)
                }
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val isInternal = classifyController(session, browser) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                runCatching {
                    val item = libraryTreeProvider.getItem(mediaId, includePrivate = isInternal)
                        ?: return@runCatching LibraryResult.ofError(
                            SessionError(SessionError.ERROR_BAD_VALUE, "Unknown mediaId: $mediaId"),
                        )
                    LibraryResult.ofItem(item, /* params= */ null)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    LibraryResult.ofError(SessionError(SessionError.ERROR_UNKNOWN, "Unable to load item: $mediaId"))
                }
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            val isInternal = classifyController(session, browser) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                runCatching {
                    if (query.isBlank()) {
                        session.notifySearchResultChanged(browser, query, 0, params)
                        return@runCatching LibraryResult.ofVoid(params)
                    }
                    val results = libraryTreeProvider.search(query, includePrivate = isInternal)
                    session.notifySearchResultChanged(browser, query, results.size, params)
                    LibraryResult.ofVoid(params)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    runCatching { session.notifySearchResultChanged(browser, query, 0, params) }
                    LibraryResult.ofError(SessionError(SessionError.ERROR_UNKNOWN, "Unable to search library"))
                }
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val isInternal = classifyController(session, browser) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                if (page < 0 || pageSize < 1) {
                    return@future LibraryResult.ofError(
                        SessionError(SessionError.ERROR_BAD_VALUE, "Invalid search pagination"),
                    )
                }
                if (query.isBlank()) {
                    return@future LibraryResult.ofItemList(emptyList(), params)
                }
                runCatching {
                    val allResults = libraryTreeProvider.search(
                        query = query,
                        limit = 50,
                        includePrivate = isInternal,
                    )
                    val safePageSize = pageSize.coerceIn(1, 50)
                    val offset = page * safePageSize
                    val pageItems = if (offset >= allResults.size) {
                        emptyList()
                    } else {
                        allResults.subList(offset, minOf(offset + safePageSize, allResults.size))
                    }
                    LibraryResult.ofItemList(pageItems, params)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    LibraryResult.ofItemList(emptyList(), params)
                }
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val isInternal = classifyController(mediaSession, controller) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                runCatching {
                    libraryTreeProvider.resolveMediaItems(
                        requestedItems = mediaItems,
                        allowFallbackUri = isInternal,
                        includePrivate = isInternal,
                    )
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    emptyList()
                }
            }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val isInternal = classifyController(mediaSession, controller) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                runCatching {
                    val resolved = libraryTreeProvider.resolveMediaItems(
                        requestedItems = mediaItems,
                        allowFallbackUri = isInternal,
                        includePrivate = isInternal,
                    )
                    if (resolved.isEmpty()) {
                        return@runCatching MediaSession.MediaItemsWithStartPosition(
                            emptyList(),
                            C.INDEX_UNSET,
                            C.TIME_UNSET,
                        )
                    }
                    val safeIndex = if (startIndex == C.INDEX_UNSET) {
                        0
                    } else {
                        startIndex.coerceIn(0, resolved.lastIndex)
                    }
                    val resolvedStartPositionMs = if (startPositionMs != C.TIME_UNSET) {
                        startPositionMs
                    } else {
                        resolved[safeIndex].mediaMetadata.extras
                            ?.getLong(EXTRA_RESUME_POSITION_MS, 0L)
                            ?.takeIf { it > 0L }
                            ?: C.TIME_UNSET
                    }
                    MediaSession.MediaItemsWithStartPosition(resolved, safeIndex, resolvedStartPositionMs)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    MediaSession.MediaItemsWithStartPosition(
                        emptyList(),
                        C.INDEX_UNSET,
                        C.TIME_UNSET,
                    )
                }
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val isInternal = classifyController(mediaSession, controller) == ControllerAccessLevel.INTERNAL_APP
            return serviceIoScope.future {
                runCatching {
                    val items = libraryTreeProvider.getResumptionItems(includePrivate = isInternal)
                    if (items.isEmpty()) {
                        return@runCatching MediaSession.MediaItemsWithStartPosition(
                            emptyList(),
                            C.INDEX_UNSET,
                            C.TIME_UNSET,
                        )
                    }
                    val resumePositionMs = items.first().mediaMetadata.extras
                        ?.getLong(EXTRA_RESUME_POSITION_MS, 0L)
                        ?.takeIf { it > 0L }
                        ?: C.TIME_UNSET
                    MediaSession.MediaItemsWithStartPosition(items, 0, resumePositionMs)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrElse {
                    MediaSession.MediaItemsWithStartPosition(
                        emptyList(),
                        C.INDEX_UNSET,
                        C.TIME_UNSET,
                    )
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        libraryTreeProvider = MediaLibraryTreeProvider(applicationContext)
        settingsRepository = AppSettingsRepository.getInstance(applicationContext)

        val bundle = PlaybackEngineFactory.createSinglePlayerBundle(this)
        player = bundle.player.apply { addListener(playerListener) }
        loadControl = bundle.loadControl

        val forwardingPlayer = SessionForwardingPlayer(player).also { sessionPlayer = it }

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

        mediaLibrarySession = MediaLibrarySession.Builder(this, forwardingPlayer, librarySessionCallback)
            .setSessionActivity(sessionActivity)
            .build()

        serviceScope.launch {
            settingsRepository.settings.collect { settings ->
                loadControl.bufferProfile = settings.bufferProfile
                hardwareOffloadEnabled = settings.hardwareOffloadEnabled
                seekBackMs = settings.seekBackSeconds * 1_000L
                seekForwardMs = settings.seekForwardSeconds * 1_000L
                skipSilenceEnabled = settings.skipSilenceEnabled
                voiceBoostEnabled = settings.voiceBoostEnabled
                updateAudioOffloadPreferences(player.playbackParameters.speed)
                applySkipSilence()
                applyVoiceBoost()
            }
        }

        serviceScope.launch {
            sleepTimerController.mode.collect { mode ->
                publishSessionExtras()
                sessionPlayer?.notifyMetadataAndCommandsChanged()
                updateTimerNotificationTicker(mode)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FreePodcastWidgetProvider.ACTION_TOGGLE_PLAY -> {
                if (::player.isInitialized && player.mediaItemCount > 0) {
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        if (player.playbackState == Player.STATE_IDLE) {
                            player.prepare()
                        }
                        player.play()
                    }
                }
            }

            FreePodcastWidgetProvider.ACTION_SEEK_BACK -> {
                if (::player.isInitialized && !isCurrentLiveRadio() && player.mediaItemCount > 0) {
                    val backMs = settingsRepository.settings.value.seekBackSeconds * 1_000L
                    seekByDeltaMs(-backMs)
                }
            }

            FreePodcastWidgetProvider.ACTION_SEEK_FORWARD -> {
                if (::player.isInitialized && !isCurrentLiveRadio() && player.mediaItemCount > 0) {
                    val forwardMs = settingsRepository.settings.value.seekForwardSeconds * 1_000L
                    seekByDeltaMs(forwardMs)
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        snapshotCurrentTrack()
        persistLastTrackedProgress()
        val currentPlayer = mediaLibrarySession?.player
        if (currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        snapshotCurrentTrack()
        flushListeningStatsSegment()
        val isOutroSkippedCurrent = outroSkippedForMediaId != null &&
            ::player.isInitialized &&
            outroSkippedForMediaId == player.currentMediaItem?.mediaId
        persistLastTrackedProgress(
            respectSkipOutro = isOutroSkippedCurrent,
            targetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        pushWidgetSnapshot(isPlayingOverride = false)
        releaseVoiceBoostEffects()
        cancelOutroMessage()
        cancelPendingLiveRelease()
        resetLiveRadioRetry()
        liveRadioPausedAtElapsedMs = 0L
        timerNotificationTickerJob?.cancel()
        timerNotificationTickerJob = null
        sleepTimerController.release()
        serviceIoScope.cancel()
        serviceScope.cancel()
        mediaLibrarySession?.let { session ->
            player.removeListener(playerListener)
            player.release()
            session.release()
        }
        sessionPlayer = null
        mediaLibrarySession = null
        super.onDestroy()
    }

    private fun resetLiveStreamMetadata() {
        icyNowPlaying = ""
        icyStationName = ""
        icyGenre = ""
        icyUrl = ""
        icyBitrateKbps = 0
        trackCodec = ""
        trackBitrateKbps = 0
        trackSampleRateHz = 0
        collectedId3Chapters.clear()
        id3ChaptersJson = ""
    }

    private fun updateTimerNotificationTicker(mode: SleepTimerMode) {
        timerNotificationTickerJob?.cancel()
        if (mode !is SleepTimerMode.Countdown) {
            timerNotificationTickerJob = null
            return
        }
        timerNotificationTickerJob = serviceScope.launch {
            while (sleepTimerController.mode.value is SleepTimerMode.Countdown) {
                delay(60_000L)
                if (sleepTimerController.mode.value is SleepTimerMode.Countdown) {
                    sessionPlayer?.notifyMetadataAndCommandsChanged()
                }
            }
        }
    }

    private fun flushListeningStatsSegment() {
        val startedMs = playingStartedElapsedMs
        if (startedMs <= 0L) return
        playingStartedElapsedMs = 0L
        val elapsedMs = SystemClock.elapsedRealtime() - startedMs
        if (elapsedMs < 2_000L) return
        val speed = if (::player.isInitialized) player.playbackParameters.speed else 1.0f
        val skipSilence = skipSilenceEnabled && !lastIsLive
        ListeningStatsRepository.getInstance(applicationContext).recordListeningSegment(
            wallElapsedMs = elapsedMs,
            playbackSpeed = speed,
            skipSilenceEnabled = skipSilence,
            isLiveRadio = lastIsLive,
        )
    }

    private fun publishSessionExtras() {
        val session = mediaLibrarySession ?: return
        val internalExtras = buildSessionExtrasBundle(includeStreamUrl = true)
        val externalExtras = buildSessionExtrasBundle(includeStreamUrl = false)
        for (controller in session.connectedControllers) {
            val extras = if (classifyController(session, controller) == ControllerAccessLevel.INTERNAL_APP) {
                internalExtras
            } else {
                externalExtras
            }
            session.setSessionExtras(controller, extras)
        }
    }

    private fun pushWidgetSnapshot(isPlayingOverride: Boolean? = null) {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem
        val hasMedia = player.mediaItemCount > 0 && item != null
        val metadata = item?.mediaMetadata
        val isLiveRadio = metadata?.extras?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
        val title = metadata?.title?.toString().orEmpty()
        val baseSubtitle = metadata?.artist?.toString().orEmpty()
            .ifBlank { metadata?.albumTitle?.toString().orEmpty() }
        val subtitle = if (isLiveRadio && icyNowPlaying.isNotBlank()) {
            icyNowPlaying
        } else {
            baseSubtitle
        }
        val isPlaying = isPlayingOverride ?: player.isPlaying

        FreePodcastWidgetProvider.updateAllWidgets(
            context = applicationContext,
            title = title,
            subtitle = subtitle,
            isPlaying = isPlaying,
            isLiveRadio = isLiveRadio,
            hasMedia = hasMedia,
        )
    }

    private fun buildSessionExtrasBundle(includeStreamUrl: Boolean = true): Bundle = Bundle().apply {
        when (val mode = sleepTimerController.mode.value) {
            SleepTimerMode.Off -> putString(EXTRA_SLEEP_MODE, SLEEP_MODE_OFF)
            SleepTimerMode.EndOfEpisode -> putString(EXTRA_SLEEP_MODE, SLEEP_MODE_END_OF_EPISODE)
            is SleepTimerMode.Countdown -> {
                putString(EXTRA_SLEEP_MODE, SLEEP_MODE_COUNTDOWN)
                putLong(EXTRA_SLEEP_END_ELAPSED_MS, mode.endElapsedRealtimeMs)
            }
        }
        putString(EXTRA_ICY_NOW_PLAYING, icyNowPlaying)
        putString(EXTRA_ICY_STATION_NAME, icyStationName)
        putString(EXTRA_ICY_GENRE, icyGenre)
        putString(EXTRA_ICY_URL, icyUrl)
        putString(EXTRA_AUDIO_CODEC, trackCodec)
        putInt(
            EXTRA_AUDIO_BITRATE_KBPS,
            if (trackBitrateKbps > 0) trackBitrateKbps else icyBitrateKbps,
        )
        putInt(EXTRA_AUDIO_SAMPLE_RATE_HZ, trackSampleRateHz)
        if (includeStreamUrl) {
            putString(EXTRA_STREAM_URL, activeStreamUrl)
        }
        putBoolean(EXTRA_IS_LOCAL_FILE, activeIsLocalFile)
        putString(EXTRA_ID3_CHAPTERS_JSON, id3ChaptersJson)
    }

    private fun findSelectedAudioFormat(tracks: Tracks): Format? {
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        return group.getTrackFormat(i)
                    }
                }
            }
        }
        return null
    }

    private fun resolveBitrateKbps(format: Format): Int {
        val rawBps = when {
            format.bitrate != Format.NO_VALUE && format.bitrate > 0 -> format.bitrate
            format.averageBitrate != Format.NO_VALUE && format.averageBitrate > 0 -> format.averageBitrate
            else -> 0
        }
        if (rawBps <= 0) return 0
        return (rawBps / 1_000).coerceAtLeast(1)
    }

    private fun formatCodecLabel(sampleMimeType: String?, codecs: String?): String {
        val normalizedMime = sampleMimeType?.lowercase().orEmpty()
        val normalizedCodecs = codecs?.lowercase().orEmpty()
        return when (normalizedMime) {
            MimeTypes.AUDIO_AAC,
            "audio/mp4a-latm",
            -> "AAC"

            MimeTypes.AUDIO_MP4 -> when {
                normalizedCodecs.startsWith("opus") -> "Opus"
                normalizedCodecs.startsWith("alac") -> "ALAC"
                normalizedCodecs.startsWith("flac") -> "FLAC"
                else -> "AAC"
            }

            MimeTypes.AUDIO_MPEG,
            MimeTypes.AUDIO_MPEG_L1,
            MimeTypes.AUDIO_MPEG_L2,
            -> "MP3"

            MimeTypes.AUDIO_OPUS -> "Opus"
            MimeTypes.AUDIO_VORBIS -> "Vorbis"
            MimeTypes.AUDIO_FLAC -> "FLAC"
            MimeTypes.AUDIO_ALAC -> "ALAC"
            MimeTypes.AUDIO_AC3 -> "AC-3"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
            MimeTypes.AUDIO_WAV, MimeTypes.AUDIO_RAW -> "PCM"
            MimeTypes.AUDIO_OGG -> when {
                normalizedCodecs.contains("opus") -> "Opus"
                normalizedCodecs.contains("vorbis") -> "Vorbis"
                else -> "OGG"
            }

            else -> {
                if (normalizedMime.startsWith("audio/")) {
                    normalizedMime.removePrefix("audio/").uppercase()
                } else {
                    ""
                }
            }
        }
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
            val duration = player.duration
            if (duration != C.TIME_UNSET && duration > 0L) {
                lastDurationMs = duration
            }
            lastPositionMs = if (outroSkippedForMediaId == item.mediaId && lastDurationMs > 0L) {
                lastDurationMs
            } else {
                player.currentPosition.coerceAtLeast(0L)
            }
            lastSkipOutroSec = activeSkipOutroSec
        } else {
            lastPositionMs = 0L
            lastDurationMs = 0L
            lastSkipOutroSec = 0
        }
    }

    private fun persistLastTrackedProgress(
        respectSkipOutro: Boolean = false,
        targetScope: CoroutineScope = serviceIoScope,
    ) {
        val episodeId = lastEpisodeId ?: return
        if (lastIsLive) return
        val durationMs = lastDurationMs
        if (durationMs <= 0L) return
        val positionMs = lastPositionMs.coerceAtLeast(0L)
        val skipOutro = if (respectSkipOutro) lastSkipOutroSec else 0
        val isPlayed = EpisodePlaybackBoundsPolicy.isEpisodeCompleted(
            positionMs = positionMs,
            durationMs = durationMs,
            skipOutroSeconds = skipOutro,
        )
        val playedAt = System.currentTimeMillis()
        val appContext = applicationContext

        targetScope.launch {
            val db = FreePodcastDatabase.getInstance(appContext)
            db.withTransaction {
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

    private fun updateAudioOffloadPreferences(playbackSpeed: Float) {
        // Avoid vendor HAL issues where audio offload locks speed at 1.0x during 1.25x..2.0x playback,
        // bypasses silence skipping or LoudnessEnhancer DSP, and honor the user's offload setting.
        val targetOffloadMode = if (
            hardwareOffloadEnabled &&
            !skipSilenceEnabled &&
            !voiceBoostEnabled &&
            playbackSpeed == 1.0f
        ) {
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

    private fun isCurrentLiveRadio(): Boolean {
        if (!::player.isInitialized) return false
        return player.currentMediaItem?.mediaMetadata?.extras
            ?.getBoolean(EXTRA_IS_LIVE_RADIO, false) == true
    }

    private fun currentBufferProfile(): BufferProfile =
        settingsRepository.settings.value.bufferProfile

    private fun cancelPendingLiveRelease() {
        liveRadioReleaseJob?.cancel()
        liveRadioReleaseJob = null
    }

    private fun resetLiveRadioRetry() {
        liveRadioRetryJob?.cancel()
        liveRadioRetryJob = null
        liveRadioRetryAttempts = 0
    }

    private fun markLiveRadioPaused() {
        if (liveRadioPausedAtElapsedMs == 0L) {
            liveRadioPausedAtElapsedMs = SystemClock.elapsedRealtime()
        }
        scheduleLiveReleaseIfPaused()
    }

    private fun scheduleLiveReleaseIfPaused() {
        cancelPendingLiveRelease()
        if (!isCurrentLiveRadio()) return
        val delayMs = LiveStreamPausePolicy.releaseDelayMs(currentBufferProfile())
        liveRadioReleaseJob = serviceScope.launch {
            delay(delayMs)
            if (isCurrentLiveRadio() &&
                !player.playWhenReady &&
                player.playbackState != Player.STATE_IDLE
            ) {
                // Free socket, codec, and stale audio buffer while keeping the MediaItem
                // in the timeline so UI, Dynamic Island, notification, and Bluetooth stay ready.
                player.stop()
            }
        }
    }

    private fun resumeLiveRadioFreshIfStale(): Boolean {
        if (!isCurrentLiveRadio() || player.currentMediaItem == null) return false
        cancelPendingLiveRelease()
        val pausedDurationMs = if (liveRadioPausedAtElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - liveRadioPausedAtElapsedMs).coerceAtLeast(0L)
        } else {
            0L
        }
        liveRadioPausedAtElapsedMs = 0L
        if (player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED ||
            LiveStreamPausePolicy.shouldReconnectToLive(pausedDurationMs, currentBufferProfile())
        ) {
            player.seekToDefaultPosition()
            player.prepare()
            player.play()
            return true
        }
        return false
    }

    private fun applySkipSilence() {
        if (!::player.isInitialized) return
        player.skipSilenceEnabled = skipSilenceEnabled && !isCurrentLiveRadio()
    }

    private fun applyVoiceBoost() {
        if (!::player.isInitialized) return
        val sessionId = player.audioSessionId
        if (voiceBoostEnabled &&
            !isCurrentLiveRadio() &&
            sessionId != C.AUDIO_SESSION_ID_UNSET &&
            sessionId > 0
        ) {
            if (loudnessEnhancerSessionId != sessionId) {
                releaseVoiceBoostEffects()
            }
            runCatching {
                if (loudnessEnhancer == null) {
                    loudnessEnhancer = LoudnessEnhancer(sessionId)
                    loudnessEnhancerSessionId = sessionId
                }
                loudnessEnhancer?.apply {
                    setTargetGain(VOICE_BOOST_GAIN_MB)
                    enabled = true
                }
            }.onFailure {
                releaseLoudnessEnhancer()
            }
            runCatching {
                if (voiceEqualizer == null) {
                    voiceEqualizer = Equalizer(0, sessionId)
                    loudnessEnhancerSessionId = sessionId
                }
                voiceEqualizer?.let { eq ->
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (b in 0 until eq.numberOfBands.toInt()) {
                        val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                        val targetMb = when {
                            centerHz < 180 -> -300
                            centerHz in 800..4500 -> 500
                            centerHz > 4500 -> -100
                            else -> 0
                        }
                        val clamped = targetMb.coerceIn(minMb, maxMb)
                        eq.setBandLevel(b.toShort(), clamped.toShort())
                    }
                    eq.enabled = true
                }
            }.onFailure {
                releaseVoiceEqualizer()
            }
        } else {
            releaseVoiceBoostEffects()
        }
    }

    private fun releaseVoiceBoostEffects() {
        releaseLoudnessEnhancer()
        releaseVoiceEqualizer()
        loudnessEnhancerSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun releaseLoudnessEnhancer() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null
    }

    private fun releaseVoiceEqualizer() {
        runCatching {
            voiceEqualizer?.enabled = false
            voiceEqualizer?.release()
        }
        voiceEqualizer = null
    }

    private inner class SessionForwardingPlayer(wrappedPlayer: Player) : ForwardingPlayer(wrappedPlayer) {

        private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

        override fun getSeekBackIncrement(): Long = seekBackMs

        override fun getSeekForwardIncrement(): Long = seekForwardMs

        override fun seekBack() = seekByDeltaMs(-seekBackMs)

        override fun seekForward() = seekByDeltaMs(seekForwardMs)

        override fun play() {
            if (resumeLiveRadioFreshIfStale()) return
            super.play()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady && resumeLiveRadioFreshIfStale()) return
            super.setPlayWhenReady(playWhenReady)
        }

        override fun addListener(listener: Player.Listener) {
            sessionListeners.add(listener)
            super.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            sessionListeners.remove(listener)
            super.removeListener(listener)
        }

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            if (!isCurrentLiveRadio()) return base
            return base.buildUpon()
                .apply { LIVE_RADIO_HIDDEN_COMMANDS.forEach(::remove) }
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            if (isCurrentLiveRadio() && command in LIVE_RADIO_HIDDEN_COMMANDS) {
                return false
            }
            return super.isCommandAvailable(command)
        }

        override fun getMediaMetadata(): MediaMetadata {
            val baseMeta = super.getMediaMetadata()
            val timerBadge = when (val mode = sleepTimerController.mode.value) {
                is SleepTimerMode.Countdown ->
                    "⏱ ${((mode.remainingSeconds() + 59) / 60).coerceAtLeast(1)} min"
                SleepTimerMode.EndOfEpisode -> "⏱ Fin"
                SleepTimerMode.Off -> null
            }
            val effectiveBitrate = if (trackBitrateKbps > 0) trackBitrateKbps else icyBitrateKbps
            val qualityShort = listOfNotNull(
                trackCodec.ifBlank { null },
                effectiveBitrate.takeIf { it > 0 }?.let { "$it kbps" },
            ).joinToString(" · ")

            return if (isCurrentLiveRadio()) {
                val stationTitle = baseMeta.station?.toString()?.ifBlank { null }
                    ?: baseMeta.title?.toString().orEmpty()
                val displayTitle = icyNowPlaying.ifBlank { stationTitle }
                val displayArtist = listOfNotNull(
                    stationTitle.takeIf {
                        icyNowPlaying.isNotBlank() && !icyNowPlaying.equals(stationTitle, ignoreCase = true)
                    },
                    qualityShort.ifBlank { null },
                    timerBadge,
                ).joinToString(" · ").ifBlank { baseMeta.artist?.toString().orEmpty() }
                val displaySubtitle = listOfNotNull(
                    icyGenre.ifBlank { null },
                    qualityShort.ifBlank { null },
                    timerBadge,
                ).joinToString(" · ")

                baseMeta.buildUpon()
                    .setTitle(displayTitle)
                    .setDisplayTitle(displayTitle)
                    .setArtist(displayArtist)
                    .setSubtitle(displaySubtitle)
                    .setStation(stationTitle)
                    .setAlbumTitle(stationTitle)
                    .build()
            } else {
                val showName = baseMeta.albumTitle?.toString()?.ifBlank { null }
                    ?: baseMeta.artist?.toString().orEmpty()
                val speedLabel = player.playbackParameters.speed
                    .takeIf { abs(it - 1.0f) > 0.05f }
                    ?.let { String.format(Locale.US, "%.2gx", it) }
                val displayArtist = listOfNotNull(
                    showName.ifBlank { null },
                    timerBadge,
                ).joinToString(" · ")
                val displaySubtitle = listOfNotNull(
                    speedLabel,
                    qualityShort.ifBlank { null },
                    timerBadge,
                ).joinToString(" · ")

                baseMeta.buildUpon()
                    .setArtist(displayArtist)
                    .setSubtitle(displaySubtitle)
                    .build()
            }
        }

        fun notifyMetadataAndCommandsChanged() {
            val commands = availableCommands
            val metadata = mediaMetadata
            for (listener in sessionListeners) {
                listener.onAvailableCommandsChanged(commands)
                listener.onMediaMetadataChanged(metadata)
            }
        }
    }

    private fun cancelOutroMessage() {
        runCatching { outroPlayerMessage?.cancel() }
        outroPlayerMessage = null
    }

    private fun scheduleOutroMessageIfEligible() {
        cancelOutroMessage()
        if (!::player.isInitialized || isCurrentLiveRadio() || activeSkipOutroSec <= 0) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        if (outroSkippedForMediaId == mediaId) return
        val duration = player.duration
        if (duration == C.TIME_UNSET || duration <= 0L) return
        val triggerMs = EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(
            currentPositionMs = player.currentPosition,
            durationMs = duration,
            skipOutroSeconds = activeSkipOutroSec,
        ) ?: return
        val mediaIndex = player.currentMediaItemIndex
        outroPlayerMessage = player.createMessage { _, _ ->
            handleOutroTriggered(mediaId, duration)
        }
            .setLooper(player.applicationLooper)
            .setPosition(mediaIndex, triggerMs)
            .setDeleteAfterDelivery(true)
            .send()
    }

    private fun handleOutroTriggered(expectedMediaId: String, durationMs: Long) {
        outroPlayerMessage = null
        if (!::player.isInitialized || isCurrentLiveRadio() || player.currentMediaItem?.mediaId != expectedMediaId) {
            return
        }
        outroSkippedForMediaId = expectedMediaId
        lastPositionMs = durationMs
        lastDurationMs = durationMs
        when {
            sleepTimerController.mode.value == SleepTimerMode.EndOfEpisode -> {
                ListeningStatsRepository.getInstance(applicationContext).recordEpisodeCompleted()
                persistLastTrackedProgress(respectSkipOutro = true)
                player.pause()
                sleepTimerController.onEpisodeEnded()
            }
            player.hasNextMediaItem() -> {
                ListeningStatsRepository.getInstance(applicationContext).recordEpisodeCompleted()
                persistLastTrackedProgress(respectSkipOutro = true)
                lastEpisodeId = null
                lastDurationMs = 0L
                player.seekToNextMediaItem()
            }
            else -> {
                persistLastTrackedProgress(respectSkipOutro = true)
                player.seekTo(durationMs)
            }
        }
    }

    private fun applyTransientFocusRewindIfPending() {
        if (transientFocusSuppressedAtElapsedMs <= 0L) return
        val mediaId = transientFocusSuppressedMediaId
        val suppressedMs = (SystemClock.elapsedRealtime() - transientFocusSuppressedAtElapsedMs)
            .coerceAtLeast(0L)
        transientFocusSuppressedAtElapsedMs = 0L
        transientFocusSuppressedMediaId = null
        if (player.currentMediaItem?.mediaId != mediaId) return
        SmartRewindPolicy.computeTransientFocusRewindTargetMs(
            currentPositionMs = player.currentPosition,
            suppressedDurationMs = suppressedMs,
            isLiveRadio = isCurrentLiveRadio(),
            skipIntroMs = activeSkipIntroSec * 1_000L,
        )?.let { player.seekTo(it) }
    }

    private fun seekByDeltaMs(deltaMs: Long) {
        if (!::player.isInitialized || deltaMs == 0L || !player.isCurrentMediaItemSeekable) return
        val duration = player.duration
        val rawTarget = (player.currentPosition + deltaMs).coerceAtLeast(0L)
        val clampedTarget = if (duration != C.TIME_UNSET && duration > 0L) {
            rawTarget.coerceAtMost(duration)
        } else {
            rawTarget
        }
        player.seekTo(clampedTarget)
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
        const val CMD_EXTEND_SLEEP_TIMER = "com.freepodcast.CMD_EXTEND_SLEEP_TIMER"
        const val CMD_CANCEL_SLEEP_TIMER = "com.freepodcast.CMD_CANCEL_SLEEP_TIMER"
        const val CMD_SEEK_BY_MS = "com.freepodcast.CMD_SEEK_BY_MS"
        const val CMD_UPDATE_SKIP_BOUNDS = "com.freepodcast.CMD_UPDATE_SKIP_BOUNDS"
        const val ARG_MINUTES = "minutes"
        const val ARG_END_OF_EPISODE = "end_of_episode"
        const val ARG_DELTA_MS = "delta_ms"
        const val ARG_SUBSCRIPTION_ID = "subscription_id"
        const val ARG_SKIP_INTRO_SEC = "skip_intro_sec"
        const val ARG_SKIP_OUTRO_SEC = "skip_outro_sec"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_SUBSCRIPTION_ID = "subscription_id"
        const val EXTRA_DESCRIPTION_HTML = "description_html"
        const val EXTRA_CHAPTERS_URL = "chapters_url"
        const val EXTRA_ID3_CHAPTERS_JSON = "id3_chapters_json"
        const val EXTRA_IS_LIVE_RADIO = "is_live_radio"
        const val EXTRA_STREAM_URL = "stream_url"
        const val EXTRA_IS_LOCAL_FILE = "is_local_file"
        const val EXTRA_RESUME_POSITION_MS = "resume_position_ms"
        const val EXTRA_SKIP_INTRO_SEC = "skip_intro_sec"
        const val EXTRA_SKIP_OUTRO_SEC = "skip_outro_sec"
        const val EXTRA_SLEEP_MODE = "sleep_mode"
        const val EXTRA_SLEEP_END_ELAPSED_MS = "sleep_end_elapsed_ms"
        const val SLEEP_MODE_OFF = "off"
        const val SLEEP_MODE_COUNTDOWN = "countdown"
        const val SLEEP_MODE_END_OF_EPISODE = "end_of_episode"

        // Live ICY & audio track metadata extras
        const val EXTRA_ICY_NOW_PLAYING = "icy_now_playing"
        const val EXTRA_ICY_STATION_NAME = "icy_station_name"
        const val EXTRA_ICY_GENRE = "icy_genre"
        const val EXTRA_ICY_URL = "icy_url"
        const val EXTRA_AUDIO_CODEC = "audio_codec"
        const val EXTRA_AUDIO_BITRATE_KBPS = "audio_bitrate_kbps"
        const val EXTRA_AUDIO_SAMPLE_RATE_HZ = "audio_sample_rate_hz"
        private const val VOICE_BOOST_GAIN_MB = 1350
        private val LIVE_RADIO_HIDDEN_COMMANDS = setOf(
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        )
    }
}
