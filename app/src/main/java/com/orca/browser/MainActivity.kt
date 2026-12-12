package com.orca.browser

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Process
import android.os.StrictMode
import android.util.Rational
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

open class MainActivity : Activity(), BrowserTab.Listener, BackgroundPlayback.HostListener {

    protected open val isIncognito: Boolean
        get() = false

    private lateinit var rootContainer: FrameLayout
    private lateinit var tabStripRow: LinearLayout
    private lateinit var incognitoLabel: TextView
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var tabContainer: LinearLayout
    private lateinit var btnNewTab: ImageButton

    private lateinit var toolbar: LinearLayout
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnReloadStop: ImageButton
    private lateinit var btnHome: ImageButton
    private lateinit var addressBar: EditText
    private lateinit var btnShield: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var progressBar: ProgressBar
    private lateinit var webViewContainer: FrameLayout
    private lateinit var popupAnchor: View
    private lateinit var guardBar: LinearLayout
    private lateinit var guardMessage: TextView
    private lateinit var guardButtonsRow: LinearLayout
    private lateinit var guardDontOpen: Button
    private lateinit var guardOpen: Button
    private lateinit var fullscreenContainer: FrameLayout

    private val guardHandler = Handler(Looper.getMainLooper())
    private var pendingGuardTab: BrowserTab? = null
    private var pendingGuardPrompt: BrowserTab.GuardPrompt? = null
    private var guardSecondsLeft: Int = 0

    private val guardTickRunnable = object : Runnable {
        override fun run() {
            if (pendingGuardPrompt == null) return
            guardSecondsLeft--
            if (guardSecondsLeft <= 0) {
                dismissGuardBar(recordAsBlocked = true)
            } else {
                guardDontOpen.text = getString(R.string.guard_dont_open, guardSecondsLeft)
                guardHandler.postDelayed(this, 1000L)
            }
        }
    }

    private lateinit var tabManager: TabManager
    private var memoryGuard: MemoryGuard? = null
    private var sessionStore: SessionStore? = null
    private var historyStore: HistoryStore? = null
    private var downloadCenter: DownloadCenter? = null
    private var attachedWebView: WebView? = null
    private var activeChipBackground: GradientDrawable? = null
    private var inactiveChipBackground: GradientDrawable? = null
    private var pendingStorageTaskId: String? = null
    private var askedNotificationPermission: Boolean = false
    private var appliedDarkTheme: Boolean = false
    private var isClosingIncognito: Boolean = false
    private var activePopupMenu: PopupMenu? = null
    private var activeDialog: AlertDialog? = null
    private var currentChipMaxWidthPx: Int = 0

    private val deferredStartupRunnable = Runnable {
        if (isFinishing || isDestroyed || isIncognito) return@Runnable
        cleanupStaleIncognitoDataIfDead()
        val hs = historyStore ?: HistoryStore.getInstance(this).also { historyStore = it }
        hs.prune()
        if (downloadCenter == null) {
            downloadCenter = DownloadCenter.getInstance(this)
        }
        FilterUpdateScheduler.scheduleIfEnabled(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (isIncognito) {
            // Must run BEFORE any WebView is created in the :incognito process;
            // WebView.setDataDirectorySuffix throws if a WebView already exists.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setTheme(R.style.Theme_Orca_Dark)
            appliedDarkTheme = true
            if (!incognitoSuffixInitialized) {
                IncognitoWipe.deleteIncognitoDataDirs(applicationContext)
                WebView.setDataDirectorySuffix("incognito")
                incognitoSuffixInitialized = true
            }
        } else {
            appliedDarkTheme = ThemeHelper.apply(this)
            CrashLogger.install(this)
        }
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
        }
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        initChipBackgrounds()
        initGuardBarBackground()
        BackgroundPlayback.attachHost(this, isIncognito, this)
        AdBlock.init(this, isIncognito)

        if (isIncognito) {
            rootContainer.importantForAutofill =
                View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            addressBar.imeOptions =
                addressBar.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            incognitoLabel.visibility = View.VISIBLE
            incognitoLabel.background = activeChipBackground

            // Settings (search engine, text size, desktop mode, PiP) are read when
            // the incognito process starts; changing a setting applies to the next session.
            tabManager = TabManager(this, this, isIncognito = true)
            tabManager.openTab(UrlResolver.homeUrl(this))
        } else {
            sessionStore = SessionStore(filesDir, "session.json")
            tabManager = TabManager(this, this, isIncognito = false)
            tabManager.restoreSession(sessionStore?.load())
            guardHandler.postDelayed(deferredStartupRunnable, DEFERRED_STARTUP_MS)
        }
        memoryGuard = MemoryGuard(this, tabManager)

        setupControls()
        applyLayoutForConfig()
        syncUiForActiveTab(focusAddressBar = false)
    }

    private fun cleanupStaleIncognitoDataIfDead() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val incognitoProcessName = "$packageName:incognito"
        val isRunning =
            am.runningAppProcesses?.any { it.processName == incognitoProcessName } == true
        if (!isRunning) {
            Thread {
                IncognitoWipe.deleteIncognitoDataDirs(applicationContext)
            }.start()
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.root_container)
        tabStripRow = findViewById(R.id.tab_strip_row)
        incognitoLabel = findViewById(R.id.incognito_label)
        tabScroll = findViewById(R.id.tab_scroll)
        tabContainer = findViewById(R.id.tab_container)
        btnNewTab = findViewById(R.id.btn_new_tab)

