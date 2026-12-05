package com.reconvene.testing

import com.reconvene.data.local.ChatDao
import com.reconvene.data.local.ChatEntity
import com.reconvene.data.local.ChatMessageEntity
import com.reconvene.data.model.MessageStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Instant

// An in-memory stand-in for Room's ChatDao, so OfflineFirstChatRepository runs in unit tests.
class FakeChatDao : ChatDao() {
    private val chats = MutableStateFlow<Map<String, ChatEntity>>(emptyMap())
    private val messages = MutableStateFlow<Map<String, ChatMessageEntity>>(emptyMap())

    override fun observeAll(): Flow<List<ChatEntity>> =
        chats.map { all -> all.values.sortedByDescending { chat -> chat.lastMessageAt } }

    override fun observeById(id: String): Flow<ChatEntity?> = chats.map { all -> all[id] }

    override suspend fun getById(id: String): ChatEntity? = chats.value[id]

    override suspend fun upsertAll(chats: List<ChatEntity>) {
        this.chats.update { all -> all + chats.associateBy { chat -> chat.id } }
    }

    override suspend fun setLastRead(id: String, at: Instant) {
        chats.update { all ->
            val chat = all[id]
            if (chat == null) all else all + (id to chat.copy(lastReadAt = at))
        }
    }

    override fun observeMessages(chatId: String): Flow<List<ChatMessageEntity>> = messages.map { all ->
        all.values.filter { message -> message.chatId == chatId }.sortedWith(compareBy({ message -> message.sentAt }, { message -> message.id }))
    }

    override suspend fun getMessage(id: String): ChatMessageEntity? = messages.value[id]

    override suspend fun upsertMessages(messages: List<ChatMessageEntity>) {
        this.messages.update { all -> all + messages.associateBy { message -> message.id } }
    }

    override suspend fun setMessageStatus(id: String, status: MessageStatus) {
        messages.update { all ->
            val message = all[id]
            if (message == null) all else all + (id to message.copy(status = status))
        }
    }

    override suspend fun deleteMessagesOf(chatId: String) {
        messages.update { all -> all.filterValues { message -> message.chatId != chatId } }
    }

    override suspend fun deleteChatsExcept(keep: List<String>) {
        chats.update { all -> all.filterKeys { id -> id in keep } }
    }

    override suspend fun deleteMessagesOutside(keep: List<String>) {
        messages.update { all -> all.filterValues { message -> message.chatId in keep } }
    }

    override suspend fun deleteAllChats() {
        chats.value = emptyMap()
    }

    override suspend fun deleteAllMessages() {
        messages.value = emptyMap()
    }
}
