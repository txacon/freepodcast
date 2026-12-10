package com.freepodcast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.freepodcast.core.device.BufferBudget

/**
 * Single [LoadControl] implementation that dynamically adapts buffering thresholds between
 * local downloaded files and network/radio streams without tearing down or recreating ExoPlayer.
 *
 * - Local playback (`isLocalPlayback = true`): uses 2.5s..10s hysteresis and starts in 250ms,
 *   avoiding rapid disk-read toggling and preventing large RAM buffer allocation.
 * - Streaming / live radio (`isLocalPlayback = false`): delegates to DefaultLoadControl using
 *   the device-adaptive [BufferBudget] burst window so the Wi-Fi/cellular modem can drop into
 *   RRC-IDLE between bursts, keeping a back-buffer for instant rewinds without re-fetching.
 */
@OptIn(UnstableApi::class)
class AdaptiveBatteryLoadControl(
    budget: BufferBudget,
) : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset= */ true, budget.allocatorSegmentBytes),
    budget.streamMinBufferMs,
    budget.streamMaxBufferMs,
    budget.streamPlaybackMs,
    budget.streamRebufferMs,
    budget.targetBufferBytes,
    /* prioritizeTimeOverSizeThresholds= */ true,
    budget.streamBackBufferMs,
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
    }
}

object PlaybackLoadControlFactory {
    @OptIn(UnstableApi::class)
    fun createAdaptive(budget: BufferBudget): AdaptiveBatteryLoadControl =
        AdaptiveBatteryLoadControl(budget)
}
