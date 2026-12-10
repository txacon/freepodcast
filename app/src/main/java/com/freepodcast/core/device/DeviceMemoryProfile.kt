package com.freepodcast.core.device

import android.app.ActivityManager
import android.content.Context

enum class MemoryTier {
    LOW_RAM,
    STANDARD,
    HIGH_RAM,
}

data class BufferBudget(
    val streamMinBufferMs: Int,
    val streamMaxBufferMs: Int,
    val streamPlaybackMs: Int,
    val streamRebufferMs: Int,
    val streamBackBufferMs: Int,
    val targetBufferBytes: Int,
    val allocatorSegmentBytes: Int,
    val coilMemoryPercent: Double,
    val coilDiskCacheBytes: Long,
    val useRgb565Images: Boolean,
)

/**
 * Classifies the host device into a [MemoryTier] and computes matching ExoPlayer + Coil
 * memory budgets so low-RAM devices stay within tight heap limits while higher-RAM devices
 * retain larger burst buffers to let the network radio return to idle.
 */
object DeviceMemoryProfile {

    private val LOW_RAM_BUDGET = BufferBudget(
        streamMinBufferMs = 20_000,
        streamMaxBufferMs = 90_000,
        streamPlaybackMs = 2_500,
        streamRebufferMs = 5_000,
        streamBackBufferMs = 15_000,
        targetBufferBytes = 2 * 1024 * 1024,
        allocatorSegmentBytes = 32 * 1024,
        coilMemoryPercent = 0.10,
        coilDiskCacheBytes = 12L * 1024L * 1024L,
        useRgb565Images = true,
    )

    private val STANDARD_BUDGET = BufferBudget(
        streamMinBufferMs = 30_000,
        streamMaxBufferMs = 150_000,
        streamPlaybackMs = 2_500,
        streamRebufferMs = 5_000,
        streamBackBufferMs = 30_000,
        targetBufferBytes = 4 * 1024 * 1024,
        allocatorSegmentBytes = 64 * 1024,
        coilMemoryPercent = 0.15,
        coilDiskCacheBytes = 24L * 1024L * 1024L,
        useRgb565Images = false,
    )

    private val HIGH_RAM_BUDGET = BufferBudget(
        streamMinBufferMs = 30_000,
        streamMaxBufferMs = 180_000,
        streamPlaybackMs = 2_500,
        streamRebufferMs = 5_000,
        streamBackBufferMs = 30_000,
        targetBufferBytes = 6 * 1024 * 1024,
        allocatorSegmentBytes = 64 * 1024,
        coilMemoryPercent = 0.20,
        coilDiskCacheBytes = 36L * 1024L * 1024L,
        useRgb565Images = false,
    )

    fun detect(context: Context): Pair<MemoryTier, BufferBudget> {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = activityManager?.isLowRamDevice == true
        val memoryClass = activityManager?.memoryClass ?: 192

        val tier = when {
            isLowRam || memoryClass <= 128 -> MemoryTier.LOW_RAM
            memoryClass <= 256 -> MemoryTier.STANDARD
            else -> MemoryTier.HIGH_RAM
        }

        val budget = when (tier) {
            MemoryTier.LOW_RAM -> LOW_RAM_BUDGET
            MemoryTier.STANDARD -> STANDARD_BUDGET
            MemoryTier.HIGH_RAM -> HIGH_RAM_BUDGET
        }

        return tier to budget
    }
}
