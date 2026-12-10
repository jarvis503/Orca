package com.orca.browser

class IncognitoBackgroundPlaybackService : BackgroundPlaybackService() {
    override val isIncognitoService: Boolean
        get() = true
}
