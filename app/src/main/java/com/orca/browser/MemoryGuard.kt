package com.orca.browser

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.widget.Toast
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MemoryGuard(
    private val uiContext: Context,
    private val tabManager: TabManager
) {

    private val appContext = uiContext.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var running: Boolean = false
    private var lastSuspendAtMs: Long = 0L
    private var lastToastAtMs: Long = 0L

    private val checkRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            workerExecutor.execute {
                try {
                    android.os.Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                } catch (_: Throwable) {
                }
                val totalPssKb = MemoryUsage.totalAppPssKb(appContext)
                val lowMemory = isSystemLowMemory()
                val limitMb = Prefs.getMemoryLimitMb(appContext)

                mainHandler.post {
                    if (!running) return@post
                    applyBudget(totalPssKb, lowMemory, limitMb)
                    if (running) {
                        mainHandler.postDelayed(this, CHECK_INTERVAL_MS)
                    }
                }
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        mainHandler.removeCallbacks(checkRunnable)
        mainHandler.postDelayed(checkRunnable, CHECK_INTERVAL_MS)
    }

    fun stop() {
        running = false
        mainHandler.removeCallbacks(checkRunnable)
    }

    fun destroy() {
        stop()
        try {
            workerExecutor.shutdownNow()
        } catch (_: Throwable) {
        }
    }

    private fun applyBudget(totalPssKb: Long, lowMemory: Boolean, limitMb: Int) {
        if (lowMemory) {
            tabManager.suspendAllNonActive()
            lastSuspendAtMs = SystemClock.elapsedRealtime()
            return
        }

        val limitKb = limitMb.toLong() * 1024L
        if (totalPssKb <= 0L || totalPssKb <= limitKb) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastSuspendAtMs < SUSPEND_COOLDOWN_MS) {
            return
        }

        val suspended = tabManager.suspendLeastRecentlyUsedNonActive()
        if (suspended) {
            lastSuspendAtMs = now
        } else if (now - lastToastAtMs >= TOAST_COOLDOWN_MS) {
            lastToastAtMs = now
            Toast.makeText(uiContext, R.string.memory_limit_reached_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun isSystemLowMemory(): Boolean {
        return try {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.lowMemory
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 5_000L
        private const val SUSPEND_COOLDOWN_MS = 10_000L
        private const val TOAST_COOLDOWN_MS = 120_000L
    }
}
