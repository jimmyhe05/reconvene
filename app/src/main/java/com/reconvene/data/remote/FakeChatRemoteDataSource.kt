package com.reconvene.data.remote

import com.reconvene.data.model.ChatActionException
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.ChatProblem
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PrivateChat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Clock

// Private chats kept in memory, for builds without Firebase. It checks writes against the groups the
// way the server would (except blocks), so the screens can show refusals. Nothing survives a restart.
class FakeChatRemoteDataSource(
    private val groups: GroupRemoteDataSource,
    private val clock: Clock,
    private val delayMillis: Long = 300,
) : ChatRemoteDataSource {

    private val chats = MutableStateFlow<Map<String, PrivateChat>>(emptyMap())
    private val messages = MutableStateFlow<List<GroupMessage>>(emptyList())

    // Reports go nowhere without a server; kept so tests can see them.
    val reports = mutableListOf<ChatMessageReport>()

    override fun observeChats(uid: String): Flow<List<PrivateChat>> =
        chats.map { all -> all.values.filter { chat -> chat.hasPerson(uid) } }

    override fun observeMessages(chatId: String): Flow<List<GroupMessage>> =
        messages.map { all -> all.filter { message -> message.groupId == chatId }.sortedBy { message -> message.sentAt } }

    override suspend fun start(chat: PrivateChat, first: GroupMessage) {
        delay(delayMillis)
        val group = groups.fetchGroup(chat.groupId)
        val existing = chats.value[chat.id]
        if (existing != null) {
            // A retry of a start that landed.
            if (messages.value.any { message -> message.id == first.id }) return
            throw ChatActionException(if (existing.ended) ChatProblem.ENDED else ChatProblem.ALREADY_STARTED)
        }
        if (!chat.isLive(group, clock.instant())) throw ChatActionException(ChatProblem.GONE)
        val now = clock.instant()
        chats.update { all -> all + (chat.id to chat.copy(lastMessageAt = now)) }
        save(first.copy(sentAt = now))
    }

    override suspend fun send(chat: PrivateChat, message: GroupMessage) {
        delay(delayMillis)
        if (messages.value.any { sent -> sent.id == message.id }) return
        val latest = chats.value[chat.id] ?: throw ChatActionException(ChatProblem.NOT_FOUND)
        val now = clock.instant()
        latest.sendProblem(message.authorUid, groups.fetchGroup(latest.groupId), now)?.let { problem ->
            throw ChatActionException(problem)
        }
        chats.update { all -> all + (chat.id to latest.withMessage(message.authorUid, now)) }
        save(message.copy(sentAt = now))
    }

    override suspend fun end(chatId: String) {
        chats.update { all ->
            val chat = all[chatId]
            if (chat == null) all else all + (chatId to chat.copy(ended = true))
        }
    }

    override suspend fun deleteMessages(chatId: String) {
        messages.update { all -> all.filterNot { message -> message.groupId == chatId } }
    }

    override suspend fun report(report: ChatMessageReport) {
        delay(delayMillis)
        if (reports.none { earlier -> earlier.messageId == report.messageId && earlier.reporterUid == report.reporterUid }) {
            reports += report
        }
    }

    private fun save(message: GroupMessage) {
        val sent = message.copy(status = MessageStatus.SENT)
        messages.update { all -> all.filterNot { earlier -> earlier.id == sent.id } + sent }
    }
}
