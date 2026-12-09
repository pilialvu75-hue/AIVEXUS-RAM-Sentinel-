package com.aivexus.ramsentinel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RamMonitorCadenceTest {
    @Test
    fun diskFailureBacksOffEvenWhenPressureChanges() {
        val policy = RamHistoryWriteCadence()
        assertTrue(policy.shouldWrite(0L, stateChanged = false))
        policy.recordAttempt(0L, success = false)
        for (now in 3_000L..57_000L step 3_000L) {
            assertFalse(policy.shouldWrite(now, stateChanged = true))
        }
        assertTrue(policy.shouldWrite(60_000L, stateChanged = false))
        policy.recordAttempt(60_000L, success = true)
        assertFalse(policy.shouldWrite(63_000L, stateChanged = false))
        assertTrue(policy.shouldWrite(63_000L, stateChanged = true))
        assertTrue(policy.shouldWrite(90_000L, stateChanged = false))
    }

    @Test
    fun pressureWarningIsImmediateButNumberUpdatesAreThrottled() {
        val policy = RamNotificationCadence()
        assertTrue(policy.shouldNotify(0L, stateChanged = false, contentChanged = true))
        policy.recordNotification(0L)
        assertFalse(policy.shouldNotify(3_000L, stateChanged = false, contentChanged = true))
        assertTrue(policy.shouldNotify(3_000L, stateChanged = true, contentChanged = true))
        policy.recordNotification(3_000L)
        assertFalse(policy.shouldNotify(14_999L, stateChanged = false, contentChanged = true))
        assertTrue(policy.shouldNotify(15_000L, stateChanged = false, contentChanged = true))
        assertFalse(policy.shouldNotify(18_000L, stateChanged = false, contentChanged = false))
    }
}
