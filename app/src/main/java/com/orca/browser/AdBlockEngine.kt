package com.orca.browser

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import java.io.File
import java.util.Locale

enum class ResourceType {
    DOCUMENT,
    SUBDOCUMENT,
    SCRIPT,
    IMAGE,
    STYLESHEET,
    XHR,
    MEDIA,
    FONT,
    OTHER
}

data class BlockRequest(
    val url: String,
    val host: String,
    val pageUrl: String?,
    val pageHost: String?,
    val type: ResourceType,
    val isThirdParty: Boolean
)

interface AdBlockEngine {
    val name: String
    val isReady: Boolean
    fun shouldBlock(request: BlockRequest): Boolean
}

object AdBlock {

    private const val ADBLOCK_DIR_NAME = "adblock"
    private const val LISTS_DIR_NAME = "lists"
    private const val DAT_FILE_NAME = "engine.dat"
    private const val META_FILE_NAME = "engine_meta.txt"
    private const val ASSETS_FILTERS_DIR = "filters"
    private const val SOURCES_FILE_NAME = "SOURCES.txt"
    private const val META_FORMAT = 1

    private val TWO_LEVEL_SLDS = setOf("co", "com", "org", "net", "gov", "edu", "ac")

    internal val storageLock = Any()

    @Volatile
    private var engine: AdBlockEngine? = null

    @Volatile
    private var rustListsLoaded: Boolean = false

    @Volatile
    var enabled: Boolean = true
        private set

    @Volatile
    var redirectGuardEnabled: Boolean = true
        private set

    @Volatile
    var strictPopupMode: Boolean = false
        private set

    @Volatile
    var blockAv1: Boolean = true
        private set

    @Volatile
    var useH264Only: Boolean = false
        private set

    @Volatile
    var blockYoutubeAds: Boolean = true
        private set

    @Volatile
    var youtubeQuality: Int = 720
        private set

    @Volatile
    var backgroundPlayback: Boolean = true
        private set

    @Volatile
    private var allowlist: Set<String> = emptySet()

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var incognitoMode: Boolean = false

    fun init(context: Context, isIncognito: Boolean = false) {
        val appContext = context.applicationContext
        synchronized(this) {
            if (initialized) return
            initialized = true
            incognitoMode = isIncognito
            enabled = Prefs.isAdBlockEnabled(appContext)
            redirectGuardEnabled = Prefs.isRedirectGuardEnabled(appContext)
            strictPopupMode = Prefs.isStrictPopupMode(appContext)
            blockAv1 = Prefs.isBlockAv1Enabled(appContext)
            useH264Only = Prefs.isUseH264Only(appContext)
            blockYoutubeAds = Prefs.isBlockYoutubeAdsEnabled(appContext)
            youtubeQuality = Prefs.getYoutubeQuality(appContext)
            backgroundPlayback = Prefs.isBackgroundPlaybackEnabled(appContext)
            allowlist = Prefs.getShieldAllowlist(appContext)

            val domainEngine = DomainBlockEngine(appContext)
            engine = domainEngine
            domainEngine.startLoading()

            startRustInit(appContext, isIncognito)
        }
    }

    fun activeEngineName(): String {
        return engine?.name ?: "basic"
    }

    fun hasRustListsLoaded(): Boolean {
        return rustListsLoaded
    }

    internal fun onRustEngineLoaded() {
        val current = engine as? RustAdBlockEngine ?: RustAdBlockEngine()
        current.markReady(true)
        engine = current
        rustListsLoaded = true
    }

    internal fun buildCurrentMetaString(context: Context): String {
        return buildMetaString(getAppVersionCode(context))
    }

    internal fun writeMetaFile(metaFile: File, content: String): Boolean {
        return writeMeta(metaFile, content)
    }

