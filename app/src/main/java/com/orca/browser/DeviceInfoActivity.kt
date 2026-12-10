package com.orca.browser

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.webkit.WebView
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class DeviceInfoActivity : Activity() {

    private lateinit var contentContainer: View
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentInfoText: String = ""
    private var currentCrashText: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_device_info)

        contentContainer = findViewById(R.id.content_container)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)

        val infoView = findViewById<TextView>(R.id.device_info_text)
        val crashView = findViewById<TextView>(R.id.last_crash_text)
        val clearCrashBtn = findViewById<Button>(R.id.clear_crash_button)

        fun refreshInfo() {
            val appContext = applicationContext
            Thread({
                val info = buildDeviceInfo(appContext)
                val crash = CrashLogger.readLastCrash(appContext)
                    ?: getString(R.string.last_crash_none)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    currentInfoText = info
                    currentCrashText = crash
                    infoView.text = info
                    crashView.text = crash
                }
            }, "OrcaDeviceInfo").start()
        }

        refreshInfo()

        findViewById<Button>(R.id.refresh_button).setOnClickListener {
            refreshInfo()
        }

        clearCrashBtn.setOnClickListener {
            val appContext = applicationContext
            Thread({
                CrashLogger.clearLastCrash(appContext)
                val noneText = getString(R.string.last_crash_none)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    currentCrashText = noneText
                    crashView.text = noneText
                }
            }, "OrcaClearCrash").start()
        }

        findViewById<Button>(R.id.copy_button).setOnClickListener {
            val fullCopyText = if (currentCrashText.isNotEmpty()) {
                "$currentInfoText\n\nLast crash:\n$currentCrashText"
            } else {
                currentInfoText
            }
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Orca Device Info", fullCopyText))
            Toast.makeText(this, R.string.copied_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun buildDeviceInfo(appContext: Context): String {
        val webViewPkg = WebView.getCurrentWebViewPackage()
        val webViewInfo = if (webViewPkg != null) {
            "${webViewPkg.packageName} (${webViewPkg.versionName ?: "unknown"})"
        } else {
            "Unavailable"
        }

        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        val is64Bit = Process.is64Bit()

        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalRamMb = memoryInfo.totalMem / (1024L * 1024L)
        val availRamMb = memoryInfo.availMem / (1024L * 1024L)

        val totalAppPssKb = MemoryUsage.totalAppPssKb(appContext)
        val totalAppMemoryText = if (totalAppPssKb >= 0L) {
            "${totalAppPssKb / 1024L} MB"
        } else {
            "unavailable"
        }
        val memoryLimitMb = Prefs.getMemoryLimitMb(appContext)

        val pssKb = try {
            val procInfos = activityManager.getProcessMemoryInfo(intArrayOf(Process.myPid()))
            if (procInfos.isNotEmpty()) procInfos[0].totalPss else 0
        } catch (_: Exception) {
            0
        }
        val orcaPssMb = pssKb / 1024L
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)

        val liveTabs = TabManager.normalLiveTabs
        val totalTabs = TabManager.normalTotalTabs
        val incognitoProcessName = "$packageName:incognito"
        val incognitoRunning = try {
            activityManager.runningAppProcesses?.any {
                it.processName == incognitoProcessName
            } == true
        } catch (_: Exception) {
            false
        }

        val versionName = getOrcaVersionName()
        val engineName = AdBlock.activeEngineName()
        val listsLoadedText = if (AdBlock.hasRustListsLoaded()) "yes" else "no"

        return buildString {
            appendLine("Orca")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("WebView: $webViewInfo")
            appendLine("ABIs: $abis")
            appendLine("64-bit: $is64Bit")
            appendLine("Total RAM: $totalRamMb MB")
            appendLine("Available RAM: $availRamMb MB")
            appendLine("Total app memory (all processes): $totalAppMemoryText")
            appendLine("Memory limit: $memoryLimitMb MB")
            appendLine("Orca memory (PSS): $orcaPssMb MB")
            appendLine("Native memory: $nativeHeapMb MB")
            appendLine("Live tabs: $liveTabs of ${TabManager.MAX_LIVE_TABS}, total tabs: $totalTabs")
            appendLine("Incognito process running: ${if (incognitoRunning) "yes" else "no"}")
            appendLine("Memory shown is for the normal process only.")
            appendLine("Orca version: $versionName")
            append("Ad block engine: $engineName, lists loaded: $listsLoadedText")
        }
    }

    private fun getOrcaVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            info.versionName ?: "unknown"
        } catch (_: PackageManager.NameNotFoundException) {
            "unknown"
        }
    }
}
