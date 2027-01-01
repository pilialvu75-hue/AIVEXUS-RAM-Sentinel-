package com.aivexus.ramsentinel

/** Pure reusable pressure/margin policy. A reading does not start a monitor or retain state. */
internal data class RamReading(
    val totalMb: Long,
    val availableMb: Long,
    val thresholdMb: Long,
    val lowMemory: Boolean,
    val readAtMs: Long,
) {
    val pressure: MemoryPressure get() = MemoryPressure.from(availableMb, thresholdMb, lowMemory)
    val estimatedAiBudgetMb: Long get() = (availableMb - thresholdMb - 450).coerceAtLeast(0L)
}

internal enum class MemoryPressure(val label: String, val intervalMs: Long, val accent: Int) {
    NORMAL("RAM nella norma", 15_000L, 0xFF24734A.toInt()),
    WARNING("Attenzione · RAM ridotta", 8_000L, 0xFF965A00.toInt()),
    CRITICAL("Critico · RAM quasi esaurita", 3_000L, 0xFFB91C1C.toInt());

    companion object {
        fun from(availableMb: Long, thresholdMb: Long, lowMemory: Boolean) = when {
            lowMemory || (thresholdMb > 0 && availableMb <= thresholdMb + 350) -> CRITICAL
            availableMb < 2200 -> WARNING
            else -> NORMAL
        }
    }
}
