package com.orca.browser

import android.content.Intent

class IncognitoActivity : MainActivity() {

    override val isIncognito: Boolean
        get() = true

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_OPEN_NEW_TAB, false) == true) {
            openNewTabFromExternal()
        }
    }

    companion object {
        const val EXTRA_OPEN_NEW_TAB = "open_new_tab"
    }
}
