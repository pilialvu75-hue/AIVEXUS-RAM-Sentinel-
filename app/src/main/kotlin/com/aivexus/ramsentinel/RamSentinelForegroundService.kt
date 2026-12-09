package com.aivexus.ramsentinel

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.HandlerThread
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import androidx.core.app.NotificationCompat

class RamSentinelForegroundService : Service() {

    private lateinit var worker: HandlerThread
    private lateinit var handler: Handler
    @Volatile private var running = false
    private var session = 0L
    private var lastState: MemoryPressure? = null
    private var lastWrite = 0L
    private val samples = ArrayDeque<String>(120)
    private val channelId = "aivexus_ram_sentinel_channel"
    private val notifId = 4021

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val avail = info.availMem / (1024 * 1024)
            val threshold = info.threshold / (1024 * 1024)
            val state = MemoryPressure.from(avail, threshold, info.lowMemory)
            val budget = (avail - threshold - 450).coerceAtLeast(0L)

            if (samples.size >= 120) samples.removeFirst()
            samples.addLast("${System.currentTimeMillis()}\t${state.name}\t$avail\t$threshold")
            val now = SystemClock.elapsedRealtime()
            if (lastState != state || now - lastWrite >= 30_000L) {
                if (RamHistory.write(this@RamSentinelForegroundService, session, samples)) lastWrite = now
            }
            lastState = state
            if (running) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(notifId, buildNotification("${state.label} · RAM libera $avail MB · Margine AI $budget MB", state))
                handler.postDelayed(this, state.intervalMs)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(notifId, buildNotification("Avvio monitoraggio RAM..."))
        worker = HandlerThread("ram-sentinel-sampler", android.os.Process.THREAD_PRIORITY_BACKGROUND)
        worker.start()
        handler = Handler(worker.looper)
        session = RamHistory.startSession()
        running = true
        handler.post {
            RamHistory.read(this).takeLast(120).forEach(samples::addLast)
            handler.post(loop)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        if (::handler.isInitialized) {
            handler.removeCallbacks(loop)
            handler.post {
                if (samples.isNotEmpty()) RamHistory.write(this, session, samples)
                worker.quitSafely()
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "AIVEXUS RAM Sentinel",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Monitoraggio pressione RAM e budget memoria per modelli locali"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(content: String, state: MemoryPressure? = null): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("AIVEXUS RAM Sentinel")
            .setContentText(content)
            .setColor(state?.accent ?: 0)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}


internal enum class MemoryPressure(val label: String, val intervalMs: Long, val accent: Int) {
    NORMAL("RAM nella norma", 10_000L, 0xFF24734A.toInt()),
    WARNING("Attenzione · RAM ridotta", 5_000L, 0xFF965A00.toInt()),
    CRITICAL("Critico · RAM quasi esaurita", 3_000L, 0xFFB91C1C.toInt());

    companion object {
        fun from(availableMb: Long, thresholdMb: Long, lowMemory: Boolean) = when {
            lowMemory || (thresholdMb > 0 && availableMb <= thresholdMb + 350) -> CRITICAL
            availableMb < 2200 -> WARNING
            else -> NORMAL
        }
    }
}

/** Internal, bounded measurements only: epoch milliseconds, state, available and threshold MB. */
internal object RamHistory {
    private var generation = 0L

    @Synchronized
    fun startSession(): Long = ++generation

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "ram-history.tsv"))

    @Synchronized
    fun read(context: Context): List<String> = try {
        file(context).openRead().bufferedReader().use { reader ->
            reader.lineSequence().take(120).filter { it.length in 1..96 }.toList()
        }
    } catch (_: IOException) {
        emptyList()
    }

    @Synchronized
    fun write(context: Context, session: Long, samples: Collection<String>): Boolean {
        if (session != generation) return false
        val atomic = file(context)
        val stream = try { atomic.startWrite() } catch (_: IOException) { return false }
        return try {
            stream.write(samples.joinToString("\n").toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
            true
        } catch (_: IOException) {
            atomic.failWrite(stream)
            false
        }
    }
}
