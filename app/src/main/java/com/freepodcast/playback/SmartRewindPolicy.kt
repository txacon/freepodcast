package com.freepodcast.playback

/**
 * Pure-Kotlin policy governing smart rewind behavior on resume after a manual
 * pause or a transient audio focus loss.
 */
object SmartRewindPolicy {

    const val SHORT_PAUSE_THRESHOLD_MS = 3 * 60_000L
    const val SHORT_PAUSE_REWIND_MS = 5_000L
    const val SHORT_PAUSE_MIN_POSITION_MS = 7_000L

    const val LONG_PAUSE_THRESHOLD_MS = 15 * 60_000L
    const val LONG_PAUSE_REWIND_MS = 10_000L
    const val LONG_PAUSE_MIN_POSITION_MS = 12_000L

    const val TRANSIENT_FOCUS_MIN_MS = 800L
    const val TRANSIENT_FOCUS_MAX_MS = 60_000L
    const val TRANSIENT_FOCUS_REWIND_MS = 2_000L
    const val TRANSIENT_FOCUS_MIN_POSITION_MS = 3_000L

    /**
     * Computes the seek-back target position in milliseconds when resuming after
     * a manual pause, or `null` if no rewind should occur.
     */
    fun computeManualPauseTargetPositionMs(
        currentPositionMs: Long,
        pausedDurationMs: Long,
        isLiveRadio: Boolean,
        skipIntroMs: Long = 0L,
    ): Long? {
        if (isLiveRadio || pausedDurationMs < SHORT_PAUSE_THRESHOLD_MS) return null

        val (rewindMs, minPositionMs) = if (pausedDurationMs >= LONG_PAUSE_THRESHOLD_MS) {
            LONG_PAUSE_REWIND_MS to LONG_PAUSE_MIN_POSITION_MS
        } else {
            SHORT_PAUSE_REWIND_MS to SHORT_PAUSE_MIN_POSITION_MS
        }

        if (currentPositionMs <= minPositionMs) return null
        return applyRewindWithFloor(currentPositionMs, rewindMs, skipIntroMs)
    }

    /**
     * Computes the seek-back target position in milliseconds when resuming after
     * a transient audio focus loss/ducking window, or `null` if no rewind applies.
     */
    fun computeTransientFocusRewindTargetMs(
        currentPositionMs: Long,
        suppressedDurationMs: Long,
        isLiveRadio: Boolean,
        skipIntroMs: Long = 0L,
    ): Long? {
        if (isLiveRadio) return null
        if (suppressedDurationMs < TRANSIENT_FOCUS_MIN_MS || suppressedDurationMs > TRANSIENT_FOCUS_MAX_MS) {
            return null
        }
        if (currentPositionMs <= TRANSIENT_FOCUS_MIN_POSITION_MS) return null

        return applyRewindWithFloor(currentPositionMs, TRANSIENT_FOCUS_REWIND_MS, skipIntroMs)
    }

    private fun applyRewindWithFloor(
        currentPositionMs: Long,
        rewindMs: Long,
        skipIntroMs: Long,
    ): Long? {
        val minFloor = if (skipIntroMs > 0L && currentPositionMs >= skipIntroMs) skipIntroMs else 0L
        val target = (currentPositionMs - rewindMs).coerceAtLeast(minFloor)
        return target.takeIf { it < currentPositionMs }
    }
}
