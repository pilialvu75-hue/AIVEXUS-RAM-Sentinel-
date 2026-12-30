package com.aivexus.ramsentinel

import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorHealthTest {
    @Test fun noActiveServiceCannotLookActiveFromRecentData() {
        assertEquals(MonitorHealth.STOPPED, MonitorHealth.from(false, null, 200))
        assertEquals(MonitorHealth.STOPPED, MonitorHealth.from(false, 195, 200))
    }

    @Test fun distinguishFirstReadingAndStaleMonitor() {
        assertEquals(MonitorHealth.WAITING, MonitorHealth.from(true, null, 5))
        assertEquals(MonitorHealth.ACTIVE, MonitorHealth.from(true, 0, 40_000))
        assertEquals(MonitorHealth.STALE, MonitorHealth.from(true, 0, 40_001))
        assertEquals(MonitorHealth.STALE, MonitorHealth.from(true, 200, 195))
    }
}
