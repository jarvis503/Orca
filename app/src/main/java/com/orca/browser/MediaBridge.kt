package com.orca.browser

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import java.lang.ref.WeakReference

class MediaBridge(tab: BrowserTab) {

    private val tabRef = WeakReference(tab)
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onPlayState(playing: Boolean) {
        try {
            mainHandler.post {
                val tab = tabRef.get() ?: return@post
                tab.isPlayingMedia = playing
                BackgroundPlayback.onTabPlayStateChanged(tab, playing)
            }
        } catch (_: Throwable) {
        }
    }
}
