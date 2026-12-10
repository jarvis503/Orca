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
import android.os.PowerManager

open class BackgroundPlaybackService : Service() {

    protected open val isIncognitoService: Boolean
        get() = false

    private var notificationManager: NotificationManager? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            BackgroundPlayback.pausePlayingMediaFromNotification()
            stopServiceAndRelease()
            return START_NOT_STICKY
        }

        val text = if (isIncognitoService) {
            getString(R.string.bg_playback_incognito_text)
        } else {
            intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                ?: BackgroundPlayback.currentNotificationTitleOrDefault(this)
        }

        acquireWakeLock()
        val notification = buildNotification(text)
        val notifId = if (isIncognitoService) NOTIFICATION_ID_INCOGNITO else NOTIFICATION_ID_NORMAL

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    notifId,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                @Suppress("DEPRECATION")
                startForeground(notifId, notification)
            }
        } catch (_: Throwable) {
            stopServiceAndRelease()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopServiceAndRelease()
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        notificationManager = null
        super.onDestroy()
    }

    private fun stopServiceAndRelease() {
        releaseWakeLock()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        try {
            stopSelf()
        } catch (_: Throwable) {
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                }
            }
            val wl = wakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseWakeLock() {
        try {
            val wl = wakeLock
            wakeLock = null
            if (wl != null && wl.isHeld) {
                wl.release()
            }
        } catch (_: Throwable) {
        }
    }

    private fun ensureNotificationChannel() {
        val manager = notificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bg_playback_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val activityClass = if (isIncognitoService) {
            IncognitoActivity::class.java
        } else {
            MainActivity::class.java
        }
        val openIntent = Intent(this, activityClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPending = PendingIntent.getActivity(
            this,
            if (isIncognitoService) 2 else 1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, this::class.java).apply {
            action = ACTION_PAUSE
        }
        val pausePending = PendingIntent.getService(
            this,
            if (isIncognitoService) 4 else 3,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseAction = Notification.Action.Builder(
            android.R.drawable.ic_media_pause,
            getString(R.string.bg_playback_pause),
            pausePending
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(pauseAction)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "orca_background_playback"
        const val ACTION_START = "com.orca.browser.action.START_BG_PLAYBACK"
        const val ACTION_UPDATE = "com.orca.browser.action.UPDATE_BG_PLAYBACK"
        const val ACTION_PAUSE = "com.orca.browser.action.PAUSE_BG_PLAYBACK"
        const val EXTRA_TITLE = "extra_title"

        private const val NOTIFICATION_ID_NORMAL = 2002
        private const val NOTIFICATION_ID_INCOGNITO = 2003
        private const val WAKE_LOCK_TAG = "orca:playback"
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L
    }
}
