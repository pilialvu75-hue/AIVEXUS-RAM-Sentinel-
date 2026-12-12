package com.aivexus.ramsentinel

import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SentinelDiagnosticEventTest {
    private val instance = UUID.fromString("65adc9cd-29e0-491b-8abe-8a3ab2cb8830")
    private val session = UUID.fromString("5b79ed2c-a0fc-49a7-bfa4-eac70c061b43")
    private val event = SentinelDiagnosticEvent(2, instance, session)
    private val timestamp = Instant.parse("2026-12-11T17:50:39.122Z").toEpochMilli()

    @Test fun producesOnlyTheAllowedPressureEnvelope() {
        assertEquals(
            """{"schema":"ai-orchestrator.diagnostics.event.v2","producer":"ram_sentinel","producer_version":"2","platform":"android","instance":"$instance","session":"$session","timestamp":"2026-12-11T17:50:00Z","event":"RAM_PRESSURE_CRITICAL","severity":"critical","fields":{"free_mb":600,"threshold_mb":770}}""",
            event.pressure(timestamp, 600, 770),
        )
        assertNull(event.pressure(timestamp, -1, 770))
        assertNull(event.pressure(timestamp, 600, 131_073))
    }

    @Test fun onlyTypedAndroidExitReasonsAreAccepted() {
        for (reason in SentinelDiagnosticEvent.ExitReason.entries) {
            val result = checkNotNull(event.exit(timestamp, reason))
            val severity = if (reason == SentinelDiagnosticEvent.ExitReason.LOW_MEMORY) "critical" else "error"
            assertTrue(result.endsWith(""""severity":"$severity","fields":{"reason":"${reason.name}"}}"""))
        }
        assertNull(event.exit(0, SentinelDiagnosticEvent.ExitReason.ANR))
        assertNull(event.exit(Long.MAX_VALUE, SentinelDiagnosticEvent.ExitReason.ANR))
    }

    @Test fun rejectsReusedOrNonRandomIdentitiesAndInvalidVersions() {
        assertTrue(runCatching { SentinelDiagnosticEvent(2, instance, instance) }.isFailure)
        assertTrue(runCatching { SentinelDiagnosticEvent(2, UUID(0, 0), session) }.isFailure)
        assertTrue(runCatching { SentinelDiagnosticEvent(0, instance, session) }.isFailure)
    }
}
