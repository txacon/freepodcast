package com.freepodcast.core.stats

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ListeningStats(
    val totalListenedMs: Long = 0L,
    val timeSavedMs: Long = 0L,
    val episodesCompleted: Int = 0,
)

/**
 * Local-only listening efficiency statistics persisted in [SharedPreferences] and exposed via
 * a reactive [StateFlow]. Zero network or telemetry overhead.
 */
class ListeningStatsRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updateLock = Any()

    private val _stats = MutableStateFlow(readFromPrefs())
    val stats: StateFlow<ListeningStats> = _stats.asStateFlow()

    fun recordListeningSegment(
        wallElapsedMs: Long,
        playbackSpeed: Float,
        skipSilenceEnabled: Boolean,
        isLiveRadio: Boolean,
    ) {
        if (wallElapsedMs < MIN_SEGMENT_MS || wallElapsedMs > MAX_SEGMENT_MS) return
        val savedMs = computeTimeSavedMs(
            wallElapsedMs = wallElapsedMs,
            playbackSpeed = playbackSpeed,
            skipSilenceEnabled = skipSilenceEnabled,
            isLiveRadio = isLiveRadio,
        )
        synchronized(updateLock) {
            val current = _stats.value
            val next = current.copy(
                totalListenedMs = current.totalListenedMs + wallElapsedMs,
                timeSavedMs = current.timeSavedMs + savedMs,
            )
            writeToPrefs(next)
            _stats.value = next
        }
    }

    fun recordEpisodeCompleted() {
        synchronized(updateLock) {
            val current = _stats.value
            val next = current.copy(
                episodesCompleted = current.episodesCompleted + 1,
            )
            writeToPrefs(next)
            _stats.value = next
        }
    }

    private fun readFromPrefs(): ListeningStats {
        return ListeningStats(
            totalListenedMs = prefs.getLong(KEY_TOTAL_LISTENED_MS, 0L).coerceAtLeast(0L),
            timeSavedMs = prefs.getLong(KEY_TIME_SAVED_MS, 0L).coerceAtLeast(0L),
            episodesCompleted = prefs.getInt(KEY_EPISODES_COMPLETED, 0).coerceAtLeast(0),
        )
    }

    private fun writeToPrefs(stats: ListeningStats) {
        prefs.edit()
            .putLong(KEY_TOTAL_LISTENED_MS, stats.totalListenedMs)
            .putLong(KEY_TIME_SAVED_MS, stats.timeSavedMs)
            .putInt(KEY_EPISODES_COMPLETED, stats.episodesCompleted)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "freepodcast_stats"
        private const val KEY_TOTAL_LISTENED_MS = "total_listened_ms"
        private const val KEY_TIME_SAVED_MS = "time_saved_ms"
        private const val KEY_EPISODES_COMPLETED = "episodes_completed"
        private const val MIN_SEGMENT_MS = 2_000L
        private const val MAX_SEGMENT_MS = 6 * 3_600_000L

        @Volatile
        private var instance: ListeningStatsRepository? = null

        fun getInstance(context: Context): ListeningStatsRepository {
            return instance ?: synchronized(this) {
                instance ?: ListeningStatsRepository(context.applicationContext).also { instance = it }
            }
        }

        fun computeTimeSavedMs(
            wallElapsedMs: Long,
            playbackSpeed: Float,
            skipSilenceEnabled: Boolean,
            isLiveRadio: Boolean,
        ): Long {
            if (isLiveRadio || wallElapsedMs < MIN_SEGMENT_MS || wallElapsedMs > MAX_SEGMENT_MS) {
                return 0L
            }
            var saved = 0L
            if (playbackSpeed > 1.01f) {
                saved += (wallElapsedMs * (playbackSpeed - 1.0f)).toLong()
            }
            if (skipSilenceEnabled) {
                saved += (wallElapsedMs * 0.06f).toLong()
            }
            return saved
        }
    }
}
