package com.reconvene.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.reconvene.data.model.MessageStatus
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    // Oldest first, the way a chat reads. The id breaks ties between messages sent the same millisecond.
    @Query("SELECT * FROM messages WHERE groupId = :groupId ORDER BY sentAt, id")
    fun observeForGroup(groupId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: String): MessageEntity?

    @Upsert
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: MessageStatus)

    // Each author's newest message in each group, counting only messages the server has, so every time
    // is the server's.
    @Query("SELECT groupId, authorUid, MAX(sentAt) AS sentAt FROM messages WHERE status = 'SENT' GROUP BY groupId, authorUid")
    fun observeNewestByAuthor(): Flow<List<NewestByAuthor>>

    // Drops messages the server no longer has. Ones still sending or that failed were never there.
    @Query("DELETE FROM messages WHERE groupId = :groupId AND status = 'SENT' AND sentAt >= :since AND id NOT IN (:keep)")
    suspend fun deleteSentOutside(groupId: String, since: Instant, keep: List<String>)

    @Query("DELETE FROM messages WHERE groupId = :groupId")
    suspend fun deleteForGroup(groupId: String)
}
