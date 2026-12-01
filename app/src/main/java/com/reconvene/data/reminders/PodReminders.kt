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
    val remindAt: Instant,
)

// The reminders that should be waiting right now: one per pod the signed-in user is in that isn't
// canceled and whose reminder time is still ahead. Leaving a pod, its cancellation, signing out or
// turning reminders off drops it from the list, and the scheduler cancels it.
fun remindersFor(pods: List<Pod>, uid: String?, lead: ReminderLead, now: Instant): List<PodReminder> {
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
                remindAt = pod.startsAt.minus(Duration.ofMinutes(lead.minutes)),
            )
        }
        .filter { reminder -> reminder.remindAt > now }
        .sortedBy { reminder -> reminder.remindAt }
}

// Checked again when a reminder comes due: the user may have left the pod, or the host canceled it,
// after the reminder was set. A reminder that ran late past the pod's end isn't worth showing.
fun reminderStillWanted(pod: Pod, uid: String?, now: Instant): Boolean =
    uid != null && pod.hasMember(uid) && !pod.canceled && pod.endsAt > now
