package com.reconvene.data.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Instant

interface ReminderAlarm {
    // Sets the one alarm for this time, replacing any set before. Null cancels it.
    fun set(remindAt: Instant?)
}

// Wakes the phone in the ten minutes before remindAt. An exact time would need another permission.
// Android may still hold it back while the phone lies untouched for a long time, such as overnight.
class SystemReminderAlarm(context: Context) : ReminderAlarm {

    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    override fun set(remindAt: Instant?) {
        val intent = pendingIntent(remindAt)
        if (remindAt == null) {
            alarmManager.cancel(intent)
        } else {
            alarmManager.setWindow(
                AlarmManager.RTC_WAKEUP,
                remindAt.minus(EARLIEST_BEFORE).toEpochMilli(),
                EARLIEST_BEFORE.toMillis(),
                intent,
            )
        }
    }

    // Always the same request code and receiver, so there's only ever one alarm.
    private fun pendingIntent(remindAt: Instant?): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        0,
        Intent(appContext, PodReminderReceiver::class.java)
            .putExtra(PodReminderReceiver.REMIND_AT, remindAt?.toEpochMilli() ?: 0),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
