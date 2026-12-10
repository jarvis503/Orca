package com.orca.browser

import android.app.ActivityManager
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

enum class UpdateStatus {
    UPDATED,
    UP_TO_DATE,
    FAILED,
    SKIPPED_LOW_MEMORY,
    NOT_AVAILABLE
}

data class UpdateResult(
    val status: UpdateStatus,
    val message: String
)

object FilterUpdater {

    private const val ADBLOCK_DIR_NAME = "adblock"
    private const val LISTS_DIR_NAME = "lists"
    private const val LISTS_TMP_DIR_NAME = "lists_tmp"
    private const val LISTS_NEW_DIR_NAME = "lists_new"
    private const val LISTS_PREV_DIR_NAME = "lists_prev"
    private const val DAT_FILE_NAME = "engine.dat"
    private const val DAT_NEW_FILE_NAME = "engine_new.dat"
    private const val DAT_PREV_FILE_NAME = "engine_prev.dat"
    private const val META_FILE_NAME = "engine_meta.txt"
    private const val LISTS_META_JSON = "lists_meta.json"
    private const val SOURCES_FILE_NAME = "SOURCES.txt"

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_LIST_BYTES = 30L * 1024L * 1024L
    private const val MIN_FREE_RAM_BYTES = 400L * 1024L * 1024L
    private const val HEADER_SCAN_BYTES = 4096
    private const val TEXT_HEADER_BYTES = 2048

    private val running = AtomicBoolean(false)

    private data class ListHttpMeta(
        val etag: String?,
        val lastModified: String?
    )

    private sealed class DownloadOutcome {
        data class Downloaded(val file: File, val meta: ListHttpMeta) : DownloadOutcome()
        object NotModified : DownloadOutcome()
        data class Failed(val reason: String) : DownloadOutcome()
    }

