package com.orca.browser

import android.content.Context
import java.util.UUID

class TabManager(
    private val context: Context,
    private val tabListener: BrowserTab.Listener,
    private val isIncognito: Boolean = false
) {

    private val _tabs = mutableListOf<BrowserTab>()
    val tabs: List<BrowserTab> get() = _tabs

    var activeIndex: Int = -1
        private set

    val activeTab: BrowserTab?
        get() = _tabs.getOrNull(activeIndex)

    private var useCounter: Long = 0L
    private var lastDesktopMode: Boolean = Prefs.isDesktopSite(context)

    fun openTab(
        url: String = UrlResolver.homeUrl(context),
        title: String = ""
    ): BrowserTab? {
        return createAndSelectTab(
            initialUrl = url,
            initialTitle = title,
            loadInitialUrl = true,
            openerTabId = null
        )
    }

    fun openWindowTab(openerTabId: String): BrowserTab? {
        return createAndSelectTab(
            initialUrl = "",
            initialTitle = "",
            loadInitialUrl = false,
            openerTabId = openerTabId
        )
    }

    private fun createAndSelectTab(
        initialUrl: String,
        initialTitle: String,
        loadInitialUrl: Boolean,
        openerTabId: String?
    ): BrowserTab? {
        if (_tabs.size >= MAX_TABS) {
            return null
        }
        val tab = BrowserTab(
            id = UUID.randomUUID().toString(),
            initialUrl = initialUrl,
            initialTitle = initialTitle,
            isIncognito = isIncognito,
            loadInitialUrl = loadInitialUrl,
            openerTabId = openerTabId
        )
        _tabs.add(tab)
        val selected = selectTab(_tabs.lastIndex)
        publishNormalTabCounts()
        return selected
    }

    fun closeWindowTab(target: BrowserTab): BrowserTab? {
        val index = _tabs.indexOfFirst { it === target }
        if (index == -1) return activeTab
        val openerId = target.openerTabId
        val wasActive = (index == activeIndex)
        val next = closeTab(index)
        if (wasActive && next != null && openerId != null) {
            val openerIndex = _tabs.indexOfFirst { it.id == openerId }
            if (openerIndex in _tabs.indices) {
                return selectTab(openerIndex)
            }
        }
        return next
    }

    fun restoreSession(session: SessionStore.SavedSession?) {
        destroyAll()
        if (session == null || session.tabs.isEmpty()) {
            openTab(UrlResolver.homeUrl(context))
            return
        }

        val count = session.tabs.size.coerceAtMost(MAX_TABS)
        for (i in 0 until count) {
            val saved = session.tabs[i]
            val id = saved.id.ifBlank { UUID.randomUUID().toString() }
            val url = saved.url.ifBlank { UrlResolver.homeUrl(context) }
            _tabs.add(
                BrowserTab(
                    id = id,
                    initialUrl = url,
                    initialTitle = saved.title,
                    isIncognito = isIncognito
                )
            )
        }

        val targetIndex = session.activeIndex.coerceIn(0, _tabs.lastIndex)
        selectTab(targetIndex)
        publishNormalTabCounts()
    }

    fun selectTab(index: Int): BrowserTab? {
        if (index !in _tabs.indices) return null

        val previous = activeTab
        if (previous != null && activeIndex != index) {
            previous.onPause()
        }

        activeIndex = index
        val target = _tabs[index]
        target.lastUsedOrder = ++useCounter

        if (target.webView == null) {
            evictToLiveLimit(keepTab = target)
        }

        target.ensureWebView(context, tabListener)
        target.onResume()
        publishNormalTabCounts()
        return target
    }

    fun closeTab(index: Int): BrowserTab? {
        if (index !in _tabs.indices) return activeTab

        val wasActive = (index == activeIndex)
        val removed = _tabs.removeAt(index)
        removed.destroy()

        if (_tabs.isEmpty()) {
            if (isIncognito) {
                activeIndex = -1
                return null
            }
            val fresh = BrowserTab(
                id = UUID.randomUUID().toString(),
                initialUrl = UrlResolver.homeUrl(context),
                isIncognito = isIncognito
            )
            _tabs.add(fresh)
            activeIndex = -1
            val selected = selectTab(0)
            publishNormalTabCounts()
            return selected
        }

        if (index < activeIndex) {
            activeIndex -= 1
            publishNormalTabCounts()
            return activeTab
        }

        if (wasActive) {
            val nextIndex = if (index > 0) index - 1 else 0
            activeIndex = -1
            val selected = selectTab(nextIndex)
            publishNormalTabCounts()
            return selected
        }

        publishNormalTabCounts()
        return activeTab
    }

    fun suspendAllNonActive() {
        val current = activeTab
        for (tab in _tabs) {
            if (tab !== current && tab.webView != null && !tab.isPlayingMedia) {
                tab.suspend()
            }
        }
        publishNormalTabCounts()
    }

    fun suspendLeastRecentlyUsedNonActive(): Boolean {
        val current = activeTab
        val lru = _tabs
            .filter { it !== current && it.webView != null && !it.isPlayingMedia }
            .minByOrNull { it.lastUsedOrder }
            ?: return false
        lru.suspend()
        publishNormalTabCounts()
        return true
    }

    fun applySettings() {
        val desktopMode = Prefs.isDesktopSite(context)
        val desktopChanged = (desktopMode != lastDesktopMode)
        lastDesktopMode = desktopMode
        for (tab in _tabs) {
            if (tab.webView != null) {
                tab.applySettings(context)
            }
        }
        if (desktopChanged) {
            activeTab?.reload()
        }
    }

    fun clearCacheOnLiveTabs() {
        for (tab in _tabs) {
            tab.webView?.clearCache(true)
        }
    }

    fun wipeAndDestroyAll() {
        for (tab in _tabs) {
            tab.wipeAndDestroy()
        }
        _tabs.clear()
        activeIndex = -1
    }

    fun destroyAll() {
        for (tab in _tabs) {
            tab.destroy()
        }
        _tabs.clear()
        activeIndex = -1
        publishNormalTabCounts()
    }

    private fun publishNormalTabCounts() {
        if (!isIncognito) {
            normalLiveTabs = countLiveTabs()
            normalTotalTabs = _tabs.size
        }
    }

    private fun evictToLiveLimit(keepTab: BrowserTab) {
        while (countLiveTabs() >= MAX_LIVE_TABS) {
            val lru = _tabs
                .filter { it !== keepTab && it.webView != null }
                .minByOrNull { it.lastUsedOrder }
                ?: break
            lru.suspend()
        }
    }

    private fun countLiveTabs(): Int {
        var count = 0
        for (tab in _tabs) {
            if (tab.webView != null) {
                count++
            }
        }
        return count
    }

    companion object {
        const val MAX_TABS = 10
        // Hard ceiling; MemoryGuard may suspend background tabs earlier based on the RAM budget.
        const val MAX_LIVE_TABS = 3

        @Volatile
        var normalLiveTabs: Int = 0
            private set

        @Volatile
        var normalTotalTabs: Int = 0
            private set
    }
}
