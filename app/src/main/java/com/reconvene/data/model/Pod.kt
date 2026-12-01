package com.reconvene.data.model

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

// Joining closes this long before a pod ends.
val JOIN_CUTOFF: Duration = Duration.ofMinutes(10)

// Longest display name stored on a pod. firebase/firestore.rules checks the same limit.
const val MEMBER_NAME_MAX = 40

// Longest host note. firebase/firestore.rules checks the same limit.
const val HOST_NOTE_MAX = 140

// How long before the start the people going can say they're here or running late.
val QUICK_STATE_LEAD: Duration = Duration.ofHours(1)

@Serializable
data class PodMember(val uid: String, val name: String)

data class Pod(
    val id: String,
    val title: String,
    val course: String?,
    val building: String,
    val meetingPoint: String,
    val startsAt: Instant,
    val endsAt: Instant,
    val capacity: Int,
    val hostUid: String,
    val hostName: String,
    // Everyone going, host first.
    val members: List<PodMember>,
    val mode: PodMode,
    val canceled: Boolean = false,
    // The group that scheduled this pod, or null for a pod someone made on Discover.
    val groupId: String? = null,
    // Uid to quick state, for the people going who set one.
    val states: Map<String, QuickState> = emptyMap(),
    // One line from the host to everyone, such as which table.
    val hostNote: String? = null,
) {
    val memberNames: List<String>
        get() = members.map { member -> member.name }

    val spotsLeft: Int
        get() = (capacity - members.size).coerceAtLeast(0)

    val isFull: Boolean
        get() = spotsLeft == 0

    fun timing(now: Instant): PodTiming = when {
        canceled -> PodTiming.CANCELED
        now >= endsAt -> PodTiming.ENDED
        now >= startsAt -> PodTiming.ONGOING
        else -> PodTiming.UPCOMING
    }

    fun hasMember(uid: String): Boolean = members.any { member -> member.uid == uid }

    // Why someone who isn't in the pod can't join it now, or null if they can.
    fun joinProblem(now: Instant): PodActionProblem? = when {
        canceled || now >= endsAt.minus(JOIN_CUTOFF) -> PodActionProblem.CLOSED
        isFull -> PodActionProblem.FULL
        else -> null
    }

    // Why this user can't cancel the pod now, or null if they can. Canceling twice is allowed and does nothing.
    fun cancelProblem(uid: String, now: Instant): PodActionProblem? = when {
        hostUid != uid -> PodActionProblem.NOT_HOST
        canceled -> null
        now >= endsAt -> PodActionProblem.CLOSED
        else -> null
    }

    // Someone who left keeps no state, so it can't show if they join again.
    fun stateOf(uid: String): QuickState? = if (hasMember(uid)) states[uid] else null

    // Whether the quick state buttons show: from QUICK_STATE_LEAD before the start until the end.
    fun quickStatesOpen(now: Instant): Boolean =
        !canceled && now >= startsAt.minus(QUICK_STATE_LEAD) && now < endsAt

    // Why this user can't set their quick state now, or null if they can. The server only checks
    // that the pod is still on, so this doesn't repeat the lead time.
    fun quickStateProblem(uid: String, now: Instant): PodActionProblem? = when {
        !hasMember(uid) -> PodActionProblem.NOT_MEMBER
        canceled || now >= endsAt -> PodActionProblem.CLOSED
        else -> null
    }

    fun hostNoteProblem(uid: String, now: Instant): PodActionProblem? = when {
        hostUid != uid -> PodActionProblem.NOT_HOST
        canceled || now >= endsAt -> PodActionProblem.CLOSED
        else -> null
    }

    fun withMember(member: PodMember): Pod =
        if (hasMember(member.uid)) this else copy(members = members + member)

    fun withoutMember(uid: String): Pod = copy(
        members = members.filterNot { member -> member.uid == uid },
        states = states - uid,
    )

    // null clears it.
    fun withQuickState(uid: String, state: QuickState?): Pod =
        copy(states = if (state == null) states - uid else states + (uid to state))

    // Trimmed, and a blank note clears it.
    fun withHostNote(note: String?): Pod =
        copy(hostNote = note?.trim()?.take(HOST_NOTE_MAX)?.ifEmpty { null })
}

// HERE is "Here" and LATE is "Running late".
enum class QuickState {
    HERE,
    LATE,
    ;

    companion object {
        fun fromStored(name: String): QuickState? = entries.firstOrNull { state -> state.name == name }
    }
}

// QUIET is "Quiet" and TALK is "Open to talk". Older pods can be saved as COORDINATE
// ("Okay to coordinate"), which now counts as TALK.
enum class PodMode {
    QUIET,
    TALK,
    ;

    companion object {
        // The vibe saved under this name, or null if the name isn't one.
        fun fromStored(name: String): PodMode? =
            if (name == "COORDINATE") TALK else entries.firstOrNull { mode -> mode.name == name }
    }
}

enum class PodTiming { UPCOMING, ONGOING, ENDED, CANCELED }

enum class PodActionProblem { FULL, CLOSED, NOT_FOUND, HOST_CANNOT_LEAVE, NOT_HOST, NOT_MEMBER }

// latest is the pod as the server has it, when the server is what said no.
class PodActionException(val problem: PodActionProblem, val latest: Pod? = null) :
    Exception("Pod action refused: $problem")
