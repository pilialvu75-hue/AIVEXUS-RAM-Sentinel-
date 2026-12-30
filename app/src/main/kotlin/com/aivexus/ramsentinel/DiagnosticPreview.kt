package com.aivexus.ramsentinel

/**
 * Closed data projection for future Diagnostics transport.
 * Intentionally separate from the human-readable report and app usage view.
 * This is a local preview schema, not a remotely accepted producer contract.
 */
internal object DiagnosticPreview {
    internal data class Exit(val epochMs: Long, val reason: String)
    private val knownReasons = setOf("LOW_MEMORY", "JAVA_CRASH", "NATIVE_CRASH", "ANR")
    private val knownStates = setOf("NORMAL", "WARNING", "CRITICAL")

    fun encode(versionCode: Long, rows: List<String>, exits: List<Exit>): String = buildString {
        append("{\"schema\":\"aivexus.sentinel.preview.v1\",\"version_code\":")
        append(versionCode.coerceAtLeast(0))
        append(",\"ram_samples\":[")
        val samples = rows.takeLast(120).mapNotNull(::sampleJson)
        append(samples.joinToString(","))
        append("],\"sentinel_exits\":[")
        append(exits.take(5).filter { it.epochMs > 0 && it.reason in knownReasons }.joinToString(",") {
            "{\"epoch_ms\":${it.epochMs},\"reason\":\"${it.reason}\"}"
        })
        append("]}")
    }

    private fun sampleJson(row: String): String? {
        if (row.length !in 1..96) return null
        val parts = row.split('\t')
        if (parts.size != 4) return null
        val (time, state, free, threshold) = parts
        val epochMs = time.toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (state !in knownStates) return null
        val availableMb = free.toIntOrNull()?.takeIf { it in 0..1_048_576 } ?: return null
        val thresholdMb = threshold.toIntOrNull()?.takeIf { it in 0..1_048_576 } ?: return null
        return "{\"epoch_ms\":$epochMs,\"level\":\"$state\",\"free_mb\":$availableMb,\"threshold_mb\":$thresholdMb}"
    }
}
