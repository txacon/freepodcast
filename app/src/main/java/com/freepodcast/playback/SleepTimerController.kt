package com.freepodcast.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SleepTimerMode {
    data object Off : SleepTimerMode

    /**
     * Stores the monotonic [endElapsedRealtimeMs] deadline so the service sleeps in one shot
     * until the final 10-second fade-out window instead of waking the CPU every second.
     * The UI computes remaining seconds on demand while visible.
     */
    data class Countdown(val endElapsedRealtimeMs: Long) : SleepTimerMode {
        fun remainingSeconds(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
            ((endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L) + 999L) / 1_000L
    }

    data object EndOfEpisode : SleepTimerMode
}

/**
 * Manages the sleep timer with near-zero CPU wakeups during the countdown and a smooth
 * 10-second volume fade-out before pausing playback and invoking [onTimerExpired].
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val setPlayerVolume: (Float) -> Unit,
    private val setPauseAtEndOfMediaItem: (Boolean) -> Unit,
    private val onTimerExpired: () -> Unit,
) {
    private val _mode = MutableStateFlow<SleepTimerMode>(SleepTimerMode.Off)
    val mode: StateFlow<SleepTimerMode> = _mode.asStateFlow()

    private var timerJob: Job? = null

    fun startMinutes(minutes: Int) {
        require(minutes > 0) { "Minutes must be positive" }
        cancel()

        val totalMs = minutes * 60_000L
        val endElapsedMs = SystemClock.elapsedRealtime() + totalMs
        _mode.value = SleepTimerMode.Countdown(endElapsedMs)

        timerJob = scope.launch {
            val sleepUntilFadeMs = (totalMs - FADE_OUT_DURATION_MS).coerceAtLeast(0L)
            if (sleepUntilFadeMs > 0L) {
                delay(sleepUntilFadeMs)
            }
            val fadeDurationMs = (endElapsedMs - SystemClock.elapsedRealtime())
                .coerceIn(0L, FADE_OUT_DURATION_MS)
            runFadeOut(fadeDurationMs)
            finishTimer()
        }
    }

    fun startEndOfEpisode() {
        cancel()
        setPauseAtEndOfMediaItem(true)
        _mode.value = SleepTimerMode.EndOfEpisode
    }

    fun onEpisodeEnded() {
        if (_mode.value == SleepTimerMode.EndOfEpisode) {
            finishTimer()
        }
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        setPauseAtEndOfMediaItem(false)
        setPlayerVolume(1.0f)
        _mode.value = SleepTimerMode.Off
    }

    private suspend fun runFadeOut(durationMs: Long) {
        if (durationMs <= 0L) return
        val steps = FADE_STEPS
        val stepDelayMs = (durationMs / steps).coerceAtLeast(50L)
        for (step in steps downTo 1) {
            setPlayerVolume(step.toFloat() / steps)
            delay(stepDelayMs)
        }
    }

    private fun finishTimer() {
        timerJob = null
        setPauseAtEndOfMediaItem(false)
        _mode.value = SleepTimerMode.Off
        onTimerExpired()
        // Restore volume after pausing so the next playback session starts at normal volume.
        setPlayerVolume(1.0f)
    }

    companion object {
        private const val FADE_OUT_DURATION_MS = 10_000L
        private const val FADE_STEPS = 20
    }
}
