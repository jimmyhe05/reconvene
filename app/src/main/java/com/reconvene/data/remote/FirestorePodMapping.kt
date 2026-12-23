package com.reconvene.data.remote

import com.google.firebase.firestore.FieldValue
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodReport
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.TIMER_MINUTES_MAX
import com.reconvene.data.model.TimerKind
import java.util.Date

const val PODS_COLLECTION = "pods"

object PodFields {
    const val TITLE = "title"
    const val COURSE = "course"
    const val BUILDING = "building"
    const val MEETING_POINT = "meetingPoint"
    const val STARTS_AT = "startsAt"
    const val ENDS_AT = "endsAt"
    const val CAPACITY = "capacity"
    const val HOST_UID = "hostUid"
    const val HOST_NAME = "hostName"

    // Uid to display name, so joining and leaving each change one key that the rules can check.
    const val MEMBERS = "members"
    const val MODE = "mode"
    const val CANCELED = "canceled"

    // The group that scheduled the pod, or null for a pod someone made in Discover. Pods made before
    // groups could schedule don't have the field.
    const val GROUP_ID = "groupId"

    // Uid to a QuickState name, so each person changes only their own key. Missing until someone sets one.
    const val STATES = "states"

    // Missing until the host writes one.
    const val HOST_NOTE = "hostNote"

    // A map of TimerFields, missing until the host starts a timer and again once they stop it.
    const val TIMER = "timer"
}

object TimerFields {
    const val KIND = "kind"
    const val MINUTES = "minutes"

    // The server's time when the host started it.
    const val STARTED_AT = "startedAt"
}

// The document id is the pod id, so it is not repeated as a field. Firestore stores a Date as a timestamp.
// A new pod has no states, note or timer, and the rules for creating one don't allow them.
fun Pod.toFirestore(): Map<String, Any?> = mapOf(
    PodFields.TITLE to title,
    PodFields.COURSE to course,
    PodFields.BUILDING to building,
    PodFields.MEETING_POINT to meetingPoint,
    PodFields.STARTS_AT to Date.from(startsAt),
    PodFields.ENDS_AT to Date.from(endsAt),
    PodFields.CAPACITY to capacity.toLong(),
    PodFields.HOST_UID to hostUid,
    PodFields.HOST_NAME to hostName,
    PodFields.MEMBERS to members.associate { member -> member.uid to member.name },
    PodFields.MODE to mode.name,
    PodFields.CANCELED to canceled,
    PodFields.GROUP_ID to groupId,
)

// Returns null for a document that is missing a field or has the wrong type.
fun podFromFirestore(id: String, data: Map<String, Any?>): Pod? {
    val mode = (data[PodFields.MODE] as? String)?.let(PodMode::fromStored) ?: return null
    val hostUid = data[PodFields.HOST_UID] as? String ?: return null
    val members = (data[PodFields.MEMBERS] as? Map<*, *>)
        ?.mapNotNull { (uid, name) -> if (uid is String && name is String) PodMember(uid, name) else null }
        // Firestore doesn't keep map order, so put the host first and everyone else by name.
        ?.sortedWith(compareBy({ member -> member.uid != hostUid }, { member -> member.name }))
        ?: return null
    return Pod(
        id = id,
        title = data[PodFields.TITLE] as? String ?: return null,
        course = data[PodFields.COURSE] as? String,
        building = data[PodFields.BUILDING] as? String ?: return null,
        meetingPoint = data[PodFields.MEETING_POINT] as? String ?: return null,
        startsAt = instantOf(data[PodFields.STARTS_AT]) ?: return null,
        endsAt = instantOf(data[PodFields.ENDS_AT]) ?: return null,
        capacity = (data[PodFields.CAPACITY] as? Number)?.toInt() ?: return null,
        hostUid = hostUid,
        hostName = data[PodFields.HOST_NAME] as? String ?: return null,
        members = members,
        mode = mode,
        canceled = data[PodFields.CANCELED] as? Boolean ?: false,
        groupId = data[PodFields.GROUP_ID] as? String,
        states = (data[PodFields.STATES] as? Map<*, *>)
            ?.mapNotNull { (uid, name) ->
                if (uid is String && name is String) QuickState.fromStored(name)?.let { state -> uid to state } else null
            }
            ?.toMap()
            .orEmpty(),
        hostNote = data[PodFields.HOST_NOTE] as? String,
        timer = timerFrom(data[PodFields.TIMER]),
    )
}

// null for no timer, and for one with a field missing, the wrong type or a length out of range.
private fun timerFrom(value: Any?): PodTimer? {
    if (value !is Map<*, *>) return null
    val kindName = value[TimerFields.KIND] as? String ?: return null
    val kind = TimerKind.fromStored(kindName) ?: return null
    val minutes = (value[TimerFields.MINUTES] as? Number)?.toInt() ?: return null
    if (minutes !in 1..TIMER_MINUTES_MAX) return null
    val startedAt = instantOf(value[TimerFields.STARTED_AT]) ?: return null
    return PodTimer(kind, minutes, startedAt)
}

// A report of a pod, in the same collection as reports of messages. The other fields are in
// ReportFields, and the copied ones have the pod's own names.
object PodReportFields {
    const val POD_ID = "podId"
}

// One report per person per pod.
val PodReport.documentId: String get() = "pod_${pod.id}_$reporterUid"

fun PodReport.toNewFirestoreReport(): Map<String, Any?> = mapOf(
    PodReportFields.POD_ID to pod.id,
    ReportFields.REPORTER_UID to reporterUid,
    ReportFields.TARGET_UID to pod.hostUid,
    PodFields.TITLE to pod.title,
    PodFields.COURSE to pod.course,
    PodFields.BUILDING to pod.building,
    PodFields.MEETING_POINT to pod.meetingPoint,
    PodFields.HOST_NOTE to pod.hostNote,
    ReportFields.REASON to reason.name,
    ReportFields.CREATED_AT to FieldValue.serverTimestamp(),
)
