package com.aivexus.ramsentinel

/** Only a fresh sample from the foreground service establishes an active monitor. */
internal enum class MonitorHealth(val label: String) {
    STOPPED("Monitor in background: fermo"),
    WAITING("Monitor avviato: in attesa del primo campione"),
    ACTIVE("Monitor in background: attivo"),
    STALE("Monitor avviato, ma senza campioni recenti");

    companion object {
        const val MAX_SAMPLE_AGE_MS = 40_000L

        fun from(started: Boolean, lastReadMs: Long?, nowMs: Long): MonitorHealth = when {
            !started -> STOPPED
            lastReadMs == null -> WAITING
            lastReadMs in 0..nowMs && nowMs - lastReadMs <= MAX_SAMPLE_AGE_MS -> ACTIVE
            else -> STALE
        }
    }
}
