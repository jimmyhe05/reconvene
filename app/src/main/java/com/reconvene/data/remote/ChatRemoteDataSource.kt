package com.reconvene.data.remote

import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PrivateChat
import kotlinx.coroutines.flow.Flow

// Private chats on the server. The server checks every write again (firebase/firestore.rules).
interface ChatRemoteDataSource {
    // The user's chats, live until the collector stops, including ended ones and ones whose group is
    // gone, so the repository can tidy them up.
    fun observeChats(uid: String): Flow<List<PrivateChat>>

    // The latest messages, oldest first, live. A message the server doesn't have yet comes back as SENDING.
    fun observeMessages(chatId: String): Flow<List<GroupMessage>>

    // The chat and its first message in one write. Returns once the server has them. While offline it
    // waits, and the write stays queued even if the caller stops waiting.
    suspend fun start(chat: PrivateChat, first: GroupMessage)

    // The message and the stamp it puts on the chat in one write. Waits like start.
    suspend fun send(chat: PrivateChat, message: GroupMessage)

    // Queued at once; doesn't wait for the server. Ending twice does nothing.
    suspend fun end(chatId: String)

    // Deletes the messages of a chat that's gone. Throws if the server can't be read.
    suspend fun deleteMessages(chatId: String)

    // Needs the network. Reporting the same message twice does nothing the second time.
    suspend fun report(report: ChatMessageReport)
}
