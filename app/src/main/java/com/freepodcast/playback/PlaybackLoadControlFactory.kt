package com.freepodcast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.freepodcast.core.device.BufferBudget
import com.freepodcast.core.settings.BufferProfile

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

    @Volatile
    var bufferProfile: BufferProfile = BufferProfile.BATTERY_SAVER

    private var localLoadingActive: Boolean = false
    private var streamLoadingActive: Boolean = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val bufferedUs = parameters.bufferedDurationUs
        if (isLocalPlayback) {
            localLoadingActive = updateHysteresis(
                bufferedUs = bufferedUs,
                minBufferUs = LOCAL_MIN_BUFFER_US,
                maxBufferUs = LOCAL_MAX_BUFFER_US,
                currentlyLoading = localLoadingActive,
            )
            return localLoadingActive
        }
        return when (bufferProfile) {
            BufferProfile.BATTERY_SAVER -> super.shouldContinueLoading(parameters)
            BufferProfile.LOW_COVERAGE -> {
                streamLoadingActive = updateHysteresis(
                    bufferedUs = bufferedUs,
                    minBufferUs = LOW_COVERAGE_MIN_BUFFER_US,
                    maxBufferUs = LOW_COVERAGE_MAX_BUFFER_US,
                    currentlyLoading = streamLoadingActive,
                )
                streamLoadingActive
            }
            BufferProfile.LOW_DATA -> {
                streamLoadingActive = updateHysteresis(
                    bufferedUs = bufferedUs,
                    minBufferUs = LOW_DATA_MIN_BUFFER_US,
                    maxBufferUs = LOW_DATA_MAX_BUFFER_US,
                    currentlyLoading = streamLoadingActive,
                )
                streamLoadingActive
            }
        }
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
        return when (bufferProfile) {
            BufferProfile.BATTERY_SAVER -> super.shouldStartPlayback(parameters)
            BufferProfile.LOW_COVERAGE -> {
                val requiredUs = if (parameters.rebuffering) {
                    LOW_COVERAGE_BUFFER_AFTER_REBUFFER_US
                } else {
                    LOW_COVERAGE_BUFFER_FOR_PLAYBACK_US
                }
                parameters.bufferedDurationUs >= requiredUs
            }
            BufferProfile.LOW_DATA -> {
                val requiredUs = if (parameters.rebuffering) {
                    LOW_DATA_BUFFER_AFTER_REBUFFER_US
                } else {
                    LOW_DATA_BUFFER_FOR_PLAYBACK_US
                }
                parameters.bufferedDurationUs >= requiredUs
            }
        }
    }

    private fun updateHysteresis(
        bufferedUs: Long,
        minBufferUs: Long,
        maxBufferUs: Long,
        currentlyLoading: Boolean,
    ): Boolean = when {
        bufferedUs >= maxBufferUs -> false
        bufferedUs < minBufferUs -> true
        else -> currentlyLoading
    }

    companion object {
        private const val LOCAL_MIN_BUFFER_US = 2_500_000L
        private const val LOCAL_MAX_BUFFER_US = 10_000_000L
        private const val LOCAL_BUFFER_FOR_PLAYBACK_US = 250_000L
        private const val LOCAL_BUFFER_AFTER_REBUFFER_US = 500_000L

        private const val LOW_COVERAGE_MIN_BUFFER_US = 45_000_000L
        private const val LOW_COVERAGE_MAX_BUFFER_US = 240_000_000L
        private const val LOW_COVERAGE_BUFFER_FOR_PLAYBACK_US = 3_000_000L
        private const val LOW_COVERAGE_BUFFER_AFTER_REBUFFER_US = 6_000_000L

        private const val LOW_DATA_MIN_BUFFER_US = 15_000_000L
        private const val LOW_DATA_MAX_BUFFER_US = 45_000_000L
        private const val LOW_DATA_BUFFER_FOR_PLAYBACK_US = 1_500_000L
        private const val LOW_DATA_BUFFER_AFTER_REBUFFER_US = 3_000_000L
    }
}

object PlaybackLoadControlFactory {
    @OptIn(UnstableApi::class)
    fun createAdaptive(budget: BufferBudget): AdaptiveBatteryLoadControl =
        AdaptiveBatteryLoadControl(budget)
}
