package com.orca.browser

import android.Manifest
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

object FileSaver {

    data class SaveResult(
        val finalLocation: String,
        val dmId: Long
    )

    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun needsRuntimeStoragePermission(): Boolean {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
    }

    fun saveCompletedDownload(
        context: Context,
        partFile: File,
        fileName: String,
        mimeType: String
    ): SaveResult {
        val safeMime = mimeType.ifBlank { "application/octet-stream" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, partFile, fileName, safeMime)
        } else {
            saveLegacyPublicDownloads(context, partFile, fileName, safeMime)
        }
    }

    private fun saveViaMediaStore(
        context: Context,
        partFile: File,
        fileName: String,
        mimeType: String
    ): SaveResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw IOException("MediaStore.Downloads requires API 29+")
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create MediaStore download entry")

        try {
            val out = resolver.openOutputStream(uri)
                ?: throw IOException("Could not open output stream")
            out.use { output ->
                FileInputStream(partFile).use { input ->
                    copyStream(input, output)
                }
            }

            val finishValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, finishValues, null, null)
            partFile.delete()
            return SaveResult(finalLocation = uri.toString(), dmId = -1L)
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacyPublicDownloads(
        context: Context,
        partFile: File,
        fileName: String,
        mimeType: String
    ): SaveResult {
        if (!hasStoragePermission(context)) {
            throw SecurityException("Storage permission missing")
        }

        val downloadsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
            throw IOException("Could not create Downloads directory")
        }

        val destFile = uniqueTargetFile(downloadsDir, fileName)
        if (!partFile.renameTo(destFile)) {
            FileInputStream(partFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    copyStream(input, output)
                }
            }
            partFile.delete()
        }

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val dmId = try {
            dm.addCompletedDownload(
                destFile.name,
                destFile.name,
                true,
                mimeType,
                destFile.absolutePath,
                destFile.length(),
                false
            )
        } catch (_: Exception) {
            -1L
        }

        return SaveResult(finalLocation = destFile.absolutePath, dmId = dmId)
    }

    fun buildOpenIntent(context: Context, task: DownloadTask): Intent? {
        if (task.finalLocation.isBlank()) return null

        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Uri.parse(task.finalLocation)
        } else {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val dmUri = if (task.dmId > 0L) {
                try {
                    dm.getUriForDownloadedFile(task.dmId)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            dmUri ?: Uri.fromFile(File(task.finalLocation))
        }

        if (uri == null) return null

        val mime = task.mime.ifBlank { "*/*" }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun deleteSavedFile(context: Context, task: DownloadTask): Boolean {
        if (task.finalLocation.isBlank()) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = Uri.parse(task.finalLocation)
                context.contentResolver.delete(uri, null, null) > 0
            } else {
                var removed = false
                if (task.dmId > 0L) {
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    removed = dm.remove(task.dmId) > 0
                }
                val file = File(task.finalLocation)
                if (file.exists()) {
                    removed = file.delete() || removed
                }
                removed
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun uniqueTargetFile(dir: File, rawName: String): File {
        var candidate = File(dir, rawName)
        if (!candidate.exists()) return candidate

        val dotIdx = rawName.lastIndexOf('.')
        val base = if (dotIdx > 0) rawName.substring(0, dotIdx) else rawName
        val ext = if (dotIdx > 0) rawName.substring(dotIdx) else ""

        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun copyStream(input: FileInputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
        }
        output.flush()
    }
}
