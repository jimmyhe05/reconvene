package com.reconvene.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.reconvene.data.model.MessageStatus
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
abstract class ChatDao {
    @Query("SELECT * FROM chats ORDER BY lastMessageAt DESC")
    abstract fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE id = :id")
    abstract fun observeById(id: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE id = :id")
    abstract suspend fun getById(id: String): ChatEntity?

    @Upsert
    abstract suspend fun upsertAll(chats: List<ChatEntity>)

    @Query("UPDATE chats SET lastReadAt = :at WHERE id = :id")
    abstract suspend fun setLastRead(id: String, at: Instant)

    // Oldest first, the way a chat reads. The id breaks ties between messages sent the same millisecond.
    @Query("SELECT * FROM chat_messages WHERE chatId = :chatId ORDER BY sentAt, id")
    abstract fun observeMessages(chatId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE id = :id")
    abstract suspend fun getMessage(id: String): ChatMessageEntity?

    @Upsert
    abstract suspend fun upsertMessages(messages: List<ChatMessageEntity>)

    @Query("UPDATE chat_messages SET status = :status WHERE id = :id")
    abstract suspend fun setMessageStatus(id: String, status: MessageStatus)

    @Query("DELETE FROM chat_messages WHERE chatId = :chatId")
    abstract suspend fun deleteMessagesOf(chatId: String)

    @Query("DELETE FROM chats WHERE id NOT IN (:keep)")
    protected abstract suspend fun deleteChatsExcept(keep: List<String>)

    @Query("DELETE FROM chat_messages WHERE chatId NOT IN (:keep)")
    protected abstract suspend fun deleteMessagesOutside(keep: List<String>)

    // Drops the chats the server no longer lists for the user, with their messages.
    @Transaction
    open suspend fun keepOnly(ids: List<String>) {
        deleteChatsExcept(ids)
        deleteMessagesOutside(ids)
    }

    @Query("DELETE FROM chats")
    protected abstract suspend fun deleteAllChats()

    @Query("DELETE FROM chat_messages")
    protected abstract suspend fun deleteAllMessages()

    // On sign-out, so the next person on the device can't read this user's chats.
    @Transaction
    open suspend fun clear() {
        deleteAllMessages()
        deleteAllChats()
    }
}
