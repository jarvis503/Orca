package com.orca.browser

import android.content.Context
import java.net.URLEncoder

object UrlResolver {

    const val DEFAULT_HOME_URL = "https://www.google.com"

    fun homeUrl(context: Context): String {
        return Prefs.getSearchEngine(context).homeUrl
    }

    fun resolve(context: Context, rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("http://", ignoreCase = true)) {
            return "http://" + trimmed.substring(7)
        }
        if (trimmed.startsWith("https://", ignoreCase = true)) {
            return "https://" + trimmed.substring(8)
        }

        val hasWhitespace = trimmed.any { it.isWhitespace() }
        if (!hasWhitespace && looksLikeHost(trimmed)) {
            return "https://$trimmed"
        }

        val searchPrefix = Prefs.getSearchEngine(context).searchUrlPrefix
        return searchPrefix + URLEncoder.encode(trimmed, "UTF-8")
    }

    private fun looksLikeHost(input: String): Boolean {
        if (input.contains('.')) return true
        return input.equals("localhost", ignoreCase = true) ||
            input.startsWith("localhost:", ignoreCase = true) ||
            input.startsWith("localhost/", ignoreCase = true)
    }
}
