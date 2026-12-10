package com.freepodcast.core.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningStatsTest {

    @Test
    fun computeTimeSavedMs_returnsZeroForLiveRadio() {
        val saved = ListeningStatsRepository.computeTimeSavedMs(
            wallElapsedMs = 600_000L,
            playbackSpeed = 1.5f,
            skipSilenceEnabled = true,
            isLiveRadio = true,
        )
        assertEquals(0L, saved)
    }

    @Test
    fun computeTimeSavedMs_guardsAgainstShortSegmentsAndClockJumps() {
        assertEquals(
            0L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = 1_999L,
                playbackSpeed = 2.0f,
                skipSilenceEnabled = true,
                isLiveRadio = false,
            ),
        )
        assertEquals(
            0L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = -5_000L,
                playbackSpeed = 2.0f,
                skipSilenceEnabled = true,
                isLiveRadio = false,
            ),
        )
        // Exact 2s lower bound is accepted
        assertEquals(
            1_000L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = 2_000L,
                playbackSpeed = 1.5f,
                skipSilenceEnabled = false,
                isLiveRadio = false,
            ),
        )

        val sixHoursMs = 6 * 3_600_000L
        // Exact 6h upper bound is accepted
        assertEquals(
            sixHoursMs / 2,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = sixHoursMs,
                playbackSpeed = 1.5f,
                skipSilenceEnabled = false,
                isLiveRadio = false,
            ),
        )
        // Over 6h is rejected as a clock jump
        assertEquals(
            0L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = sixHoursMs + 1L,
                playbackSpeed = 1.5f,
                skipSilenceEnabled = true,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun computeTimeSavedMs_calculatesSpeedOnlySavings() {
        val tenMinutesMs = 600_000L
        assertEquals(
            300_000L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = tenMinutesMs,
                playbackSpeed = 1.5f,
                skipSilenceEnabled = false,
                isLiveRadio = false,
            ),
        )
        // 1.0x and <= 1.01x deadband yield 0 speed savings
        assertEquals(
            0L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = tenMinutesMs,
                playbackSpeed = 1.0f,
                skipSilenceEnabled = false,
                isLiveRadio = false,
            ),
        )
        assertEquals(
            0L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = tenMinutesMs,
                playbackSpeed = 1.01f,
                skipSilenceEnabled = false,
                isLiveRadio = false,
            ),
        )
    }

    @Test
    fun computeTimeSavedMs_calculatesSkipSilenceSavingsAndCombinedSavings() {
        val tenMinutesMs = 600_000L

        assertEquals(
            36_000L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = tenMinutesMs,
                playbackSpeed = 1.0f,
                skipSilenceEnabled = true,
                isLiveRadio = false,
            ),
        )

        assertEquals(
            336_000L,
            ListeningStatsRepository.computeTimeSavedMs(
                wallElapsedMs = tenMinutesMs,
                playbackSpeed = 1.5f,
                skipSilenceEnabled = true,
                isLiveRadio = false,
            ),
        )
    }
}
