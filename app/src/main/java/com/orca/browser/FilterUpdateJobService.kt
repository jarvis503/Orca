package com.orca.browser

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Process

class FilterUpdateJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        if (params == null) return false
        val appContext = applicationContext
        Thread({
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                FilterUpdater.runUpdate(appContext)
            } catch (_: Throwable) {
                // Retry on next scheduled weekly run.
            } finally {
                jobFinished(params, false)
            }
        }, "OrcaFilterUpdateJob").start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return false
    }
}
