package com.orca.browser

import android.app.Activity
import android.content.Context
import android.content.res.Configuration

object ThemeHelper {

    fun isDarkTheme(context: Context): Boolean {
        return when (Prefs.getDarkMode(context)) {
            Prefs.DarkMode.LIGHT -> false
            Prefs.DarkMode.DARK -> true
            Prefs.DarkMode.SYSTEM -> {
                val nightMask =
                    context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightMask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun apply(activity: Activity): Boolean {
        val dark = isDarkTheme(activity)
        activity.setTheme(if (dark) R.style.Theme_Orca_Dark else R.style.Theme_Orca_Light)
        // Website content is NOT darkened (Android 9 WebView cannot do it without extra libraries).
        return dark
    }
}
