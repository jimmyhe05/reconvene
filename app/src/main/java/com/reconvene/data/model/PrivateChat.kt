package com.reconvene.data.model

import java.time.Instant

// A private chat between two members of a group. Nothing is kept: once either of them leaves the group,
// the group is disbanded or read-only, either ends the chat or blocks the other, its messages are
// deleted. Only a marker with the two people stays, so the same two can't start another one in that
// group. firebase/firestore.rules checks the same things.
data class PrivateChat(
    val id: String,
    val groupId: String,
    // The two people, under their names in the group, sorted by uid.
    val people: List<PodMember>,
    val startedBy: String,
    // False until the other person sends their first message. Until then the one who started it
    // can't send a second.
    val answered: Boolean,
    // The group's archivesAt. Stored so a Firestore TTL policy could delete what's left then, which
    // needs billing; the free plan has none, so the app deletes the messages.
    val expiresAt: Instant,
    // Ended by either of them, or by a block. Its messages are deleted; this marker stays.
    val ended: Boolean = false,
    // The server's time of the newest message, and who sent it, for the unread dot.
    val lastMessageAt: Instant,
    val lastMessageBy: String,
) {
    fun hasPerson(uid: String): Boolean = people.any { person -> person.uid == uid }

    // The person this user is talking to.
    fun other(uid: String): PodMember = people.first { person -> person.uid != uid }

    // Whether the chat can still be read and written. Otherwise it's gone and its messages should be
    // deleted. group is null when this user can't see the group any more.
    fun isLive(group: Group?, now: Instant): Boolean =
        !ended && group != null && !group.isReadOnly(now) && people.all { person -> group.isMember(person.uid) }

    // Why this user can't send a message now, or null if they can.
    fun sendProblem(uid: String, group: Group?, now: Instant): ChatProblem? = when {
        !hasPerson(uid) -> ChatProblem.NOT_IN_CHAT
        !isLive(group, now) -> ChatProblem.GONE
        uid == startedBy && !answered -> ChatProblem.WAITING_FOR_REPLY
        else -> null
    }

    // The chat after this user sends a message at the given time. The other person's first message
    // answers it.
    fun withMessage(authorUid: String, at: Instant): PrivateChat = copy(
        answered = answered || authorUid != startedBy,
        lastMessageAt = at,
        lastMessageBy = authorUid,
    )

    // Whether the other person wrote something this user hasn't seen. lastReadAt is null until they open it.
    fun hasUnread(uid: String, lastReadAt: Instant?): Boolean =
        lastMessageBy != uid && (lastReadAt == null || lastMessageAt > lastReadAt)
}

// One chat per pair of people in each group, so its id comes from them. Uids are sorted, so both
// people get the same id.
fun privateChatId(groupId: String, uid: String, otherUid: String): String {
    val first = minOf(uid, otherUid)
    val second = maxOf(uid, otherUid)
    return groupId + "_" + first + "_" + second
}

// Why this user can't start a private chat with otherUid in this group now, or null if they can.
// existing is the chat they already have there, or the marker of an ended one.
fun Group.startChatProblem(uid: String, otherUid: String, existing: PrivateChat?, now: Instant): ChatProblem? = when {
    uid == otherUid -> ChatProblem.NOT_IN_CHAT
    isReadOnly(now) || !isMember(uid) || !isMember(otherUid) -> ChatProblem.GONE
    existing != null && existing.ended -> ChatProblem.ENDED
    existing != null -> ChatProblem.ALREADY_STARTED
    else -> null
}

// A new chat, as it's saved with its first message. Both people's names are the ones in the group.
fun Group.newPrivateChat(uid: String, otherUid: String, now: Instant): PrivateChat = PrivateChat(
    id = privateChatId(id, uid, otherUid),
    groupId = id,
    people = members.filter { member -> member.uid == uid || member.uid == otherUid }.sortedBy { member -> member.uid },
    startedBy = uid,
    answered = false,
    expiresAt = archivesAt,
    lastMessageAt = now,
    lastMessageBy = uid,
)

enum class ChatProblem {
    // The user isn't one of the two people, or tried to message themselves.
    NOT_IN_CHAT,

    // Someone left the group, or the group was disbanded or became read-only.
    GONE,

    // Ended earlier, so the same two can't start another one in this group.
    ENDED,
    ALREADY_STARTED,
    WAITING_FOR_REPLY,
    BAD_MESSAGE,
    NOT_FOUND,
}

class ChatActionException(val problem: ChatProblem) : Exception("Private chat action refused: $problem")

// A report of a private message. The chat is deleted later, so the report keeps the message's text.
data class ChatMessageReport(
    val chatId: String,
    val messageId: String,
    val reporterUid: String,
    val targetUid: String,
    val text: String,
    val reason: ReportReason,
)
