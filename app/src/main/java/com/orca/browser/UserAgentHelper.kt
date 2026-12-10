package com.orca.browser

object UserAgentHelper {

    private val WV_TOKEN_REGEX = Regex(";\\s*wv\\b")
    private val VERSION_TOKEN_REGEX = Regex("Version/\\S+\\s*")
    private val ANDROID_PLATFORM_REGEX = Regex("Linux;\\s*Android[^)]*")
    private val MOBILE_TOKEN_REGEX = Regex("\\bMobile\\s*")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")

    fun build(defaultUserAgent: String, desktopMode: Boolean): String {
        // Remove "; wv" and "Version/x.y " so Google sign-in works instead of blocking WebView.
        var ua = defaultUserAgent
            .replace(WV_TOKEN_REGEX, "")
            .replace(VERSION_TOKEN_REGEX, "")

        if (desktopMode) {
            ua = ua
                .replace(ANDROID_PLATFORM_REGEX, "X11; Linux x86_64")
                .replace(MOBILE_TOKEN_REGEX, "")
        }

        return ua.replace(MULTI_SPACE_REGEX, " ").trim()
    }
}
