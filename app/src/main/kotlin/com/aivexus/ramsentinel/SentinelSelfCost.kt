package com.aivexus.ramsentinel

/** Cost of the whole Sentinel process, not other apps or a battery estimate. */
internal data class SentinelSelfCost(val wallMs: Long, val cpuMs: Long, val pssKiB: Long?) {
    val oneCorePercent: Double get() = 100.0 * cpuMs / wallMs

    companion object {
        fun measure(startWall: Long, startCpu: Long, endWall: Long, endCpu: Long): SentinelSelfCost? {
            if (startWall < 0 || startCpu < 0 || endWall < startWall || endCpu < startCpu) return null
            val window = endWall - startWall
            if (window < 60_000L) return null
            return SentinelSelfCost(window, endCpu - startCpu, null)
        }
    }
}
