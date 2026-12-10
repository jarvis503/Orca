@file:Suppress("DEPRECATION")

package com.orca.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.preference.PreferenceFragment
import android.preference.SwitchPreference
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.view.View
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : Activity() {

    private lateinit var contentContainer: View

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        contentContainer = findViewById(R.id.content_container)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)

        findViewById<ImageButton>(R.id.btn_settings_back).setOnClickListener {
            finish()
        }

        if (savedInstanceState == null) {
            fragmentManager.beginTransaction()
                .replace(R.id.settings_container, SettingsFragment())
                .commit()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)
        val frag = fragmentManager.findFragmentById(R.id.settings_container) as? SettingsFragment
        frag?.dismissDialogsOnConfigChange()
    }

    class SettingsFragment : PreferenceFragment(),
        SharedPreferences.OnSharedPreferenceChangeListener {

        private val mainHandler = Handler(Looper.getMainLooper())
        private var isUpdatingFilters = false
        private var isFragmentDestroyed = false
        private var activeDialog: AlertDialog? = null

        fun dismissDialogsOnConfigChange() {
            activeDialog?.dismiss()
            activeDialog = null
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            isFragmentDestroyed = false
            preferenceManager.sharedPreferencesName = Prefs.PREFS_NAME
            addPreferencesFromResource(R.xml.preferences)

            val ctx = activity ?: return

            val pipPref = findPreference(Prefs.KEY_PIP_ENABLED) as? SwitchPreference
            if (pipPref != null &&
                !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
            ) {
                pipPref.isEnabled = false
                pipPref.isChecked = false
                pipPref.setSummary(R.string.pref_pip_unsupported)
            }

            findPreference(Prefs.KEY_ABOUT_ORCA)?.summary = getOrcaVersionName(ctx)

            findPreference(Prefs.KEY_ADBLOCK_UPDATE_NOW)?.setOnPreferenceClickListener {
                startManualFilterUpdate()
                true
            }

            findPreference(Prefs.KEY_CLEAR_BROWSING_DATA)?.setOnPreferenceClickListener {
                showClearDataDialog()
                true
            }

            updateFilterListsSummary()
        }

        override fun onResume() {
            super.onResume()
            preferenceScreen?.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
            updateFilterListsSummary()
        }

        override fun onPause() {
            preferenceScreen?.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
            super.onPause()
        }

        override fun onDestroy() {
            isFragmentDestroyed = true
            activeDialog?.dismiss()
            activeDialog = null
            mainHandler.removeCallbacksAndMessages(null)
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(
            sharedPreferences: SharedPreferences?,
            key: String?
        ) {
            if (key == Prefs.KEY_DARK_MODE) {
                activity?.recreate()
            } else if (key == Prefs.KEY_ADBLOCK_AUTO_UPDATE) {
                val act = activity ?: return
                if (Prefs.isAutoUpdateFiltersEnabled(act)) {
                    FilterUpdateScheduler.scheduleIfEnabled(act)
                } else {
                    FilterUpdateScheduler.cancel(act)
                }
            }
        }

        private fun startManualFilterUpdate() {
            val act = activity ?: return
            if (isUpdatingFilters) return
            isUpdatingFilters = true
            Toast.makeText(act, R.string.updating_filter_lists_toast, Toast.LENGTH_SHORT).show()

            val appContext = act.applicationContext
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val result = FilterUpdater.runUpdate(appContext)
                mainHandler.post {
                    isUpdatingFilters = false
                    val fragAct = activity
                    if (isFragmentDestroyed || !isAdded || fragAct == null ||
                        fragAct.isFinishing || fragAct.isDestroyed
                    ) {
                        return@post
                    }
                    Toast.makeText(fragAct, result.message, Toast.LENGTH_SHORT).show()
                    updateFilterListsSummary()
                }
            }, "OrcaManualFilterUpdate").start()
        }

        private fun updateFilterListsSummary() {
            val act = activity ?: return
            if (isFragmentDestroyed || !isAdded) return
            val pref = findPreference(Prefs.KEY_ADBLOCK_FILTER_LISTS_INFO) ?: return
            pref.summary = if (!AdBlock.hasRustListsLoaded()) {
                getString(R.string.filter_lists_basic_summary)
            } else {
                val lastUpdateMs = Prefs.getFilterLastUpdateTime(act)
                if (lastUpdateMs > 0L) {
                    val formattedDate = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
                        .format(Date(lastUpdateMs))
                    getString(R.string.filter_lists_updated_summary, formattedDate)
                } else {
                    getString(R.string.filter_lists_not_updated_summary)
                }
            }
        }

        private fun showClearDataDialog() {
            val act = activity ?: return
            val dialogView = act.layoutInflater.inflate(R.layout.dialog_clear_data, null)
            val cbHistory = dialogView.findViewById<CheckBox>(R.id.cb_clear_history)
            val cbCookies = dialogView.findViewById<CheckBox>(R.id.cb_clear_cookies)
            val cbCache = dialogView.findViewById<CheckBox>(R.id.cb_clear_cache)

            val dialog = AlertDialog.Builder(act)
                .setTitle(R.string.pref_clear_data)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear_data_action) { _, _ ->
                    var clearedAnything = false
                    if (cbHistory.isChecked) {
                        HistoryStore.getInstance(act).clearAll()
                        clearedAnything = true
                    }
                    if (cbCookies.isChecked) {
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies(null)
                        cm.flush()
                        WebStorage.getInstance().deleteAllData()
                        clearedAnything = true
                    }
                    if (cbCache.isChecked) {
                        Prefs.setPendingClearCache(act, true)
                        clearedAnything = true
                    }
                    if (clearedAnything) {
                        Toast.makeText(act, R.string.cleared_toast, Toast.LENGTH_SHORT).show()
                    }
                }
                .create()
            activeDialog = dialog
            dialog.setOnDismissListener {
                if (activeDialog === dialog) {
                    activeDialog = null
                }
            }
            dialog.show()
        }

        private fun getOrcaVersionName(context: Context): String {
            return try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0L)
                    )
                } else {
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                info.versionName ?: "unknown"
            } catch (_: PackageManager.NameNotFoundException) {
                "unknown"
            }
        }
    }
}
