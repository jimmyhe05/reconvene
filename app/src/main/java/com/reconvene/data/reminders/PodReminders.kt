package com.reconvene.data.reminders

import com.reconvene.data.model.Pod
import com.reconvene.data.settings.ReminderLead
import java.time.Duration
import java.time.Instant

// One notification before a pod the user is going to.
data class PodReminder(
    val podId: String,
    val title: String,
    val building: String,
    val meetingPoint: String,
    val startsAt: Instant,
    val endsAt: Instant,
    val remindAt: Instant,
) {
    // Names this reminder in the log of shown ones. With the time in it, a pod whose reminder is moved
    // to a later time is reminded of again.
    val key: String get() = "$podId@${remindAt.toEpochMilli()}"
}

// How long before its time a reminder may show. Without the exact alarm permission Android wants at
// least this much room, and early is better than after the pod started.
val EARLIEST_BEFORE: Duration = Duration.ofMinutes(10)

// Every reminder for the signed-in user's pods, past ones too, soonest first. Leaving a pod, its
// cancellation, signing out or turning reminders off drops it from the list.
private fun allReminders(pods: List<Pod>, uid: String?, lead: ReminderLead): List<PodReminder> {
    if (uid == null || lead == ReminderLead.OFF) return emptyList()
    return pods
        .filter { pod -> pod.hasMember(uid) && !pod.canceled }
        .map { pod ->
            PodReminder(
                podId = pod.id,
                title = pod.title,
                building = pod.building,
                meetingPoint = pod.meetingPoint,
                startsAt = pod.startsAt,
                endsAt = pod.endsAt,
                remindAt = pod.startsAt.minus(Duration.ofMinutes(lead.minutes.toLong())),
            )
        }
        .sortedBy { reminder -> reminder.remindAt }
}

// The reminders still to come: not shown yet, and their time is ahead.
fun remindersFor(pods: List<Pod>, uid: String?, lead: ReminderLead, now: Instant, shown: Set<String> = emptySet()): List<PodReminder> =
    allReminders(pods, uid, lead).filter { reminder -> reminder.remindAt > now && reminder.key !in shown }

// The names of reminders that could still come up, so the log of shown ones needs only these. However
// late one was shown, it counts until its pod is over.
fun remindersInPlay(pods: List<Pod>, uid: String?, lead: ReminderLead, now: Instant): Set<String> =
    allReminders(pods, uid, lead).filter { reminder -> reminder.endsAt > now }.mapTo(mutableSetOf()) { reminder -> reminder.key }

// What to show when the alarm set for alarmTime goes off. That can be a little early, or late if the
// phone was in deep sleep, so it takes every reminder from alarmTime on whose turn has come.
fun dueReminders(
    pods: List<Pod>,
    uid: String?,
    lead: ReminderLead,
    alarmTime: Instant,
    now: Instant,
    shown: Set<String>,
): List<PodReminder> =
    allReminders(pods, uid, lead).filter { reminder ->
        reminder.remindAt >= alarmTime && reminder.remindAt <= now.plus(EARLIEST_BEFORE) &&
            reminder.endsAt > now && reminder.key !in shown
    }
