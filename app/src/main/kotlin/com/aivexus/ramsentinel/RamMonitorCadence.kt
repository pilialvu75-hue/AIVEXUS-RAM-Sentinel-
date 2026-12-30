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
    private var lastFailureAt: Long? = null

    fun shouldNotify(nowMs: Long, stateChanged: Boolean, contentChanged: Boolean): Boolean {
        if (lastFailureAt?.let { nowMs - it < 30_000L } == true) return false
        val last = lastPublishedAt ?: return true
        // A red warning must be immediate; ordinary fluctuations can wait.
        return stateChanged || (contentChanged && nowMs - last >= 12_000L)
    }

    fun recordNotification(nowMs: Long) {
        lastPublishedAt = nowMs
        lastFailureAt = null
    }

    /** A notification failure is not a sampling failure. Never retry it every tick. */
    fun publishIfDue(
        nowMs: Long,
        stateChanged: Boolean,
        contentChanged: Boolean,
        publish: () -> Unit,
    ): Boolean {
        if (!shouldNotify(nowMs, stateChanged, contentChanged)) return false
        try {
            publish()
        } catch (_: RuntimeException) {
            lastFailureAt = nowMs
            return false
        }
        recordNotification(nowMs)
        return true
    }
}
