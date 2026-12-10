package com.freepodcast.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.freepodcast.core.device.DeviceMemoryProfile
import com.freepodcast.core.network.OkHttpFactory

enum class PlaybackProfile {
    LOCAL_FILE,
    NETWORK_STREAM,
}

enum class AudioContentKind {
    PODCAST_SPEECH,
    RADIO_MUSIC,
}

data class ManagedPlayerBundle(
    val player: ExoPlayer,
    val loadControl: AdaptiveBatteryLoadControl,
)

@OptIn(UnstableApi::class)
object PlaybackEngineFactory {

    private const val SEEK_BACK_MS = 15_000L
    private const val SEEK_FORWARD_MS = 30_000L

    fun createAudioAttributes(kind: AudioContentKind): AudioAttributes {
        val contentType = when (kind) {
            AudioContentKind.PODCAST_SPEECH -> C.AUDIO_CONTENT_TYPE_SPEECH
            AudioContentKind.RADIO_MUSIC -> C.AUDIO_CONTENT_TYPE_MUSIC
        }
        return AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(contentType)
            .build()
    }

    fun profileForUri(uri: Uri?): PlaybackProfile {
        val scheme = uri?.scheme?.lowercase()
        return if (scheme == "file" || scheme == "content") {
            PlaybackProfile.LOCAL_FILE
        } else {
            PlaybackProfile.NETWORK_STREAM
        }
    }

    /**
     * Builds a single long-lived [ExoPlayer] for [FreePodcastMediaService].
     * - [DefaultDataSource.Factory] already routes `file://`/`content://` to local disk I/O
     *   and `http(s)://` to the shared [OkHttpDataSource.Factory] without touching network for local files.
     * - Starts with [C.WAKE_MODE_NONE] so zero WakeLocks are held while idle/paused.
     */
    fun createSinglePlayerBundle(context: Context): ManagedPlayerBundle {
        val appContext = context.applicationContext

        val renderersFactory = DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setMediaCodecSelector(HardwareFirstMediaCodecSelector)

        val (_, budget) = DeviceMemoryProfile.detect(appContext)
        val loadControl = PlaybackLoadControlFactory.createAdaptive(budget)

        val okHttpFactory = OkHttpDataSource.Factory(OkHttpFactory.getClient(appContext))
        val dataSourceFactory = DefaultDataSource.Factory(appContext, okHttpFactory)

        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                createAudioAttributes(AudioContentKind.PODCAST_SPEECH),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()

        val offloadPreferences = AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
            .setIsGaplessSupportRequired(false)
            .setIsSpeedChangeSupportRequired(true)
            .build()

        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(offloadPreferences)
            .build()

        return ManagedPlayerBundle(player = player, loadControl = loadControl)
    }
}
