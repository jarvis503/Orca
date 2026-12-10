package com.orca.browser

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object CrashLogger {

    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val MAX_CRASH_BYTES = 20 * 1024

    private val installed = AtomicBoolean(false)

    // Must ONLY be installed in the normal process; incognito must never write files.
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashReport(appContext, thread, throwable)
            } catch (_: Throwable) {
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun readLastCrash(context: Context): String? {
        return try {
            val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
            if (!file.isFile || file.length() == 0L) return null
            file.readText(Charsets.UTF_8).trim().ifEmpty { null }
        } catch (_: Throwable) {
            null
        }
    }

    fun clearLastCrash(context: Context): Boolean {
        return try {
            val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
            if (file.exists()) file.delete() else true
        } catch (_: Throwable) {
            false
        }
    }

    private fun writeCrashReport(
        context: Context,
        thread: Thread,
        throwable: Throwable
    ) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        val version = readVersionInfo(context)

        val traceWriter = StringWriter()
        throwable.printStackTrace(PrintWriter(traceWriter))

        val report = buildString {
            appendLine("Time: $timestamp")
            appendLine("Orca: $version")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(traceWriter.toString())
        }

        val rawBytes = report.toByteArray(Charsets.UTF_8)
        val outBytes = if (rawBytes.size > MAX_CRASH_BYTES) {
            rawBytes.copyOf(MAX_CRASH_BYTES)
        } else {
            rawBytes
        }

        val target = File(context.filesDir, CRASH_FILE_NAME)
        target.outputStream().use { stream ->
            stream.write(outBytes)
            stream.flush()
        }
    }

    private fun readVersionInfo(context: Context): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val name = info.versionName ?: "unknown"
            "$name (${info.longVersionCode})"
        } catch (_: Exception) {
            "unknown"
        }
    }
}
