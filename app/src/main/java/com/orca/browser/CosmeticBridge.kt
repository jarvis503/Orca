package com.orca.browser

import android.net.Uri
import android.webkit.JavascriptInterface

class CosmeticBridge {

    @JavascriptInterface
    fun getPageCosmetics(url: String?): String {
        return try {
            val cleanUrl = validatePageUrl(url) ?: return ""
            val raw = RustBridge.nativeUrlCosmetic(cleanUrl)
            if (raw.isEmpty()) return ""

            val lines = raw.split('\n')
            val firstLine = lines.firstOrNull()?.trim()
            if (firstLine != "0" && firstLine != "1") return ""

            val out = StringBuilder(raw.length + lines.size * 26)
            out.append(firstLine)
            for (i in 1 until lines.size) {
                val selector = sanitizeSelector(lines[i]) ?: continue
                out.append('\n')
                out.append(selector)
                out.append("{display:none!important}")
            }
            out.toString()
        } catch (_: Throwable) {
            ""
        }
    }

    @JavascriptInterface
    fun getGenericCss(url: String?, classes: String?, ids: String?): String {
        return try {
            val cleanUrl = validatePageUrl(url) ?: return ""
            val rawClasses = classes.orEmpty()
            val rawIds = ids.orEmpty()
            if (rawClasses.length > MAX_INPUT_CHARS || rawIds.length > MAX_INPUT_CHARS) {
                return ""
            }

            val classTokens = extractTokens(rawClasses)
            val idTokens = extractTokens(rawIds)
            val totalTokens = classTokens.size + idTokens.size
            if (totalTokens == 0 || totalTokens > MAX_TOKENS_PER_CALL) {
                return ""
            }

            val rawSelectors = RustBridge.nativeGenericSelectors(
                cleanUrl,
                classTokens.joinToString("\n"),
                idTokens.joinToString("\n")
            )
            if (rawSelectors.isEmpty()) return ""

            buildCssFromSelectors(rawSelectors)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun validatePageUrl(url: String?): String? {
        if (url.isNullOrBlank() || url.length > MAX_URL_CHARS) return null
        if (!AdBlock.enabled || !AdBlock.hasRustListsLoaded() || !RustBridge.isLoaded()) {
            return null
        }
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host
        if (host.isNullOrBlank()) return null
        if (AdBlock.isSiteAllowlisted(host)) return null
        return url
    }

    private fun extractTokens(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val result = ArrayList<String>()
        for (line in raw.split('\n')) {
            val token = line.trim()
            if (token.isNotEmpty()) {
                result.add(token)
                if (result.size > MAX_TOKENS_PER_CALL) {
                    return result
                }
            }
        }
        return result
    }

    private fun buildCssFromSelectors(rawSelectors: String): String {
        val out = StringBuilder(rawSelectors.length + 128)
        for (line in rawSelectors.split('\n')) {
            val selector = sanitizeSelector(line) ?: continue
            if (out.isNotEmpty()) {
                out.append('\n')
            }
            out.append(selector)
            out.append("{display:none!important}")
        }
        return out.toString()
    }

    private fun sanitizeSelector(raw: String): String? {
        val sel = raw.trim()
        if (sel.isEmpty() || sel.length > MAX_SELECTOR_CHARS) return null
        if (sel.contains('\n') || sel.contains('\r') || sel.contains('{') || sel.contains('}')) {
            return null
        }
        val lower = sel.lowercase()
        if (lower.contains(":style(") || lower.contains("+js(") || lower.contains("</")) {
            return null
        }
        return sel
    }

    companion object {
        private const val MAX_URL_CHARS = 2048
        private const val MAX_INPUT_CHARS = 200 * 1024
        private const val MAX_TOKENS_PER_CALL = 2000
        private const val MAX_SELECTOR_CHARS = 500
    }
}
