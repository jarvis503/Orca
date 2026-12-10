package com.orca.browser

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class DownloadCenter private constructor(context: Context) {

    interface Listener {
        fun onDownloadsChanged(tasks: List<DownloadTask>)
    }

    data class ActiveSummary(
        val activeCount: Int,
        val progressPercent: Int
    )

    private class TaskControl {
        val paused = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        @Volatile
        var connection: HttpURLConnection? = null
    }

    private class StorageSpaceException : IOException("Not enough storage")
    private class HttpStatusException(val code: Int) : IOException("Server error $code")

    private val appContext: Context = context.applicationContext
    private val store = DownloadStore(appContext)
    private val downloadPool: ExecutorService = Executors.newFixedThreadPool(MAX_CONCURRENT_DOWNLOADS)
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val lock = Any()
    private val tasks = mutableListOf<DownloadTask>()
    private val controls = ConcurrentHashMap<String, TaskControl>()
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    private var lastUiDispatchMs: Long = 0L

    init {
        store.loadAndPauseInterrupted { loaded ->
            synchronized(lock) {
                val existingIds = HashSet<String>(tasks.size)
                for (t in tasks) {
                    existingIds.add(t.id)
                }
                for (loadedTask in loaded) {
                    if (!existingIds.contains(loadedTask.id)) {
                        tasks.add(loadedTask)
                    }
                }
                tasks.sortByDescending { it.createdAt }
            }
            notifyListenersNow()
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
        listener.onDownloadsChanged(getTasksSnapshot())
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun getTasksSnapshot(): List<DownloadTask> {
        synchronized(lock) {
            return tasks.map { it.copy() }
        }
    }

    fun getActiveSummary(): ActiveSummary {
        synchronized(lock) {
            var activeCount = 0
            var totalBytes = 0L
            var downloadedBytes = 0L
            var hasKnownSize = false
            var hasUnknownSize = false

            for (task in tasks) {
                if (task.state == DownloadState.RUNNING || task.state == DownloadState.QUEUED) {
                    activeCount++
                    if (task.state == DownloadState.RUNNING) {
                        if (task.totalBytes > 0L) {
                            hasKnownSize = true
                            totalBytes += task.totalBytes
                            downloadedBytes += task.downloadedBytes
                        } else {
                            hasUnknownSize = true
                        }
                    }
                }
            }

            val pct = if (hasKnownSize && !hasUnknownSize && totalBytes > 0L) {
                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                -1
            }
            return ActiveSummary(activeCount = activeCount, progressPercent = pct)
        }
    }

    fun enqueue(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long,
        referer: String,
        startPausedForPermission: Boolean = false
    ): DownloadTask {
        val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val cleanName = sanitizeFileName(guessed)
        val cleanMime = normalizeMime(mimeType)

        val task = DownloadTask(
            id = UUID.randomUUID().toString(),
            url = url,
            fileName = cleanName,
            mime = cleanMime,
            totalBytes = if (contentLength > 0L) contentLength else -1L,
            downloadedBytes = 0L,
            state = if (startPausedForPermission) DownloadState.PAUSED else DownloadState.QUEUED,
            userAgent = userAgent,
            referer = referer
        )

        synchronized(lock) {
            tasks.add(0, task)
        }
        store.upsert(task)
        notifyListenersNow()

        if (!startPausedForPermission) {
            submitTask(task.id)
        }
        return task.copy()
    }

    fun pause(taskId: String) {
        val control = controls[taskId]
        control?.paused?.set(true)
        disconnectAsync(control?.connection)

        var updatedSnapshot: DownloadTask? = null
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            if (task.state == DownloadState.QUEUED || task.state == DownloadState.RUNNING) {
                task.state = DownloadState.PAUSED
                updatedSnapshot = task.copy()
            }
        }
        updatedSnapshot?.let {
            store.upsert(it)
            notifyListenersNow()
        }
    }

    fun resume(taskId: String) {
        var shouldStart = false
        var snapshot: DownloadTask? = null
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            if (task.state == DownloadState.PAUSED || task.state == DownloadState.FAILED) {
                task.state = DownloadState.QUEUED
                task.errorMessage = ""
                shouldStart = true
                snapshot = task.copy()
            }
        }
        if (shouldStart && snapshot != null) {
            store.upsert(snapshot!!)
            notifyListenersNow()
            submitTask(taskId)
        }
    }

    fun cancel(taskId: String) {
        val control = controls[taskId]
        control?.cancelled?.set(true)
        disconnectAsync(control?.connection)

        synchronized(lock) {
            tasks.removeAll { it.id == taskId }
        }
        store.delete(taskId)
        ioExecutor.execute {
            try {
                partFileFor(taskId).delete()
            } catch (_: Exception) {
            }
        }
        notifyListenersNow()
    }

    fun removeFromList(taskId: String) {
        cancel(taskId)
    }

    fun deleteCompletedFile(taskId: String) {
        val taskCopy: DownloadTask?
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            taskCopy = task.copy()
            tasks.removeAll { it.id == taskId }
        }
        store.delete(taskId)
        notifyListenersNow()

        if (taskCopy != null) {
            ioExecutor.execute {
                FileSaver.deleteSavedFile(appContext, taskCopy)
                try {
                    partFileFor(taskId).delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun clearFinished() {
        synchronized(lock) {
            tasks.removeAll {
                it.state == DownloadState.COMPLETED || it.state == DownloadState.FAILED
            }
        }
        store.clearFinished()
        notifyListenersNow()
    }

    private fun submitTask(taskId: String) {
        DownloadService.start(appContext)
        downloadPool.execute {
            runDownload(taskId)
        }
    }

    private fun runDownload(taskId: String) {
        val taskSnapshot: DownloadTask
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            if (task.state != DownloadState.QUEUED) return
            task.state = DownloadState.RUNNING
            task.errorMessage = ""
            taskSnapshot = task.copy()
        }

        val control = TaskControl()
        controls[taskId] = control
        store.upsert(taskSnapshot)
        notifyListenersNow()

        val partFile = partFileFor(taskId)
        try {
            val partDir = partFile.parentFile
            if (partDir != null && !partDir.exists()) {
                partDir.mkdirs()
            }

            var retried416 = false
            while (true) {
                if (control.cancelled.get()) {
                    partFile.delete()
                    return
                }
                if (control.paused.get()) {
                    markPaused(taskId, control)
                    return
                }

                var existingBytes = if (partFile.exists()) partFile.length() else 0L
                val knownTotal = getKnownTotal(taskId)
                if (knownTotal > 0L) {
                    val remaining = (knownTotal - existingBytes).coerceAtLeast(0L)
                    checkFreeSpace(partDir ?: appContext.filesDir, remaining)
                }

                val conn = openWithRedirects(
                    initialUrl = taskSnapshot.url,
                    taskId = taskId,
                    existingBytes = existingBytes,
                    userAgent = taskSnapshot.userAgent,
                    referer = taskSnapshot.referer,
                    control = control
                )

                var input: InputStream? = null
                var output: FileOutputStream? = null
                try {
                    val code = conn.responseCode
                    if (code == 416) {
                        conn.disconnect()
                        if (!retried416) {
                            retried416 = true
                            partFile.delete()
                            updateDownloadedBytes(taskId, 0L)
                            continue
                        } else {
                            throw HttpStatusException(416)
                        }
                    }

                    if (code >= 400) {
                        throw HttpStatusException(code)
                    }
                    if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                        throw HttpStatusException(code)
                    }

                    val append = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L)
                    if (!append && existingBytes > 0L) {
                        existingBytes = 0L
                        updateDownloadedBytes(taskId, 0L)
                    }

                    val responseTotal = parseTotalBytes(conn, code, existingBytes)
                    val etag = conn.getHeaderField("ETag") ?: ""
                    val lastModified = conn.getHeaderField("Last-Modified") ?: ""
                    val serverMime = normalizeMime(conn.contentType ?: "")

                    updateResponseMetadata(taskId, responseTotal, etag, lastModified, serverMime)

                    val effectiveTotal = getKnownTotal(taskId)
                    if (effectiveTotal > 0L) {
                        val remaining = (effectiveTotal - existingBytes).coerceAtLeast(0L)
                        checkFreeSpace(partDir ?: appContext.filesDir, remaining)
                    }

                    input = conn.inputStream
                    output = FileOutputStream(partFile, append)

                    val buffer = ByteArray(BUFFER_SIZE)
                    var downloaded = existingBytes
                    var lastDbSaveMs = System.currentTimeMillis()

                    while (true) {
                        if (control.cancelled.get() || control.paused.get()) {
                            break
                        }
                        val read = input.read(buffer)
                        if (read == -1) {
                            break
                        }
                        output.write(buffer, 0, read)
                        downloaded += read
                        updateDownloadedBytes(taskId, downloaded)

                        val now = System.currentTimeMillis()
                        if (now - lastDbSaveMs >= DB_SAVE_INTERVAL_MS) {
                            lastDbSaveMs = now
                            saveSnapshotIfPresent(taskId)
                        }
                        notifyListenersThrottled()
                    }
                    output.flush()

                    if (control.cancelled.get()) {
                        return
                    }
                    if (control.paused.get()) {
                        markPaused(taskId, control)
                        return
                    }

                    val expectedTotal = getKnownTotal(taskId)
                    if (expectedTotal > 0L && downloaded < expectedTotal) {
                        throw IOException("Network error")
                    }
                } finally {
                    try {
                        input?.close()
                    } catch (_: Exception) {
                    }
                    try {
                        output?.close()
                    } catch (_: Exception) {
                    }
                    control.connection = null
                    try {
                        conn.disconnect()
                    } catch (_: Exception) {
                    }
                }

                break
            }

            if (control.cancelled.get()) {
                partFile.delete()
                return
            }
            if (control.paused.get()) {
                markPaused(taskId, control)
                return
            }

            val currentTask = getTaskCopy(taskId) ?: return
            val saveResult = FileSaver.saveCompletedDownload(
                appContext,
                partFile,
                currentTask.fileName,
                currentTask.mime
            )

            var completedSnapshot: DownloadTask? = null
            synchronized(lock) {
                val task = tasks.firstOrNull { it.id == taskId }
                if (task != null) {
                    task.state = DownloadState.COMPLETED
                    task.finalLocation = saveResult.finalLocation
                    task.dmId = saveResult.dmId
                    task.errorMessage = ""
                    if (task.totalBytes <= 0L) {
                        task.totalBytes = task.downloadedBytes
                    } else {
                        task.downloadedBytes = task.totalBytes
                    }
                    completedSnapshot = task.copy()
                }
            }
            completedSnapshot?.let {
                store.upsert(it)
                notifyListenersNow()
                showToast(appContext.getString(R.string.download_complete_toast, it.fileName))
            }
        } catch (e: SecurityException) {
            if (!control.cancelled.get()) {
                markPaused(taskId, control)
                showToast(appContext.getString(R.string.storage_permission_needed))
            }
        } catch (e: Exception) {
            if (control.cancelled.get()) {
                try {
                    partFile.delete()
                } catch (_: Exception) {
                }
                return
            }
            if (control.paused.get()) {
                markPaused(taskId, control)
                return
            }
            val message = when (e) {
                is StorageSpaceException -> "Not enough storage"
                is HttpStatusException -> "Server error ${e.code}"
                else -> e.message?.takeIf { it == "Too many redirects" || it == "Invalid redirect" }
                    ?: "Network error"
            }
            markFailed(taskId, control, message)
        } finally {
            controls.remove(taskId, control)
        }
    }

    private fun openWithRedirects(
        initialUrl: String,
        taskId: String,
        existingBytes: Long,
        userAgent: String,
        referer: String,
        control: TaskControl
    ): HttpURLConnection {
        var currentUrl = initialUrl
        var redirectCount = 0

        while (true) {
            if (control.cancelled.get() || control.paused.get()) {
                throw IOException("Interrupted")
            }

            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                if (userAgent.isNotBlank()) {
                    setRequestProperty("User-Agent", userAgent)
                }
                if (referer.isNotBlank()) {
                    setRequestProperty("Referer", referer)
                }
                val cookie = CookieManager.getInstance().getCookie(currentUrl)
                if (!cookie.isNullOrEmpty()) {
                    setRequestProperty("Cookie", cookie)
                }
                if (existingBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingBytes-")
                    val ifRange = getIfRangeHeader(taskId)
                    if (ifRange.isNotBlank()) {
                        setRequestProperty("If-Range", ifRange)
                    }
                }
            }
            control.connection = conn

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                control.connection = null
                conn.disconnect()

                if (location.isNullOrBlank()) {
                    throw IOException("Invalid redirect")
                }
                if (redirectCount >= MAX_REDIRECTS) {
                    throw IOException("Too many redirects")
                }

                val nextUrl = URL(URL(currentUrl), location).toString()
                if (!nextUrl.startsWith("http://", ignoreCase = true) &&
                    !nextUrl.startsWith("https://", ignoreCase = true)
                ) {
                    throw IOException("Invalid redirect")
                }
                currentUrl = nextUrl
                redirectCount++
                continue
            }

            return conn
        }
    }

    private fun parseTotalBytes(
        conn: HttpURLConnection,
        code: Int,
        existingBytes: Long
    ): Long {
        if (code == HttpURLConnection.HTTP_PARTIAL) {
            val contentRange = conn.getHeaderField("Content-Range")
            if (!contentRange.isNullOrBlank()) {
                val slashIdx = contentRange.lastIndexOf('/')
                if (slashIdx >= 0 && slashIdx + 1 < contentRange.length) {
                    val totalPart = contentRange.substring(slashIdx + 1).trim()
                    val parsed = totalPart.toLongOrNull()
                    if (parsed != null && parsed > 0L) {
                        return parsed
                    }
                }
            }
            val len = conn.contentLengthLong
            if (len > 0L) {
                return existingBytes + len
            }
            return -1L
        }

        val len = conn.contentLengthLong
        return if (len > 0L) len else -1L
    }

    private fun checkFreeSpace(dir: File, bytesNeeded: Long) {
        val stat = StatFs(dir.absolutePath)
        if (stat.availableBytes < bytesNeeded + MIN_FREE_BUFFER_BYTES) {
            throw StorageSpaceException()
        }
    }

    private fun getKnownTotal(taskId: String): Long {
        synchronized(lock) {
            return tasks.firstOrNull { it.id == taskId }?.totalBytes ?: -1L
        }
    }

    private fun getIfRangeHeader(taskId: String): String {
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return ""
            return task.etag.ifBlank { task.lastModified }
        }
    }

    private fun getTaskCopy(taskId: String): DownloadTask? {
        synchronized(lock) {
            return tasks.firstOrNull { it.id == taskId }?.copy()
        }
    }

    private fun updateDownloadedBytes(taskId: String, bytes: Long) {
        synchronized(lock) {
            tasks.firstOrNull { it.id == taskId }?.downloadedBytes = bytes
        }
    }

    private fun updateResponseMetadata(
        taskId: String,
        totalBytes: Long,
        etag: String,
        lastModified: String,
        serverMime: String
    ) {
        synchronized(lock) {
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            if (totalBytes > 0L) {
                task.totalBytes = totalBytes
            }
            if (etag.isNotBlank()) {
                task.etag = etag
            }
            if (lastModified.isNotBlank()) {
                task.lastModified = lastModified
            }
            if (serverMime.isNotBlank() &&
                (task.mime.isBlank() || task.mime == "application/octet-stream")
            ) {
                task.mime = serverMime
            }
        }
    }

    private fun saveSnapshotIfPresent(taskId: String) {
        getTaskCopy(taskId)?.let { store.upsert(it) }
    }

    private fun markPaused(taskId: String, expectedControl: TaskControl) {
        if (controls[taskId] !== expectedControl) return
        var snapshot: DownloadTask? = null
        synchronized(lock) {
            if (controls[taskId] !== expectedControl) return
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            task.state = DownloadState.PAUSED
            snapshot = task.copy()
        }
        snapshot?.let {
            store.upsert(it)
            notifyListenersNow()
        }
    }

    private fun markFailed(taskId: String, expectedControl: TaskControl, message: String) {
        if (controls[taskId] !== expectedControl) return
        var snapshot: DownloadTask? = null
        synchronized(lock) {
            if (controls[taskId] !== expectedControl) return
            val task = tasks.firstOrNull { it.id == taskId } ?: return
            task.state = DownloadState.FAILED
            task.errorMessage = message
            snapshot = task.copy()
        }
        snapshot?.let {
            store.upsert(it)
            notifyListenersNow()
            showToast(appContext.getString(R.string.download_failed_toast, it.fileName))
        }
    }

    private fun partFileFor(taskId: String): File {
        val baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: appContext.filesDir
        return File(baseDir, "$taskId.part")
    }

    private fun disconnectAsync(conn: HttpURLConnection?) {
        if (conn == null) return
        ioExecutor.execute {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun notifyListenersThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastUiDispatchMs < UI_THROTTLE_MS) {
            return
        }
        lastUiDispatchMs = now
        notifyListenersNow()
    }

    private fun notifyListenersNow() {
        val snapshot = getTasksSnapshot()
        mainHandler.post {
            for (listener in listeners) {
                listener.onDownloadsChanged(snapshot)
            }
        }
    }

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun sanitizeFileName(rawName: String): String {
        val replaced = rawName
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
            .trim()
            .trim('.')
        return if (replaced.isEmpty()) "download" else replaced
    }

    private fun normalizeMime(rawMime: String): String {
        val semi = rawMime.indexOf(';')
        val clean = (if (semi >= 0) rawMime.substring(0, semi) else rawMime).trim()
        return if (clean.isEmpty()) "application/octet-stream" else clean
    }

    companion object {
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 32 * 1024
        private const val MAX_REDIRECTS = 5
        private const val MIN_FREE_BUFFER_BYTES = 50L * 1024L * 1024L
        private const val UI_THROTTLE_MS = 500L
        private const val DB_SAVE_INTERVAL_MS = 2_000L

        @Volatile
        private var instance: DownloadCenter? = null

        fun getInstance(context: Context): DownloadCenter {
            return instance ?: synchronized(this) {
                instance ?: DownloadCenter(context).also { instance = it }
            }
        }
    }
}
