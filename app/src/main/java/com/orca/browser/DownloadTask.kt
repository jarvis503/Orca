package com.orca.browser

import java.util.Locale

enum class DownloadState {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class DownloadTask(
    val id: String,
    val url: String,
    var fileName: String,
    var mime: String,
    var totalBytes: Long,
    var downloadedBytes: Long,
    var state: DownloadState,
    var etag: String = "",
    var lastModified: String = "",
    val userAgent: String = "",
    val referer: String = "",
    var finalLocation: String = "",
    var dmId: Long = -1L,
    var errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {

    fun progressPercent(): Int {
        if (totalBytes <= 0L) return -1
        return ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
    }

    fun statusText(): String {
        return when (state) {
            DownloadState.QUEUED -> "Waiting\u2026"
            DownloadState.RUNNING -> {
                if (totalBytes > 0L) {
                    val pct = progressPercent()
                    "${formatSize(downloadedBytes)} of ${formatSize(totalBytes)} \u00B7 $pct%"
                } else {
                    formatSize(downloadedBytes)
                }
            }
            DownloadState.PAUSED -> {
                if (totalBytes > 0L) {
                    "Paused \u00B7 ${formatSize(downloadedBytes)} of ${formatSize(totalBytes)}"
                } else if (downloadedBytes > 0L) {
                    "Paused \u00B7 ${formatSize(downloadedBytes)}"
                } else {
                    "Paused"
                }
            }
            DownloadState.COMPLETED -> {
                val finalSize = if (totalBytes > 0L) totalBytes else downloadedBytes
                if (finalSize > 0L) "Completed \u00B7 ${formatSize(finalSize)}" else "Completed"
            }
            DownloadState.FAILED -> {
                val msg = errorMessage.ifBlank { "Network error" }
                "Failed: $msg"
            }
        }
    }

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes < 0L) return "0 B"
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format(Locale.US, "%.2f GB", gb)
        }
    }
}
