package com.aivexus.ramsentinel

/** Monitor-thread policy; it never changes the sampling interval or history size. */
internal class RamHistoryWriteCadence {
    private var lastAttemptAt: Long? = null
    private var lastSucceeded = true

    fun shouldWrite(nowMs: Long, stateChanged: Boolean): Boolean {
        val last = lastAttemptAt ?: return true
        // Once storage is failing, falling RAM must not trigger I/O every tick.
        return if (!lastSucceeded) nowMs - last >= 60_000L
        else stateChanged || nowMs - last >= 30_000L
    }

    fun recordAttempt(nowMs: Long, success: Boolean) {
        lastAttemptAt = nowMs
        lastSucceeded = success
    }
}

internal class RamNotificationCadence {
    private var lastPublishedAt: Long? = null

    fun shouldNotify(nowMs: Long, stateChanged: Boolean, contentChanged: Boolean): Boolean {
        val last = lastPublishedAt ?: return true
        // A red warning must be immediate; ordinary fluctuations can wait.
        return stateChanged || (contentChanged && nowMs - last >= 12_000L)
    }

    fun recordNotification(nowMs: Long) {
        lastPublishedAt = nowMs
    }
}
