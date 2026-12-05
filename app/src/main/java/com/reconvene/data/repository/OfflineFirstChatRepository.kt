package com.reconvene.data.repository

import com.reconvene.data.local.ChatDao
import com.reconvene.data.local.GroupDao
import com.reconvene.data.local.toChat
import com.reconvene.data.local.toChatMessageEntity
import com.reconvene.data.local.toEntity
import com.reconvene.data.local.toGroup
import com.reconvene.data.local.toMessage
import com.reconvene.data.model.ChatActionException
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.ChatProblem
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MESSAGE_MAX
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PrivateChat
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.newPrivateChat
import com.reconvene.data.model.privateChatId
import com.reconvene.data.model.startChatProblem
import com.reconvene.data.remote.ChatRemoteDataSource
import com.reconvene.data.remote.GroupRemoteDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.util.UUID

class OfflineFirstChatRepository(
    private val chatDao: ChatDao,
    private val groupDao: GroupDao,
    private val remote: ChatRemoteDataSource,
    private val groups: GroupRemoteDataSource,
    private val clock: Clock,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : PrivateChatRepository {

    // A group the user isn't in any more is gone from Room, so its chats aren't live.
    override fun observeChats(uid: String): Flow<List<ListedChat>> =
        combine(chatDao.observeAll(), groupDao.observeAll()) { chats, cachedGroups ->
            val byId = cachedGroups.associate { entity -> entity.id to entity.toGroup() }
            val now = now()
            chats.map { entity ->
                val chat = entity.toChat()
                ListedChat(chat, chat.isLive(byId[chat.groupId], now), chat.hasUnread(uid, entity.lastReadAt))
            }
        }

    override fun observeChat(chatId: String): Flow<PrivateChat?> =
        chatDao.observeById(chatId).map { entity -> entity?.toChat() }

    override fun observeMessages(chatId: String): Flow<List<GroupMessage>> =
        chatDao.observeMessages(chatId).map { messages -> messages.map { entity -> entity.toMessage() } }

    // Runs again when the user's groups change, since someone leaving ends a chat without changing it.
    override suspend fun syncChats(uid: String) {
        combine(remote.observeChats(uid), groupDao.observeAll()) { chats, _ -> chats }.collect { chats ->
            val saved = chats.map { chat ->
                val cached = chatDao.getById(chat.id)
                var cleaned = cached?.cleaned ?: false
                // Tried again on the next update or the next time the app opens, until the server agrees.
                if (!cleaned && isGone(chat)) cleaned = deleteMessages(chat.id)
                chat.toEntity(lastReadAt = cached?.lastReadAt, cleaned = cleaned)
            }
            chatDao.upsertAll(saved)
            chatDao.keepOnly(chats.map { chat -> chat.id })
        }
    }

    // Upserts only, so the user's failed messages, which the server never got, stay until retried.
    override suspend fun syncMessages(chatId: String) {
        remote.observeMessages(chatId).collect { messages ->
            chatDao.upsertMessages(messages.map { message -> message.toChatMessageEntity() })
        }
    }

    override suspend fun start(groupId: String, uid: String, otherUid: String, text: String): String {
        val trimmed = checkedText(text)
        val group = groupDao.getById(groupId)?.toGroup() ?: throw ChatActionException(ChatProblem.GONE)
        val existing = chatDao.getById(privateChatId(groupId, uid, otherUid))?.toChat()
        group.startChatProblem(uid, otherUid, existing, now())?.let { problem -> throw ChatActionException(problem) }
        val chat = group.newPrivateChat(uid, otherUid, now())
        val message = newMessage(chat, uid, trimmed)
        chatDao.upsertAll(listOf(chat.toEntity(lastReadAt = null, cleaned = false)))
        chatDao.upsertMessages(listOf(message.toChatMessageEntity()))
        deliver(chat, message)
        return chat.id
    }

    override suspend fun send(chatId: String, uid: String, text: String) {
        val trimmed = checkedText(text)
        val cached = chatDao.getById(chatId) ?: throw ChatActionException(ChatProblem.NOT_FOUND)
        val chat = cached.toChat()
        val group = groupDao.getById(chat.groupId)?.toGroup()
        chat.sendProblem(uid, group, now())?.let { problem -> throw ChatActionException(problem) }
        val message = newMessage(chat, uid, trimmed)
        // The chat moves on at once, so whoever started it waits for an answer straight away. lastReadAt
        // stays a server time, as markRead sets it, so the phone's clock can't hide a reply.
        chatDao.upsertAll(listOf(chat.withMessage(uid, message.sentAt).toEntity(lastReadAt = cached.lastReadAt, cleaned = false)))
        chatDao.upsertMessages(listOf(message.toChatMessageEntity()))
        deliver(chat, message)
    }

    // Sends the same id again, so a message the server got after all isn't doubled.
    override suspend fun retry(messageId: String) {
        val message = chatDao.getMessage(messageId)?.toMessage() ?: return
        if (message.status != MessageStatus.FAILED) return
        val chat = chatDao.getById(message.groupId)?.toChat() ?: return
        chatDao.setMessageStatus(messageId, MessageStatus.SENDING)
        deliver(chat, message.copy(status = MessageStatus.SENDING))
    }

    override suspend fun end(chatId: String) {
        val cached = chatDao.getById(chatId) ?: return
        if (!cached.ended) remote.end(chatId)
        chatDao.upsertAll(listOf(cached.copy(ended = true)))
        if (!cached.cleaned) {
            val cleaned = deleteMessages(chatId)
            chatDao.upsertAll(listOf(cached.copy(ended = true, cleaned = cleaned)))
        }
    }

    override suspend fun endChatsWith(uid: String, otherUid: String) {
        val chats = chatDao.observeAll().first()
        for (entity in chats) {
            val chat = entity.toChat()
            if (chat.hasPerson(uid) && chat.hasPerson(otherUid)) end(chat.id)
        }
    }

    override suspend fun report(chatId: String, messageId: String, reporterUid: String, reason: ReportReason) {
        val message = chatDao.getMessage(messageId) ?: throw ChatActionException(ChatProblem.NOT_FOUND)
        remote.report(ChatMessageReport(chatId, messageId, reporterUid, message.authorUid, message.text, reason))
    }

    override suspend fun markRead(chatId: String) {
        val cached = chatDao.getById(chatId) ?: return
        chatDao.setLastRead(chatId, cached.lastMessageAt)
    }

    override suspend fun clear() = chatDao.clear()

    private fun now(): Instant = clock.instant()

    private fun checkedText(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MESSAGE_MAX) throw ChatActionException(ChatProblem.BAD_MESSAGE)
        return trimmed
    }

    private fun newMessage(chat: PrivateChat, uid: String, text: String) = GroupMessage(
        id = newId(),
        groupId = chat.id,
        authorUid = uid,
        authorName = chat.people.first { person -> person.uid == uid }.name,
        text = text,
        sentAt = now(),
        status = MessageStatus.SENDING,
    )

    // Whoever started a chat can't send again until it's answered, so their unanswered message is
    // always the one that starts it.
    private suspend fun deliver(chat: PrivateChat, message: GroupMessage) {
        try {
            if (!chat.answered && message.authorUid == chat.startedBy) {
                remote.start(chat, message)
            } else {
                remote.send(chat, message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            chatDao.setMessageStatus(message.id, MessageStatus.FAILED)
            return
        }
        chatDao.setMessageStatus(message.id, MessageStatus.SENT)
    }

    // Gone when it was ended, or when the group says either person has left or it's closed. When the
    // group isn't cached, the server decides; if it can't be reached, the chat is left for next time.
    private suspend fun isGone(chat: PrivateChat): Boolean {
        if (chat.ended) return true
        val group: Group? = try {
            groupDao.getById(chat.groupId)?.toGroup() ?: groups.fetchGroup(chat.groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        }
        return !chat.isLive(group, now())
    }

    // Deletes the chat's messages here at once, and says whether the server's were deleted too. Nothing
    // else deletes them there, so a chat stays marked as not cleaned until this succeeds.
    private suspend fun deleteMessages(chatId: String): Boolean {
        chatDao.deleteMessagesOf(chatId)
        return try {
            remote.deleteMessages(chatId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
}
