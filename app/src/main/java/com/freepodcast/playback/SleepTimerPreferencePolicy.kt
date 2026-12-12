package com.freepodcast.playback

/**
 * Pure-Kotlin policy governing sleep timer minute bounds, quick-extend increment,
 * and dynamic preset menu generation.
 */
object SleepTimerPreferencePolicy {

    const val DEFAULT_MINUTES = 30
    const val MIN_MINUTES = 5
    const val MAX_MINUTES = 180
    const val QUICK_EXTEND_MINUTES = 5

    val STANDARD_PRESETS: List<Int> = listOf(15, 30, 45, 60)

    /** Clamps [minutes] to `[MIN_MINUTES, MAX_MINUTES]`. */
    fun normalizeMinutes(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    /**
     * Builds a sorted, deduplicated list of preset minute choices including the
     * normalized [lastUsedMinutes] alongside [STANDARD_PRESETS].
     */
    fun buildMenuPresets(lastUsedMinutes: Int): List<Int> =
        (STANDARD_PRESETS + normalizeMinutes(lastUsedMinutes)).distinct().sorted()
}
