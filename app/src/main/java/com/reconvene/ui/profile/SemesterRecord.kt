package com.reconvene.ui.profile

import com.reconvene.data.model.Group
import com.reconvene.data.model.Pod
import com.reconvene.data.model.semesterAt
import java.time.Duration
import java.time.Instant

// What the user did this semester: pods they were in that have ended and weren't canceled, the
// time spent in them, how many of those they hosted, and the groups they're in now.
data class SemesterRecord(
    val pods: Int,
    val hosted: Int,
    val timeInPods: Duration,
    val groups: Int,
)

fun semesterRecord(pods: List<Pod>, groups: List<Group>, uid: String, now: Instant): SemesterRecord {
    val start = semesterAt(now).start
    val done = pods.filter { pod ->
        pod.hasMember(uid) && !pod.canceled && pod.endsAt <= now && pod.startsAt >= start
    }
    return SemesterRecord(
        pods = done.size,
        hosted = done.count { pod -> pod.hostUid == uid },
        timeInPods = done.fold(Duration.ZERO) { total, pod -> total + Duration.between(pod.startsAt, pod.endsAt) },
        groups = groups.count { group -> group.isMember(uid) && !group.disbanded },
    )
}

// The user's next pod: one they're in that hasn't ended or been canceled, soonest first. A running
// pod counts, since it's where they should be.
fun nextPod(pods: List<Pod>, uid: String, now: Instant): Pod? =
    pods.filter { pod -> pod.hasMember(uid) && !pod.canceled && pod.endsAt > now }.minByOrNull { pod -> pod.startsAt }

// Hours to one decimal, "9.5", the way the record shows them.
fun Duration.hoursText(): String {
    val tenths = (toMinutes() + 3) / 6
    return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}
