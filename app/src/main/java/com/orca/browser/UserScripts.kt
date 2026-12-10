package com.orca.browser

import android.content.Context
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

object UserScripts {

    private const val CODEC_ASSET = "orca_codec.js"
    private const val YOUTUBE_ASSET = "orca_youtube.js"
    private const val YTPLAYER_ASSET = "orca_ytplayer.js"
    private const val COSMETIC_ASSET = "orca_cosmetic.js"
    private const val MEDIA_ASSET = "orca_media.js"

    @Volatile
    private var cachedCodecScript: String? = null

    @Volatile
    private var cachedYoutubeScript: String? = null

    @Volatile
    private var cachedYtPlayerScript: String? = null

    @Volatile
    private var cachedCosmeticScript: String? = null

    @Volatile
    private var cachedMediaScript: String? = null

    fun register(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return
        }
        val appContext = webView.context.applicationContext
        val scripts = listOfNotNull(
            getScript(appContext, CODEC_ASSET),
            getScript(appContext, YOUTUBE_ASSET),
            getScript(appContext, YTPLAYER_ASSET),
            getScript(appContext, COSMETIC_ASSET),
            getScript(appContext, MEDIA_ASSET)
        )
        for (script in scripts) {
            try {
                WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
            } catch (_: Throwable) {
            }
        }
    }

    fun injectFallbackOnPageStarted(webView: WebView?) {
        if (webView == null) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return
        }
        // Fallback only runs on main-frame navigation (does not cover iframes).
        val appContext = webView.context.applicationContext
        val scripts = listOfNotNull(
            getScript(appContext, CODEC_ASSET),
            getScript(appContext, YOUTUBE_ASSET),
            getScript(appContext, YTPLAYER_ASSET),
            getScript(appContext, COSMETIC_ASSET),
            getScript(appContext, MEDIA_ASSET)
        )
        for (script in scripts) {
            try {
                webView.evaluateJavascript(script, null)
            } catch (_: Throwable) {
            }
        }
    }

    private fun getScript(context: Context, assetName: String): String? {
        val current = getCached(assetName)
        if (current != null) return current

        synchronized(this) {
            val rechecked = getCached(assetName)
            if (rechecked != null) return rechecked

            val loaded = try {
                context.applicationContext.assets.open(assetName)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            } catch (_: Exception) {
                null
            }
            setCached(assetName, loaded)
            return loaded
        }
    }

    private fun getCached(assetName: String): String? {
        return when (assetName) {
            CODEC_ASSET -> cachedCodecScript
            YOUTUBE_ASSET -> cachedYoutubeScript
            YTPLAYER_ASSET -> cachedYtPlayerScript
            COSMETIC_ASSET -> cachedCosmeticScript
            MEDIA_ASSET -> cachedMediaScript
            else -> null
        }
    }

    private fun setCached(assetName: String, value: String?) {
        when (assetName) {
            CODEC_ASSET -> cachedCodecScript = value
            YOUTUBE_ASSET -> cachedYoutubeScript = value
            YTPLAYER_ASSET -> cachedYtPlayerScript = value
            COSMETIC_ASSET -> cachedCosmeticScript = value
            MEDIA_ASSET -> cachedMediaScript = value
        }
    }
}
