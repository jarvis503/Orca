package com.orca.browser

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context

object FilterUpdateScheduler {

    private const val JOB_ID = 3001
    private const val WEEK_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L

    fun scheduleIfEnabled(context: Context) {
        val appContext = context.applicationContext
        if (!Prefs.isAutoUpdateFiltersEnabled(appContext)) {
            cancel(appContext)
            return
        }

        val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) {
            return
        }

        val component = ComponentName(appContext, FilterUpdateJobService::class.java)
        val jobInfo = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(WEEK_INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setRequiresBatteryNotLow(true)
            .setPersisted(false)
            .build()
        scheduler.schedule(jobInfo)
    }

    fun cancel(context: Context) {
        val scheduler = context.applicationContext
            .getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        scheduler.cancel(JOB_ID)
    }
}
