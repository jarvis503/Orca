package com.orca.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BrowserTab(
    val id: String,
    initialUrl: String = UrlResolver.DEFAULT_HOME_URL,
    initialTitle: String = "",
    private val isIncognito: Boolean = false,
    private var loadInitialUrl: Boolean = true,
    val openerTabId: String? = null
) {

    interface Listener {
        fun onUrlChanged(tab: BrowserTab, url: String)
        fun onTitleChanged(tab: BrowserTab, title: String)
        fun onProgressChanged(tab: BrowserTab, progress: Int, isLoading: Boolean)
        fun onNavigationStateChanged(tab: BrowserTab, canGoBack: Boolean, canGoForward: Boolean)
        fun onShowFullscreenVideo(tab: BrowserTab, view: View)
        fun onHideFullscreenVideo(tab: BrowserTab)
        fun onLongPressMenuRequested(
            tab: BrowserTab,
            linkUrl: String?,
            imageUrl: String?,
            pageUrl: String,
            userAgent: String,
            touchX: Float,
            touchY: Float
        )
        fun onVisitRecorded(tab: BrowserTab, url: String, title: String)
        fun onDownloadRequested(
            tab: BrowserTab,
            url: String,
            userAgent: String,
            contentDisposition: String,
            mimeType: String,
            contentLength: Long,
            referer: String
        )
        fun onSuspiciousNavigation(tab: BrowserTab, prompt: GuardPrompt)
        fun onCreateTabWindowRequested(openerTab: BrowserTab, resultMsg: Message): Boolean
        fun onCloseWindowRequested(tab: BrowserTab)
    }

    sealed class GuardPrompt {
        abstract val silenceKey: String

        data class Redirect(
            val url: String,
            val host: String,
            override val silenceKey: String
        ) : GuardPrompt()

        data class PopupWindow(
            val url: String,
            val host: String,
            override val silenceKey: String
        ) : GuardPrompt()

        data class ExternalApp(
            val intent: Intent,
            val scheme: String,
            override val silenceKey: String
        ) : GuardPrompt()
    }

    var url: String = initialUrl
        private set
    @Volatile
    var pageUrl: String = initialUrl
        private set
    var title: String = initialTitle
        private set
    var progress: Int = 0
        private set
    var isLoading: Boolean = false
        private set

    var webView: WebView? = null
        private set
    var savedState: Bundle? = null
        private set
    var lastUsedOrder: Long = 0L

    private val blockedCount = AtomicInteger(0)
    private val redirectBlockedCount = AtomicInteger(0)
    private val silencedTargetsUntil = HashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tempPopupCleanups = mutableListOf<() -> Unit>()

    private var listener: Listener? = null
    private var inFullscreen: Boolean = false
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var isShowingErrorPage: Boolean = false
    private var lastRecordedUrl: String? = null
    @Volatile
    private var lastTouchAtMs: Long = 0L
    @Volatile
    private var hasLoadedPage: Boolean = false
    @Volatile
    private var approvedUrl: String? = null
    @Volatile
    var isPlayingMedia: Boolean = false

    fun ensureWebView(context: Context, tabListener: Listener): WebView {
        listener = tabListener
        val existing = webView
        if (existing != null) {
            return existing
        }

        val wv = WebView(context)
        configureSettings(wv, context)
        wv.addJavascriptInterface(CosmeticBridge(), COSMETIC_JS_NAME)
        wv.addJavascriptInterface(YoutubeBridge(), YOUTUBE_JS_NAME)
        wv.addJavascriptInterface(MediaBridge(this), MEDIA_JS_NAME)
        UserScripts.register(wv)
        configureClients(wv)
        configureLongPress(wv)
        configureDownloadListener(wv)
        webView = wv

        val state = savedState
        savedState = null
        val restored = if (state != null) wv.restoreState(state) else null
        if (restored == null) {
            hasLoadedPage = false
            if (loadInitialUrl && url.isNotEmpty()) {
                wv.loadUrl(url)
            }
            loadInitialUrl = true
        } else {
            hasLoadedPage = true
            loadInitialUrl = true
            notifyNavigationState()
        }
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureSettings(wv: WebView, context: Context) {
        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(true)
        if (isIncognito) {
            @Suppress("DEPRECATION")
            settings.saveFormData = false
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        applySettingsToWebView(wv, context)
    }

    fun applySettings(context: Context) {
        val wv = webView ?: return
        applySettingsToWebView(wv, context)
    }

    private fun applySettingsToWebView(wv: WebView, context: Context) {
        val settings = wv.settings
        settings.textZoom = Prefs.getTextZoom(context)
        val desktop = Prefs.isDesktopSite(context)
        settings.useWideViewPort = desktop
        settings.loadWithOverviewMode = desktop
        val defaultUa = WebSettings.getDefaultUserAgent(context)
        settings.userAgentString = UserAgentHelper.build(defaultUa, desktop)
    }

    private fun configureClients(wv: WebView) {
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val ctx = view?.context ?: return false
                return handleOverrideUrlLoading(ctx, request)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                return try {
                    val req = request ?: return null
                    val uri = req.url ?: return null
                    val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
                    if (scheme != "http" && scheme != "https") return null

                    val reqUrl = uri.toString()
                    if (req.isForMainFrame) {
                        pageUrl = reqUrl
                        blockedCount.set(0)
                        redirectBlockedCount.set(0)
                        return null
                    }

                    val reqHost = uri.host ?: return null
                    val currentPageUrl = pageUrl
                    val currentPageHost = try {
                        Uri.parse(currentPageUrl).host
                    } catch (_: Exception) {
                        null
                    }
                    val thirdParty = AdBlock.isThirdParty(reqHost, currentPageHost)
                    val acceptHeader = req.requestHeaders?.get("Accept")
                        ?: req.requestHeaders?.get("accept")
                    val resourceType = AdBlock.guessResourceType(reqUrl, acceptHeader)

                    val blockRequest = BlockRequest(
                        url = reqUrl,
                        host = reqHost,
                        pageUrl = currentPageUrl,
                        pageHost = currentPageHost,
                        type = resourceType,
                        isThirdParty = thirdParty
                    )
                    if (AdBlock.shouldBlock(blockRequest)) {
                        blockedCount.incrementAndGet()
                        return emptyResponseFor(resourceType)
                    }
                    null
                } catch (_: Exception) {
                    null
                }
            }

            override fun onPageStarted(view: WebView?, newUrl: String?, favicon: Bitmap?) {
                UserScripts.injectFallbackOnPageStarted(view)
                isPlayingMedia = false
                BackgroundPlayback.onTabPlayStateChanged(this@BrowserTab, false)
                isLoading = true
                progress = 10
                if (!newUrl.isNullOrEmpty() && newUrl != "about:blank") {
                    url = newUrl
                    pageUrl = newUrl
                    hasLoadedPage = true
                    clearSilencedTargets()
                    listener?.onUrlChanged(this@BrowserTab, newUrl)
                }
                listener?.onProgressChanged(this@BrowserTab, progress, true)
                notifyNavigationState()
            }

            override fun onPageFinished(view: WebView?, newUrl: String?) {
                isLoading = false
                progress = 100
                val finalUrl = view?.url ?: newUrl
                if (!finalUrl.isNullOrEmpty() && finalUrl != "about:blank") {
                    url = finalUrl
                    pageUrl = finalUrl
                    listener?.onUrlChanged(this@BrowserTab, finalUrl)
                }
                listener?.onProgressChanged(this@BrowserTab, 100, false)
                notifyNavigationState()

                if (!isIncognito && !isShowingErrorPage && !finalUrl.isNullOrEmpty() &&
                    (finalUrl.startsWith("http://", ignoreCase = true) ||
                        finalUrl.startsWith("https://", ignoreCase = true))
                ) {
                    val comparableUrl = HistoryStore.stripFragment(finalUrl)
                    if (comparableUrl != lastRecordedUrl) {
                        lastRecordedUrl = comparableUrl
                        val pageTitle = view?.title?.takeIf { it.isNotBlank() } ?: title
                        listener?.onVisitRecorded(this@BrowserTab, finalUrl, pageTitle)
                    }
                }
                isShowingErrorPage = false
                approvedUrl = null
                if (!isIncognito) {
                    CookieManager.getInstance().flush()
                }
            }

            override fun doUpdateVisitedHistory(
                view: WebView?,
                newUrl: String?,
                isReload: Boolean
            ) {
                if (!newUrl.isNullOrEmpty() && newUrl != "about:blank") {
                    url = newUrl
                    listener?.onUrlChanged(this@BrowserTab, newUrl)
                }
                notifyNavigationState()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val failedUrl = request.url?.toString() ?: url
                    val message = error?.description?.toString() ?: "Unable to load page."
                    showErrorPage(view, failedUrl, message)
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                val failedUrl = error?.url ?: url
                showErrorPage(view, failedUrl, "Secure connection failed (SSL certificate error).")
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                isPlayingMedia = false
                BackgroundPlayback.onTabClosedOrDestroyed(this@BrowserTab)
                if (webView === view) {
                    (view?.parent as? ViewGroup)?.removeView(view)
                    try {
                        view?.destroy()
                    } catch (_: Exception) {
                    }
                    webView = null
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
                isLoading = newProgress < 100
                listener?.onProgressChanged(this@BrowserTab, newProgress, isLoading)
            }

            override fun onReceivedTitle(view: WebView?, newTitle: String?) {
                val safeTitle = newTitle ?: ""
                title = safeTitle
                listener?.onTitleChanged(this@BrowserTab, safeTitle)
            }

            override fun getDefaultVideoPoster(): Bitmap {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || inFullscreen) {
                    callback?.onCustomViewHidden()
                    return
                }
                inFullscreen = true
                customViewCallback = callback
                listener?.onShowFullscreenVideo(this@BrowserTab, view)
            }

            override fun onHideCustomView() {
                hideFullscreenInternal()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val msg = resultMsg ?: return false
                val ctx = view?.context ?: return false
                return handleCreateWindow(ctx, isUserGesture, msg)
            }

            override fun onCloseWindow(window: WebView?) {
                if (window === webView) {
                    listener?.onCloseWindowRequested(this@BrowserTab)
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun configureLongPress(wv: WebView) {
        wv.setOnTouchListener { _, event ->
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.x
                lastTouchY = event.y
                lastTouchAtMs = SystemClock.elapsedRealtime()
            } else if (action == MotionEvent.ACTION_UP) {
                lastTouchAtMs = SystemClock.elapsedRealtime()
            }
            false
        }

        wv.setOnLongClickListener { view ->
            val currentWebView = view as? WebView ?: return@setOnLongClickListener false
            val result = currentWebView.hitTestResult
            val type = result.type
            val extra = result.extra

            val userAgent = currentWebView.settings.userAgentString ?: ""

            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE && !extra.isNullOrEmpty()) {
                listener?.onLongPressMenuRequested(
                    this@BrowserTab,
                    extra,
                    null,
                    url,
                    userAgent,
                    lastTouchX,
                    lastTouchY
                )
                return@setOnLongClickListener true
            }

            if (type == WebView.HitTestResult.IMAGE_TYPE && !extra.isNullOrEmpty()) {
                listener?.onLongPressMenuRequested(
                    this@BrowserTab,
                    null,
                    extra,
                    url,
                    userAgent,
                    lastTouchX,
                    lastTouchY
                )
                return@setOnLongClickListener true
            }

            if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                val handler = Handler(Looper.getMainLooper()) { msg ->
                    if (webView === currentWebView) {
                        val href = msg.data?.getString("url")
                        val src = msg.data?.getString("src")
                        val linkUrl = if (!href.isNullOrEmpty()) href else extra
                        val imageUrl = if (!src.isNullOrEmpty()) src else extra
                        if (!linkUrl.isNullOrEmpty() || !imageUrl.isNullOrEmpty()) {
                            listener?.onLongPressMenuRequested(
                                this@BrowserTab,
                                linkUrl,
                                imageUrl,
                                url,
                                userAgent,
                                lastTouchX,
                                lastTouchY
                            )
                        }
                    }
                    true
                }
                currentWebView.requestFocusNodeHref(handler.obtainMessage())
                return@setOnLongClickListener true
            }

            false
        }
    }

    private fun configureDownloadListener(wv: WebView) {
        wv.setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, contentLength ->
            listener?.onDownloadRequested(
                this@BrowserTab,
                downloadUrl ?: "",
                userAgent ?: wv.settings.userAgentString ?: "",
                contentDisposition ?: "",
                mimeType ?: "",
                contentLength,
                url
            )
        }
    }

    fun loadApprovedUrl(approvedTargetUrl: String) {
        approvedUrl = approvedTargetUrl
        isShowingErrorPage = false
        url = approvedTargetUrl
        pageUrl = approvedTargetUrl
        webView?.loadUrl(approvedTargetUrl)
    }

    fun loadUrl(newUrl: String) {
        if (approvedUrl != newUrl) {
            approvedUrl = null
        }
        isShowingErrorPage = false
        url = newUrl
        pageUrl = newUrl
        webView?.loadUrl(newUrl)
    }

    private fun handleOverrideUrlLoading(context: Context, request: WebResourceRequest?): Boolean {
        val req = request ?: return false
        val targetUri = req.url ?: return false
        val targetUrl = targetUri.toString()
        val scheme = targetUri.scheme?.lowercase(Locale.US).orEmpty()

        if (!req.isForMainFrame) {
            return scheme != "http" && scheme != "https"
        }

        if (scheme == "about") return false

        val approved = approvedUrl
        if (approved != null && approved == targetUrl) {
            approvedUrl = null
            if (scheme == "http" || scheme == "https") {
                isShowingErrorPage = false
            }
            return false
        }

        val currentPageHost = try {
            Uri.parse(pageUrl).host
        } catch (_: Exception) {
            null
        }
        val guardActive = AdBlock.isRedirectGuardActiveForSite(currentPageHost)
        val touchedRecently = (SystemClock.elapsedRealtime() - lastTouchAtMs) <= TOUCH_WINDOW_MS

        if (scheme == "http" || scheme == "https") {
            val shouldPrompt = guardActive &&
                !req.hasGesture() &&
                !req.isRedirect &&
                hasLoadedPage &&
                AdBlock.isThirdParty(targetUri.host, currentPageHost) &&
                !touchedRecently
            if (shouldPrompt) {
                promptOrSilenceRedirect(targetUrl, targetUri.host, isPopup = false)
                return true
            }
            isShowingErrorPage = false
            return false
        }

        return handleExternalScheme(
            context = context,
            targetUrl = targetUrl,
            targetUri = targetUri,
            scheme = scheme,
            guardActive = guardActive,
            allowWithoutPromptWhenTouched = touchedRecently,
            isPopup = false,
            fallbackCrossSiteCheck = { fallbackUri ->
                guardActive &&
                    !req.hasGesture() &&
                    !req.isRedirect &&
                    hasLoadedPage &&
                    AdBlock.isThirdParty(fallbackUri.host, currentPageHost) &&
                    !touchedRecently
            }
        )
    }

    private fun handleExternalScheme(
        context: Context,
        targetUrl: String,
        targetUri: Uri,
        scheme: String,
        guardActive: Boolean,
        allowWithoutPromptWhenTouched: Boolean,
        isPopup: Boolean,
        fallbackCrossSiteCheck: (Uri) -> Boolean
    ): Boolean {
        if (scheme == "mailto" || scheme == "tel") {
            val intent = Intent(Intent.ACTION_VIEW, targetUri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            if (intent.resolveActivity(context.packageManager) == null) {
                return true
            }
            if (!guardActive || allowWithoutPromptWhenTouched) {
                launchExternalIntentSafely(context, intent)
            } else {
                promptOrSilenceExternalApp(intent, scheme)
            }
            return true
        }

        if (scheme == "intent") {
            val parsed = try {
                Intent.parseUri(targetUrl, Intent.URI_INTENT_SCHEME)
            } catch (_: Exception) {
                return true
            }
            parsed.component = null
            parsed.selector = null
            parsed.addCategory(Intent.CATEGORY_BROWSABLE)

            if (parsed.resolveActivity(context.packageManager) != null) {
                if (!guardActive) {
                    launchExternalIntentSafely(context, parsed)
                } else {
                    promptOrSilenceExternalApp(parsed, scheme)
                }
                return true
            }

            val fallbackUrl = parsed.getStringExtra("browser_fallback_url")
            if (!fallbackUrl.isNullOrBlank()) {
                val fallbackUri = try {
                    Uri.parse(fallbackUrl)
                } catch (_: Exception) {
                    null
                }
                val fallbackScheme = fallbackUri?.scheme?.lowercase(Locale.US)
                if (fallbackScheme == "http" || fallbackScheme == "https") {
                    if (fallbackCrossSiteCheck(fallbackUri)) {
                        promptOrSilenceRedirect(fallbackUrl, fallbackUri.host, isPopup = isPopup)
                    } else {
                        webView?.post { loadApprovedUrl(fallbackUrl) }
                    }
                }
            }
            return true
        }

        val customIntent = Intent(Intent.ACTION_VIEW, targetUri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        if (customIntent.resolveActivity(context.packageManager) == null) {
            return true
        }
        if (!guardActive) {
            launchExternalIntentSafely(context, customIntent)
        } else {
            promptOrSilenceExternalApp(customIntent, scheme)
        }
        return true
    }

    private fun handleCreateWindow(
        context: Context,
        isUserGesture: Boolean,
        resultMsg: Message
    ): Boolean {
        val guardActive = AdBlock.isRedirectGuardActiveForSite(currentHost())
        val allowDirectTab = !guardActive || (isUserGesture && !AdBlock.strictPopupMode)
        if (allowDirectTab) {
            return listener?.onCreateTabWindowRequested(this, resultMsg) == true
        }
        return capturePopupDestination(context, resultMsg)
    }

    private fun capturePopupDestination(
        context: Context,
        resultMsg: Message
    ): Boolean {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val tempWv = WebView(context).apply {
            settings.javaScriptEnabled = false
            settings.setSupportMultipleWindows(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            if (isIncognito) {
                @Suppress("DEPRECATION")
                settings.saveFormData = false
            }
        }

        val completed = AtomicBoolean(false)
        lateinit var cleanup: () -> Unit
        val timeoutRunnable = Runnable {
            if (!completed.compareAndSet(false, true)) return@Runnable
            synchronized(tempPopupCleanups) { tempPopupCleanups.remove(cleanup) }
            redirectBlockedCount.incrementAndGet()
            destroyTempPopupWebView(tempWv)
        }
        cleanup = {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                destroyTempPopupWebView(tempWv)
            }
        }

        fun finishWithUrl(capturedUrl: String) {
            if (!completed.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(timeoutRunnable)
            synchronized(tempPopupCleanups) { tempPopupCleanups.remove(cleanup) }
            mainHandler.post { destroyTempPopupWebView(tempWv) }

            val capturedUri = try {
                Uri.parse(capturedUrl)
            } catch (_: Exception) {
                null
            }
            val scheme = capturedUri?.scheme?.lowercase(Locale.US)
            if (scheme == null) {
                redirectBlockedCount.incrementAndGet()
                return
            }
            if (scheme == "http" || scheme == "https") {
                promptOrSilenceRedirect(capturedUrl, capturedUri.host, isPopup = true)
                return
            }
            handleExternalScheme(
                context = context,
                targetUrl = capturedUrl,
                targetUri = capturedUri,
                scheme = scheme,
                guardActive = true,
                allowWithoutPromptWhenTouched = false,
                isPopup = true,
                fallbackCrossSiteCheck = { true }
            )
        }

        tempWv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val reqUrl = request?.url?.toString()
                if (!reqUrl.isNullOrBlank() && reqUrl != "about:blank") {
                    finishWithUrl(reqUrl)
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, startedUrl: String?, favicon: Bitmap?) {
                if (!startedUrl.isNullOrBlank() && startedUrl != "about:blank") {
                    view?.stopLoading()
                    finishWithUrl(startedUrl)
                }
            }
        }

        synchronized(tempPopupCleanups) { tempPopupCleanups.add(cleanup) }
        mainHandler.postDelayed(timeoutRunnable, TEMP_POPUP_TIMEOUT_MS)
        transport.webView = tempWv
        resultMsg.sendToTarget()
        return true
    }

    private fun destroyTempPopupWebView(wv: WebView) {
        try {
            wv.stopLoading()
            wv.webChromeClient = null
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        } catch (_: Exception) {
        }
    }

    private fun cleanupTempPopups() {
        val cleanups = synchronized(tempPopupCleanups) {
            val copy = tempPopupCleanups.toList()
            tempPopupCleanups.clear()
            copy
        }
        for (cleanup in cleanups) {
            cleanup()
        }
    }

    private fun promptOrSilenceRedirect(
        targetUrl: String,
        host: String?,
        isPopup: Boolean
    ) {
        val silenceKey = silenceKeyForUrl(targetUrl, host)
        if (isTargetSilenced(silenceKey)) {
            redirectBlockedCount.incrementAndGet()
            return
        }
        val displayHost = AdBlock.normalizeHost(host).ifEmpty { targetUrl }
        val prompt = if (isPopup) {
            GuardPrompt.PopupWindow(targetUrl, displayHost, silenceKey)
        } else {
            GuardPrompt.Redirect(targetUrl, displayHost, silenceKey)
        }
        listener?.onSuspiciousNavigation(this, prompt)
    }

    private fun promptOrSilenceExternalApp(intent: Intent, scheme: String) {
        val silenceKey = silenceKeyForIntent(intent, scheme)
        if (isTargetSilenced(silenceKey)) {
            redirectBlockedCount.incrementAndGet()
            return
        }
        listener?.onSuspiciousNavigation(
            this,
            GuardPrompt.ExternalApp(intent, scheme, silenceKey)
        )
    }

    private fun silenceKeyForUrl(url: String, host: String?): String {
        val normalized = AdBlock.normalizeHost(host)
        return normalized.ifEmpty { url.lowercase(Locale.US) }
    }

    private fun silenceKeyForIntent(intent: Intent, scheme: String): String {
        val host = intent.data?.host?.let { AdBlock.normalizeHost(it) }.orEmpty()
        return if (host.isNotEmpty()) "app:$scheme:$host" else "app:$scheme"
    }

    fun getRedirectBlockedCount(): Int = redirectBlockedCount.get()

    fun incrementRedirectBlockedCount() {
        redirectBlockedCount.incrementAndGet()
    }

    fun silenceTargetFor60s(silenceKey: String) {
        if (silenceKey.isEmpty()) return
        val until = SystemClock.elapsedRealtime() + SILENCE_WINDOW_MS
        synchronized(silencedTargetsUntil) {
            silencedTargetsUntil[silenceKey] = until
        }
    }

    fun isTargetSilenced(silenceKey: String): Boolean {
        if (silenceKey.isEmpty()) return false
        val now = SystemClock.elapsedRealtime()
        synchronized(silencedTargetsUntil) {
            val until = silencedTargetsUntil[silenceKey] ?: return false
            if (now < until) return true
            silencedTargetsUntil.remove(silenceKey)
            return false
        }
    }

    private fun clearSilencedTargets() {
        synchronized(silencedTargetsUntil) {
            silencedTargetsUntil.clear()
        }
    }

    private fun launchExternalIntentSafely(context: Context, intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun getBlockedCount(): Int = blockedCount.get()

    fun currentHost(): String? {
        return try {
            Uri.parse(url).host
        } catch (_: Exception) {
            null
        }
    }

    fun reload() {
        isShowingErrorPage = false
        webView?.reload()
    }

    fun stopLoading() {
        webView?.stopLoading()
        isLoading = false
        listener?.onProgressChanged(this, 100, false)
    }

    fun canGoBack(): Boolean = webView?.canGoBack() ?: false

    fun canGoForward(): Boolean = webView?.canGoForward() ?: false

    fun goBack() {
        val wv = webView ?: return
        if (wv.canGoBack()) {
            isShowingErrorPage = false
            wv.goBack()
        }
    }

    fun goForward() {
        val wv = webView ?: return
        if (wv.canGoForward()) {
            isShowingErrorPage = false
            wv.goForward()
        }
    }

    fun isFullscreen(): Boolean = inFullscreen

    fun exitFullscreen() {
        hideFullscreenInternal()
    }

    fun onPause() {
        webView?.onPause()
    }

    fun onResume() {
        webView?.onResume()
    }

    fun suspend() {
        cleanupTempPopups()
        isPlayingMedia = false
        BackgroundPlayback.onTabClosedOrDestroyed(this)
        val wv = webView ?: return
        hideFullscreenInternal()
        val bundle = Bundle()
        val state = wv.saveState(bundle)
        savedState = if (state != null) bundle else null
        wv.stopLoading()
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.destroy()
        webView = null
        listener = null
        isLoading = false
        progress = 0
    }

    fun wipeAndDestroy() {
        webView?.let { wv ->
            try {
                wv.clearCache(true)
                wv.clearHistory()
                wv.clearFormData()
            } catch (_: Exception) {
            }
        }
        destroy()
    }

    fun destroy() {
        cleanupTempPopups()
        isPlayingMedia = false
        BackgroundPlayback.onTabClosedOrDestroyed(this)
        hideFullscreenInternal()
        savedState = null
        lastRecordedUrl = null
        isShowingErrorPage = false
        val wv = webView
        webView = null
        listener = null
        isLoading = false
        progress = 0
        if (wv != null) {
            wv.stopLoading()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
    }

    private fun hideFullscreenInternal() {
        if (!inFullscreen) return
        inFullscreen = false
        val callback = customViewCallback
        customViewCallback = null
        listener?.onHideFullscreenVideo(this)
        callback?.onCustomViewHidden()
    }

    private fun notifyNavigationState() {
        val wv = webView ?: return
        listener?.onNavigationStateChanged(
            this,
            wv.canGoBack(),
            wv.canGoForward()
        )
    }

    private fun showErrorPage(view: WebView?, failedUrl: String, message: String) {
        isLoading = false
        isShowingErrorPage = true
        val retryUrl = if (
            failedUrl.startsWith("http://", ignoreCase = true) ||
            failedUrl.startsWith("https://", ignoreCase = true)
        ) {
            failedUrl
        } else {
            view?.context?.let { UrlResolver.homeUrl(it) } ?: UrlResolver.DEFAULT_HOME_URL
        }
        url = retryUrl
        val html = buildErrorHtml(retryUrl, message)
        view?.loadDataWithBaseURL(retryUrl, html, "text/html", "UTF-8", retryUrl)
        listener?.onUrlChanged(this, retryUrl)
        listener?.onProgressChanged(this, 100, false)
    }

    private fun buildErrorHtml(pageUrl: String, message: String): String {
        val safeUrl = escapeHtml(pageUrl)
        val safeMessage = escapeHtml(message)
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <meta name="color-scheme" content="light dark">
            <style>
            body { font-family: sans-serif; padding: 24px; line-height: 1.5; }
            h2 { margin-top: 0; }
            .url { word-break: break-all; opacity: 0.8; font-size: 14px; }
            .retry { display: inline-block; margin-top: 16px; padding: 10px 18px;
                     border: 1px solid currentColor; border-radius: 6px;
                     text-decoration: none; color: inherit; font-weight: bold; }
            </style>
            </head>
            <body>
            <h2>Page could not be loaded</h2>
            <p>$safeMessage</p>
            <p class="url">$safeUrl</p>
            <a class="retry" href="$safeUrl">Retry</a>
            </body>
            </html>
        """.trimIndent()
    }

    private fun emptyResponseFor(type: ResourceType): WebResourceResponse {
        return when (type) {
            ResourceType.IMAGE -> WebResourceResponse(
                "image/gif",
                null,
                ByteArrayInputStream(EMPTY_GIF_BYTES)
            )
            ResourceType.SCRIPT -> WebResourceResponse(
                "application/javascript",
                "UTF-8",
                ByteArrayInputStream(ByteArray(0))
            )
            ResourceType.STYLESHEET -> WebResourceResponse(
                "text/css",
                "UTF-8",
                ByteArrayInputStream(ByteArray(0))
            )
            else -> WebResourceResponse(
                "text/plain",
                "UTF-8",
                ByteArrayInputStream(ByteArray(0))
            )
        }
    }

    private fun escapeHtml(text: String): String {
        return buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }
    }

    companion object {
        private const val COSMETIC_JS_NAME = "OrcaCosmetic"
        private const val YOUTUBE_JS_NAME = "OrcaYt"
        private const val MEDIA_JS_NAME = "OrcaMedia"
        private const val TOUCH_WINDOW_MS = 10_000L
        private const val SILENCE_WINDOW_MS = 60_000L
        private const val TEMP_POPUP_TIMEOUT_MS = 3_000L

        // 1x1 transparent GIF for blocked third-party image requests.
        private val EMPTY_GIF_BYTES = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00,
            0x01, 0x00, 0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21, 0xF9.toByte(), 0x04,
            0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02,
            0x02, 0x44, 0x01, 0x00, 0x3B
        )
    }
}