    private fun startRustInit(appContext: Context, isIncognito: Boolean) {
        Thread({
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                if (!RustBridge.tryLoad()) return@Thread

                val versionCode = getAppVersionCode(appContext)
                val expectedMeta = buildMetaString(versionCode)
                val adblockDir = File(appContext.filesDir, ADBLOCK_DIR_NAME)
                val datFile = File(adblockDir, DAT_FILE_NAME)
                val metaFile = File(adblockDir, META_FILE_NAME)

                if (isIncognito) {
                    // Incognito must not write files, and engine.dat is strictly read-only here.
                    tryLoadReadOnly(datFile, metaFile, expectedMeta)
                } else {
                    initMainProcess(appContext, adblockDir, datFile, metaFile, versionCode, expectedMeta)
                }
            } catch (_: Throwable) {
                // Keep DomainBlockEngine as fallback.
            }
        }, "OrcaAdBlockInit").start()
    }

    private fun tryLoadReadOnly(datFile: File, metaFile: File, expectedMeta: String) {
        if (!datFile.isFile || !metaFile.isFile) return
        if (!metaMatches(metaFile, expectedMeta)) return

        val rustEngine = RustAdBlockEngine()
        if (rustEngine.load(datFile.absolutePath)) {
            engine = rustEngine
            rustListsLoaded = true
        }
    }

    private fun initMainProcess(
        appContext: Context,
        adblockDir: File,
        datFile: File,
        metaFile: File,
        versionCode: Long,
        expectedMeta: String
    ) {
        synchronized(storageLock) {
            if (!adblockDir.isDirectory && !adblockDir.mkdirs()) return
            val listsDir = File(adblockDir, LISTS_DIR_NAME)
            if (!listsDir.isDirectory && !listsDir.mkdirs()) return

            val listsEmpty = !hasFilterLists(listsDir)
            val versionChanged = readMetaVersionCode(metaFile) != versionCode
            if (listsEmpty || versionChanged) {
                copyAssetFilterLists(appContext, listsDir)
            }

            val needsBuild = !datFile.isFile || !metaMatches(metaFile, expectedMeta)
            if (needsBuild) {
                if (isLowMemory(appContext)) return
                if (!hasFilterLists(listsDir)) return
                if (!buildEngine(listsDir, datFile, metaFile, expectedMeta)) return
            }

            val rustEngine = RustAdBlockEngine()
            if (rustEngine.load(datFile.absolutePath)) {
                engine = rustEngine
                rustListsLoaded = true
                return
            }

            // Delete broken/stale dat and try one rebuild.
            datFile.delete()
            metaFile.delete()
            if (isLowMemory(appContext)) return
            if (!hasFilterLists(listsDir)) return
            if (!buildEngine(listsDir, datFile, metaFile, expectedMeta)) return

            if (rustEngine.load(datFile.absolutePath)) {
                engine = rustEngine
                rustListsLoaded = true
            }
        }
    }

    private fun buildEngine(
        listsDir: File,
        datFile: File,
        metaFile: File,
        expectedMeta: String
    ): Boolean {
        val built = try {
            RustBridge.nativeBuild(listsDir.absolutePath, datFile.absolutePath)
        } catch (_: Throwable) {
            false
        }
        if (!built || !datFile.isFile) return false
        return writeMeta(metaFile, expectedMeta)
    }

    private fun copyAssetFilterLists(context: Context, listsDir: File) {
        val assetNames = try {
            context.assets.list(ASSETS_FILTERS_DIR)
        } catch (_: Exception) {
            null
        } ?: return

        val listNames = assetNames.filter { name ->
            name.endsWith(".txt", ignoreCase = true) &&
                !name.equals(SOURCES_FILE_NAME, ignoreCase = true)
        }
        if (listNames.isEmpty()) return

        listsDir.listFiles()?.forEach { existing ->
            if (existing.isFile && existing.name.endsWith(".txt", ignoreCase = true)) {
                existing.delete()
            }
        }

        for (name in listNames) {
            val outFile = File(listsDir, name)
            val tmpFile = File(listsDir, "$name.tmp")
            try {
                context.assets.open("$ASSETS_FILTERS_DIR/$name").use { input ->
                    tmpFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            } catch (_: Exception) {
                tmpFile.delete()
            }
        }
    }

    private fun hasFilterLists(listsDir: File): Boolean {
        val files = listsDir.listFiles() ?: return false
        return files.any { file ->
            file.isFile &&
                file.name.endsWith(".txt", ignoreCase = true) &&
                !file.name.equals(SOURCES_FILE_NAME, ignoreCase = true)
        }
    }

    private fun buildMetaString(versionCode: Long): String {
        return "format=$META_FORMAT;versionCode=$versionCode"
    }

    private fun metaMatches(metaFile: File, expectedMeta: String): Boolean {
        if (!metaFile.isFile) return false
        return try {
            metaFile.readText(Charsets.UTF_8).trim() == expectedMeta
        } catch (_: Exception) {
            false
        }
    }

    private fun readMetaVersionCode(metaFile: File): Long? {
        if (!metaFile.isFile) return null
        return try {
            val text = metaFile.readText(Charsets.UTF_8).trim()
            val part = text.split(';').firstOrNull { it.startsWith("versionCode=") } ?: return null
            part.removePrefix("versionCode=").toLongOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private fun writeMeta(metaFile: File, content: String): Boolean {
        val tmpFile = File(metaFile.parentFile, "${metaFile.name}.tmp")
        return try {
            tmpFile.writeText(content, Charsets.UTF_8)
            if (!tmpFile.renameTo(metaFile)) {
                tmpFile.copyTo(metaFile, overwrite = true)
                tmpFile.delete()
            }
            true
        } catch (_: Exception) {
            tmpFile.delete()
            false
        }
    }

    private fun getAppVersionCode(context: Context): Long {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.longVersionCode
        } catch (_: Exception) {
            0L
        }
    }

    private fun isLowMemory(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            memInfo.lowMemory
        } catch (_: Exception) {
            false
        }
    }

    fun refreshFromPrefs(context: Context) {
        if (!incognitoMode) {
            enabled = Prefs.isAdBlockEnabled(context)
            redirectGuardEnabled = Prefs.isRedirectGuardEnabled(context)
            strictPopupMode = Prefs.isStrictPopupMode(context)
            blockAv1 = Prefs.isBlockAv1Enabled(context)
            useH264Only = Prefs.isUseH264Only(context)
            blockYoutubeAds = Prefs.isBlockYoutubeAdsEnabled(context)
            youtubeQuality = Prefs.getYoutubeQuality(context)
            backgroundPlayback = Prefs.isBackgroundPlaybackEnabled(context)
            allowlist = Prefs.getShieldAllowlist(context)
        }
    }

    fun isSiteAllowlisted(pageHost: String?): Boolean {
        val normalized = normalizeHost(pageHost)
        if (normalized.isEmpty()) return false
        val current = allowlist
        var candidate = normalized
        while (candidate.contains('.')) {
            if (current.contains(candidate)) {
                return true
            }
            val dotIdx = candidate.indexOf('.')
            if (dotIdx < 0 || dotIdx + 1 >= candidate.length) break
            candidate = candidate.substring(dotIdx + 1)
        }
        return false
    }

    fun setSiteAllowlisted(context: Context, pageHost: String, allowlisted: Boolean) {
        val normalized = normalizeHost(pageHost)
        if (normalized.isEmpty()) return

        synchronized(this) {
            val next = HashSet(allowlist)
            if (allowlisted) {
                next.add(normalized)
            } else {
                var candidate = normalized
                while (candidate.contains('.')) {
                    next.remove(candidate)
                    val dotIdx = candidate.indexOf('.')
                    if (dotIdx < 0 || dotIdx + 1 >= candidate.length) break
                    candidate = candidate.substring(dotIdx + 1)
                }
            }
            allowlist = next
            // Incognito keeps allowlist changes in memory only (must not write files,
            // and settings do not sync across processes).
            if (!incognitoMode) {
                Prefs.setShieldAllowlist(context, next)
            }
        }
    }

    fun isBlockingActiveForSite(pageHost: String?): Boolean {
        return enabled && !isSiteAllowlisted(pageHost)
    }

    fun isRedirectGuardActiveForSite(pageHost: String?): Boolean {
        return redirectGuardEnabled && isBlockingActiveForSite(pageHost)
    }

    fun shouldBlock(request: BlockRequest): Boolean {
        // Video chunks must never be blocked; YouTube ads are handled by the YouTube script.
        val host = normalizeHost(request.host)
        if (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) {
            return false
        }
        if (!enabled) return false
        if (request.type == ResourceType.DOCUMENT) return false
        val currentEngine = engine ?: return false
        if (!currentEngine.isReady) return false
        if (isSiteAllowlisted(request.pageHost)) return false
        return currentEngine.shouldBlock(request)
    }

    fun normalizeHost(rawHost: String?): String {
        var host = rawHost?.trim()?.lowercase(Locale.US)?.trimEnd('.') ?: return ""
        if (host.startsWith("www.") && host.length > 4) {
            host = host.substring(4)
        }
        return host
    }

    fun isThirdParty(requestHost: String?, pageHost: String?): Boolean {
        if (requestHost.isNullOrBlank() || pageHost.isNullOrBlank()) return false
        return registrableDomain(requestHost) != registrableDomain(pageHost)
    }

    // Simple registrable-domain heuristic; Prompt 9's Rust engine does this properly via PSL.
    fun registrableDomain(rawHost: String?): String {
        val clean = rawHost?.trim()?.lowercase(Locale.US)?.trimEnd('.') ?: return ""
        if (clean.isEmpty()) return ""
        val parts = clean.split('.')
        if (parts.size <= 2) return clean
        if (parts.all { part -> part.isNotEmpty() && part.all { it.isDigit() } }) {
            return clean
        }
        val last = parts[parts.size - 1]
        val secondLast = parts[parts.size - 2]
        val takeThree = last.length == 2 && TWO_LEVEL_SLDS.contains(secondLast)
        return if (takeThree) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    fun guessResourceType(url: String, acceptHeader: String?): ResourceType {
        val accept = acceptHeader?.lowercase(Locale.US).orEmpty()
        if (accept.contains("text/html")) return ResourceType.SUBDOCUMENT
        if (accept.contains("image/")) return ResourceType.IMAGE
        if (accept.contains("text/css")) return ResourceType.STYLESHEET

        val path = try {
            Uri.parse(url).path?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            ""
        }

        return when {
            path.endsWith(".js") -> ResourceType.SCRIPT
            path.endsWith(".css") -> ResourceType.STYLESHEET
            path.endsWith(".png") ||
                path.endsWith(".jpg") ||
                path.endsWith(".jpeg") ||
                path.endsWith(".gif") ||
                path.endsWith(".webp") ||
                path.endsWith(".svg") ||
                path.endsWith(".ico") -> ResourceType.IMAGE
            path.endsWith(".woff") ||
                path.endsWith(".woff2") ||
                path.endsWith(".ttf") -> ResourceType.FONT
            path.endsWith(".mp4") ||
                path.endsWith(".webm") ||
                path.endsWith(".m3u8") ||
                path.endsWith(".mp3") -> ResourceType.MEDIA
            else -> ResourceType.OTHER
        }
    }
}
