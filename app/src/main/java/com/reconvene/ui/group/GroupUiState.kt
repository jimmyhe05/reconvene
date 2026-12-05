package com.reconvene.ui.group

import androidx.annotation.StringRes
import com.reconvene.R
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.GroupProblem
import com.reconvene.data.model.Pod
import com.reconvene.data.model.SCHEDULE_YES_MIN
import com.reconvene.data.model.SessionProposal
import com.reconvene.data.repository.ListedChat
import java.time.Instant

sealed interface GroupUiState {
    data object Loading : GroupUiState

    // Not stored any more, or the viewer isn't a member: they left, it was disbanded, or they signed out.
    data object Gone : GroupUiState

    data object Error : GroupUiState

    // messages are oldest first, without anyone the viewer blocked. chatSyncFailed means the stored
    // chat shows but new messages couldn't be loaded.
    data class Content(
        val group: Group,
        val messages: List<GroupMessage>,
        val viewerUid: String,
        val now: Instant,
        val chatSyncFailed: Boolean = false,
        val isBusy: Boolean = false,
        // Pods this group scheduled that haven't ended, soonest first.
        val sessions: List<Pod> = emptyList(),
        // The viewer's private chats in this group, ended markers included, by the other person's uid.
        val chats: Map<String, ListedChat> = emptyMap(),
        // Everyone the viewer blocked, who can't be messaged.
        val blocked: Set<String> = emptySet(),
        // The chat has a message the viewer hasn't seen.
        val unreadMessages: Boolean = false,
    ) : GroupUiState {
        val isHost: Boolean
            get() = group.hostUid == viewerUid

        val isReadOnly: Boolean
            get() = group.isReadOnly(now)

        // A proposal whose time has passed can't be voted on or scheduled, so it isn't shown as current.
        val proposal: SessionProposal?
            get() = group.proposal?.takeIf { it.isValid(now) }

        val myVote: Boolean?
            get() = proposal?.voteOf(viewerUid)

        // Counted the way scheduling counts: the host is always going.
        val yesCount: Int
            get() = proposal?.let { p -> p.goingWith(group.members.first { it.uid == group.hostUid }).size } ?: 0

        val canSchedule: Boolean
            get() = isHost && !isReadOnly && yesCount >= SCHEDULE_YES_MIN

        // The host asked the viewer to take over, and is waiting for an answer.
        val handoverToYou: Boolean
            get() = !isReadOnly && group.hostHandover?.uid == viewerUid

        // A member other than the viewer can be messaged privately once, while the group is open. An
        // ended chat leaves a marker, so the same two people can't start another here.
        fun canMessage(uid: String): Boolean {
            val existing = chats[uid]
            return !isReadOnly && uid != viewerUid && group.isMember(uid) && uid !in blocked &&
                (existing == null || existing.isLive)
        }

        // The live chat with uid, if there is one.
        fun chatWith(uid: String): ListedChat? {
            val existing = chats[uid]
            return if (existing != null && existing.isLive) existing else null
        }

        // Someone wrote to the viewer privately in this group, and they haven't opened it yet.
        val hasUnreadChat: Boolean
            get() = chats.values.any { listed -> listed.isLive && listed.unread }
    }
}

// A one-off message for the snackbar: the first six confirm, the rest say why something didn't happen.
enum class GroupNotice(@StringRes val textRes: Int) {
    REPORTED(R.string.group_reported),
    BLOCKED(R.string.group_blocked),
    PROPOSED(R.string.group_proposed),
    SCHEDULED(R.string.group_scheduled),
    HANDOVER_OFFERED(R.string.group_handover_offered),
    YOU_ARE_HOST(R.string.group_you_are_host),
    GONE(R.string.group_error_gone),
    HOST_MUST_HAND_OVER(R.string.group_error_host_must_hand_over),
    NO_HANDOVER(R.string.group_error_no_handover),
    READ_ONLY(R.string.group_error_read_only),
    NOT_HOST(R.string.group_error_not_host),
    NOT_MEMBER(R.string.group_error_not_member),
    NO_PROPOSAL(R.string.group_error_no_proposal),
    BAD_PROPOSAL(R.string.group_error_bad_proposal),
    NOT_ENOUGH_YES(R.string.group_error_not_enough_yes),
    BAD_MESSAGE(R.string.group_error_bad_message),
    FAILED(R.string.pod_error_failed),
}

fun GroupProblem.toNotice(): GroupNotice = when (this) {
    GroupProblem.NOT_FOUND, GroupProblem.DISBANDED -> GroupNotice.GONE
    GroupProblem.ARCHIVED -> GroupNotice.READ_ONLY
    GroupProblem.NOT_HOST -> GroupNotice.NOT_HOST
    GroupProblem.NOT_MEMBER -> GroupNotice.NOT_MEMBER
    GroupProblem.NO_PROPOSAL -> GroupNotice.NO_PROPOSAL
    GroupProblem.BAD_PROPOSAL -> GroupNotice.BAD_PROPOSAL
    GroupProblem.NOT_ENOUGH_YES -> GroupNotice.NOT_ENOUGH_YES
    GroupProblem.BAD_MESSAGE -> GroupNotice.BAD_MESSAGE
    GroupProblem.HOST_MUST_HAND_OVER -> GroupNotice.HOST_MUST_HAND_OVER
    GroupProblem.NO_HANDOVER -> GroupNotice.NO_HANDOVER
    // Invites and keeping a pod don't happen on this screen.
    else -> GroupNotice.FAILED
}
