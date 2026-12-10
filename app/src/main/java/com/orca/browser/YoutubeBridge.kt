package com.orca.browser

import android.webkit.JavascriptInterface

class YoutubeBridge {

    @JavascriptInterface
    fun getConfig(host: String?): String {
        return try {
            if (host != null && host.length > MAX_HOST_CHARS) {
                return FALLBACK_CONFIG
            }
            val av1 = if (AdBlock.blockAv1) 1 else 0
            val h264 = if (AdBlock.useH264Only) 1 else 0
            val cleanHost = host?.trim().orEmpty()
            val ytActive = AdBlock.blockYoutubeAds &&
                AdBlock.enabled &&
                !AdBlock.isSiteAllowlisted(cleanHost)
            val yt = if (ytActive) 1 else 0
            val quality = AdBlock.youtubeQuality
            val bg = if (AdBlock.backgroundPlayback) 1 else 0
            "av1=$av1,h264=$h264,yt=$yt,q=$quality,bg=$bg"
        } catch (_: Throwable) {
            FALLBACK_CONFIG
        }
    }

    companion object {
        private const val MAX_HOST_CHARS = 255
        private const val FALLBACK_CONFIG = "av1=0,h264=0,yt=0,q=0,bg=0"
    }
}
