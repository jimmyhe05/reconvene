package com.reconvene.ui.groups

import androidx.annotation.StringRes
import com.reconvene.R
import com.reconvene.data.model.Group
import com.reconvene.data.model.Pod
import com.reconvene.data.model.SessionProposal
import java.time.Instant

sealed interface GroupsUiState {
    data object Loading : GroupsUiState

    data object SignedOut : GroupsUiState

    data object Empty : GroupsUiState

    // Nothing stored and the server couldn't be reached.
    data object Error : GroupsUiState

    // Invites to answer, then the groups the user is in, each sorted by name. sessions are the
    // pods groups scheduled that haven't ended, from what's stored on the phone.
    data class Content(
        val invites: List<Group>,
        val groups: List<Group>,
        val viewerUid: String,
        val now: Instant,
        val busyGroupIds: Set<String> = emptySet(),
        val sessions: List<Pod> = emptyList(),
        // Groups where someone wrote to the viewer privately and they haven't opened it yet.
        val unreadChatGroupIds: Set<String> = emptySet(),
        // Groups whose chat has a message the viewer hasn't seen.
        val unreadMessageGroupIds: Set<String> = emptySet(),
    ) : GroupsUiState
}

// What a group's card says comes next: its soonest scheduled session, and a proposal still open
// for answers, with whether the viewer still has to answer it. The host is counted as coming.
data class GroupNext(
    val scheduled: Pod?,
    val proposal: SessionProposal?,
    val canCome: Int = 0,
    val needsYourAnswer: Boolean = false,
)

fun Group.next(sessions: List<Pod>, viewerUid: String, now: Instant): GroupNext {
    val scheduled = sessions
        .filter { pod -> pod.groupId == id && !pod.canceled && pod.endsAt > now }
        .minByOrNull { pod -> pod.startsAt }
    val open = proposal?.takeIf { it.isValid(now) }
    val host = members.firstOrNull { member -> member.uid == hostUid }
    return GroupNext(
        scheduled = scheduled,
        proposal = open,
        canCome = if (open != null && host != null) open.goingWith(host).size else 0,
        needsYourAnswer = open != null && viewerUid != hostUid && open.voteOf(viewerUid) == null,
    )
}

enum class GroupNotice(@StringRes val textRes: Int) {
    JOINED(R.string.groups_joined),
    DECLINED(R.string.groups_declined),
    INVITE_GONE(R.string.groups_invite_gone),
    ARCHIVED(R.string.groups_archived),
    FAILED(R.string.pod_error_failed),
}
