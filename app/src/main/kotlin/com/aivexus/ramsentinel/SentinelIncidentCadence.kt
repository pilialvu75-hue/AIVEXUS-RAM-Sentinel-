package com.aivexus.ramsentinel

/** First critical sample is saved immediately; retries and threshold flapping are bounded. */
internal class SentinelIncidentCadence(private val minAttemptGapMs: Long = 60_000L) {
    private var lastAttempt: Long? = null
    private var captured = false

    fun sample(critical: Boolean, elapsedMs: Long, save: () -> Boolean) {
        if (!critical) {
            captured = false
            return
        }
        if (captured || lastAttempt?.let { elapsedMs - it < minAttemptGapMs } == true) return
        lastAttempt = elapsedMs
        captured = save()
    }
}
