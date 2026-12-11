package com.freepodcast.core.util

/**
 * Pure JVM exponential-moving-average download speed tracker keyed by episode ID.
 * Seeds directly with the first measured throughput on cold start to avoid artificial ramp-up lag.
 */
class DownloadSpeedTracker(
    private val alpha: Double = 0.4,
) {
    init {
        require(alpha in 0.0..1.0) { "alpha must be in 0.0..1.0, was $alpha" }
    }

    private data class Sample(
        val bytesDownloaded: Long,
        val timestampMs: Long,
        val smoothedBps: Long,
    )

    private val samples = HashMap<Long, Sample>()

    @Synchronized
    fun update(episodeId: Long, bytesDownloaded: Long, nowMs: Long): Long {
        val clampedBytes = bytesDownloaded.coerceAtLeast(0L)
        val prev = samples[episodeId]
        if (prev == null) {
            samples[episodeId] = Sample(
                bytesDownloaded = clampedBytes,
                timestampMs = nowMs,
                smoothedBps = 0L,
            )
            return 0L
        }

        val elapsedMs = nowMs - prev.timestampMs
        if (elapsedMs <= 0L) {
            return prev.smoothedBps
        }

        val deltaBytes = (clampedBytes - prev.bytesDownloaded).coerceAtLeast(0L)
        val instantBps = (deltaBytes * 1_000L) / elapsedMs
        val smoothedBps = if (prev.smoothedBps == 0L) {
            instantBps
        } else {
            ((alpha * instantBps) + ((1.0 - alpha) * prev.smoothedBps))
                .toLong()
                .coerceAtLeast(0L)
        }

        samples[episodeId] = Sample(
            bytesDownloaded = clampedBytes,
            timestampMs = nowMs,
            smoothedBps = smoothedBps,
        )
        return smoothedBps
    }

    @Synchronized
    fun retainOnly(activeEpisodeIds: Set<Long>) {
        samples.keys.retainAll(activeEpisodeIds)
    }

    @Synchronized
    fun clear() {
        samples.clear()
    }
}