    fun runUpdate(context: Context): UpdateResult {
        if (!running.compareAndSet(false, true)) {
            return UpdateResult(UpdateStatus.FAILED, "Update already running")
        }

        val appContext = context.applicationContext
        val adblockDir = File(appContext.filesDir, ADBLOCK_DIR_NAME)
        val listsDir = File(adblockDir, LISTS_DIR_NAME)
        val listsTmpDir = File(adblockDir, LISTS_TMP_DIR_NAME)
        val listsNewDir = File(adblockDir, LISTS_NEW_DIR_NAME)
        val listsPrevDir = File(adblockDir, LISTS_PREV_DIR_NAME)
        val datFile = File(adblockDir, DAT_FILE_NAME)
        val datNewFile = File(adblockDir, DAT_NEW_FILE_NAME)
        val datPrevFile = File(adblockDir, DAT_PREV_FILE_NAME)
        val engineMetaFile = File(adblockDir, META_FILE_NAME)
        val listsMetaFile = File(adblockDir, LISTS_META_JSON)

        try {
            if (!RustBridge.tryLoad()) {
                return UpdateResult(
                    UpdateStatus.NOT_AVAILABLE,
                    "Rust engine is not available on this device"
                )
            }

            if (isLowMemoryForUpdate(appContext)) {
                return UpdateResult(
                    UpdateStatus.SKIPPED_LOW_MEMORY,
                    "Not enough free memory right now, try again later"
                )
            }

            if (!adblockDir.isDirectory && !adblockDir.mkdirs()) {
                return UpdateResult(UpdateStatus.FAILED, "Could not prepare storage folder")
            }

            deleteRecursively(listsTmpDir)
            if (!listsTmpDir.mkdirs()) {
                return UpdateResult(UpdateStatus.FAILED, "Could not prepare temp folder")
            }

            val savedHttpMeta = readListsMeta(listsMetaFile).toMutableMap()
            val pendingMeta = HashMap<String, ListHttpMeta>()
            val changedFiles = ArrayList<File>()
            val failureReasons = ArrayList<String>()
            var notModifiedCount = 0

            for (source in FilterSources.ALL) {
                val existingListFile = File(listsDir, source.fileName)
                val condMeta = if (existingListFile.isFile) savedHttpMeta[source.fileName] else null
                when (val outcome = downloadList(source, condMeta, listsTmpDir)) {
                    is DownloadOutcome.Downloaded -> {
                        changedFiles.add(outcome.file)
                        pendingMeta[source.fileName] = outcome.meta
                    }
                    is DownloadOutcome.NotModified -> {
                        notModifiedCount++
                    }
                    is DownloadOutcome.Failed -> {
                        failureReasons.add(outcome.reason)
                    }
                }
            }

            if (changedFiles.isEmpty()) {
                return if (notModifiedCount == 0 && failureReasons.isNotEmpty()) {
                    UpdateResult(UpdateStatus.FAILED, failureReasons.first())
                } else {
                    UpdateResult(UpdateStatus.UP_TO_DATE, "Filter lists are already up to date")
                }
            }

            synchronized(AdBlock.storageLock) {
                if (!listsDir.isDirectory && !listsDir.mkdirs()) {
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                // Assemble a full candidate lists_new/ folder: existing lists first, then new files.
                deleteRecursively(listsNewDir)
                if (!listsNewDir.mkdirs()) {
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                if (!assembleCandidateLists(listsDir, listsTmpDir, listsNewDir)) {
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                datNewFile.delete()
                val built = try {
                    RustBridge.nativeBuild(listsNewDir.absolutePath, datNewFile.absolutePath)
                } catch (_: Throwable) {
                    false
                }

                if (!built || !datNewFile.isFile) {
                    datNewFile.delete()
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                val hadPrevDat = datFile.isFile
                if (hadPrevDat) {
                    datPrevFile.delete()
                    if (!renameOrCopy(datFile, datPrevFile)) {
                        datNewFile.delete()
                        return UpdateResult(
                            UpdateStatus.FAILED,
                            "Could not build the new filter engine; kept the old one"
                        )
                    }
                }

                if (!renameOrCopy(datNewFile, datFile)) {
                    if (hadPrevDat) {
                        renameOrCopy(datPrevFile, datFile)
                    }
                    datNewFile.delete()
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                deleteRecursively(listsPrevDir)
                val hadPrevLists = listsDir.isDirectory && listsDir.renameTo(listsPrevDir)
                val replacedLists = if (hadPrevLists) {
                    listsNewDir.renameTo(listsDir)
                } else {
                    copyDirectoryTxt(listsNewDir, listsDir)
                }

                if (!replacedLists) {
                    if (hadPrevLists) {
                        deleteRecursively(listsDir)
                        listsPrevDir.renameTo(listsDir)
                    }
                    if (hadPrevDat) {
                        datFile.delete()
                        renameOrCopy(datPrevFile, datFile)
                    } else {
                        datFile.delete()
                    }
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not build the new filter engine; kept the old one"
                    )
                }

                val loaded = try {
                    RustBridge.nativeLoad(datFile.absolutePath)
                } catch (_: Throwable) {
                    false
                }

                if (!loaded) {
                    // Roll back to the previous engine and lists.
                    datFile.delete()
                    if (hadPrevDat && datPrevFile.isFile) {
                        renameOrCopy(datPrevFile, datFile)
                        try {
                            RustBridge.nativeLoad(datFile.absolutePath)
                        } catch (_: Throwable) {
                        }
                    }
                    if (hadPrevLists && listsPrevDir.isDirectory) {
                        deleteRecursively(listsDir)
                        listsPrevDir.renameTo(listsDir)
                    }
                    return UpdateResult(
                        UpdateStatus.FAILED,
                        "Could not load the new filter engine; kept the old one"
                    )
                }

                datPrevFile.delete()
                deleteRecursively(listsPrevDir)
                AdBlock.writeMetaFile(engineMetaFile, AdBlock.buildCurrentMetaString(appContext))
                for ((fileName, meta) in pendingMeta) {
                    savedHttpMeta[fileName] = meta
                }
                writeListsMeta(listsMetaFile, savedHttpMeta)
                AdBlock.onRustEngineLoaded()
                Prefs.setFilterLastUpdateTime(appContext, System.currentTimeMillis())

                return UpdateResult(UpdateStatus.UPDATED, "Filter lists updated")
            }
        } catch (_: Throwable) {
            return UpdateResult(UpdateStatus.FAILED, "Filter list update failed")
        } finally {
            Prefs.setFilterLastCheckTime(appContext, System.currentTimeMillis())
            datNewFile.delete()
            deleteRecursively(listsTmpDir)
            deleteRecursively(listsNewDir)
            if (!datFile.isFile && datPrevFile.isFile) {
                renameOrCopy(datPrevFile, datFile)
            }
            running.set(false)
        }
    }

    private fun downloadList(
        source: FilterSources.Source,
        existingMeta: ListHttpMeta?,
        tmpDir: File
    ): DownloadOutcome {
        var currentUrl = source.url
        var redirects = 0
        val outFile = File(tmpDir, source.fileName)

        while (true) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                return DownloadOutcome.Failed("HTTPS required for ${source.name}")
            }

            var conn: HttpURLConnection? = null
            try {
                val urlObj = URL(currentUrl)
                conn = (urlObj.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Orca/0.1")
                    if (existingMeta != null) {
                        if (!existingMeta.etag.isNullOrBlank()) {
                            setRequestProperty("If-None-Match", existingMeta.etag)
                        }
                        if (!existingMeta.lastModified.isNullOrBlank()) {
                            setRequestProperty("If-Modified-Since", existingMeta.lastModified)
                        }
                    }
                }

                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    return DownloadOutcome.NotModified
                }

                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                ) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank()) {
                        return DownloadOutcome.Failed("HTTP $code redirect missing target")
                    }
                    if (redirects >= MAX_REDIRECTS) {
                        return DownloadOutcome.Failed("Too many redirects for ${source.name}")
                    }
                    val nextUrl = URL(urlObj, location)
                    if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                        return DownloadOutcome.Failed("Blocked non-HTTPS redirect")
                    }
                    currentUrl = nextUrl.toString()
                    redirects++
                    continue
                }

