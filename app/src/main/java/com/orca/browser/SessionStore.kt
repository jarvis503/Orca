package com.orca.browser

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class SessionStore(
    private val filesDir: File,
    private val fileName: String? = "session.json"
) {

    data class SavedTab(
        val id: String,
        val url: String,
        val title: String
    )

    data class SavedSession(
        val tabs: List<SavedTab>,
        val activeIndex: Int
    )

    fun save(tabs: List<BrowserTab>, activeIndex: Int) {
        val name = fileName
        if (name.isNullOrBlank()) return

        try {
            if (!filesDir.exists()) {
                filesDir.mkdirs()
            }

            val tabsArray = JSONArray()
            for (tab in tabs) {
                val obj = JSONObject()
                obj.put("id", tab.id)
                obj.put("url", tab.url)
                obj.put("title", tab.title)
                tabsArray.put(obj)
            }

            val root = JSONObject()
            root.put("activeIndex", activeIndex.coerceAtLeast(0))
            root.put("tabs", tabsArray)

            val targetFile = File(filesDir, name)
            val tempFile = File(filesDir, "$name.tmp")
            tempFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (_: Exception) {
            // Never crash the browser on session save failure.
        }
    }

    fun load(): SavedSession? {
        val name = fileName
        if (name.isNullOrBlank()) return null

        return try {
            val file = File(filesDir, name)
            if (!file.exists() || file.length() == 0L) {
                return null
            }

            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return null

            val root = JSONObject(raw)
            val tabsArray = root.optJSONArray("tabs") ?: return null
            val savedTabs = mutableListOf<SavedTab>()

            for (i in 0 until tabsArray.length()) {
                val obj = tabsArray.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                if (url.isEmpty()) continue
                val id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
                val title = obj.optString("title", "")
                savedTabs.add(SavedTab(id = id, url = url, title = title))
            }

            if (savedTabs.isEmpty()) return null

            val activeIndex = root.optInt("activeIndex", 0).coerceIn(0, savedTabs.lastIndex)
            SavedSession(tabs = savedTabs, activeIndex = activeIndex)
        } catch (_: Exception) {
            null
        }
    }
}
