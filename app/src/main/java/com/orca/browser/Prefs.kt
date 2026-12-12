package com.orca.browser

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    const val PREFS_NAME = "orca_prefs"

    const val KEY_SEARCH_ENGINE = "search_engine"
    const val KEY_DARK_MODE = "dark_mode"
    const val KEY_TEXT_ZOOM = "text_zoom"
    const val KEY_DESKTOP_SITE = "desktop_site"
    const val KEY_PIP_ENABLED = "pip_enabled"
    const val KEY_BLOCK_AV1 = "block_av1"
    const val KEY_USE_H264_ONLY = "use_h264_only"
    const val KEY_YOUTUBE_QUALITY = "youtube_quality"
    const val KEY_BACKGROUND_PLAYBACK = "background_playback"
    const val KEY_FULLSCREEN_LANDSCAPE = "fullscreen_landscape"
    const val KEY_MEMORY_LIMIT_MB = "memory_limit_mb"
    const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
    const val KEY_BLOCK_YOUTUBE_ADS = "block_youtube_ads"
    const val KEY_ADBLOCK_AUTO_UPDATE = "adblock_auto_update"
    const val KEY_ADBLOCK_UPDATE_NOW = "adblock_update_now"
    const val KEY_ADBLOCK_FILTER_LISTS_INFO = "adblock_filter_lists_info"
    const val KEY_REDIRECT_GUARD_ENABLED = "redirect_guard_enabled"
    const val KEY_STRICT_POPUP_MODE = "strict_popup_mode"
    const val KEY_CLEAR_BROWSING_DATA = "clear_browsing_data"
    const val KEY_ABOUT_ORCA = "about_orca"
    private const val KEY_SHIELD_ALLOWLIST = "shield_allowlist"
    private const val KEY_PENDING_CLEAR_CACHE = "pending_clear_cache"
    private const val KEY_FILTER_LAST_UPDATE_TIME = "filter_last_update_time"
    private const val KEY_FILTER_LAST_CHECK_TIME = "filter_last_check_time"

    enum class SearchEngine(
        val key: String,
        val homeUrl: String,
        val searchUrlPrefix: String
    ) {
        GOOGLE(
            key = "google",
            homeUrl = "https://www.google.com",
            searchUrlPrefix = "https://www.google.com/search?q="
        ),
        DUCKDUCKGO(
            key = "duckduckgo",
            homeUrl = "https://duckduckgo.com",
            searchUrlPrefix = "https://duckduckgo.com/?q="
        ),
        BRAVE(
            key = "brave",
            homeUrl = "https://search.brave.com",
            searchUrlPrefix = "https://search.brave.com/search?q="
        );

        companion object {
            fun fromKey(key: String?): SearchEngine {
                return values().firstOrNull { it.key == key } ?: GOOGLE
            }
        }
    }

    enum class DarkMode(val key: String) {
        SYSTEM("system"),
        LIGHT("light"),
        DARK("dark");

        companion object {
            fun fromKey(key: String?): DarkMode {
                return values().firstOrNull { it.key == key } ?: SYSTEM
            }
        }
    }

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getSearchEngine(context: Context): SearchEngine {
        return SearchEngine.fromKey(prefs(context).getString(KEY_SEARCH_ENGINE, SearchEngine.GOOGLE.key))
    }

    fun getDarkMode(context: Context): DarkMode {
        return DarkMode.fromKey(prefs(context).getString(KEY_DARK_MODE, DarkMode.SYSTEM.key))
    }

    fun getTextZoom(context: Context): Int {
        val raw = prefs(context).getString(KEY_TEXT_ZOOM, "100")?.toIntOrNull() ?: 100
        return when (raw) {
            80, 100, 120, 150 -> raw
            else -> 100
        }
    }

    fun isDesktopSite(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DESKTOP_SITE, false)
    }

    fun isPipEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_PIP_ENABLED, true)
    }

    fun isBlockAv1Enabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_BLOCK_AV1, true)
    }

    fun isUseH264Only(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_USE_H264_ONLY, false)
    }

    fun getYoutubeQuality(context: Context): Int {
        val raw = prefs(context).getString(KEY_YOUTUBE_QUALITY, "720")?.toIntOrNull() ?: 720
        return when (raw) {
            0, 480, 720, 1080 -> raw
            else -> 720
        }
    }

    fun isBackgroundPlaybackEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_BACKGROUND_PLAYBACK, true)
    }

    fun isFullscreenLandscapeEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_FULLSCREEN_LANDSCAPE, true)
    }

    fun getMemoryLimitMb(context: Context): Int {
        val raw = prefs(context).getString(KEY_MEMORY_LIMIT_MB, "700")?.toIntOrNull() ?: 700
        return when (raw) {
            300, 400, 500, 700, 1000 -> raw
            else -> 700
        }
    }

    fun isAdBlockEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_ADBLOCK_ENABLED, true)
    }

    fun isBlockYoutubeAdsEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_BLOCK_YOUTUBE_ADS, true)
    }

    fun isAutoUpdateFiltersEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_ADBLOCK_AUTO_UPDATE, true)
    }

    fun isRedirectGuardEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_REDIRECT_GUARD_ENABLED, true)
    }

    fun isStrictPopupMode(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_STRICT_POPUP_MODE, false)
    }

    fun getFilterLastUpdateTime(context: Context): Long {
        return prefs(context).getLong(KEY_FILTER_LAST_UPDATE_TIME, 0L)
    }

    fun setFilterLastUpdateTime(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_FILTER_LAST_UPDATE_TIME, timeMs).apply()
    }

    fun getFilterLastCheckTime(context: Context): Long {
        return prefs(context).getLong(KEY_FILTER_LAST_CHECK_TIME, 0L)
    }

    fun setFilterLastCheckTime(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_FILTER_LAST_CHECK_TIME, timeMs).apply()
    }

    fun getShieldAllowlist(context: Context): Set<String> {
        val raw = prefs(context).getStringSet(KEY_SHIELD_ALLOWLIST, null) ?: return emptySet()
        return HashSet(raw)
    }

    fun setShieldAllowlist(context: Context, hosts: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SHIELD_ALLOWLIST, HashSet(hosts)).apply()
    }

    fun setPendingClearCache(context: Context, pending: Boolean) {
        prefs(context).edit().putBoolean(KEY_PENDING_CLEAR_CACHE, pending).apply()
    }

    fun consumePendingClearCache(context: Context): Boolean {
        val p = prefs(context)
        val pending = p.getBoolean(KEY_PENDING_CLEAR_CACHE, false)
        if (pending) {
            p.edit().putBoolean(KEY_PENDING_CLEAR_CACHE, false).apply()
        }
        return pending
    }
}
