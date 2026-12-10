package com.orca.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

class DownloadService : Service(), DownloadCenter.Listener {

    private var notificationManager: NotificationManager? = null
    private var downloadCenter: DownloadCenter? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()
        downloadCenter = DownloadCenter.getInstance(this).also {
            it.addListener(this)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val summary = downloadCenter?.getActiveSummary()
            ?: DownloadCenter.ActiveSummary(activeCount = 0, progressPercent = -1)
        val notification = buildNotification(summary)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }

        if (summary.activeCount == 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDownloadsChanged(tasks: List<DownloadTask>) {
        val summary = downloadCenter?.getActiveSummary()
            ?: DownloadCenter.ActiveSummary(activeCount = 0, progressPercent = -1)
        if (summary.activeCount == 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            notificationManager?.notify(NOTIFICATION_ID, buildNotification(summary))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        downloadCenter?.removeListener(this)
        downloadCenter = null
        notificationManager = null
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = notificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(summary: DownloadCenter.ActiveSummary): Notification {
        val count = summary.activeCount.coerceAtLeast(1)
        val title = if (count == 1) {
            getString(R.string.download_notif_single)
        } else {
            getString(R.string.download_notif_multi, count)
        }

        val openIntent = Intent(this, DownloadsActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)

        if (summary.progressPercent in 0..100) {
            builder.setProgress(100, summary.progressPercent, false)
            builder.setContentText("${summary.progressPercent}%")
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "orca_downloads"
        private const val NOTIFICATION_ID = 2001

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, DownloadService::class.java)
            context.applicationContext.startForegroundService(intent)
        }
    }
}
