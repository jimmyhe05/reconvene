package com.reconvene.data.reminders

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.reconvene.ReconveneApplication
import java.time.Instant
import kotlinx.coroutines.launch

// Shows due reminders with the network on. Android cuts a closed app off from the network once the phone
// has slept a while, even while its alarm runs, so it couldn't see that a pod was canceled. An expedited
// job that says it needs the network is let through. Offline it doesn't start, so the receiver steps in.
class PodReminderJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (applicationContext as ReconveneApplication).container
        container.appScope.launch {
            try {
                container.reminders.alarmWentOff(Instant.ofEpochMilli(params.extras.getLong(REMIND_AT)))
            } finally {
                jobFinished(params, false)
            }
        }
        // Still working, until jobFinished.
        return true
    }

    // Stopped early by Android. It isn't tried again, since a reminder is only useful on time.
    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val JOB_ID = 1
        private const val REMIND_AT = "remindAt"

        // False when Android won't take it: before Android 12, which has no expedited jobs, or over its limit.
        fun start(context: Context, remindAt: Long): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, PodReminderJob::class.java))
                .setExpedited(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setExtras(PersistableBundle().apply { putLong(REMIND_AT, remindAt) })
                .build()
            return context.getSystemService(JobScheduler::class.java).schedule(job) == JobScheduler.RESULT_SUCCESS
        }

        // So a job still waiting for the network doesn't bring the reminder up again hours later.
        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }
}
