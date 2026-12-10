package com.orca.browser

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import java.lang.ref.WeakReference

object BackgroundPlayback {

    interface HostListener {
        fun onMediaPlaybackStarted()
    }

    private const val STOP_DELAY_MS = 30_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var playingTabRef: WeakReference<BrowserTab>? = null
    private var hostListenerRef: WeakReference<HostListener>? = null
    private var isInForeground: Boolean = false
    private var serviceRunning: Boolean = false
    private var isIncognitoProcess: Boolean = false

    private val delayedStopRunnable = Runnable {
        stopServiceNow()
    }

    fun attachHost(context: Context, isIncognito: Boolean, listener: HostListener) {
        appContext = context.applicationContext
        isIncognitoProcess = isIncognito
        hostListenerRef = WeakReference(listener)
    }

    fun onActivityResumed(context: Context, isIncognito: Boolean) {
        appContext = context.applicationContext
        isIncognitoProcess = isIncognito
        isInForeground = true
        mainHandler.removeCallbacks(delayedStopRunnable)
        stopServiceNow()
    }

    fun shouldSkipPauseForBackgroundPlayback(context: Context, activeTab: BrowserTab?): Boolean {
        if (!Prefs.isBackgroundPlaybackEnabled(context)) return false
        return activeTab != null && activeTab.isPlayingMedia && activeTab.webView != null
    }

    fun onPauseWithBackgroundAudio(context: Context, tab: BrowserTab, isIncognito: Boolean) {
        appContext = context.applicationContext
        isIncognitoProcess = isIncognito
        isInForeground = false
        playingTabRef = WeakReference(tab)
        mainHandler.removeCallbacks(delayedStopRunnable)

        try {
            tab.webView?.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        } catch (_: Throwable) {
        }
        startServiceInternal(context.applicationContext, isIncognito, tab.title)
    }

    fun onActivityPausedNormally(context: Context, isIncognito: Boolean) {
        appContext = context.applicationContext
        isIncognitoProcess = isIncognito
        isInForeground = false
    }

    fun onTabPlayStateChanged(tab: BrowserTab, playing: Boolean) {
        if (playing) {
            playingTabRef = WeakReference(tab)
            mainHandler.removeCallbacks(delayedStopRunnable)
            if (isInForeground) {
                hostListenerRef?.get()?.onMediaPlaybackStarted()
            } else if (serviceRunning) {
                val ctx = appContext
                if (ctx != null) {
                    updateServiceNotification(ctx, isIncognitoProcess, tab.title)
                }
            }
            return
        }

        if (!isInForeground && serviceRunning && playingTabRef?.get() === tab) {
            mainHandler.removeCallbacks(delayedStopRunnable)
            mainHandler.postDelayed(delayedStopRunnable, STOP_DELAY_MS)
        }
    }

    fun onTabTitleChanged(tab: BrowserTab) {
        if (!isInForeground && serviceRunning && playingTabRef?.get() === tab) {
            val ctx = appContext ?: return
            updateServiceNotification(ctx, isIncognitoProcess, tab.title)
        }
    }

    fun onTabSwitchedAway(previousTab: BrowserTab?) {
        // Music in a tab stops when the user switches to another tab; accepted for now.
        if (previousTab == null || playingTabRef?.get() === previousTab || serviceRunning) {
            if (playingTabRef?.get() === previousTab) {
                playingTabRef = null
            }
            stopServiceNow()
        }
    }

    fun onTabClosedOrDestroyed(tab: BrowserTab) {
        if (playingTabRef?.get() === tab) {
            playingTabRef = null
            stopServiceNow()
        }
    }

    fun onActivityFinishingOrDestroying() {
        playingTabRef = null
        stopServiceNow()
    }

    fun pausePlayingMediaFromNotification() {
        mainHandler.post {
            val tab = playingTabRef?.get()
            try {
                tab?.webView?.evaluateJavascript(
                    "document.querySelectorAll('video,audio').forEach(function(m){m.pause()});",
                    null
                )
            } catch (_: Throwable) {
            }
            if (tab != null) {
                tab.isPlayingMedia = false
            }
            playingTabRef = null
            stopServiceNow()
        }
    }

    fun currentNotificationTitleOrDefault(context: Context): String {
        if (isIncognitoProcess) {
            return context.getString(R.string.bg_playback_incognito_text)
        }
        val title = playingTabRef?.get()?.title?.trim()
        return if (!title.isNullOrEmpty()) {
            title
        } else {
            context.getString(R.string.bg_playback_default_text)
        }
    }

    private fun startServiceInternal(context: Context, isIncognito: Boolean, pageTitle: String) {
        val serviceClass = if (isIncognito) {
            IncognitoBackgroundPlaybackService::class.java
        } else {
            BackgroundPlaybackService::class.java
        }
        val intent = Intent(context, serviceClass).apply {
            action = BackgroundPlaybackService.ACTION_START
            if (!isIncognito) {
                putExtra(BackgroundPlaybackService.EXTRA_TITLE, pageTitle)
            }
        }
        try {
            context.startForegroundService(intent)
            serviceRunning = true
        } catch (_: Throwable) {
            serviceRunning = false
        }
    }

    private fun updateServiceNotification(context: Context, isIncognito: Boolean, pageTitle: String) {
        if (!serviceRunning) return
        val serviceClass = if (isIncognito) {
            IncognitoBackgroundPlaybackService::class.java
        } else {
            BackgroundPlaybackService::class.java
        }
        val intent = Intent(context, serviceClass).apply {
            action = BackgroundPlaybackService.ACTION_UPDATE
            if (!isIncognito) {
                putExtra(BackgroundPlaybackService.EXTRA_TITLE, pageTitle)
            }
        }
        try {
            context.startService(intent)
        } catch (_: Throwable) {
        }
    }

    private fun stopServiceNow() {
        mainHandler.removeCallbacks(delayedStopRunnable)
        val ctx = appContext ?: return
        if (!serviceRunning) return
        serviceRunning = false
        val serviceClass = if (isIncognitoProcess) {
            IncognitoBackgroundPlaybackService::class.java
        } else {
            BackgroundPlaybackService::class.java
        }
        try {
            ctx.stopService(Intent(ctx, serviceClass))
        } catch (_: Throwable) {
        }
    }
}
