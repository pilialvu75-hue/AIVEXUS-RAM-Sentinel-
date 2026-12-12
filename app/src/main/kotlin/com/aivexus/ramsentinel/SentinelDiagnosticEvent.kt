package com.aivexus.ramsentinel

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Small, closed wire format for the dedicated Diagnostics route, not the local report. */
internal class SentinelDiagnosticEvent(
    private val versionCode: Long,
    private val installation: UUID,
    private val session: UUID,
) {
    init {
        require(versionCode in 1..9_999_999_999L)
        require(installation.version() == 4 && installation.variant() == 2)
        require(session.version() == 4 && session.variant() == 2 && session != installation)
    }

    enum class ExitReason { LOW_MEMORY, JAVA_CRASH, NATIVE_CRASH, ANR }

    fun pressure(epochMs: Long, availableMb: Long, thresholdMb: Long): String? {
        if (availableMb !in 0..MAX_MB || thresholdMb !in 0..MAX_MB) return null
        return encode(epochMs, "RAM_PRESSURE_CRITICAL", "critical",
            """{"free_mb":$availableMb,"threshold_mb":$thresholdMb}""")
    }

    fun exit(epochMs: Long, reason: ExitReason): String? =
        encode(epochMs, "SENTINEL_EXIT",
            if (reason == ExitReason.LOW_MEMORY) "critical" else "error",
            """{"reason":"${reason.name}"}""")

    private fun encode(epochMs: Long, event: String, severity: String, fields: String): String? {
        if (epochMs !in 1..MAX_EPOCH_MS) return null
        val utcMinute = Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.MINUTES)
        return """{"schema":"ai-orchestrator.diagnostics.event.v2","producer":"ram_sentinel","producer_version":"$versionCode","platform":"android","instance":"$installation","session":"$session","timestamp":"$utcMinute","event":"$event","severity":"$severity","fields":$fields}"""
    }

    private companion object {
        const val MAX_MB = 131_072L
        const val MAX_EPOCH_MS = 253_402_300_799_999L
    }
}
