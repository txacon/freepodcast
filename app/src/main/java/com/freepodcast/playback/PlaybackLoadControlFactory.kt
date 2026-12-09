package com.freepodcast.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Single [LoadControl] implementation that dynamically adapts buffering thresholds between
 * local downloaded files and network/radio streams without tearing down or recreating ExoPlayer.
 *
 * - Local playback (`isLocalPlayback = true`): uses 2.5s..10s hysteresis and starts in 250ms,
 *   avoiding rapid disk-read toggling and preventing 3-minute RAM buffer allocation.
 * - Streaming / live radio (`isLocalPlayback = false`): delegates to DefaultLoadControl's
 *   30s..180s burst window so the Wi-Fi/cellular modem can drop into RRC-IDLE between bursts,
 *   keeping a 30s back-buffer for instant 15s/30s rewinds without re-fetching.
 */
@OptIn(UnstableApi::class)
class AdaptiveBatteryLoadControl : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset= */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    STREAM_MIN_BUFFER_MS,
    STREAM_MAX_BUFFER_MS,
    STREAM_BUFFER_FOR_PLAYBACK_MS,
    STREAM_BUFFER_AFTER_REBUFFER_MS,
    C.LENGTH_UNSET,
    /* prioritizeTimeOverSizeThresholds= */ true,
    STREAM_BACK_BUFFER_MS,
    /* retainBackBufferFromKeyframe= */ false,
) {
    @Volatile
    var isLocalPlayback: Boolean = true

    private var localLoadingActive: Boolean = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (isLocalPlayback) {
            val bufferedUs = parameters.bufferedDurationUs
            localLoadingActive = when {
                bufferedUs >= LOCAL_MAX_BUFFER_US -> false
                bufferedUs < LOCAL_MIN_BUFFER_US -> true
                else -> localLoadingActive
            }
            return localLoadingActive
        }
        return super.shouldContinueLoading(parameters)
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (isLocalPlayback) {
            val requiredUs = if (parameters.rebuffering) {
                LOCAL_BUFFER_AFTER_REBUFFER_US
            } else {
                LOCAL_BUFFER_FOR_PLAYBACK_US
            }
            return parameters.bufferedDurationUs >= requiredUs
        }
        return super.shouldStartPlayback(parameters)
    }

    companion object {
        private const val LOCAL_MIN_BUFFER_US = 2_500_000L
        private const val LOCAL_MAX_BUFFER_US = 10_000_000L
        private const val LOCAL_BUFFER_FOR_PLAYBACK_US = 250_000L
        private const val LOCAL_BUFFER_AFTER_REBUFFER_US = 500_000L

        private const val STREAM_MIN_BUFFER_MS = 30_000
        private const val STREAM_MAX_BUFFER_MS = 180_000
        private const val STREAM_BUFFER_FOR_PLAYBACK_MS = 2_500
        private const val STREAM_BUFFER_AFTER_REBUFFER_MS = 5_000
        private const val STREAM_BACK_BUFFER_MS = 30_000
    }
}

object PlaybackLoadControlFactory {
    @OptIn(UnstableApi::class)
    fun createAdaptive(): AdaptiveBatteryLoadControl = AdaptiveBatteryLoadControl()
}
