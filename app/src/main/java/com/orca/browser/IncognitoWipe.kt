package com.orca.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import java.io.File

object IncognitoWipe {

    private const val COOKIE_WIPE_TIMEOUT_MS = 2_000L
    private const val INCOGNITO_WEBVIEW_DIR = "app_webview_incognito"

    fun wipeAsync(
        context: Context,
        tabManager: TabManager,
        onComplete: () -> Unit
    ) {
        tabManager.wipeAndDestroyAll()

        val appContext = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        var completed = false

        val finishWipe = Runnable {
            if (completed) return@Runnable
            completed = true
            handler.removeCallbacksAndMessages(null)
            deleteIncognitoDataDirs(appContext)
            onComplete()
        }

        handler.postDelayed(finishWipe, COOKIE_WIPE_TIMEOUT_MS)

        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }

        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                try {
                    cookieManager.flush()
                } catch (_: Exception) {
                }
                handler.post(finishWipe)
            }
        } catch (_: Exception) {
            handler.post(finishWipe)
        }
    }

    fun wipeSyncForDestroy(context: Context, tabManager: TabManager) {
        tabManager.wipeAndDestroyAll()
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        } catch (_: Exception) {
        }
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }
        deleteIncognitoDataDirs(context.applicationContext)
    }

    fun deleteIncognitoDataDirs(context: Context) {
        try {
            val dataDir = context.dataDir
            File(dataDir, INCOGNITO_WEBVIEW_DIR).deleteRecursively()
        } catch (_: Exception) {
        }
        try {
            context.cacheDir.listFiles()?.forEach { child ->
                if (child.name.contains("incognito", ignoreCase = true)) {
                    child.deleteRecursively()
                }
            }
        } catch (_: Exception) {
        }
    }
}
