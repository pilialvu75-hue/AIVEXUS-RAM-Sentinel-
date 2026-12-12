package com.aivexus.ramsentinel

import org.junit.Assert.assertEquals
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
    @Test
    fun notificationFailureDoesNotInterruptSamplingAndRetriesOnlyAfterBackoff() {
        val policy = RamNotificationCadence()
        var attempts = 0
        var ticksCompleted = 0
        var publishedState = "NORMAL"

        fun tick(nowMs: Long, state: String, notificationAvailable: Boolean): Boolean {
            // Same ordering as the service: persist before notification, and only
            // update what was shown when Android actually accepts publication.
            val success = policy.publishIfDue(
                nowMs, stateChanged = publishedState != state, contentChanged = true,
            ) {
                attempts++
                if (!notificationAvailable) throw SecurityException("notification unavailable")
            }
            if (success) publishedState = state
            ticksCompleted++
            return success
        }

        assertTrue(tick(0L, "NORMAL", true))
        assertFalse(tick(3_000L, "CRITICAL", false))
        for (now in 6_000L..30_000L step 3_000L) {
            assertFalse(tick(now, if (now % 2_000L == 0L) "WARNING" else "CRITICAL", true))
        }
        assertEquals(2, attempts)
        assertEquals("NORMAL", publishedState)
        assertTrue(tick(33_000L, "CRITICAL", true))
        assertEquals("CRITICAL", publishedState)
        assertTrue(tick(36_000L, "WARNING", true))
        assertEquals(4, attempts)
        assertEquals(13, ticksCompleted)
    }
}
