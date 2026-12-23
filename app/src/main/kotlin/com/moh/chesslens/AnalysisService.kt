package com.moh.chesslens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.content.pm.ServiceInfo
import android.os.Build

class AnalysisService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
    }

    
override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val notification = buildNotification(this, 0f, "Analyzing game…")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(
            NOTIF_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    } else {
        startForeground(NOTIF_ID, notification)
    }
    try {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChessLens:analysis").apply {
            setReferenceCounted(false)
            acquire(15 * 60 * 1000L)
        }
    } catch (_: Exception) {}
    return START_NOT_STICKY
}


    override fun onDestroy() {
        try { wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "chesslens_analysis"
        const val NOTIF_ID = 1001

        fun createChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, "Game analysis", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Stockfish analysis progress"
            nm.createNotificationChannel(channel)
        }

        fun buildNotification(context: Context, progress: Float, text: String): Notification {
            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("ChessLens analysis")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, (progress.coerceIn(0f, 1f) * 100).toInt(), false)
                .build()
        }

        fun updateNotification(context: Context, progress: Float, text: String) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(context, progress, text))
            } catch (_: Exception) {}
        }
    }
}