        toolbar = findViewById(R.id.toolbar)
        btnBack = findViewById(R.id.btn_back)
        btnForward = findViewById(R.id.btn_forward)
        btnReloadStop = findViewById(R.id.btn_reload_stop)
        btnHome = findViewById(R.id.btn_home)
        addressBar = findViewById(R.id.address_bar)
        btnShield = findViewById(R.id.btn_shield)
        btnMenu = findViewById(R.id.btn_menu)
        progressBar = findViewById(R.id.progress_bar)
        webViewContainer = findViewById(R.id.webview_container)
        popupAnchor = findViewById(R.id.popup_anchor)
        guardBar = findViewById(R.id.guard_bar)
        guardMessage = findViewById(R.id.guard_message)
        guardButtonsRow = findViewById(R.id.guard_buttons_row)
        guardDontOpen = findViewById(R.id.guard_dont_open)
        guardOpen = findViewById(R.id.guard_open)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
    }

    private fun initChipBackgrounds() {
        val density = resources.displayMetrics.density
        val radius = 6f * density
        val strokeWidth = (1f * density).toInt().coerceAtLeast(1)

        activeChipBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(0x33888888)
            setStroke(strokeWidth, 0x99888888.toInt())
        }

        inactiveChipBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(0x14888888)
        }
    }

    private fun initGuardBarBackground() {
        val tv = TypedValue()
        val resolved = theme.resolveAttribute(android.R.attr.colorBackground, tv, true)
        val baseColor = if (resolved &&
            tv.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
            tv.type <= TypedValue.TYPE_LAST_COLOR_INT
        ) {
            tv.data
        } else if (appliedDarkTheme) {
            0xFF121212.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        val translucentBg = (baseColor and 0x00FFFFFF) or 0xEB000000.toInt()
        val density = resources.displayMetrics.density
        val strokeWidth = (1f * density).toInt().coerceAtLeast(1)
        guardBar.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 8f * density
            setColor(translucentBg)
            setStroke(strokeWidth, 0x33888888)
        }
    }

    private fun setupControls() {
        btnNewTab.setOnClickListener {
            openNewTab(UrlResolver.homeUrl(this), focusAddressBar = true)
        }

        btnBack.setOnClickListener {
            dismissGuardBar()
            tabManager.activeTab?.goBack()
        }
        btnForward.setOnClickListener {
            dismissGuardBar()
            tabManager.activeTab?.goForward()
        }

        btnReloadStop.setOnClickListener {
            dismissGuardBar()
            val active = tabManager.activeTab ?: return@setOnClickListener
            if (active.isLoading) {
                active.stopLoading()
            } else {
                active.reload()
            }
        }

        btnHome.setOnClickListener {
            dismissGuardBar()
            clearAddressFocus()
            tabManager.activeTab?.loadUrl(UrlResolver.homeUrl(this))
        }

        guardDontOpen.setOnClickListener { dismissGuardBar(recordAsBlocked = true) }
        guardOpen.setOnClickListener { openPendingGuardNavigation() }

        btnShield.setOnClickListener { showShieldDialog() }
        btnMenu.setOnClickListener { showMenu() }

        addressBar.setOnEditorActionListener { _, actionId, event ->
            val isSubmit = actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null &&
                    event.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN)
            if (isSubmit) {
                submitAddressBar()
                true
            } else {
                false
            }
        }
    }

    protected fun openNewTabFromExternal() {
        openNewTab(UrlResolver.homeUrl(this), focusAddressBar = true)
    }

    private fun openNewTab(url: String, focusAddressBar: Boolean) {
        dismissGuardBar()
        BackgroundPlayback.onTabSwitchedAway(tabManager.activeTab)
        val created = tabManager.openTab(url)
        if (created == null) {
            Toast.makeText(this, R.string.tab_limit_reached, Toast.LENGTH_SHORT).show()
            return
        }
        syncUiForActiveTab(focusAddressBar = focusAddressBar)
        saveSession()
    }

    private fun switchToTab(index: Int) {
        if (index == tabManager.activeIndex) return
        dismissGuardBar()
        BackgroundPlayback.onTabSwitchedAway(tabManager.activeTab)
        clearAddressFocus()
        tabManager.selectTab(index) ?: return
        syncUiForActiveTab(focusAddressBar = false)
    }

    private fun closeTabAt(index: Int) {
        dismissGuardBar()
        if (index == tabManager.activeIndex) {
            BackgroundPlayback.onTabSwitchedAway(tabManager.activeTab)
        }
        if (index == tabManager.activeIndex && tabManager.activeTab?.isFullscreen() == true) {
            tabManager.activeTab?.exitFullscreen()
        }
        val nextTab = tabManager.closeTab(index)
        if (isIncognito && nextTab == null) {
            closeIncognito()
            return
        }
        syncUiForActiveTab(focusAddressBar = false)
        saveSession()
    }

    private fun syncUiForActiveTab(focusAddressBar: Boolean) {
        val active = tabManager.activeTab ?: return
        attachActiveWebView(active)

        if (focusAddressBar) {
            addressBar.setText(active.url)
            addressBar.requestFocus()
            addressBar.selectAll()
        } else if (!addressBar.hasFocus()) {
            addressBar.setText(active.url)
        }

        updateProgressUi(active.progress, active.isLoading)
        updateNavigationButtons(active.canGoBack(), active.canGoForward())
        updateShieldButton()
        syncTabStrip()
    }

    private fun attachActiveWebView(active: BrowserTab) {
        val targetWebView = active.webView
        if (attachedWebView === targetWebView) return

        val previous = attachedWebView
        if (previous != null) {
            webViewContainer.removeView(previous)
        }

        if (targetWebView != null) {
            (targetWebView.parent as? ViewGroup)?.removeView(targetWebView)
            webViewContainer.addView(
                targetWebView,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        attachedWebView = targetWebView
    }

    private fun syncTabStrip() {
        val tabs = tabManager.tabs
        val activeIndex = tabManager.activeIndex

        while (tabContainer.childCount > tabs.size) {
            tabContainer.removeViewAt(tabContainer.childCount - 1)
        }
        while (tabContainer.childCount < tabs.size) {
            val chip = layoutInflater.inflate(R.layout.item_tab_chip, tabContainer, false)
            tabContainer.addView(chip)
        }

        for (i in tabs.indices) {
            val tab = tabs[i]
            val chip = tabContainer.getChildAt(i)
            val titleView = chip.findViewById<TextView>(R.id.tab_title)
            val closeButton = chip.findViewById<ImageButton>(R.id.tab_close)

            titleView.text = displayTitleFor(tab)
            if (currentChipMaxWidthPx > 0) {
                titleView.maxWidth = currentChipMaxWidthPx
            }

            val isActive = (i == activeIndex)
            chip.background = if (isActive) activeChipBackground else inactiveChipBackground
            chip.alpha = if (isActive) 1.0f else 0.72f
            titleView.setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)

            chip.setOnClickListener { switchToTab(i) }
            closeButton.setOnClickListener { closeTabAt(i) }
        }

        scrollActiveChipIntoView(activeIndex)
    }

    private fun updateSingleChipTitle(tab: BrowserTab) {
        val index = tabManager.tabs.indexOf(tab)
        if (index !in 0 until tabContainer.childCount) return
        val chip = tabContainer.getChildAt(index)
        val titleView = chip.findViewById<TextView>(R.id.tab_title)
        titleView.text = displayTitleFor(tab)
    }

    private fun scrollActiveChipIntoView(activeIndex: Int) {
        if (activeIndex !in 0 until tabContainer.childCount) return
        tabScroll.post {
            val chip = tabContainer.getChildAt(activeIndex) ?: return@post
            val scrollX = tabScroll.scrollX
            val visibleWidth = tabScroll.width
            if (chip.left < scrollX) {
                tabScroll.smoothScrollTo(chip.left, 0)
            } else if (chip.right > scrollX + visibleWidth) {
                tabScroll.smoothScrollTo(chip.right - visibleWidth, 0)
            }
        }
    }

    private fun displayTitleFor(tab: BrowserTab): String {
        if (tab.title.isNotBlank()) {
            return tab.title.trim()
        }
        val host = try {
            Uri.parse(tab.url).host
        } catch (_: Exception) {
            null
        }
        if (!host.isNullOrBlank()) {
            return host
        }
        return getString(R.string.new_tab_title)
    }

    private fun submitAddressBar() {
        val resolved = UrlResolver.resolve(this, addressBar.text.toString()) ?: return
        dismissGuardBar()
        clearAddressFocus()
        tabManager.activeTab?.loadUrl(resolved)
    }

    private fun clearAddressFocus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(addressBar.windowToken, 0)
        addressBar.clearFocus()
        tabManager.activeTab?.webView?.requestFocus()
    }

    private fun showShieldDialog() {
        val activeTab = tabManager.activeTab ?: return
        val host = AdBlock.normalizeHost(activeTab.currentHost())
        val displayHost = host.ifEmpty { activeTab.url }
        val count = activeTab.getBlockedCount()
        val redirectsBlocked = activeTab.getRedirectBlockedCount()
        val globalEnabled = AdBlock.enabled
        val allowlisted = AdBlock.isSiteAllowlisted(host)

        val guardLine = if (AdBlock.isRedirectGuardActiveForSite(host)) {
            getString(R.string.shield_redirect_guard_on)
        } else {
            getString(R.string.shield_redirect_guard_off)
        }

        val message = buildString {
            append(getString(R.string.shield_blocked_count, count))
            append("\n")
            append(getString(R.string.shield_redirects_blocked, redirectsBlocked))
            append("\n")
            append(getString(R.string.shield_engine, AdBlock.activeEngineName()))
            append("\n")
            append(guardLine)
            if (!globalEnabled) {
                append("\n\n")
                append(getString(R.string.shield_global_off))
            }
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(getString(R.string.shield_title, displayHost))
            .setMessage(message)
            .setNegativeButton(R.string.shield_close, null)

        if (globalEnabled && host.isNotEmpty()) {
            val toggleLabel = if (allowlisted) {
                R.string.shield_turn_on_site
            } else {
                R.string.shield_turn_off_site
            }
            builder.setPositiveButton(toggleLabel) { _, _ ->
                AdBlock.setSiteAllowlisted(this, host, !allowlisted)
                updateShieldButton()
                activeTab.reload()
            }
        }

        val dialog = builder.create()
        activeDialog = dialog
        dialog.setOnDismissListener {
            if (activeDialog === dialog) {
                activeDialog = null
            }
        }
        dialog.show()
    }

    private fun updateShieldButton() {
        val host = tabManager.activeTab?.currentHost()
        val active = AdBlock.isBlockingActiveForSite(host)
        btnShield.alpha = if (active) 1.0f else 0.35f
    }

    private fun showMenu() {
        val popup = PopupMenu(this, btnMenu)
        var order = 0
        if (ResponsiveUi.widthClass(this) == ResponsiveUi.WidthClass.COMPACT) {
            val forwardItem = popup.menu.add(0, MENU_FORWARD, order++, R.string.cd_forward)
            forwardItem.isEnabled = (tabManager.activeTab?.canGoForward() == true)
            popup.menu.add(0, MENU_HOME, order++, R.string.cd_home)
        }
        if (isIncognito) {
            popup.menu.add(0, MENU_NEW_TAB, order++, R.string.menu_new_tab)
            popup.menu.add(0, MENU_CLOSE_INCOGNITO, order, R.string.menu_close_incognito)
        } else {
            popup.menu.add(0, MENU_NEW_TAB, order++, R.string.menu_new_tab)
            popup.menu.add(0, MENU_NEW_INCOGNITO, order++, R.string.menu_new_incognito)
            popup.menu.add(0, MENU_HISTORY, order++, R.string.menu_history)
            popup.menu.add(0, MENU_DOWNLOADS, order++, R.string.menu_downloads)
            popup.menu.add(0, MENU_DEVICE_INFO, order++, R.string.menu_device_info)
            popup.menu.add(0, MENU_SETTINGS, order, R.string.menu_settings)
        }

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_FORWARD -> {
                    dismissGuardBar()
                    tabManager.activeTab?.goForward()
                    true
                }
                MENU_HOME -> {
                    dismissGuardBar()
                    clearAddressFocus()
                    tabManager.activeTab?.loadUrl(UrlResolver.homeUrl(this))
                    true
                }
                MENU_NEW_TAB -> {
                    openNewTab(UrlResolver.homeUrl(this), focusAddressBar = true)
                    true
                }
                MENU_NEW_INCOGNITO -> {
                    val intent = Intent(this, IncognitoActivity::class.java)
                        .putExtra(IncognitoActivity.EXTRA_OPEN_NEW_TAB, true)
                    startActivity(intent)
                    true
                }
                MENU_CLOSE_INCOGNITO -> {
                    closeIncognito()
                    true
                }
                MENU_HISTORY -> {
                    openHistory()
                    true
                }
                MENU_DOWNLOADS -> {
                    startActivity(Intent(this, DownloadsActivity::class.java))
                    true
                }
                MENU_DEVICE_INFO -> {
                    startActivity(Intent(this, DeviceInfoActivity::class.java))
                    true
                }
                MENU_SETTINGS -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                else -> false
            }
        }
        activePopupMenu = popup
        popup.setOnDismissListener {
            if (activePopupMenu === popup) {
                activePopupMenu = null
            }
        }
        popup.show()
    }

    @Suppress("DEPRECATION")
    private fun openHistory() {
        startActivityForResult(Intent(this, HistoryActivity::class.java), REQUEST_HISTORY)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_HISTORY && resultCode == RESULT_OK && data != null) {
            val url = data.getStringExtra(HistoryActivity.EXTRA_URL) ?: return
            val openInNewTab = data.getBooleanExtra(HistoryActivity.EXTRA_NEW_TAB, false)
            if (openInNewTab) {
                openNewTab(url, focusAddressBar = false)
            } else {
                clearAddressFocus()
                tabManager.activeTab?.loadUrl(url)
            }
        }
    }

    override fun onUrlChanged(tab: BrowserTab, url: String) {
        if (tab === tabManager.activeTab) {
            if (!addressBar.hasFocus()) {
                addressBar.setText(url)
            }
            updateShieldButton()
        }
        if (tab.title.isBlank()) {
            updateSingleChipTitle(tab)
        }
    }

    override fun onTitleChanged(tab: BrowserTab, title: String) {
        updateSingleChipTitle(tab)
        BackgroundPlayback.onTabTitleChanged(tab)
    }

    override fun onProgressChanged(tab: BrowserTab, progress: Int, isLoading: Boolean) {
        if (tab !== tabManager.activeTab) return
        updateProgressUi(progress, isLoading)
    }

    private fun updateProgressUi(progress: Int, isLoading: Boolean) {
        if (isLoading && progress < 100 && fullscreenContainer.visibility != View.VISIBLE) {
            progressBar.visibility = View.VISIBLE
            progressBar.progress = progress
            btnReloadStop.setImageResource(R.drawable.ic_stop)
            btnReloadStop.contentDescription = getString(R.string.cd_stop)
        } else {
            progressBar.visibility = View.GONE
            btnReloadStop.setImageResource(R.drawable.ic_reload)
            btnReloadStop.contentDescription = getString(R.string.cd_reload)
        }
    }

    override fun onNavigationStateChanged(
        tab: BrowserTab,
        canGoBack: Boolean,
        canGoForward: Boolean
    ) {
        if (tab === tabManager.activeTab) {
            updateNavigationButtons(canGoBack, canGoForward)
        }
    }

    private fun updateNavigationButtons(canGoBack: Boolean, canGoForward: Boolean) {
        btnBack.isEnabled = canGoBack
        btnBack.alpha = if (canGoBack) 1.0f else 0.35f

        btnForward.isEnabled = canGoForward
        btnForward.alpha = if (canGoForward) 1.0f else 0.35f
    }

    override fun onShowFullscreenVideo(tab: BrowserTab, view: View) {
        if (tab !== tabManager.activeTab) return
        dismissGuardBar()
        fullscreenContainer.removeAllViews()
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        tabStripRow.visibility = View.GONE
        toolbar.visibility = View.GONE
        progressBar.visibility = View.GONE
        fullscreenContainer.visibility = View.VISIBLE
        enterImmersiveMode()
        if (Prefs.isFullscreenLandscapeEnabled(this) && !isInPictureInPictureMode) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onHideFullscreenVideo(tab: BrowserTab) {
        if (tab !== tabManager.activeTab && fullscreenContainer.visibility != View.VISIBLE) return
        fullscreenContainer.removeAllViews()
        fullscreenContainer.visibility = View.GONE
        tabStripRow.visibility = View.VISIBLE
        toolbar.visibility = View.VISIBLE
        val active = tabManager.activeTab
        if (active != null && active.isLoading && active.progress < 100) {
            progressBar.visibility = View.VISIBLE
        }
        exitImmersiveMode()
        restoreDefaultOrientation()
    }

    override fun onLongPressMenuRequested(
        tab: BrowserTab,
        linkUrl: String?,
        imageUrl: String?,
        pageUrl: String,
        userAgent: String,
        touchX: Float,
        touchY: Float
    ) {
        if (tab !== tabManager.activeTab) return

        val maxX = (webViewContainer.width - 1).coerceAtLeast(0).toFloat()
        val maxY = (webViewContainer.height - 1).coerceAtLeast(0).toFloat()
        popupAnchor.x = touchX.coerceIn(0f, maxX)
        popupAnchor.y = touchY.coerceIn(0f, maxY)

        val popup = PopupMenu(this, popupAnchor)
        if (!linkUrl.isNullOrEmpty()) {
            popup.menu.add(0, LINK_MENU_OPEN_NEW_TAB, 0, R.string.link_open_new_tab)
            popup.menu.add(0, LINK_MENU_COPY, 1, R.string.link_copy)
        }
        if (!isIncognito && !imageUrl.isNullOrEmpty()) {
            popup.menu.add(0, LINK_MENU_DOWNLOAD_IMAGE, 2, R.string.download_image)
        }
        if (popup.menu.size() == 0) return

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                LINK_MENU_OPEN_NEW_TAB -> {
                    if (!linkUrl.isNullOrEmpty() &&
                        (linkUrl.startsWith("http://", ignoreCase = true) ||
                            linkUrl.startsWith("https://", ignoreCase = true))
                    ) {
                        openNewTab(linkUrl, focusAddressBar = false)
                    }
                    true
                }
                LINK_MENU_COPY -> {
                    if (!linkUrl.isNullOrEmpty()) {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Link", linkUrl))
                        Toast.makeText(this, R.string.link_copied_toast, Toast.LENGTH_SHORT).show()
                    }
                    true
                }
                LINK_MENU_DOWNLOAD_IMAGE -> {
                    if (!imageUrl.isNullOrEmpty()) {
                        val ext = MimeTypeMap.getFileExtensionFromUrl(imageUrl)
                        val guessedMime = if (!ext.isNullOrBlank()) {
                            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: "image/*"
                        } else {
                            "image/*"
                        }
                        startDownloadRequest(
                            url = imageUrl,
                            userAgent = userAgent,
                            contentDisposition = "",
                            mimeType = guessedMime,
                            contentLength = -1L,
                            referer = pageUrl
                        )
                    }
                    true
                }
                else -> false
            }
        }
        activePopupMenu = popup
        popup.setOnDismissListener {
            if (activePopupMenu === popup) {
                activePopupMenu = null
            }
        }
        popup.show()
    }

    override fun onVisitRecorded(tab: BrowserTab, url: String, title: String) {
        if (!isIncognito) {
            val store = historyStore ?: HistoryStore.getInstance(this).also { historyStore = it }
            store.record(url, title)
        }
    }

    override fun onDownloadRequested(
        tab: BrowserTab,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long,
        referer: String
    ) {
        if (isIncognito) {
            Toast.makeText(this, R.string.incognito_downloads_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        startDownloadRequest(url, userAgent, contentDisposition, mimeType, contentLength, referer)
    }

    private fun startDownloadRequest(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long,
        referer: String
    ) {
        val trimmed = url.trim()
        if (trimmed.startsWith("blob:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true)
        ) {
            Toast.makeText(this, R.string.download_unsupported, Toast.LENGTH_SHORT).show()
            return
        }
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return
        }

        maybeRequestNotificationPermission()

        val center = downloadCenter ?: DownloadCenter.getInstance(this).also {
            downloadCenter = it
        }
        if (FileSaver.needsRuntimeStoragePermission() && !FileSaver.hasStoragePermission(this)) {
            val pausedTask = center.enqueue(
                url = trimmed,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                contentLength = contentLength,
                referer = referer,
                startPausedForPermission = true
            )
            pendingStorageTaskId = pausedTask.id
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_STORAGE_PERMISSION
            )
            return
        }

        val task = center.enqueue(
            url = trimmed,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            contentLength = contentLength,
            referer = referer,
            startPausedForPermission = false
        )
        Toast.makeText(
            this,
            getString(R.string.downloading_toast, task.fileName),
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            val taskId = pendingStorageTaskId
            pendingStorageTaskId = null
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            val center = downloadCenter
            if (granted && taskId != null && center != null) {
                val task = center.getTasksSnapshot().firstOrNull { it.id == taskId }
                center.resume(taskId)
                if (task != null) {
                    Toast.makeText(
                        this,
                        getString(R.string.downloading_toast, task.fileName),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else if (!granted) {
                Toast.makeText(this, R.string.storage_permission_needed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    private fun exitImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    private fun saveSession() {
        if (!isIncognito) {
            sessionStore?.save(tabManager.tabs, tabManager.activeIndex)
        }
    }

    override fun onMediaPlaybackStarted() {
        if (Prefs.isBackgroundPlaybackEnabled(this)) {
            maybeRequestNotificationPermission()
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !askedNotificationPermission &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATION_PERMISSION
            )
        }
    }

    private fun closeIncognito() {
        if (!isIncognito || isClosingIncognito) return
        isClosingIncognito = true
        BackgroundPlayback.onActivityFinishingOrDestroying()
        attachedWebView = null
        IncognitoWipe.wipeAsync(this, tabManager) {
            finishAndRemoveTask()
            Process.killProcess(Process.myPid())
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        dismissGuardBar()
        val active = tabManager.activeTab
        if (active != null && active.isFullscreen()) {
            active.exitFullscreen()
            return
        }
        if (active != null && active.canGoBack()) {
            active.goBack()
            return
        }
        if (isIncognito) {
            closeIncognito()
            return
        }
        super.onBackPressed()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val active = tabManager.activeTab
        if (Prefs.isPipEnabled(this) &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            active != null &&
            active.isFullscreen()
        ) {
            restoreDefaultOrientation()
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            restoreDefaultOrientation()
            tabStripRow.visibility = View.GONE
            toolbar.visibility = View.GONE
            progressBar.visibility = View.GONE
        } else if (tabManager.activeTab?.isFullscreen() == true) {
            tabStripRow.visibility = View.GONE
            toolbar.visibility = View.GONE
            progressBar.visibility = View.GONE
            enterImmersiveMode()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        activePopupMenu?.dismiss()
        activePopupMenu = null
        activeDialog?.dismiss()
        activeDialog = null

        applyLayoutForConfig()
        updateShieldButton()
        tabManager.activeTab?.let { active ->
            updateNavigationButtons(active.canGoBack(), active.canGoForward())
            if (active.isFullscreen() || fullscreenContainer.visibility == View.VISIBLE) {
                enterImmersiveMode()
            }
        }
        scrollActiveChipIntoView(tabManager.activeIndex)
    }

    private fun applyLayoutForConfig() {
        val widthClass = ResponsiveUi.widthClass(this)
        val compact = (widthClass == ResponsiveUi.WidthClass.COMPACT)
        val shortHeight = ResponsiveUi.isShortHeight(this)

        btnForward.visibility = if (compact) View.GONE else View.VISIBLE
        btnHome.visibility = if (compact) View.GONE else View.VISIBLE
        addressBar.minWidth = ResponsiveUi.dp(this, ResponsiveUi.ADDRESS_BAR_MIN_WIDTH_DP)

        val toolbarVertPad = ResponsiveUi.dp(
            this,
            if (shortHeight) {
                ResponsiveUi.TOOLBAR_VERTICAL_PAD_SHORT_DP
            } else {
                ResponsiveUi.TOOLBAR_VERTICAL_PAD_NORMAL_DP
            }
        )
        val toolbarHorizPad = ResponsiveUi.dp(this, 4)
        toolbar.minimumHeight = ResponsiveUi.dp(this, ResponsiveUi.TOOLBAR_HEIGHT_DP)
        toolbar.setPadding(toolbarHorizPad, toolbarVertPad, toolbarHorizPad, toolbarVertPad)

        val pbParams = progressBar.layoutParams
        pbParams.height = ResponsiveUi.dp(
            this,
            if (shortHeight) {
                ResponsiveUi.PROGRESS_HEIGHT_SHORT_DP
            } else {
                ResponsiveUi.PROGRESS_HEIGHT_NORMAL_DP
            }
        )
        progressBar.layoutParams = pbParams

        val stripHeight = ResponsiveUi.dp(
            this,
            if (shortHeight) {
                ResponsiveUi.TAB_STRIP_HEIGHT_SHORT_DP
            } else {
                ResponsiveUi.TAB_STRIP_HEIGHT_NORMAL_DP
            }
        )
        val stripParams = tabStripRow.layoutParams
        stripParams.height = stripHeight
        tabStripRow.layoutParams = stripParams

        val newTabParams = btnNewTab.layoutParams
        newTabParams.width = stripHeight
        newTabParams.height = stripHeight
        btnNewTab.layoutParams = newTabParams

        currentChipMaxWidthPx = ResponsiveUi.dp(
            this,
            when (widthClass) {
                ResponsiveUi.WidthClass.COMPACT -> ResponsiveUi.CHIP_MAX_WIDTH_COMPACT_DP
                ResponsiveUi.WidthClass.MEDIUM -> ResponsiveUi.CHIP_MAX_WIDTH_MEDIUM_DP
                ResponsiveUi.WidthClass.EXPANDED -> ResponsiveUi.CHIP_MAX_WIDTH_EXPANDED_DP
            }
        )
        for (i in 0 until tabContainer.childCount) {
            val chip = tabContainer.getChildAt(i)
            chip.findViewById<TextView>(R.id.tab_title)?.maxWidth = currentChipMaxWidthPx
        }

        val barParams = guardBar.layoutParams as FrameLayout.LayoutParams
        barParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        val edgeMargin = ResponsiveUi.dp(this, 8)
        barParams.bottomMargin = edgeMargin
        if (compact) {
            barParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            barParams.leftMargin = edgeMargin
            barParams.rightMargin = edgeMargin
            guardBar.orientation = LinearLayout.VERTICAL
            guardMessage.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            guardMessage.setPadding(0, 0, 0, 0)
            guardButtonsRow.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ResponsiveUi.dp(this@MainActivity, 4)
            }
            guardDontOpen.layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
            guardOpen.layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        } else {
            barParams.width = ResponsiveUi.dp(this, ResponsiveUi.MAX_GUARD_BAR_WIDTH_DP)
            barParams.leftMargin = 0
            barParams.rightMargin = 0
            guardBar.orientation = LinearLayout.HORIZONTAL
            guardMessage.layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
            guardMessage.setPadding(0, 0, ResponsiveUi.dp(this, 8), 0)
            guardButtonsRow.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            guardDontOpen.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            guardOpen.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        guardBar.layoutParams = barParams
    }

    private fun restoreDefaultOrientation() {
        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isIncognito) {
            if (ThemeHelper.isDarkTheme(this) != appliedDarkTheme) {
                recreate()
                return
            }
            AdBlock.refreshFromPrefs(this)
            tabManager.applySettings()
            if (Prefs.consumePendingClearCache(this)) {
                tabManager.clearCacheOnLiveTabs()
            }
        }
        BackgroundPlayback.onActivityResumed(this, isIncognito)
        memoryGuard?.start()
        updateShieldButton()
        val active = tabManager.activeTab
        try {
            active?.webView?.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        } catch (_: Throwable) {
        }
        active?.onResume()
    }

    override fun onPause() {
        memoryGuard?.stop()
        dismissGuardBar(immediate = true)
        val active = tabManager.activeTab
        val inPip = isInPictureInPictureMode
        val keepPlayingInBackground = !inPip &&
            BackgroundPlayback.shouldSkipPauseForBackgroundPlayback(this, active)

        if (keepPlayingInBackground && active != null) {
            BackgroundPlayback.onPauseWithBackgroundAudio(this, active, isIncognito)
        } else {
            if (!inPip) {
                active?.onPause()
            }
            BackgroundPlayback.onActivityPausedNormally(this, isIncognito)
        }
        if (!isIncognito) {
            CookieManager.getInstance().flush()
            saveSession()
        }
        super.onPause()
    }

    override fun onStop() {
        dismissGuardBar(immediate = true)
        if (!isInPictureInPictureMode && tabManager.activeTab?.isFullscreen() == true) {
            tabManager.activeTab?.exitFullscreen()
        }
        if (!isInPictureInPictureMode) {
            restoreDefaultOrientation()
        }
        if (!isIncognito) {
            saveSession()
        }
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Phase 5 will refine memory trimming from the RAM budget setting.
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            tabManager.suspendAllNonActive()
        }
    }

    override fun onDestroy() {
        activePopupMenu?.dismiss()
        activePopupMenu = null
        activeDialog?.dismiss()
        activeDialog = null
        restoreDefaultOrientation()
        memoryGuard?.destroy()
        memoryGuard = null
        dismissGuardBar(immediate = true)
        guardHandler.removeCallbacksAndMessages(null)
        if (isFinishing) {
            BackgroundPlayback.onActivityFinishingOrDestroying()
        }
        attachedWebView = null
        if (isIncognito && isFinishing && !isClosingIncognito) {
            isClosingIncognito = true
            IncognitoWipe.wipeSyncForDestroy(this, tabManager)
            super.onDestroy()
            Process.killProcess(Process.myPid())
            return
        }
        tabManager.destroyAll()
        super.onDestroy()
    }

    override fun onSuspiciousNavigation(tab: BrowserTab, prompt: BrowserTab.GuardPrompt) {
        guardHandler.post {
            if (isFinishing || isDestroyed) return@post
            if (tab !== tabManager.activeTab) return@post
            if (tab.isFullscreen() || fullscreenContainer.visibility == View.VISIBLE) {
                tab.incrementRedirectBlockedCount()
                return@post
            }
            if (pendingGuardPrompt != null) {
                tab.incrementRedirectBlockedCount()
                return@post
            }
            if (tab.isTargetSilenced(prompt.silenceKey)) {
                tab.incrementRedirectBlockedCount()
                return@post
            }

            pendingGuardTab = tab
            pendingGuardPrompt = prompt
            guardSecondsLeft = 5
            guardMessage.text = when (prompt) {
                is BrowserTab.GuardPrompt.Redirect ->
                    getString(R.string.guard_redirect_message, prompt.host)
                is BrowserTab.GuardPrompt.PopupWindow ->
                    getString(R.string.guard_redirect_message, prompt.host)
                is BrowserTab.GuardPrompt.ExternalApp ->
                    getString(R.string.guard_open_app_message)
            }
            guardDontOpen.text = getString(R.string.guard_dont_open, guardSecondsLeft)
            showGuardBarAnimated()
            guardHandler.removeCallbacks(guardTickRunnable)
            guardHandler.postDelayed(guardTickRunnable, 1000L)
        }
    }

    override fun onCreateTabWindowRequested(
        openerTab: BrowserTab,
        resultMsg: Message
    ): Boolean {
        if (isFinishing || isDestroyed) return false
        if (openerTab !== tabManager.activeTab) return false
        if (tabManager.tabs.size >= TabManager.MAX_TABS) {
            Toast.makeText(this, R.string.tab_limit_reached, Toast.LENGTH_SHORT).show()
            return false
        }
        dismissGuardBar()
        BackgroundPlayback.onTabSwitchedAway(tabManager.activeTab)
        val created = tabManager.openWindowTab(openerTab.id) ?: return false
        val newWebView = created.webView
        val transport = resultMsg.obj as? WebView.WebViewTransport
        if (newWebView == null || transport == null) {
            tabManager.closeWindowTab(created)
            syncUiForActiveTab(focusAddressBar = false)
            return false
        }
        syncUiForActiveTab(focusAddressBar = false)
        transport.webView = newWebView
        resultMsg.sendToTarget()
        saveSession()
        return true
    }

    override fun onCloseWindowRequested(tab: BrowserTab) {
        guardHandler.post {
            if (isFinishing || isDestroyed) return@post
            if (tabManager.tabs.none { it === tab }) return@post
            if (pendingGuardTab === tab) {
                dismissGuardBar(immediate = true)
            }
            if (tab === tabManager.activeTab) {
                BackgroundPlayback.onTabSwitchedAway(tab)
                if (tab.isFullscreen()) {
                    tab.exitFullscreen()
                }
            }
            val nextTab = tabManager.closeWindowTab(tab)
            if (isIncognito && nextTab == null) {
                closeIncognito()
                return@post
            }
            syncUiForActiveTab(focusAddressBar = false)
            saveSession()
        }
    }

    private fun openPendingGuardNavigation() {
        val tab = pendingGuardTab
        val prompt = pendingGuardPrompt
        dismissGuardBar(recordAsBlocked = false)
        if (prompt == null) return
        when (prompt) {
            is BrowserTab.GuardPrompt.Redirect -> {
                if (tab != null && tab === tabManager.activeTab) {
                    tab.loadApprovedUrl(prompt.url)
                }
            }
            is BrowserTab.GuardPrompt.PopupWindow -> {
                if (tab == null || tab === tabManager.activeTab) {
                    openNewTab(prompt.url, focusAddressBar = false)
                }
            }
            is BrowserTab.GuardPrompt.ExternalApp -> {
                try {
                    prompt.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(prompt.intent)
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.guard_could_not_open, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showGuardBarAnimated() {
        guardBar.animate().cancel()
        val offset = ResponsiveUi.dp(this, 16).toFloat()
        guardBar.alpha = 0f
        guardBar.translationY = offset
        guardBar.visibility = View.VISIBLE
        guardBar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(GUARD_ANIM_MS)
            .start()
    }

    private fun dismissGuardBar(
        recordAsBlocked: Boolean = false,
        immediate: Boolean = false
    ) {
        guardHandler.removeCallbacks(guardTickRunnable)
        val dismissedTab = pendingGuardTab
        val dismissedPrompt = pendingGuardPrompt
        pendingGuardTab = null
        pendingGuardPrompt = null
        guardSecondsLeft = 0

        if (recordAsBlocked && dismissedTab != null && dismissedPrompt != null) {
            dismissedTab.silenceTargetFor60s(dismissedPrompt.silenceKey)
            dismissedTab.incrementRedirectBlockedCount()
        }

        if (!::guardBar.isInitialized) return
        guardBar.animate().cancel()
        if (immediate || guardBar.visibility != View.VISIBLE) {
            guardBar.visibility = View.GONE
            guardBar.alpha = 1f
            guardBar.translationY = 0f
            return
        }
        val offset = ResponsiveUi.dp(this, 16).toFloat()
        guardBar.animate()
            .alpha(0f)
            .translationY(offset)
            .setDuration(GUARD_ANIM_MS)
            .withEndAction {
                if (pendingGuardPrompt == null) {
                    guardBar.visibility = View.GONE
                    guardBar.alpha = 1f
                    guardBar.translationY = 0f
                }
            }
            .start()
    }

    companion object {
        private var incognitoSuffixInitialized = false
        private const val DEFERRED_STARTUP_MS = 3_000L
        private const val GUARD_ANIM_MS = 150L

        private const val REQUEST_HISTORY = 1001
        private const val REQUEST_STORAGE_PERMISSION = 1002
        private const val REQUEST_NOTIFICATION_PERMISSION = 1003

        private const val MENU_NEW_TAB = 1
        private const val MENU_NEW_INCOGNITO = 2
        private const val MENU_CLOSE_INCOGNITO = 3
        private const val MENU_HISTORY = 4
        private const val MENU_DOWNLOADS = 5
        private const val MENU_DEVICE_INFO = 6
        private const val MENU_SETTINGS = 7
        private const val MENU_FORWARD = 10
        private const val MENU_HOME = 11

        private const val LINK_MENU_OPEN_NEW_TAB = 1
        private const val LINK_MENU_COPY = 2
        private const val LINK_MENU_DOWNLOAD_IMAGE = 3
    }
}
