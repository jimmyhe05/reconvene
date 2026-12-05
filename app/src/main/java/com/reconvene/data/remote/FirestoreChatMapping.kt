package com.reconvene.data.remote

import com.google.firebase.firestore.FieldValue
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PrivateChat
import java.time.Instant
import java.util.Date

// Private chats: chats/{chatId}, with their messages in chats/{chatId}/messages/{messageId}.
const val CHATS_COLLECTION = "chats"

// Field names in a chat document. firebase/firestore.rules checks the same names.
object ChatFields {
    const val GROUP_ID = "groupId"

    // Uid to name in the group, for both people.
    const val PEOPLE = "people"

    // The two uids, sorted. The app finds a user's chats with array-contains.
    const val ACCESS = "access"
    const val STARTED_BY = "startedBy"
    const val ANSWERED = "answered"
    const val ENDED = "ended"

    // The group's end of semester, for a Firestore TTL policy if the project ever has billing.
    const val EXPIRES_AT = "expiresAt"

    // Set by the server with each message.
    const val LAST_MESSAGE_AT = "lastMessageAt"
    const val LAST_MESSAGE_BY = "lastMessageBy"
}

// A private message has a group message's fields (MessageFields) and this one.
object ChatMessageFields {
    const val EXPIRES_AT = "expiresAt"
}

// A report of a private message has a group report's fields (ReportFields) without groupId, and these.
object ChatReportFields {
    const val CHAT_ID = "chatId"

    // The message's text, since the chat is deleted later.
    const val TEXT = "text"
}

// The chat as it's started. The server fills in the time of its first message.
fun PrivateChat.toNewFirestoreChat(): Map<String, Any> = mapOf(
    ChatFields.GROUP_ID to groupId,
    ChatFields.PEOPLE to people.associate { person -> person.uid to person.name },
    ChatFields.ACCESS to people.map { person -> person.uid }.sorted(),
    ChatFields.STARTED_BY to startedBy,
    ChatFields.ANSWERED to answered,
    ChatFields.ENDED to ended,
    ChatFields.EXPIRES_AT to Date.from(expiresAt),
    ChatFields.LAST_MESSAGE_AT to FieldValue.serverTimestamp(),
    ChatFields.LAST_MESSAGE_BY to lastMessageBy,
)

// What a message from authorUid changes on the chat. answered is included only when this message is
// the other person's first.
fun PrivateChat.stampFor(authorUid: String): Map<String, Any> {
    val stamp = mutableMapOf<String, Any>(
        ChatFields.LAST_MESSAGE_AT to FieldValue.serverTimestamp(),
        ChatFields.LAST_MESSAGE_BY to authorUid,
    )
    if (!answered && authorUid != startedBy) {
        stamp[ChatFields.ANSWERED] = true
    }
    return stamp
}

fun GroupMessage.toNewFirestoreChatMessage(expiresAt: Instant): Map<String, Any> =
    toNewFirestoreMessage() + (ChatMessageFields.EXPIRES_AT to Date.from(expiresAt))

// Returns null for a document missing a field or with the wrong type, or without exactly two people.
fun chatFromFirestore(id: String, data: Map<String, Any?>): PrivateChat? {
    val people = membersOf(data[ChatFields.PEOPLE])?.sortedBy { person -> person.uid } ?: return null
    if (people.size != 2) return null
    return PrivateChat(
        id = id,
        groupId = data[ChatFields.GROUP_ID] as? String ?: return null,
        people = people,
        startedBy = data[ChatFields.STARTED_BY] as? String ?: return null,
        answered = data[ChatFields.ANSWERED] as? Boolean ?: return null,
        expiresAt = instantOf(data[ChatFields.EXPIRES_AT]) ?: return null,
        ended = data[ChatFields.ENDED] as? Boolean ?: return null,
        lastMessageAt = instantOf(data[ChatFields.LAST_MESSAGE_AT]) ?: return null,
        lastMessageBy = data[ChatFields.LAST_MESSAGE_BY] as? String ?: return null,
    )
}

// One report per person per message, like a group report.
val ChatMessageReport.documentId: String get() = "${messageId}_$reporterUid"

fun ChatMessageReport.toNewFirestoreReport(): Map<String, Any> = mapOf(
    ChatReportFields.CHAT_ID to chatId,
    ReportFields.MESSAGE_ID to messageId,
    ReportFields.REPORTER_UID to reporterUid,
    ReportFields.TARGET_UID to targetUid,
    ChatReportFields.TEXT to text,
    ReportFields.REASON to reason.name,
    ReportFields.CREATED_AT to FieldValue.serverTimestamp(),
)
