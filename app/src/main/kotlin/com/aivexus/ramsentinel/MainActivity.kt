package com.aivexus.ramsentinel

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), ComponentCallbacks2 {

    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val eventLog = mutableListOf<String>()

    private val ticker = object : Runnable {
        override fun run() {
            updateDiagnostics()
            handler.postDelayed(this, 2000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        val root = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 48)
        }

        val startSvcBtn = Button(this).apply {
            text = "Avvia Monitoraggio Foreground"
            setOnClickListener {
                val intent = Intent(this@MainActivity, RamSentinelForegroundService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, intent)
                recordEvent("Servizio Foreground avviato.")
            }
        }

        val stopSvcBtn = Button(this).apply {
            text = "Ferma Monitoraggio Foreground"
            setOnClickListener {
                stopService(Intent(this@MainActivity, RamSentinelForegroundService::class.java))
                recordEvent("Servizio Foreground fermato.")
            }
        }

        val exportBtn = Button(this).apply {
            text = "Esporta Report Diagnostico (.txt)"
            setOnClickListener { exportReport() }
        }

        statusView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setPadding(0, 20, 0, 20)
        }

        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 16, 0, 0)
        }

        container.addView(startSvcBtn)
        container.addView(stopSvcBtn)
        container.addView(exportBtn)
        container.addView(statusView)
        container.addView(logView)
        root.addView(container)
        setContentView(root)

        recordEvent("Avvio AIVEXUS RAM Sentinel")
        inspectPreviousDeaths()
        updateDiagnostics()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val label = when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> "RUNNING_MODERATE: Android inizia a liberare cache"
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> "RUNNING_LOW: Pressione RAM alta"
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> "RUNNING_CRITICAL: Rischio kill LMKD elevato"
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> "UI_HIDDEN: App in background"
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> "BACKGROUND: App in lista LRU"
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> "COMPLETE: Prossima alla terminazione"
            else -> "LEVEL_$level"
        }
        recordEvent("TRIM_MEMORY -> $label")
    }

    private fun inspectPreviousDeaths() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            recordEvent("ApplicationExitInfo richiede Android 11+ (API 30+).")
            return
        }
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val reasons = am.getHistoricalProcessExitReasons(packageName, 0, 5)
        if (reasons.isEmpty()) {
            recordEvent("Nessuna terminazione precedente registrata per questo pacchetto.")
            return
        }
        val dateFmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
        for (info in reasons) {
            val whenStr = dateFmt.format(Date(info.timestamp))
            val reasonStr = when (info.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "REASON_LOW_MEMORY (Kill per RAM esaurita / LMKD)"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "REASON_CRASH_NATIVE (Crash C++/Vulkan/NDK)"
                ApplicationExitInfo.REASON_CRASH -> "REASON_CRASH (Eccezione Java/Kotlin)"
                ApplicationExitInfo.REASON_ANR -> "REASON_ANR (Blocco UI thread)"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "REASON_USER_REQUESTED"
                else -> "REASON_${info.reason}"
            }
            val pssMb = info.pss / 1024
            val rssMb = info.rss / 1024
            recordEvent("Exit [$whenStr]: $reasonStr | PSS=${pssMb}MB RSS=${rssMb}MB | ${info.description ?: "-"}")
        }
    }

    private fun updateDiagnostics() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalMb = memInfo.totalMem / (1024 * 1024)
        val availMb = memInfo.availMem / (1024 * 1024)
        val thresholdMb = memInfo.threshold / (1024 * 1024)
        val usedMb = totalMb - availMb
        val usedPct = if (totalMb > 0) (usedMb * 100) / totalMb else 0L
        val safeBudgetMb = (availMb - thresholdMb - 450).coerceAtLeast(0L)

        val pidInfo = am.getProcessMemoryInfo(intArrayOf(Process.myPid()))[0]
        val totalPssMb = pidInfo.totalPss / 1024
        val nativePssMb = pidInfo.nativePss / 1024
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024 * 1024)

        val memProc = readProcMemInfo()
        val advice = buildFactBasedAdvice(availMb, thresholdMb, memInfo.lowMemory, memProc.swapTotalMb)

        val sb = StringBuilder()
        sb.appendLine("=== RAM SISTEMA ===")
        sb.appendLine("Totale fisica : ${totalMb} MB")
        sb.appendLine("In uso        : ${usedMb} MB (${usedPct}%)")
        sb.appendLine("Disponibile   : ${availMb} MB")
        sb.appendLine("Soglia LMK    : ${thresholdMb} MB (lowMemory=${memInfo.lowMemory})")
        sb.appendLine("zRAM / Swap   : ${memProc.swapUsedMb} MB usati / ${memProc.swapTotalMb} MB totali")
        sb.appendLine("MemAvailable  : ${memProc.memAvailableMb} MB")
        sb.appendLine()
        sb.appendLine("=== PROCESSO CORRENTE & BUDGET ===")
        sb.appendLine("Totale PSS    : ${totalPssMb} MB")
        sb.appendLine("Native PSS    : ${nativePssMb} MB")
        sb.appendLine("Native Heap   : ${nativeHeapMb} MB")
        sb.appendLine("Budget GGUF+KV: ~${safeBudgetMb} MB stimati")
        sb.appendLine()
        sb.appendLine("=== DIAGNOSI E CONSIGLI ===")
        sb.appendLine(advice)

        statusView.text = sb.toString()
        logView.text = "=== EVENTI ===\n" + eventLog.takeLast(20).joinToString("\n")
    }

    private data class ProcMem(
        val memAvailableMb: Long,
        val swapUsedMb: Long,
        val swapTotalMb: Long
    )

    private fun readProcMemInfo(): ProcMem {
        var memAvailKb = 0L
        var swapTotalKb = 0L
        var swapFreeKb = 0L
        try {
            File("/proc/meminfo").forEachLine { line ->
                when {
                    line.startsWith("MemAvailable:") ->
                        memAvailKb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                    line.startsWith("SwapTotal:") ->
                        swapTotalKb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                    line.startsWith("SwapFree:") ->
                        swapFreeKb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                }
            }
        } catch (_: Exception) {
        }
        val swapTotalMb = swapTotalKb / 1024
        val swapFreeMb = swapFreeKb / 1024
        return ProcMem(
            memAvailableMb = memAvailKb / 1024,
            swapUsedMb = (swapTotalMb - swapFreeMb).coerceAtLeast(0L),
            swapTotalMb = swapTotalMb
        )
    }

    private fun buildFactBasedAdvice(
        availMb: Long,
        thresholdMb: Long,
        lowMemory: Boolean,
        swapTotalMb: Long
    ): String {
        val tips = mutableListOf<String>()
        if (lowMemory || availMb <= thresholdMb + 350) {
            tips.add("- CRITICO: RAM disponibile (${availMb} MB) vicina alla soglia LMK (${thresholdMb} MB). Rilascia mmproj/contesto o riduci n_ctx.")
        } else if (availMb < 2200) {
            tips.add("- ATTENZIONE: Margine ridotto (${availMb} MB). Evita modelli o contesti pesanti.")
        } else {
            tips.add("- OK: Margine disponibile (${availMb} MB) sopra soglia LMK (${thresholdMb} MB).")
        }

        if (swapTotalMb > 4096) {
            tips.add("- Swap/zRAM alta (${swapTotalMb} MB): su carichi LLM può aumentare la latenza per swapping.")
        }
        tips.add("- Per vedere tutte le app fermate da Android (senza root): adb shell dumpsys activity exit-info")
        return tips.joinToString("\n")
    }

    private fun recordEvent(msg: String) {
        eventLog.add("[${timeFmt.format(Date())}]$msg")
    }

    private fun exportReport() {
        val dir = getExternalFilesDir(null) ?: filesDir
        val outFile = File(dir, "ram_sentinel_report.txt")
        outFile.writeText(statusView.text.toString() + "\n\n" + logView.text.toString())
        recordEvent("Report salvato: ${outFile.absolutePath}")
        updateDiagnostics()
    }
}
