package com.freepodcast.core.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMemoryProfileTest {

    private fun budgetForField(fieldName: String): BufferBudget {
        val field = DeviceMemoryProfile::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        return field.get(DeviceMemoryProfile) as BufferBudget
    }

    @Test
    fun memoryTiers_exposeExpectedEnumOrdering() {
        assertEquals(
            listOf(MemoryTier.LOW_RAM, MemoryTier.STANDARD, MemoryTier.HIGH_RAM),
            MemoryTier.entries,
        )
    }

    @Test
    fun lowRamBudget_enablesRgb565AndAllocatesSmallerBuffersThanHighRam() {
        val lowRam = budgetForField("LOW_RAM_BUDGET")
        val standard = budgetForField("STANDARD_BUDGET")
        val highRam = budgetForField("HIGH_RAM_BUDGET")

        assertTrue(lowRam.useRgb565Images)
        assertFalse(standard.useRgb565Images)
        assertFalse(highRam.useRgb565Images)

        assertTrue(lowRam.streamMaxBufferMs < standard.streamMaxBufferMs)
        assertTrue(standard.streamMaxBufferMs < highRam.streamMaxBufferMs)

        assertTrue(lowRam.targetBufferBytes < standard.targetBufferBytes)
        assertTrue(standard.targetBufferBytes < highRam.targetBufferBytes)

        assertTrue(lowRam.allocatorSegmentBytes < highRam.allocatorSegmentBytes)
        assertTrue(lowRam.streamBackBufferMs < highRam.streamBackBufferMs)
        assertTrue(lowRam.coilMemoryPercent < standard.coilMemoryPercent)
        assertTrue(standard.coilMemoryPercent < highRam.coilMemoryPercent)
    }

    @Test
    fun allTierBudgets_haveStrictlyValidBufferAndPlaybackThresholds() {
        val budgets = listOf(
            budgetForField("LOW_RAM_BUDGET"),
            budgetForField("STANDARD_BUDGET"),
            budgetForField("HIGH_RAM_BUDGET"),
        )

        for (budget in budgets) {
            assertTrue(
                "Expected minBufferMs (${budget.streamMinBufferMs}) < maxBufferMs (${budget.streamMaxBufferMs})",
                budget.streamMinBufferMs < budget.streamMaxBufferMs,
            )
            assertTrue(
                "Expected playbackMs (${budget.streamPlaybackMs}) < rebufferMs (${budget.streamRebufferMs})",
                budget.streamPlaybackMs < budget.streamRebufferMs,
            )
            assertTrue(
                "Expected rebufferMs (${budget.streamRebufferMs}) <= minBufferMs (${budget.streamMinBufferMs})",
                budget.streamRebufferMs <= budget.streamMinBufferMs,
            )
            assertTrue(budget.targetBufferBytes > 0)
            assertTrue(budget.allocatorSegmentBytes > 0)
            assertTrue(budget.streamBackBufferMs > 0)
            assertTrue(budget.coilMemoryPercent in 0.01..1.0)
        }
    }
}
