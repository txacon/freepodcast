package com.freepodcast.playback

import com.freepodcast.core.settings.BufferProfile

/**
 * Buffer-aware pause/resume policy for live radio streams.
 *
 * Live streams have no fixed timeline, so pausing longer than the active
 * [BufferProfile]'s ring buffer leaves stale buffered audio behind. Once
 * paused past [staleThresholdMs], resuming reconnects cleanly to the live edge.
 */
object LiveStreamPausePolicy {

    fun staleThresholdMs(profile: BufferProfile): Long = when (profile) {
        BufferProfile.LOW_DATA -> 10_000L
        BufferProfile.BATTERY_SAVER -> 20_000L
        BufferProfile.LOW_COVERAGE -> 35_000L
    }

    fun releaseDelayMs(profile: BufferProfile): Long = when (profile) {
        BufferProfile.LOW_DATA -> 12_000L
        BufferProfile.BATTERY_SAVER -> 25_000L
        BufferProfile.LOW_COVERAGE -> 40_000L
    }

    fun shouldReconnectToLive(pausedDurationMs: Long, profile: BufferProfile): Boolean =
        pausedDurationMs >= staleThresholdMs(profile)
}