                if (code !in 200..299) {
                    return DownloadOutcome.Failed("HTTP $code")
                }

                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_LIST_BYTES) {
                    return DownloadOutcome.Failed("${source.name} exceeds 30 MB limit")
                }

                outFile.delete()
                var totalBytes = 0L
                var tooLarge = false
                val buffer = ByteArray(8192)
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            totalBytes += read
                            if (totalBytes > MAX_LIST_BYTES) {
                                tooLarge = true
                                break
                            }
                            output.write(buffer, 0, read)
                        }
                        if (!tooLarge) {
                            output.flush()
                        }
                    }
                }
                if (tooLarge) {
                    outFile.delete()
                    return DownloadOutcome.Failed("${source.name} exceeds 30 MB limit")
                }

                if (!isValidFilterListFile(outFile, source.minSizeBytes)) {
                    outFile.delete()
                    return DownloadOutcome.Failed("Invalid filter list: ${source.fileName}")
                }

                val meta = ListHttpMeta(
                    etag = conn.getHeaderField("ETag"),
                    lastModified = conn.getHeaderField("Last-Modified")
                )
                return DownloadOutcome.Downloaded(outFile, meta)
            } catch (_: IOException) {
                outFile.delete()
                return DownloadOutcome.Failed("Could not connect")
            } catch (_: Exception) {
                outFile.delete()
                return DownloadOutcome.Failed("Could not connect")
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun isValidFilterListFile(file: File, minSizeBytes: Long): Boolean {
        if (!file.isFile || file.length() < minSizeBytes) return false
        return try {
            val buffer = ByteArray(HEADER_SCAN_BYTES)
            var totalRead = 0
            file.inputStream().use { input ->
                while (totalRead < HEADER_SCAN_BYTES) {
                    val read = input.read(buffer, totalRead, HEADER_SCAN_BYTES - totalRead)
                    if (read <= 0) break
                    totalRead += read
                }
            }
            if (totalRead <= 0) return false
            for (i in 0 until totalRead) {
                if (buffer[i].toInt() == 0) return false
            }
            val head2Kb = String(buffer, 0, minOf(totalRead, TEXT_HEADER_BYTES), Charsets.UTF_8)
            if (head2Kb.contains("[Adblock")) return true
            head2Kb.lineSequence().any { line ->
                line.trimStart('\uFEFF').startsWith("!")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun assembleCandidateLists(
        listsDir: File,
        listsTmpDir: File,
        listsNewDir: File
    ): Boolean {
        if (!copyDirectoryTxt(listsDir, listsNewDir)) return false
        val newFiles = listsTmpDir.listFiles() ?: return false
        for (file in newFiles) {
            if (file.isFile && file.name.endsWith(".txt", ignoreCase = true)) {
                val dest = File(listsNewDir, file.name)
                try {
                    file.copyTo(dest, overwrite = true)
                } catch (_: Exception) {
                    return false
                }
            }
        }
        return listsNewDir.listFiles()?.any {
            it.isFile &&
                it.name.endsWith(".txt", ignoreCase = true) &&
                !it.name.equals(SOURCES_FILE_NAME, ignoreCase = true)
        } == true
    }

    private fun copyDirectoryTxt(srcDir: File, dstDir: File): Boolean {
        if (!dstDir.isDirectory && !dstDir.mkdirs()) return false
        val files = srcDir.listFiles() ?: return true
        for (file in files) {
            if (file.isFile &&
                file.name.endsWith(".txt", ignoreCase = true) &&
                !file.name.equals(SOURCES_FILE_NAME, ignoreCase = true)
            ) {
                val dest = File(dstDir, file.name)
                try {
                    file.copyTo(dest, overwrite = true)
                } catch (_: Exception) {
                    return false
                }
            }
        }
        return true
    }

    private fun renameOrCopy(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            src.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readListsMeta(metaFile: File): Map<String, ListHttpMeta> {
        if (!metaFile.isFile) return emptyMap()
        return try {
            val root = JSONObject(metaFile.readText(Charsets.UTF_8))
            val map = HashMap<String, ListHttpMeta>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val etag = obj.optString("etag", "").ifBlank { null }
                val lastModified = obj.optString("lastModified", "").ifBlank { null }
                map[key] = ListHttpMeta(etag = etag, lastModified = lastModified)
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeListsMeta(metaFile: File, map: Map<String, ListHttpMeta>) {
        val root = JSONObject()
        for ((key, meta) in map) {
            val obj = JSONObject()
            if (!meta.etag.isNullOrBlank()) obj.put("etag", meta.etag)
            if (!meta.lastModified.isNullOrBlank()) obj.put("lastModified", meta.lastModified)
            root.put(key, obj)
        }
        val tmp = File(metaFile.parentFile, "${metaFile.name}.tmp")
        try {
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(metaFile)) {
                tmp.copyTo(metaFile, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    private fun isLowMemoryForUpdate(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            memInfo.lowMemory || memInfo.availMem < MIN_FREE_RAM_BYTES
        } catch (_: Exception) {
            false
        }
    }

    private fun deleteRecursively(target: File) {
        if (!target.exists()) return
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                deleteRecursively(child)
            }
        }
        target.delete()
    }
}
