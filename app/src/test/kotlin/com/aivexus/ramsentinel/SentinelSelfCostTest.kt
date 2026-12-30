package com.aivexus.ramsentinel

import org.junit.Assert.*
import org.junit.Test

class SentinelSelfCostTest {
    @Test fun computesAverage() {
        val reading = requireNotNull(SentinelSelfCost.measure(10, 100, 120_010, 700))
        assertEquals(120_000L, reading.wallMs)
        assertEquals(600L, reading.cpuMs)
        assertEquals(0.5, reading.oneCorePercent, 0.000001)
        assertNull(reading.pssKiB)
    }

    @Test fun rejectsShortOrInconsistentWindows() {
        assertNull(SentinelSelfCost.measure(1, 0, 60_000, 0))
        assertNull(SentinelSelfCost.measure(100, 20, 1, 21))
        assertNull(SentinelSelfCost.measure(0, 20, 80_000, 19))
        assertNull(SentinelSelfCost.measure(-1, 0, 80_000, 1))
    }

    @Test fun allowsParallelCpu() {
        val reading = requireNotNull(SentinelSelfCost.measure(0, 0, 60_000, 90_000))
        assertEquals(150.0, reading.oneCorePercent, 0.000001)
    }
}
