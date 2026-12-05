package com.reconvene.data.repository

import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PrivateChat
import com.reconvene.data.model.ReportReason
import kotlinx.coroutines.flow.Flow

// A chat as the screens list it. A chat that isn't live is gone: it isn't shown, but its marker still
// stops the same two people starting another in that group.
data class ListedChat(val chat: PrivateChat, val isLive: Boolean, val unread: Boolean)

interface PrivateChatRepository {
    // From Room: every chat the user is in, ended markers included, newest message first.
    fun observeChats(uid: String): Flow<List<ListedChat>>

    fun observeChat(chatId: String): Flow<PrivateChat?>

    // From Room, oldest first, including the user's own messages still sending or failed.
    fun observeMessages(chatId: String): Flow<List<GroupMessage>>

    // These keep Room matching the server until the caller is cancelled. syncChats also deletes the
    // messages of every chat that's gone. They throw if the server can't be read.
    suspend fun syncChats(uid: String)

    suspend fun syncMessages(chatId: String)

    // Starts a chat with otherUid in the group, with its first message, and returns the chat's id.
    // The message shows at once as sending. Throws ChatActionException when it can't be started.
    suspend fun start(groupId: String, uid: String, otherUid: String, text: String): String

    // Shows at once as sending. Throws ChatActionException when the user can't send now.
    suspend fun send(chatId: String, uid: String, text: String)

    suspend fun retry(messageId: String)

    // Ends the chat for both people and deletes its messages.
    suspend fun end(chatId: String)

    // Ends every chat the user has with otherUid, for a block.
    suspend fun endChatsWith(uid: String, otherUid: String)

    suspend fun report(chatId: String, messageId: String, reporterUid: String, reason: ReportReason)

    // Everything in the chat so far counts as seen.
    suspend fun markRead(chatId: String)

    // Drops every cached chat and message, for sign-out.
    suspend fun clear()
}
