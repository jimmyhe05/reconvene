package com.reconvene.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PrivateChat
import java.time.Instant

// A private chat the user is in, including the marker of an ended one, so the app knows not to offer
// another. lastReadAt is kept on the phone only, for the unread dot. cleaned is true once the chat
// is gone and its messages were deleted.
@Entity(tableName = "chats", indices = [Index("groupId")])
data class ChatEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val people: List<PodMember>,
    val startedBy: String,
    val answered: Boolean,
    val expiresAt: Instant,
    val ended: Boolean,
    val lastMessageAt: Instant,
    val lastMessageBy: String,
    val lastReadAt: Instant? = null,
    val cleaned: Boolean = false,
)

fun ChatEntity.toChat() = PrivateChat(
    id = id,
    groupId = groupId,
    people = people,
    startedBy = startedBy,
    answered = answered,
    expiresAt = expiresAt,
    ended = ended,
    lastMessageAt = lastMessageAt,
    lastMessageBy = lastMessageBy,
)

fun PrivateChat.toEntity(lastReadAt: Instant?, cleaned: Boolean) = ChatEntity(
    id = id,
    groupId = groupId,
    people = people,
    startedBy = startedBy,
    answered = answered,
    expiresAt = expiresAt,
    ended = ended,
    lastMessageAt = lastMessageAt,
    lastMessageBy = lastMessageBy,
    lastReadAt = lastReadAt,
    cleaned = cleaned,
)

// A private message. Indexed by chat, since every read is one chat's messages.
@Entity(tableName = "chat_messages", indices = [Index("chatId")])
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val authorUid: String,
    val authorName: String,
    val text: String,
    val sentAt: Instant,
    val status: MessageStatus,
)

// A private message uses the group message model, with the chat's id where a group's would be.
fun ChatMessageEntity.toMessage() = GroupMessage(
    id = id,
    groupId = chatId,
    authorUid = authorUid,
    authorName = authorName,
    text = text,
    sentAt = sentAt,
    status = status,
)

fun GroupMessage.toChatMessageEntity() = ChatMessageEntity(
    id = id,
    chatId = groupId,
    authorUid = authorUid,
    authorName = authorName,
    text = text,
    sentAt = sentAt,
    status = status,
)
