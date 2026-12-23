package com.reconvene.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.reconvene.ReconveneApplication
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Android starts this, and the app if it's closed, when the reminder alarm goes off. It also runs after
// the phone restarts, which clears alarms, and after the app updates. Only the alarm has no action.
class PodReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val remindAt = intent.getLongExtra(REMIND_AT, 0)
        val alarmWentOff = intent.action == null
        val jobTaken = alarmWentOff && PodReminderJob.start(context, remindAt)
        val container = (context.applicationContext as ReconveneApplication).container
        // Keeps the app alive past this function until finish().
        val pending = goAsync()
        container.appScope.launch {
            try {
                if (alarmWentOff) {
                    // The job goes first. What it showed isn't shown again, and if it couldn't start, the
                    // reminder still comes, from what's stored on the phone.
                    if (jobTaken) delay(JOB_HEAD_START_MILLIS)
                    container.reminders.alarmWentOff(Instant.ofEpochMilli(remindAt), lookUp = !jobTaken)
                    PodReminderJob.cancel(context)
                } else {
                    container.reminders.setAlarm()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val REMIND_AT = "remindAt"
        private const val JOB_HEAD_START_MILLIS = 5_000L
    }
}
