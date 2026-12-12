package com.freepodcast.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPoliciesTest {

    // -------------------------------------------------------------------------
    // SmartRewindPolicy
    // -------------------------------------------------------------------------

    @Test
    fun smartRewind_manualPause_returnsNullForLiveRadio() {
        val target = SmartRewindPolicy.computeManualPauseTargetPositionMs(
            currentPositionMs = 120_000L,
            pausedDurationMs = SmartRewindPolicy.LONG_PAUSE_THRESHOLD_MS + 60_000L,
            isLiveRadio = true,
            skipIntroMs = 0L,
        )
        assertNull(target)
    }

    @Test
    fun smartRewind_manualPause_returnsNullBelowShortPauseThreshold() {
        assertNull(
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = 60_000L,
                pausedDurationMs = 0L,
                isLiveRadio = false,
            ),
        )
        assertNull(
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = 60_000L,
                pausedDurationMs = SmartRewindPolicy.SHORT_PAUSE_THRESHOLD_MS - 1L,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun smartRewind_manualPause_shortPauseBoundaryAndMinPosition() {
        assertNull(
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = SmartRewindPolicy.SHORT_PAUSE_MIN_POSITION_MS,
                pausedDurationMs = SmartRewindPolicy.SHORT_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
            ),
        )

        val justAboveMin = SmartRewindPolicy.SHORT_PAUSE_MIN_POSITION_MS + 1L
        assertEquals(
            justAboveMin - SmartRewindPolicy.SHORT_PAUSE_REWIND_MS,
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = justAboveMin,
                pausedDurationMs = SmartRewindPolicy.SHORT_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
            ),
        )

        assertEquals(
            45_000L,
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = 50_000L,
                pausedDurationMs = SmartRewindPolicy.LONG_PAUSE_THRESHOLD_MS - 1L,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun smartRewind_manualPause_longPauseBoundaryAndMinPosition() {
        // Exactly at LONG_PAUSE_MIN_POSITION_MS should return null (no fallback to short pause).
        assertNull(
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = SmartRewindPolicy.LONG_PAUSE_MIN_POSITION_MS,
                pausedDurationMs = SmartRewindPolicy.LONG_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
            ),
        )

        val justAboveMin = SmartRewindPolicy.LONG_PAUSE_MIN_POSITION_MS + 1L
        assertEquals(
            justAboveMin - SmartRewindPolicy.LONG_PAUSE_REWIND_MS,
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = justAboveMin,
                pausedDurationMs = SmartRewindPolicy.LONG_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun smartRewind_manualPause_respectsSkipIntroFloor() {
        val skipIntroMs = 30_000L

        // Already at intro boundary -> cannot rewind further.
        assertNull(
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = skipIntroMs,
                pausedDurationMs = SmartRewindPolicy.SHORT_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
                skipIntroMs = skipIntroMs,
            ),
        )

        // Slightly past intro boundary -> clamps to skipIntroMs instead of rewinding into intro.
        assertEquals(
            skipIntroMs,
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = skipIntroMs + 1_500L,
                pausedDurationMs = SmartRewindPolicy.LONG_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
                skipIntroMs = skipIntroMs,
            ),
        )

        // Position earlier than skipIntroMs (user manually scrubbed back) -> floor is 0L.
        assertEquals(
            15_000L,
            SmartRewindPolicy.computeManualPauseTargetPositionMs(
                currentPositionMs = 20_000L,
                pausedDurationMs = SmartRewindPolicy.SHORT_PAUSE_THRESHOLD_MS,
                isLiveRadio = false,
                skipIntroMs = skipIntroMs,
            ),
        )
    }

    @Test
    fun smartRewind_transientFocus_returnsNullForLiveRadio() {
        assertNull(
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = 30_000L,
                suppressedDurationMs = 5_000L,
                isLiveRadio = true,
            ),
        )
    }

    @Test
    fun smartRewind_transientFocus_respectsDurationBounds() {
        assertNull(
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = 20_000L,
                suppressedDurationMs = SmartRewindPolicy.TRANSIENT_FOCUS_MIN_MS - 1L,
                isLiveRadio = false,
            ),
        )

        assertEquals(
            18_000L,
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = 20_000L,
                suppressedDurationMs = SmartRewindPolicy.TRANSIENT_FOCUS_MIN_MS,
                isLiveRadio = false,
            ),
        )

        assertEquals(
            18_000L,
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = 20_000L,
                suppressedDurationMs = SmartRewindPolicy.TRANSIENT_FOCUS_MAX_MS,
                isLiveRadio = false,
            ),
        )

        assertNull(
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = 20_000L,
                suppressedDurationMs = SmartRewindPolicy.TRANSIENT_FOCUS_MAX_MS + 1L,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun smartRewind_transientFocus_respectsMinPositionAndSkipIntroFloor() {
        assertNull(
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = SmartRewindPolicy.TRANSIENT_FOCUS_MIN_POSITION_MS,
                suppressedDurationMs = 2_000L,
                isLiveRadio = false,
            ),
        )

        val justAboveMin = SmartRewindPolicy.TRANSIENT_FOCUS_MIN_POSITION_MS + 1L
        assertEquals(
            justAboveMin - SmartRewindPolicy.TRANSIENT_FOCUS_REWIND_MS,
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = justAboveMin,
                suppressedDurationMs = 2_000L,
                isLiveRadio = false,
            ),
        )

        val skipIntroMs = 15_000L
        assertNull(
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = skipIntroMs,
                suppressedDurationMs = 2_000L,
                isLiveRadio = false,
                skipIntroMs = skipIntroMs,
            ),
        )
        assertEquals(
            skipIntroMs,
            SmartRewindPolicy.computeTransientFocusRewindTargetMs(
                currentPositionMs = skipIntroMs + 500L,
                suppressedDurationMs = 2_000L,
                isLiveRadio = false,
                skipIntroMs = skipIntroMs,
            ),
        )
    }

    // -------------------------------------------------------------------------
    // EpisodePlaybackBoundsPolicy
    // -------------------------------------------------------------------------

    @Test
    fun bounds_normalizeSkipSeconds_clampsToZeroAndMax() {
        assertEquals(0, EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(-30))
        assertEquals(0, EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(0))
        assertEquals(45, EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(45))
        assertEquals(
            EpisodePlaybackBoundsPolicy.MAX_SKIP_SECONDS,
            EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(EpisodePlaybackBoundsPolicy.MAX_SKIP_SECONDS),
        )
        assertEquals(
            EpisodePlaybackBoundsPolicy.MAX_SKIP_SECONDS,
            EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(EpisodePlaybackBoundsPolicy.MAX_SKIP_SECONDS + 120),
        )
    }

    @Test
    fun bounds_resolveStartPositionMs_prefersPositiveSavedPosition() {
        assertEquals(
            42_500L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 42_500L,
                durationMs = 300_000L,
                skipIntroSeconds = 90,
            ),
        )
    }

    @Test
    fun bounds_resolveStartPositionMs_appliesNormalizedIntroWhenSafe() {
        assertEquals(
            0L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = 300_000L,
                skipIntroSeconds = -10,
            ),
        )
        assertEquals(
            45_000L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = 300_000L,
                skipIntroSeconds = 45,
            ),
        )
        // Clamped to MAX_SKIP_SECONDS (600s = 600_000ms) when episode is long enough.
        assertEquals(
            600_000L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = 3_600_000L,
                skipIntroSeconds = 999,
            ),
        )
        // Unknown duration (<= 0) still applies intro.
        assertEquals(
            30_000L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = 0L,
                skipIntroSeconds = 30,
            ),
        )
    }

    @Test
    fun bounds_resolveStartPositionMs_returnsZeroWhenRemainingTimeTooShort() {
        val durationMs = 40_000L
        // introMs = 30_000 == durationMs - MIN_REMAINING_AFTER_INTRO_MS (10_000) -> unsafe, returns 0
        assertEquals(
            0L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = durationMs,
                skipIntroSeconds = 30,
            ),
        )
        // introMs = 29_000 < 40_000 - 10_000 -> safe
        assertEquals(
            29_000L,
            EpisodePlaybackBoundsPolicy.resolveStartPositionMs(
                savedPositionMs = 0L,
                durationMs = durationMs,
                skipIntroSeconds = 29,
            ),
        )
    }

    @Test
    fun bounds_resolveOutroTriggerPositionMs_returnsNullWhenDisabledOrInvalidDuration() {
        assertNull(EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(300_000L, 0))
        assertNull(EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(300_000L, -5))
        assertNull(EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(0L, 30))
        assertNull(EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(-1_000L, 30))
    }

    @Test
    fun bounds_resolveOutroTriggerPositionMs_enforcesMinPlayableBeforeOutro() {
        // Exactly MIN_PLAYABLE_BEFORE_OUTRO_MS (15_000ms) -> allowed.
        assertEquals(
            15_000L,
            EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(
                durationMs = 45_000L,
                skipOutroSeconds = 30,
            ),
        )
        // Less than MIN_PLAYABLE_BEFORE_OUTRO_MS -> null.
        assertNull(
            EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(
                durationMs = 44_999L,
                skipOutroSeconds = 30,
            ),
        )
        // Excessive skipOutroSeconds is clamped to MAX_SKIP_SECONDS.
        assertEquals(
            400_000L,
            EpisodePlaybackBoundsPolicy.resolveOutroTriggerPositionMs(
                durationMs = 1_000_000L,
                skipOutroSeconds = 900,
            ),
        )
    }

    @Test
    fun bounds_shouldArmOutroTrigger_armsOnlyBeforeTrigger() {
        val durationMs = 120_000L
        val skipOutroSeconds = 20 // trigger at 100_000L

        assertEquals(
            100_000L,
            EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(-500L, durationMs, skipOutroSeconds),
        )
        assertEquals(
            100_000L,
            EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(99_999L, durationMs, skipOutroSeconds),
        )
        assertNull(
            EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(100_000L, durationMs, skipOutroSeconds),
        )
        assertNull(
            EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(110_000L, durationMs, skipOutroSeconds),
        )
        assertNull(
            EpisodePlaybackBoundsPolicy.shouldArmOutroTrigger(10_000L, durationMs, 0),
        )
    }

    @Test
    fun bounds_isEpisodeCompleted_returnsFalseForInvalidInputs() {
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(positionMs = 10_000L, durationMs = 0L))
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(positionMs = 10_000L, durationMs = -1L))
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(positionMs = -1L, durationMs = 100_000L))
    }

    @Test
    fun bounds_isEpisodeCompleted_usesCompletionRatioWhenNoOutro() {
        val durationMs = 100_000L // 95% = 95_000L
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(94_999L, durationMs))
        assertTrue(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(95_000L, durationMs))
        assertTrue(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(100_000L, durationMs))
    }

    @Test
    fun bounds_isEpisodeCompleted_usesMinOfRatioAndOutroTrigger() {
        val durationMs = 100_000L // 95% = 95_000L

        // Outro trigger = 80_000L (< 95_000L) -> completes at 80_000L.
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(79_999L, durationMs, skipOutroSeconds = 20))
        assertTrue(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(80_000L, durationMs, skipOutroSeconds = 20))

        // Outro trigger = 98_000L (> 95_000L) -> still completes at 95_000L.
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(94_999L, durationMs, skipOutroSeconds = 2))
        assertTrue(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(95_000L, durationMs, skipOutroSeconds = 2))

        // Outro trigger invalid (< MIN_PLAYABLE_BEFORE_OUTRO_MS) -> falls back to 95% ratio.
        assertFalse(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(94_999L, durationMs, skipOutroSeconds = 95))
        assertTrue(EpisodePlaybackBoundsPolicy.isEpisodeCompleted(95_000L, durationMs, skipOutroSeconds = 95))
    }

    // -------------------------------------------------------------------------
    // SleepTimerPreferencePolicy
    // -------------------------------------------------------------------------

    @Test
    fun sleepTimer_constantsMatchExpectedDefaults() {
        assertEquals(30, SleepTimerPreferencePolicy.DEFAULT_MINUTES)
        assertEquals(5, SleepTimerPreferencePolicy.MIN_MINUTES)
        assertEquals(180, SleepTimerPreferencePolicy.MAX_MINUTES)
        assertEquals(5, SleepTimerPreferencePolicy.QUICK_EXTEND_MINUTES)
        assertEquals(listOf(15, 30, 45, 60), SleepTimerPreferencePolicy.STANDARD_PRESETS)
    }

    @Test
    fun sleepTimer_normalizeMinutes_clampsToBounds() {
        assertEquals(5, SleepTimerPreferencePolicy.normalizeMinutes(-10))
        assertEquals(5, SleepTimerPreferencePolicy.normalizeMinutes(0))
        assertEquals(5, SleepTimerPreferencePolicy.normalizeMinutes(5))
        assertEquals(37, SleepTimerPreferencePolicy.normalizeMinutes(37))
        assertEquals(180, SleepTimerPreferencePolicy.normalizeMinutes(180))
        assertEquals(180, SleepTimerPreferencePolicy.normalizeMinutes(240))
    }

    @Test
    fun sleepTimer_buildMenuPresets_deduplicatesStandardPreset() {
        assertEquals(
            listOf(15, 30, 45, 60),
            SleepTimerPreferencePolicy.buildMenuPresets(30),
        )
    }

    @Test
    fun sleepTimer_buildMenuPresets_insertsSortedCustomAndClampedPreset() {
        assertEquals(
            listOf(15, 20, 30, 45, 60),
            SleepTimerPreferencePolicy.buildMenuPresets(20),
        )
        assertEquals(
            listOf(5, 15, 30, 45, 60),
            SleepTimerPreferencePolicy.buildMenuPresets(1),
        )
        assertEquals(
            listOf(15, 30, 45, 60, 180),
            SleepTimerPreferencePolicy.buildMenuPresets(300),
        )
    }
}
