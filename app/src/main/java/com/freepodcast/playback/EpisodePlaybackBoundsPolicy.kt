package com.freepodcast.playback

/**
 * Pure-Kotlin policy governing per-podcast intro/outro skip bounds and episode
 * completion thresholds.
 */
object EpisodePlaybackBoundsPolicy {

    const val COMPLETION_RATIO = 0.95
    const val MIN_REMAINING_AFTER_INTRO_MS = 10_000L
    const val MIN_PLAYABLE_BEFORE_OUTRO_MS = 15_000L
    const val MAX_SKIP_SECONDS = 600
    const val CONTINUE_LISTENING_MIN_POSITION_MS = 30_000L

    /** Clamps a user-configured skip duration (in seconds) to `[0, MAX_SKIP_SECONDS]`. */
    fun normalizeSkipSeconds(seconds: Int): Int = seconds.coerceIn(0, MAX_SKIP_SECONDS)

    /**
     * Resolves the initial playback position in milliseconds, honoring any positive
     * saved position or applying [skipIntroSeconds] when safe.
     */
    fun resolveStartPositionMs(
        savedPositionMs: Long,
        durationMs: Long,
        skipIntroSeconds: Int,
    ): Long {
        if (savedPositionMs > 0L) return savedPositionMs

        val normalized = normalizeSkipSeconds(skipIntroSeconds)
        if (normalized <= 0) return 0L

        val introMs = normalized * 1_000L
        if (durationMs > 0L && introMs >= durationMs - MIN_REMAINING_AFTER_INTRO_MS) {
            return 0L
        }
        return introMs
    }

    /**
     * Resolves the timestamp in milliseconds at which outro skipping should trigger,
     * or `null` when outro skipping is disabled or unsafe for the episode duration.
     */
    fun resolveOutroTriggerPositionMs(
        durationMs: Long,
        skipOutroSeconds: Int,
    ): Long? {
        val normalized = normalizeSkipSeconds(skipOutroSeconds)
        if (normalized <= 0 || durationMs <= 0L) return null

        val triggerMs = durationMs - (normalized * 1_000L)
        return triggerMs.takeIf { it >= MIN_PLAYABLE_BEFORE_OUTRO_MS }
    }

    /**
     * Returns the outro trigger position in milliseconds if an outro trigger should be
     * armed from [currentPositionMs], or `null` if already past it or disabled.
     */
    fun shouldArmOutroTrigger(
        currentPositionMs: Long,
        durationMs: Long,
        skipOutroSeconds: Int,
    ): Long? {
        val triggerMs = resolveOutroTriggerPositionMs(durationMs, skipOutroSeconds) ?: return null
        return triggerMs.takeIf { currentPositionMs.coerceAtLeast(0L) < it }
    }

    /**
     * Determines whether an episode at [positionMs] of [durationMs] should be
     * considered completed, factoring in [COMPLETION_RATIO] and any active outro skip.
     */
    fun isEpisodeCompleted(
        positionMs: Long,
        durationMs: Long,
        skipOutroSeconds: Int = 0,
    ): Boolean {
        if (durationMs <= 0L || positionMs < 0L) return false

        val ratioThreshold = (durationMs * COMPLETION_RATIO).toLong()
        val outroTrigger = resolveOutroTriggerPositionMs(durationMs, skipOutroSeconds)
        val threshold = if (outroTrigger != null) minOf(ratioThreshold, outroTrigger) else ratioThreshold
        return positionMs >= threshold
    }
}
