package com.aivexus.ramsentinel

import org.junit.Assert.assertEquals
import org.junit.Test

class SentinelIncidentCadenceTest {
    @Test fun onlyFirstCriticalSamplePerEpisode() {
        val cadence = SentinelIncidentCadence()
        var writes = 0
        fun sample(critical: Boolean, now: Long) = cadence.sample(critical, now) { writes++; true }
        sample(false, 0); sample(true, 3_000); sample(true, 63_000); sample(true, 90_000)
        assertEquals(1, writes)
        sample(false, 96_000); sample(true, 99_000)
        assertEquals(2, writes)
    }

    @Test fun failedWriteIsRetriedButFlappingDoesNotHammerDisk() {
        val cadence = SentinelIncidentCadence()
        var writes = 0
        cadence.sample(true, 0) { writes++; false }
        cadence.sample(false, 15_000) { writes++; true }
        cadence.sample(true, 18_000) { writes++; true }
        cadence.sample(true, 59_999) { writes++; true }
        assertEquals(1, writes)
        cadence.sample(true, 60_000) { writes++; true }
        cadence.sample(false, 61_000) { writes++; true }
        cadence.sample(true, 62_000) { writes++; true }
        assertEquals(2, writes)
    }
}
