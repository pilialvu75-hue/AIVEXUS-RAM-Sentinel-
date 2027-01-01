package com.aivexus.ramsentinel

import org.junit.Assert.assertEquals
import org.junit.Test

class RamReadingPolicyTest {
    private fun reading(availableMb: Long, thresholdMb: Long = 400, lowMemory: Boolean = false) =
        RamReading(8000, availableMb, thresholdMb, lowMemory, 123)

    @Test fun androidLowMemoryOverridesLargeAvailableRam() {
        assertEquals(MemoryPressure.CRITICAL, reading(5000, lowMemory = true).pressure)
    }

    @Test fun criticalThresholdIncludes350MiBReserve() {
        assertEquals(MemoryPressure.CRITICAL, reading(750).pressure)
        assertEquals(MemoryPressure.WARNING, reading(751).pressure)
    }

    @Test fun warningThresholdRetainsExisting2200MiBBoundary() {
        assertEquals(MemoryPressure.WARNING, reading(2199).pressure)
        assertEquals(MemoryPressure.NORMAL, reading(2200).pressure)
    }

    @Test fun nonPositiveAndroidThresholdUsesWarningBoundary() {
        assertEquals(MemoryPressure.WARNING, reading(350, thresholdMb = 0).pressure)
    }

    @Test fun aiEstimateReservesAndroidThresholdAnd450MiB() {
        assertEquals(1550L, reading(2400).estimatedAiBudgetMb)
        assertEquals(1L, reading(851).estimatedAiBudgetMb)
        assertEquals(0L, reading(850).estimatedAiBudgetMb)
        assertEquals(0L, reading(200).estimatedAiBudgetMb)
    }
}
