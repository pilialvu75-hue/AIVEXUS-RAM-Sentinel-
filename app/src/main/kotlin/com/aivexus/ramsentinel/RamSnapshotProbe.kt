package com.aivexus.ramsentinel

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock

/** One local, on-demand system snapshot. No timer, background service, files, or network. */
internal object RamSnapshotProbe {
    fun read(context: Context): RamReading {
        val manager = context.getSystemService(ActivityManager::class.java)
            ?: throw IllegalStateException("RAM service unavailable")
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val mb = 1024L * 1024
        return RamReading(info.totalMem / mb, info.availMem / mb, info.threshold / mb,
            info.lowMemory, SystemClock.elapsedRealtime())
    }
}
