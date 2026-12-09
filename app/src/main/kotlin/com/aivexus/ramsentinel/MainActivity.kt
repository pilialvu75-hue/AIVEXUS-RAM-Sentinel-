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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), ComponentCallbacks2 {

    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val eventLog = ArrayDeque<String>(80)
    private val worker = Executors.newSingleThreadExecutor()
    private var sampling = false
    private var resumed = false
    private var exportPending = false
    private var reportForExport: String? = null

    private val saveReport = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) {
            exportPending = false
            reportForExport = null
            return@registerForActivityResult
        }
        // Capture the current report on the main thread. The selected storage
        // provider may do blocking I/O, so only write on the worker.
        val report = reportForExport ?: reportText()
        reportForExport = null
        worker.execute {
            val written = try {
                contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(report)
                } != null
            } catch (_: Exception) {
                false
            }
            handler.post {
                if (isDestroyed) return@post
                exportPending = false
                val message = if (written) {
                    "Report salvato nella posizione scelta."
                } else {
                    "Salvataggio non riuscito. Scegli un’altra cartella."
                }
                recordEvent(message)
                refreshLog()
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            requestSample()
            if (resumed) handler.postDelayed(this, 5000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportForExport = savedInstanceState?.getString("pending-report")
        exportPending = reportForExport != null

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
                try {
                    ContextCompat.startForegroundService(this@MainActivity, intent)
                    recordEvent("Richiesta di avvio del monitoraggio inviata.")
                } catch (_: SecurityException) {
                    recordEvent("Android ha negato l’avvio del monitoraggio.")
                } catch (_: IllegalStateException) {
                    recordEvent("Impossibile avviare il monitoraggio: riprova con l’app aperta.")
                }
                refreshLog()
            }
        }

        val stopSvcBtn = Button(this).apply {
            text = "Ferma Monitoraggio Foreground"
            setOnClickListener {
                stopService(Intent(this@MainActivity, RamSentinelForegroundService::class.java))
                recordEvent("Servizio Foreground fermato.")
                refreshLog()
            }
        }

        val exportBtn = Button(this).apply {
            text = "Esporta Report Diagnostico (.txt)"
            setOnClickListener {
                if (exportPending) return@setOnClickListener
                if (statusView.text.isBlank()) {
                    Toast.makeText(this@MainActivity,
                        "Attendi il primo campione RAM.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                try {
                    exportPending = true
                    reportForExport = reportText()
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                    saveReport.launch("RAM-Sentinel-$stamp.txt")
                } catch (_: android.content.ActivityNotFoundException) {
                    exportPending = false
                    reportForExport = null
                    Toast.makeText(this@MainActivity,
                        "Nessun gestore di file disponibile.", Toast.LENGTH_LONG).show()
                }
            }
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
        refreshLog()
        worker.execute {
            val exits = readPreviousDeaths()
            handler.post {
                if (!isDestroyed) {
                    exits.forEach(::recordEvent)
                    refreshLog()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        reportForExport?.let { outState.putString("pending-report", it) }
        super.onSaveInstanceState(outState)
    }

    private fun reportText() =
        "AIVEXUS RAM Sentinel • ${Date()}\n\n" + statusView.text + "\n\n" + logView.text

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        worker.shutdown()
        super.onDestroy()
    }

    private fun requestSample() {
        if (sampling || !resumed || isDestroyed) return
        sampling = true
        worker.execute {
            val snapshot = try {
                captureDiagnostics()
            } catch (_: RuntimeException) {
                "Campione RAM non disponibile. Riprovo automaticamente."
            }
            handler.post {
                sampling = false
                if (resumed && !isDestroyed) statusView.text = snapshot
            }
        }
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
        if (::logView.isInitialized) refreshLog()
    }

    private fun readPreviousDeaths(): List<String> {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val reasons = try {
            am.getHistoricalProcessExitReasons(packageName, 0, 5)
        } catch (_: RuntimeException) {
            return listOf("Cronologia terminazioni non disponibile.")
        }
        if (reasons.isEmpty()) {
            return listOf("Nessuna terminazione precedente registrata per RAM Sentinel.")
        }
        val dateFmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
        return reasons.map { info ->
            val whenStr = dateFmt.format(Date(info.timestamp))
            val reasonStr = when (info.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "REASON_LOW_MEMORY (Kill per RAM esaurita / LMKD)"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "REASON_CRASH_NATIVE (Crash C++/Vulkan/NDK)"
                ApplicationExitInfo.REASON_CRASH -> "REASON_CRASH (Eccezione Java/Kotlin)"
                ApplicationExitInfo.REASON_ANR -> "REASON_ANR (Blocco UI thread)"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "REASON_USER_REQUESTED"
                else -> "REASON_${info.reason}"
            }
            fun memory(kb: Long) = if (kb > 0) "${kb / 1024} MB" else "n/d"
            "Exit [$whenStr]: $reasonStr | PSS=${memory(info.pss)} RSS=${memory(info.rss)}"
        }
    }

    private fun captureDiagnostics(): String {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalMb = memInfo.totalMem / (1024 * 1024)
        val availMb = memInfo.availMem / (1024 * 1024)
        val thresholdMb = memInfo.threshold / (1024 * 1024)
        val usedMb = totalMb - availMb
        val usedPct = if (totalMb > 0) (usedMb * 100) / totalMb else 0L
        val safeBudgetMb = (availMb - thresholdMb - 450).coerceAtLeast(0L)

        val pidInfo = try {
            am.getProcessMemoryInfo(intArrayOf(Process.myPid())).firstOrNull()
        } catch (_: RuntimeException) {
            null
        }
        fun displayPss(kb: Int?) = if (kb != null && kb > 0) "${kb / 1024} MB" else "n/d"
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
        sb.appendLine("Totale PSS    : ${displayPss(pidInfo?.totalPss)}")
        sb.appendLine("Native PSS    : ${displayPss(pidInfo?.nativePss)}")
        sb.appendLine("Native Heap   : ${nativeHeapMb} MB")
        sb.appendLine("Budget GGUF+KV: ~${safeBudgetMb} MB stimati")
        sb.appendLine()
        sb.appendLine("=== DIAGNOSI E CONSIGLI ===")
        sb.appendLine(advice)

        return sb.toString()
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
                        memAvailKb = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L
                    line.startsWith("SwapTotal:") ->
                        swapTotalKb = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L
                    line.startsWith("SwapFree:") ->
                        swapFreeKb = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L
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
        tips.add("- La cronologia mostrata riguarda solo RAM Sentinel.")
        return tips.joinToString("\n")
    }

    private fun recordEvent(msg: String) {
        if (eventLog.size >= 80) eventLog.removeFirst()
        eventLog.addLast("[${timeFmt.format(Date())}] $msg")
    }

    private fun refreshLog() {
        logView.text = "=== EVENTI ===\n" + eventLog.takeLast(20).joinToString("\n")
    }
}
