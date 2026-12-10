package com.freepodcast.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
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
 *
 * For countdowns longer than 15 seconds until fade-out, schedules a single
 * [AlarmManager.ELAPSED_REALTIME_WAKEUP] via [AlarmManager.setAndAllowWhileIdle] so CPU sleep
 * during hardware Audio Offload does not freeze the timer.
 */
class SleepTimerController(
    context: Context,
    private val scope: CoroutineScope,
    private val setPlayerVolume: (Float) -> Unit,
    private val setPauseAtEndOfMediaItem: (Boolean) -> Unit,
    private val onTimerExpired: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private val _mode = MutableStateFlow<SleepTimerMode>(SleepTimerMode.Off)
    val mode: StateFlow<SleepTimerMode> = _mode.asStateFlow()

    private var timerJob: Job? = null
    private var activeTimerToken: Long = 0L
    private var activeEndElapsedMs: Long = 0L
    private var pendingAlarmIntent: PendingIntent? = null
    private var isReceiverRegistered: Boolean = false
    private var isReleased: Boolean = false

    private val fadeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isReleased || intent?.action != ACTION_SLEEP_FADE) return
            val token = intent.getLongExtra(EXTRA_TIMER_TOKEN, -1L)
            if (token != activeTimerToken) return

            pendingAlarmIntent = null
            val endElapsedMs = activeEndElapsedMs
            timerJob?.cancel()
            timerJob = scope.launch {
                val remainingUntilFadeMs = (endElapsedMs - FADE_OUT_DURATION_MS) - SystemClock.elapsedRealtime()
                if (remainingUntilFadeMs > 0L) {
                    delay(remainingUntilFadeMs)
                }
                startFadeAndFinish(endElapsedMs)
            }
        }
    }

    fun startMinutes(minutes: Int) {
        require(minutes > 0) { "Minutes must be positive" }
        if (isReleased) return
        cancel()

        val token = ++activeTimerToken
        val totalMs = minutes * 60_000L
        val endElapsedMs = SystemClock.elapsedRealtime() + totalMs
        activeEndElapsedMs = endElapsedMs
        _mode.value = SleepTimerMode.Countdown(endElapsedMs)

        val sleepUntilFadeMs = (totalMs - FADE_OUT_DURATION_MS).coerceAtLeast(0L)
        if (sleepUntilFadeMs > DIRECT_DELAY_THRESHOLD_MS && alarmManager != null) {
            ensureReceiverRegistered()
            val triggerAtElapsedMs = endElapsedMs - FADE_OUT_DURATION_MS
            val intent = Intent(ACTION_SLEEP_FADE)
                .setPackage(appContext.packageName)
                .putExtra(EXTRA_TIMER_TOKEN, token)
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            pendingAlarmIntent = pendingIntent
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                pendingIntent,
            )
        } else {
            timerJob = scope.launch {
                if (sleepUntilFadeMs > 0L) {
                    delay(sleepUntilFadeMs)
                }
                startFadeAndFinish(endElapsedMs)
            }
        }
    }

    fun startEndOfEpisode() {
        if (isReleased) return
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
        activeTimerToken++
        timerJob?.cancel()
        timerJob = null
        cancelScheduledAlarm()
        setPauseAtEndOfMediaItem(false)
        setPlayerVolume(1.0f)
        _mode.value = SleepTimerMode.Off
    }

    fun release() {
        isReleased = true
        cancel()
        if (isReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(fadeReceiver) }
            isReceiverRegistered = false
        }
    }

    private fun ensureReceiverRegistered() {
        if (isReceiverRegistered) return
        ContextCompat.registerReceiver(
            appContext,
            fadeReceiver,
            IntentFilter(ACTION_SLEEP_FADE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isReceiverRegistered = true
    }

    private fun cancelScheduledAlarm() {
        pendingAlarmIntent?.let { pi ->
            alarmManager?.cancel(pi)
            pi.cancel()
        }
        pendingAlarmIntent = null
    }

    private suspend fun startFadeAndFinish(endElapsedMs: Long) {
        val fadeDurationMs = (endElapsedMs - SystemClock.elapsedRealtime())
            .coerceIn(0L, FADE_OUT_DURATION_MS)
        runFadeOut(fadeDurationMs)
        finishTimer()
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
        activeTimerToken++
        timerJob = null
        cancelScheduledAlarm()
        setPauseAtEndOfMediaItem(false)
        _mode.value = SleepTimerMode.Off
        onTimerExpired()
        // Restore volume after pausing so the next playback session starts at normal volume.
        setPlayerVolume(1.0f)
    }

    companion object {
        private const val ACTION_SLEEP_FADE = "com.freepodcast.playback.ACTION_SLEEP_FADE"
        private const val EXTRA_TIMER_TOKEN = "sleep_timer_token"
        private const val ALARM_REQUEST_CODE = 4201
        private const val DIRECT_DELAY_THRESHOLD_MS = 15_000L
        private const val FADE_OUT_DURATION_MS = 10_000L
        private const val FADE_STEPS = 20
    }
}
