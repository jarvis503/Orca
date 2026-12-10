package com.orca.browser

import android.app.ActivityManager
import android.content.Context
import android.os.Process

object MemoryUsage {

    // Must be called from a background thread (reads running process memory via ActivityManager).
    fun totalAppPssKb(context: Context): Long {
        return try {
            val appContext = context.applicationContext
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return -1L
            val pkgPrefix = appContext.packageName
            val procs = am.runningAppProcesses ?: return -1L
            val pids = ArrayList<Int>(procs.size)
            for (proc in procs) {
                val name = proc.processName ?: continue
                if (name.startsWith(pkgPrefix)) {
                    pids.add(proc.pid)
                }
            }
            if (pids.isEmpty()) {
                pids.add(Process.myPid())
            }
            val memInfos = am.getProcessMemoryInfo(pids.toIntArray()) ?: return -1L
            var totalKb = 0L
            for (info in memInfos) {
                totalKb += info.totalPss.toLong().coerceAtLeast(0L)
            }
            totalKb
        } catch (_: Throwable) {
            -1L
        }
    }
}
