package com.aivexus.ramsentinel

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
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

    private lateinit var summaryView: TextView
    private lateinit var monitorView: TextView
    private lateinit var historyView: TextView
    private lateinit var appContextView: TextView
    private lateinit var appContextButton: Button
    private var showAppContext = false
    private var showTechnicalDetails = false
    private lateinit var technicalButton: Button
    // Technical probes are off by default and limited to one read per 30 s.
    private var lastTechnicalReadAt = -30_000L
    private var cachedTechnicalDetails = ""
    // Read/written only by the single background worker.
    private var lastAppQueryAt = -30_000L
    private var cachedAppContext = ""
    private lateinit var statusView: TextView
    private var recentHistoryForReport = ""
    private var lastReportSnapshot = ""
    private lateinit var logView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val eventLog = ArrayDeque<String>(80)
    private val worker = Executors.newSingleThreadExecutor()
    private val updateWorker = Executors.newSingleThreadExecutor()
    private var sampling = false
    private var resumed = false
    private var exportPending = false
    private var reportForExport: String? = null

    private val saveReport = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> writeExport(uri) }
    private val saveFilteredReport = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> writeExport(uri) }

    private fun writeExport(uri: Uri?) {
        if (uri == null) {
            exportPending = false
            reportForExport = null
            return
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

        monitorView = TextView(this).apply {
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(16, 16, 16, 12)
            text = "Verifica dello stato del monitor…"
        }
        val startSvcBtn = Button(this).apply {
            text = "Avvia monitoraggio in background"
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
            text = "Ferma monitoraggio"
            setOnClickListener {
                stopService(Intent(this@MainActivity, RamSentinelForegroundService::class.java))
                recordEvent("Servizio Foreground fermato.")
                refreshLog()
            }
        }

        val exportBtn = Button(this).apply {
            text = "Salva report (.txt)"
            setOnClickListener {
                if (exportPending) return@setOnClickListener
                if (lastReportSnapshot.isBlank()) {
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

        summaryView = TextView(this).apply {
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(16, 20, 16, 20)
            text = "Lettura della RAM…"
        }
        historyView = TextView(this).apply {
            textSize = 14f
            setPadding(0, 20, 0, 12)
        }
        appContextView = TextView(this).apply {
            textSize = 14f
            visibility = android.view.View.GONE
        }
        appContextButton = Button(this).apply {
            text = "Mostra app aperte di recente (solo qui)"
            setOnClickListener {
                showAppContext = !showAppContext
                appContextButton.text = if (showAppContext) "Nascondi attività app"
                    else "Mostra app aperte di recente (solo qui)"
                appContextView.visibility = if (showAppContext) android.view.View.VISIBLE
                    else android.view.View.GONE
                appContextView.text = if (showAppContext) "Lettura attività recente…" else ""
                if (showAppContext && !hasUsageAccess()) {
                    try {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: android.content.ActivityNotFoundException) {
                        appContextView.text = "Impostazione Accesso ai dati di utilizzo non disponibile."
                    }
                }
                requestSample()
            }
        }
        val filteredExportBtn = Button(this).apply {
            text = "Diagnostics: esporta report filtrato"
            setOnClickListener { prepareFilteredExport() }
        }
        technicalButton = Button(this).apply {
            text = "Mostra dettagli tecnici"
            setOnClickListener {
                showTechnicalDetails = !showTechnicalDetails
                technicalButton.text = if (showTechnicalDetails) "Nascondi dettagli tecnici" else "Mostra dettagli tecnici"
                if (!showTechnicalDetails) statusView.text = ""
                requestSample()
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

        container.addView(TextView(this).apply {
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            text = applicationInfo.loadLabel(packageManager)
        })
        container.addView(monitorView)
        container.addView(summaryView)
        container.addView(startSvcBtn)
        container.addView(stopSvcBtn)
        container.addView(exportBtn)
        container.addView(filteredExportBtn)
        container.addView(Button(this).apply {
            text = "Misura il consumo di Sentinel"
            setOnClickListener { showSelfCost(this) }
        })
        container.addView(TextView(this).apply {
            textSize = 13f
            text = "Gli eventi critici e i crash di Sentinel vengono salvati automaticamente sul telefono. Nessun invio online."
        })
        if (packageName == SentinelUpdatePolicy.PACKAGE &&
            (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
            container.addView(Button(this).apply {
                text = "Aggiorna"
                setOnClickListener { checkUpdate(this) }
            })
        }
        container.addView(historyView)
        container.addView(appContextButton)
        container.addView(appContextView)
        container.addView(technicalButton)
        container.addView(statusView)
        container.addView(logView)
        root.addView(container)
        setContentView(root)

        recordEvent("Avvio AIVEXUS RAM Sentinel")
        refreshLog()
        worker.execute {
            val exits = readPreviousDeaths()
            LocalDiagnostics.captureExit(this, RamHistory.read(this))
            handler.post {
                if (!isDestroyed) {
                    exits.forEach(::recordEvent)
                    refreshLog()
                }
            }
        }
    }

    private fun showSelfCost(button: Button) {
        button.isEnabled = false
        worker.execute {
            val result = RamReadingSource.selfCost()
            handler.post {
                if (isDestroyed) return@post
                button.isEnabled = true
                if (!resumed) return@post
                val message = if (result == null) {
                    "Avvia il monitoraggio e lascialo attivo per almeno un minuto, poi riprova."
                } else {
                    val ram = result.pssKiB?.let {
                        String.format(Locale.ITALY, "%.1f MB (PSS)", it / 1024.0)
                    } ?: "non disponibile"
                    val cpu = String.format(Locale.ITALY, "%.2f%% di un core", result.oneCorePercent)
                    "RAM di Sentinel adesso: $ram\nCPU media di Sentinel: $cpu\n" +
                        "Finestra: ${result.wallMs / 1000} s dall’avvio del monitor. Include la schermata di Sentinel, non le altre app. Non misura la batteria."
                }
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Consumo di RAM Sentinel")
                    .setMessage(message)
                    .setPositiveButton("Chiudi", null)
                    .show()
            }
        }
    }

    private fun checkUpdate(button: Button) {
        button.isEnabled = false
        button.text = "Controllo beta…"
        updateWorker.execute {
            val check = runCatching { SentinelUpdater.latest(applicationContext) }
            handler.post {
                if (isDestroyed) return@post
                button.isEnabled = true
                button.text = "Aggiorna"
                if (!resumed) return@post
                val offer = check.getOrNull()
                when {
                    check.isFailure -> Toast.makeText(this, "Impossibile controllare gli aggiornamenti. Riprova.", Toast.LENGTH_LONG).show()
                    offer == null -> Toast.makeText(this, "Nessuna nuova beta disponibile.", Toast.LENGTH_LONG).show()
                    else -> androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Nuova beta disponibile")
                        .setMessage("Scaricare l’aggiornamento? Il monitoraggio e i dati locali non vengono rimossi.")
                        .setNegativeButton("Non ora", null)
                        .setPositiveButton("Scarica") { _, _ -> downloadUpdate(button, offer) }.show()
                }
            }
        }
    }

    private fun downloadUpdate(button: Button, offer: SentinelUpdater.Offer) {
        button.isEnabled = false
        button.text = "Scarico e verifico…"
        updateWorker.execute {
            val download = runCatching { SentinelUpdater.downloadVerified(applicationContext, offer) }
            handler.post {
                if (isDestroyed) return@post
                button.isEnabled = true
                button.text = "Aggiorna"
                if (!resumed) return@post
                val uri = download.getOrNull()
                if (uri == null) {
                    Toast.makeText(this, "Aggiornamento non installato: download, versione o firma non verificati.", Toast.LENGTH_LONG).show()
                    return@post
                }
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (_: RuntimeException) {
                    Toast.makeText(this, "Android non ha aperto il programma d’installazione.", Toast.LENGTH_LONG).show()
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
        "AIVEXUS RAM Sentinel • ${Date()}\n\n" + lastReportSnapshot + "\n\n" + logView.text + "\n\n" + recentHistoryForReport

    private fun prepareFilteredExport() {
        if (exportPending) return
        exportPending = true
        worker.execute {
            val result = try {
                LocalDiagnostics.lastIncident(this) ?: LocalDiagnostics.currentReport(this)
            } catch (_: Exception) {
                null
            }
            handler.post {
                if (isDestroyed) return@post
                if (result == null || !resumed) {
                    exportPending = false
                    if (resumed) Toast.makeText(this, "Report filtrato non disponibile.", Toast.LENGTH_SHORT).show()
                    return@post
                }
                reportForExport = result
                try {
                    saveFilteredReport.launch("RAM-Sentinel-Diagnostics.json")
                } catch (_: android.content.ActivityNotFoundException) {
                    reportForExport = null
                    exportPending = false
                    Toast.makeText(this, "Nessun gestore di file disponibile.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        worker.shutdown()
        updateWorker.shutdownNow()
        super.onDestroy()
    }

    private fun requestSample() {
        if (sampling || !resumed || isDestroyed) return
        sampling = true
        val showContextForThisSample = showAppContext
        val showDetailsForThisSample = showTechnicalDetails
        worker.execute {
            val snapshot = try { captureDiagnostics(showDetailsForThisSample) } catch (_: RuntimeException) { null }
            val stored = RamHistory.read(this)
            val dateFmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
            val history = stored.mapNotNull { line ->
                val fields = line.split('\t')
                if (fields.size != 4) return@mapNotNull null
                val at = fields[0].toLongOrNull() ?: return@mapNotNull null
                val state = MemoryPressure.values().firstOrNull { it.name == fields[1] }
                    ?: return@mapNotNull null
                val avail = fields[2].toLongOrNull() ?: return@mapNotNull null
                "${dateFmt.format(Date(at))} · ${state.label} · $avail MB liberi"
            }
            val appContext = if (showContextForThisSample) {
                readRecentForegroundContext(stored.lastOrNull()?.substringBefore('\t')?.toLongOrNull())
            } else null
            val monitorText = RamReadingSource.monitorStatus().label
            handler.post {
                sampling = false
                if (resumed && !isDestroyed) {
                    if (monitorView.text.toString() != monitorText) monitorView.text = monitorText
                    if (snapshot == null) {
                        summaryView.text = "Lettura RAM non disponibile"
                        summaryView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        summaryView.setTextColor(statusView.currentTextColor)
                        lastReportSnapshot = ""
                        statusView.text = "In attesa di un campione recente."
                    } else {
                        val headline = "${snapshot.pressure.label}\n${snapshot.availableMb} MB liberi"
                        if (summaryView.text.toString() != headline) summaryView.text = headline
                        summaryView.setBackgroundColor(snapshot.pressure.accent)
                        summaryView.setTextColor(android.graphics.Color.WHITE)
                        lastReportSnapshot = snapshot.details
                        statusView.text = if (showTechnicalDetails) snapshot.details
                            else "Margine stimato per l’IA: ${snapshot.budgetMb} MB"
                    }
                    val header = "Cronologia salvata dal monitoraggio"
                    val display = if (history.isEmpty()) "Avvia il monitoraggio per registrare i valori."
                        else history.takeLast(5).asReversed().joinToString("\n")
                    historyView.text = "$header\n$display"
                    if (showAppContext && appContext != null) appContextView.text = appContext
                    recentHistoryForReport = "$header\n${history.joinToString("\n")}"
                }
            }
        }
    }

    private fun hasUsageAccess(): Boolean {
        val manager = getSystemService(AppOpsManager::class.java) ?: return false
        return try {
            manager.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) ==
                AppOpsManager.MODE_ALLOWED
        } catch (_: SecurityException) {
            false
        }
    }

    /** Context only, never included in the exported text or persisted by Sentinel. */
    private fun readRecentForegroundContext(lastSavedSampleEpoch: Long?): String {
        if (!hasUsageAccess()) {
            cachedAppContext = ""
            lastAppQueryAt = -30_000L
            return "Facoltativo: autorizza Accesso ai dati di utilizzo. I nomi restano sul telefono."
        }
        val tick = SystemClock.elapsedRealtime()
        if (tick - lastAppQueryAt < 30_000L) return cachedAppContext
        lastAppQueryAt = tick
        val end = System.currentTimeMillis()
        val manager = getSystemService(UsageStatsManager::class.java)
        val rows = try {
            manager?.queryEvents(end - 5 * 60_000, end)
        } catch (_: RuntimeException) {
            null
        }
        val labels = mutableListOf<String>()
        if (rows != null) {
            val row = UsageEvents.Event()
            val recent = ArrayDeque<Pair<Long, String>>(3)
            var seen = 0
            while (rows.hasNextEvent() && seen++ < 4096 && rows.getNextEvent(row)) {
                if (row.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                val id = row.packageName ?: continue
                if (id == packageName || recent.lastOrNull()?.second == id) continue
                if (recent.size >= 3) recent.removeFirst()
                recent.addLast(row.timeStamp to id)
            }
            if (!rows.hasNextEvent()) {
                val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                recent.reversed().forEach { (at, id) ->
                    val label = try {
                        packageManager.getApplicationLabel(packageManager.getApplicationInfo(id, 0)).toString()
                            .filterNot(Char::isISOControl).take(80).ifBlank { id }
                    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                        id
                    }
                    val nearSample = lastSavedSampleEpoch?.let { sample ->
                        sample >= at && sample - at <= 30_000
                    } == true
                    labels.add("${fmt.format(Date(at))} · $label" +
                        if (nearSample) " (vicina all’ultimo campione)" else "")
                }
            }
        }
        cachedAppContext = if (labels.isEmpty()) "Nessun passaggio in primo piano disponibile negli ultimi 5 minuti."
            else "Passaggi in primo piano · solo sul telefono\n" + labels.joinToString("\n") +
                "\nNon indica la RAM usata dalle singole app."
        return cachedAppContext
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


    private data class Snapshot(
        val availableMb: Long,
        val budgetMb: Long,
        val pressure: MemoryPressure,
        val details: String,
    )

    private fun captureDiagnostics(includeTechnicalDetails: Boolean): Snapshot? {
        val reading = RamReadingSource.forDashboard(this) ?: return null
        val availMb = reading.availableMb
        val thresholdMb = reading.thresholdMb
        val usedMb = (reading.totalMb - availMb).coerceAtLeast(0L)
        val usedPct = if (reading.totalMb > 0) usedMb * 100 / reading.totalMb else 0L
        val safeBudgetMb = (availMb - thresholdMb - 450).coerceAtLeast(0L)
        val pressure = MemoryPressure.from(availMb, thresholdMb, reading.lowMemory)
        val sb = StringBuilder()
        sb.appendLine("=== RAM SISTEMA ===")
        sb.appendLine("Totale fisica : ${reading.totalMb} MB")
        sb.appendLine("In uso        : $usedMb MB ($usedPct%)")
        sb.appendLine("Disponibile   : $availMb MB")
        sb.appendLine("Soglia Android: $thresholdMb MB")
        sb.appendLine("Margine AI stimato: $safeBudgetMb MB")
        sb.appendLine(buildFactBasedAdvice(availMb, thresholdMb, pressure))
        if (includeTechnicalDetails) {
            sb.appendLine()
            sb.appendLine(readTechnicalDetails())
        }
        return Snapshot(availMb, safeBudgetMb, pressure, sb.toString())
    }

    private fun readTechnicalDetails(): String {
        val tick = SystemClock.elapsedRealtime()
        if (tick - lastTechnicalReadAt < 30_000L) return cachedTechnicalDetails
        lastTechnicalReadAt = tick
        val am = getSystemService(ActivityManager::class.java)
        val pidInfo = try {
            am?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()
        } catch (_: RuntimeException) {
            null
        }
        fun displayPss(kb: Int?) = if (kb != null && kb > 0) "${kb / 1024} MB" else "n/d"
        val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        val proc = readProcMemInfo()
        cachedTechnicalDetails = buildString {
            appendLine("=== DETTAGLI CAMPIONATI OGNI 30 SECONDI ===")
            appendLine("Swap/zRAM: ${proc.swapUsedMb} / ${proc.swapTotalMb} MB")
            appendLine("MemAvailable: ${proc.memAvailableMb} MB")
            appendLine("PSS Sentinel: ${displayPss(pidInfo?.totalPss)}")
            appendLine("PSS nativa Sentinel: ${displayPss(pidInfo?.nativePss)}")
            appendLine("Heap nativo Sentinel: $nativeMb MB")
        }
        return cachedTechnicalDetails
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
        pressure: MemoryPressure
    ): String {
        val tips = mutableListOf<String>()
        if (pressure == MemoryPressure.CRITICAL) {
            tips.add("- CRITICO: RAM disponibile (${availMb} MB) vicina alla soglia LMK (${thresholdMb} MB). Rilascia mmproj/contesto o riduci n_ctx.")
        } else if (pressure == MemoryPressure.WARNING) {
            tips.add("- ATTENZIONE: Margine ridotto (${availMb} MB). Evita modelli o contesti pesanti.")
        } else {
            tips.add("- OK: Margine disponibile (${availMb} MB) sopra soglia LMK (${thresholdMb} MB).")
        }

        tips.add("- Android non rende disponibile la RAM delle altre app. Le misure del processo sono di Sentinel.")
        tips.add("- Le precedenti chiusure elencate riguardano Sentinel, non AI Orchestrator.")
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
