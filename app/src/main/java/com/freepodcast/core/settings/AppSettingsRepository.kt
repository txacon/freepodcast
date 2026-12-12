package com.freepodcast.core.settings

import android.content.Context
import android.content.SharedPreferences
import com.freepodcast.data.worker.AutoBackupWorker
import com.freepodcast.data.worker.FeedSyncWorker
import com.freepodcast.playback.SleepTimerPreferencePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class BufferProfile {
    BATTERY_SAVER,
    LOW_COVERAGE,
    LOW_DATA,
}

enum class AppThemeMode {
    OLED_BLACK,
    LIGHT,
    SYSTEM,
}

enum class AutoBackupFrequency(val intervalHours: Int) {
    OFF(0),
    WEEKLY(168),
    DAILY(24),
}

enum class HomeLayoutMode {
    GRID,
    COMPACT_GRID,
    LIST,
}

enum class HomeSortMode {
    CUSTOM,
    ALPHABETICAL,
    FAVORITES_FIRST,
    RECENTLY_ADDED,
}

data class AppSettings(
    val wifiOnlyDownloadsAndSync: Boolean = true,
    val blockStreamingOnMobileData: Boolean = false,
    val bufferProfile: BufferProfile = BufferProfile.BATTERY_SAVER,
    val hardwareOffloadEnabled: Boolean = true,
    val seekBackSeconds: Int = 15,
    val seekForwardSeconds: Int = 30,
    val defaultPlaybackSpeed: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val voiceBoostEnabled: Boolean = false,
    val syncIntervalHours: Int = 12,
    val globalAutoCleanup: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.OLED_BLACK,
    val autoBackupFrequency: AutoBackupFrequency = AutoBackupFrequency.WEEKLY,
    val homeLayoutMode: HomeLayoutMode = HomeLayoutMode.GRID,
    val homeSortMode: HomeSortMode = HomeSortMode.CUSTOM,
    val oemBatteryBannerDismissed: Boolean = false,
    val contentLanguages: Set<String> = emptySet(),
    val useAllContentLanguages: Boolean = false,
    val lastSleepTimerMinutes: Int = SleepTimerPreferencePolicy.DEFAULT_MINUTES,
) {
    fun effectiveContentLanguages(
        defaultDeviceLang: String = Locale.getDefault().language,
    ): Set<String> {
        if (useAllContentLanguages) return emptySet()
        return contentLanguages.ifEmpty {
            val fallback = defaultDeviceLang
                .trim()
                .lowercase(Locale.ROOT)
                .takeIf { it.length == 2 && it.all(Char::isLetter) }
                ?: "en"
            setOf(fallback)
        }
    }
}

/**
 * Lightweight, zero-bloat settings persistence backed by [SharedPreferences] and exposed via
 * a reactive [StateFlow]. No DataStore or reflection overhead is used.
 */
class AppSettingsRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updateLock = Any()

    private val _settings = MutableStateFlow(readFromPrefs())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun setWifiOnlyDownloadsAndSync(enabled: Boolean) {
        var changed = false
        val updated = updateSettings { current ->
            if (current.wifiOnlyDownloadsAndSync == enabled) {
                current
            } else {
                changed = true
                current.copy(wifiOnlyDownloadsAndSync = enabled)
            }
        }
        if (changed) {
            FeedSyncWorker.applySchedule(
                appContext,
                updated.syncIntervalHours,
                updated.wifiOnlyDownloadsAndSync,
            )
        }
    }

    fun setBlockStreamingOnMobileData(enabled: Boolean) {
        updateSettings { it.copy(blockStreamingOnMobileData = enabled) }
    }

    fun setBufferProfile(profile: BufferProfile) {
        updateSettings { it.copy(bufferProfile = profile) }
    }

    fun setHardwareOffloadEnabled(enabled: Boolean) {
        updateSettings { it.copy(hardwareOffloadEnabled = enabled) }
    }

    fun setSeekBackSeconds(seconds: Int) {
        val normalized = seconds.coerceIn(MIN_SEEK_SECONDS, MAX_SEEK_SECONDS)
        updateSettings { it.copy(seekBackSeconds = normalized) }
    }

    fun setSeekForwardSeconds(seconds: Int) {
        val normalized = seconds.coerceIn(MIN_SEEK_SECONDS, MAX_SEEK_SECONDS)
        updateSettings { it.copy(seekForwardSeconds = normalized) }
    }

    fun setDefaultPlaybackSpeed(speed: Float) {
        val normalized = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        updateSettings { it.copy(defaultPlaybackSpeed = normalized) }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        updateSettings { it.copy(skipSilenceEnabled = enabled) }
    }

    fun setVoiceBoostEnabled(enabled: Boolean) {
        updateSettings { it.copy(voiceBoostEnabled = enabled) }
    }

    fun setSyncIntervalHours(hours: Int) {
        val normalized = normalizeSyncInterval(hours)
        var changed = false
        val updated = updateSettings { current ->
            if (current.syncIntervalHours == normalized) {
                current
            } else {
                changed = true
                current.copy(syncIntervalHours = normalized)
            }
        }
        if (changed) {
            FeedSyncWorker.applySchedule(
                appContext,
                updated.syncIntervalHours,
                updated.wifiOnlyDownloadsAndSync,
            )
        }
    }

    fun setGlobalAutoCleanup(enabled: Boolean) {
        updateSettings { it.copy(globalAutoCleanup = enabled) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        updateSettings { it.copy(themeMode = mode) }
    }

    fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
        var changed = false
        val updated = updateSettings { current ->
            if (current.autoBackupFrequency == frequency) {
                current
            } else {
                changed = true
                current.copy(autoBackupFrequency = frequency)
            }
        }
        if (changed) {
            AutoBackupWorker.applySchedule(appContext, updated.autoBackupFrequency)
        }
    }

    fun setHomeLayoutMode(mode: HomeLayoutMode) {
        updateSettings { it.copy(homeLayoutMode = mode) }
    }

    fun setHomeSortMode(mode: HomeSortMode) {
        updateSettings { it.copy(homeSortMode = mode) }
    }

    fun setOemBatteryBannerDismissed(dismissed: Boolean) {
        updateSettings { it.copy(oemBatteryBannerDismissed = dismissed) }
    }

    fun setContentLanguages(languages: Set<String>) {
        val normalized = languages.mapNotNullTo(LinkedHashSet()) { code ->
            code.trim()
                .lowercase(Locale.ROOT)
                .takeIf { it.length == 2 && it.all(Char::isLetter) }
        }
        updateSettings { current ->
            if (normalized.isEmpty()) {
                current.copy(
                    contentLanguages = emptySet(),
                    useAllContentLanguages = true,
                )
            } else {
                current.copy(
                    contentLanguages = normalized,
                    useAllContentLanguages = false,
                )
            }
        }
    }

    fun setUseAllContentLanguages(enabled: Boolean) {
        updateSettings { it.copy(useAllContentLanguages = enabled) }
    }

    fun setLastSleepTimerMinutes(minutes: Int) {
        val normalized = SleepTimerPreferencePolicy.normalizeMinutes(minutes)
        updateSettings { it.copy(lastSleepTimerMinutes = normalized) }
    }

    private inline fun updateSettings(transform: (AppSettings) -> AppSettings): AppSettings {
        return synchronized(updateLock) {
            val current = _settings.value
            val next = transform(current)
            if (next != current) {
                writeToPrefs(next)
                _settings.value = next
            }
            next
        }
    }

    private fun readFromPrefs(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            wifiOnlyDownloadsAndSync = prefs.getBoolean(
                KEY_WIFI_ONLY_DOWNLOADS_AND_SYNC,
                defaults.wifiOnlyDownloadsAndSync,
            ),
            blockStreamingOnMobileData = prefs.getBoolean(
                KEY_BLOCK_STREAMING_ON_MOBILE_DATA,
                defaults.blockStreamingOnMobileData,
            ),
            bufferProfile = parseEnum(
                prefs.getString(KEY_BUFFER_PROFILE, null),
                defaults.bufferProfile,
            ),
            hardwareOffloadEnabled = prefs.getBoolean(
                KEY_HARDWARE_OFFLOAD_ENABLED,
                defaults.hardwareOffloadEnabled,
            ),
            seekBackSeconds = prefs.getInt(
                KEY_SEEK_BACK_SECONDS,
                defaults.seekBackSeconds,
            ).coerceIn(MIN_SEEK_SECONDS, MAX_SEEK_SECONDS),
            seekForwardSeconds = prefs.getInt(
                KEY_SEEK_FORWARD_SECONDS,
                defaults.seekForwardSeconds,
            ).coerceIn(MIN_SEEK_SECONDS, MAX_SEEK_SECONDS),
            defaultPlaybackSpeed = prefs.getFloat(
                KEY_DEFAULT_PLAYBACK_SPEED,
                defaults.defaultPlaybackSpeed,
            ).coerceIn(MIN_SPEED, MAX_SPEED),
            skipSilenceEnabled = prefs.getBoolean(
                KEY_SKIP_SILENCE,
                defaults.skipSilenceEnabled,
            ),
            voiceBoostEnabled = prefs.getBoolean(
                KEY_VOICE_BOOST,
                defaults.voiceBoostEnabled,
            ),
            syncIntervalHours = normalizeSyncInterval(
                prefs.getInt(KEY_SYNC_INTERVAL_HOURS, defaults.syncIntervalHours),
            ),
            globalAutoCleanup = prefs.getBoolean(
                KEY_GLOBAL_AUTO_CLEANUP,
                defaults.globalAutoCleanup,
            ),
            themeMode = parseEnum(
                prefs.getString(KEY_THEME_MODE, null),
                defaults.themeMode,
            ),
            autoBackupFrequency = parseEnum(
                prefs.getString(KEY_AUTO_BACKUP_FREQUENCY, null),
                defaults.autoBackupFrequency,
            ),
            homeLayoutMode = parseEnum(
                prefs.getString(KEY_HOME_LAYOUT_MODE, null),
                defaults.homeLayoutMode,
            ),
            homeSortMode = parseEnum(
                prefs.getString(KEY_HOME_SORT_MODE, null),
                defaults.homeSortMode,
            ),
            oemBatteryBannerDismissed = prefs.getBoolean(
                KEY_OEM_BATTERY_BANNER_DISMISSED,
                defaults.oemBatteryBannerDismissed,
            ),
            contentLanguages = parseLanguageSet(
                prefs.getString(KEY_CONTENT_LANGUAGES, null),
            ),
            useAllContentLanguages = prefs.getBoolean(
                KEY_USE_ALL_CONTENT_LANGUAGES,
                defaults.useAllContentLanguages,
            ),
            lastSleepTimerMinutes = SleepTimerPreferencePolicy.normalizeMinutes(
                prefs.getInt(KEY_LAST_SLEEP_TIMER_MINUTES, defaults.lastSleepTimerMinutes),
            ),
        )
    }

    private fun writeToPrefs(settings: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_WIFI_ONLY_DOWNLOADS_AND_SYNC, settings.wifiOnlyDownloadsAndSync)
            .putBoolean(KEY_BLOCK_STREAMING_ON_MOBILE_DATA, settings.blockStreamingOnMobileData)
            .putString(KEY_BUFFER_PROFILE, settings.bufferProfile.name)
            .putBoolean(KEY_HARDWARE_OFFLOAD_ENABLED, settings.hardwareOffloadEnabled)
            .putInt(KEY_SEEK_BACK_SECONDS, settings.seekBackSeconds)
            .putInt(KEY_SEEK_FORWARD_SECONDS, settings.seekForwardSeconds)
            .putFloat(KEY_DEFAULT_PLAYBACK_SPEED, settings.defaultPlaybackSpeed)
            .putBoolean(KEY_SKIP_SILENCE, settings.skipSilenceEnabled)
            .putBoolean(KEY_VOICE_BOOST, settings.voiceBoostEnabled)
            .putInt(KEY_SYNC_INTERVAL_HOURS, settings.syncIntervalHours)
            .putBoolean(KEY_GLOBAL_AUTO_CLEANUP, settings.globalAutoCleanup)
            .putString(KEY_THEME_MODE, settings.themeMode.name)
            .putString(KEY_AUTO_BACKUP_FREQUENCY, settings.autoBackupFrequency.name)
            .putString(KEY_HOME_LAYOUT_MODE, settings.homeLayoutMode.name)
            .putString(KEY_HOME_SORT_MODE, settings.homeSortMode.name)
            .putBoolean(KEY_OEM_BATTERY_BANNER_DISMISSED, settings.oemBatteryBannerDismissed)
            .putString(
                KEY_CONTENT_LANGUAGES,
                settings.contentLanguages.sorted().joinToString(","),
            )
            .putBoolean(KEY_USE_ALL_CONTENT_LANGUAGES, settings.useAllContentLanguages)
            .putInt(KEY_LAST_SLEEP_TIMER_MINUTES, settings.lastSleepTimerMinutes)
            .apply()
    }

    private fun parseLanguageSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',')
            .mapNotNullTo(LinkedHashSet()) { token ->
                token.trim()
                    .lowercase(Locale.ROOT)
                    .takeIf { it.length == 2 && it.all(Char::isLetter) }
            }
    }

    private fun normalizeSyncInterval(hours: Int): Int = when (hours) {
        0, 6, 12, 24 -> hours
        else -> if (hours < 0) 0 else 12
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private const val PREFS_NAME = "freepodcast_settings"
        private const val KEY_WIFI_ONLY_DOWNLOADS_AND_SYNC = "wifi_only_downloads_and_sync"
        private const val KEY_BLOCK_STREAMING_ON_MOBILE_DATA = "block_streaming_on_mobile_data"
        private const val KEY_BUFFER_PROFILE = "buffer_profile"
        private const val KEY_HARDWARE_OFFLOAD_ENABLED = "hardware_offload_enabled"
        private const val KEY_SEEK_BACK_SECONDS = "seek_back_seconds"
        private const val KEY_SEEK_FORWARD_SECONDS = "seek_forward_seconds"
        private const val KEY_DEFAULT_PLAYBACK_SPEED = "default_playback_speed"
        private const val KEY_SKIP_SILENCE = "skip_silence"
        private const val KEY_VOICE_BOOST = "voice_boost"
        private const val KEY_SYNC_INTERVAL_HOURS = "sync_interval_hours"
        private const val KEY_GLOBAL_AUTO_CLEANUP = "global_auto_cleanup"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUTO_BACKUP_FREQUENCY = "auto_backup_frequency"
        private const val KEY_HOME_LAYOUT_MODE = "home_layout_mode"
        private const val KEY_HOME_SORT_MODE = "home_sort_mode"
        private const val KEY_OEM_BATTERY_BANNER_DISMISSED = "oem_battery_banner_dismissed"
        private const val KEY_CONTENT_LANGUAGES = "content_languages"
        private const val KEY_USE_ALL_CONTENT_LANGUAGES = "use_all_content_languages"
        private const val KEY_LAST_SLEEP_TIMER_MINUTES = "last_sleep_timer_minutes"

        private const val MIN_SEEK_SECONDS = 5
        private const val MAX_SEEK_SECONDS = 120
        private const val MIN_SPEED = 0.5f
        private const val MAX_SPEED = 3.0f

        @Volatile
        private var instance: AppSettingsRepository? = null

        fun getInstance(context: Context): AppSettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: AppSettingsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
