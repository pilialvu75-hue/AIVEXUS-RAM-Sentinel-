package com.aivexus.ramsentinel

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** Private incident snapshots. No network, app names, or stack traces. */
internal object LocalDiagnostics {
    private const val MAX_BYTES = 16_384
    private const val PRESSURE = "critical-ram.json"
    private const val EXIT = "sentinel-exit.json"

    private fun file(context: Context, name: String) =
        AtomicFile(File(File(context.filesDir, "Diagnostics"), name))

    private fun ownExits(context: Context): List<DiagnosticPreview.Exit> = try {
        context.getSystemService(ActivityManager::class.java)
            ?.getHistoricalProcessExitReasons(context.packageName, 0, 5).orEmpty().mapNotNull { item ->
                val reason = when (item.reason) {
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                    ApplicationExitInfo.REASON_CRASH -> "JAVA_CRASH"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
                    ApplicationExitInfo.REASON_ANR -> "ANR"
                    else -> return@mapNotNull null
                }
                if (item.timestamp > 0) DiagnosticPreview.Exit(item.timestamp, reason) else null
            }
    } catch (_: RuntimeException) { emptyList() }

    private fun encode(context: Context, rows: List<String>, exits: List<DiagnosticPreview.Exit>) =
        DiagnosticPreview.encode(context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode, rows, exits)

    @Synchronized
    fun capturePressure(context: Context, rows: List<String>): Boolean = try {
        write(context, PRESSURE, encode(context, rows, ownExits(context)))
    } catch (_: Exception) { false }

    /** Android provides only Sentinel's own exit reasons. Called at startup; never in the sample loop. */
    @Synchronized
    fun captureExit(context: Context, rows: List<String>) {
        val exits = ownExits(context)
        val timestamp = exits.maxOfOrNull { it.epochMs } ?: return
        try {
            val prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
            if (timestamp <= prefs.getLong("last_saved_exit", 0L)) return
            if (write(context, EXIT, encode(context, rows, exits))) {
                prefs.edit().putLong("last_saved_exit", timestamp).apply()
            }
        } catch (_: Exception) {
            // Diagnostics must not interrupt monitoring.
        }
    }

    @Synchronized
    fun lastIncident(context: Context): String? =
        listOf(PRESSURE, EXIT).map { file(context, it) }
            .sortedByDescending { it.baseFile.lastModified() }
            .filter { it.baseFile.isFile || File(it.baseFile.path + ".bak").isFile }
            .firstNotNullOfOrNull { atomic ->
                try {
                    atomic.openRead().use {
                        val bytes = ByteArray(MAX_BYTES + 1)
                        var size = 0
                        while (size < bytes.size) {
                            val count = it.read(bytes, size, bytes.size - size)
                            if (count <= 0) break
                            size += count
                        }
                        if (size in 1..MAX_BYTES) String(bytes, 0, size, Charsets.UTF_8) else null
                    }
                } catch (_: IOException) { null }
            }

    fun currentReport(context: Context): String =
        encode(context, RamHistory.read(context), ownExits(context))

    private fun write(context: Context, name: String, data: String): Boolean {
        val bytes = data.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return false
        val target = file(context, name)
        val stream = target.startWrite()
        return try {
            stream.write(bytes)
            target.finishWrite(stream)
            true
        } catch (_: IOException) {
            target.failWrite(stream)
            false
        }
    }
}
