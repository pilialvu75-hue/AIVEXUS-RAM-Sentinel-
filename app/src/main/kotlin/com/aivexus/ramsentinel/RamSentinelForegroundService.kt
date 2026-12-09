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
import android.os.Looper
import androidx.core.app.NotificationCompat

class RamSentinelForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val channelId = "aivexus_ram_sentinel_channel"
    private val notifId = 4021

    private val loop = object : Runnable {
        override fun run() {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)

            val availMb = memInfo.availMem / (1024 * 1024)
            val thresholdMb = memInfo.threshold / (1024 * 1024)
            val safeBudgetMb = (availMb - thresholdMb - 450).coerceAtLeast(0L)

            val stateLabel = when {
                memInfo.lowMemory || availMb <= thresholdMb + 350 -> "CRITICO"
                availMb < 2200 -> "ATTENZIONE"
                else -> "OK"
            }

            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notifId, buildNotification("[$stateLabel] Disp: ${availMb}MB | Budget GGUF: ~${safeBudgetMb}MB"))
            handler.postDelayed(this, when (stateLabel) {
                "CRITICO" -> 3000L
                "ATTENZIONE" -> 5000L
                else -> 10000L
            })
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(notifId, buildNotification("Avvio monitoraggio RAM..."))
        handler.post(loop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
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

    private fun buildNotification(content: String): Notification {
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
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
