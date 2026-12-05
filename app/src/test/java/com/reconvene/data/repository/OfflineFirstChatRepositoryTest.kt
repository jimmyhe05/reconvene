package com.reconvene.data.repository

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.local.toEntity
import com.reconvene.data.model.ChatActionException
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.ChatProblem
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PrivateChat
import com.reconvene.data.model.ReportReason
import com.reconvene.data.remote.ChatRemoteDataSource
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.remote.sampleGroups
import com.reconvene.testing.FakeChatDao
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineFirstChatRepositoryTest {

    private val zone = ZoneId.of("America/New_York")
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 16, 10, 0, 0, 0, zone).toInstant(), zone)

    // In the sample group g1 with Maya, Jordan and Sam. Theo's group g2 has only invited them.
    private val you = LOCAL_USER.uid
    private val maya = "sample-maya"
    private val theo = "sample-theo"

    private val groupRemote = FakeGroupRemoteDataSource(clock, delayMillis = 0)
    private val remote = FlakyChatRemote(FakeChatRemoteDataSource(groupRemote, clock, delayMillis = 0))
    private val chatDao = FakeChatDao()
    private val groupDao = FakeGroupDao(FakeMessageDao())
    private var ids = 0
    private val repository = OfflineFirstChatRepository(chatDao, groupDao, remote, groupRemote, clock) { "m${++ids}" }

    private suspend fun cacheGroups() {
        groupDao.upsertAll(sampleGroups(clock).map { group -> group.toEntity() })
    }

    // Keeps the chats synced for the rest of the test, the way an open screen would.
    private fun TestScope.syncChats() {
        backgroundScope.launch { repository.syncChats(you) }
        runCurrent()
    }

    private suspend fun refusal(block: suspend () -> Unit): ChatProblem? =
        (runCatching { block() }.exceptionOrNull() as? ChatActionException)?.problem

    private suspend fun messages(chatId: String) = repository.observeMessages(chatId).first()

    private suspend fun listed(chatId: String) = repository.observeChats(you).first().first { listed -> listed.chat.id == chatId }

    @Test
    fun startingSendsTheFirstMessageAndThenWaitsForAnAnswer() = runTest {
        cacheGroups()

        val id = repository.start("g1", you, maya, "  Want to compare notes? ")

        assertEquals("g1_${minOf(you, maya)}_${maxOf(you, maya)}", id)
        assertEquals(listOf("Want to compare notes?"), messages(id).map { message -> message.text })
        assertEquals(MessageStatus.SENT, messages(id).single().status)
        assertEquals(ChatProblem.WAITING_FOR_REPLY, refusal { repository.send(id, you, "Hello?") })
        assertEquals(1, messages(id).size)
    }

    @Test
    fun onceTheOtherPersonAnswersBothWriteFreely() = runTest {
        cacheGroups()
        val id = repository.start("g1", you, maya, "Want to compare notes?")

        repository.send(id, maya, "Sure")
        repository.send(id, you, "Great")

        assertEquals(listOf("Want to compare notes?", "Sure", "Great"), messages(id).map { message -> message.text })
        assertTrue(repository.observeChat(id).first()!!.answered)
    }

    @Test
    fun onlyOnceWithSomeoneInTheSameOpenGroup() = runTest {
        cacheGroups()

        assertEquals(ChatProblem.GONE, refusal { repository.start("g1", you, theo, "Hi") })
        assertEquals(ChatProblem.GONE, refusal { repository.start("g2", you, theo, "Hi") })
        assertEquals(ChatProblem.BAD_MESSAGE, refusal { repository.start("g1", you, maya, "   ") })

        repository.start("g1", you, maya, "Hi")
        assertEquals(ChatProblem.ALREADY_STARTED, refusal { repository.start("g1", maya, you, "Hi") })
    }

    @Test
    fun newMessagesFromTheOtherPersonAreUnreadUntilOpened() = runTest {
        cacheGroups()
        syncChats()
        val id = repository.start("g1", you, maya, "Hi")
        runCurrent()
        assertFalse(listed(id).unread)

        remote.inner.send(repository.observeChat(id).first()!!, reply(id))
        runCurrent()
        assertTrue(listed(id).unread)
        assertTrue(listed(id).isLive)

        repository.markRead(id)
        assertFalse(listed(id).unread)
    }

    @Test
    fun endingDeletesTheMessagesAndKeepsOnlyAMarker() = runTest {
        cacheGroups()
        syncChats()
        val id = repository.start("g1", you, maya, "Hi")

        repository.end(id)
        runCurrent()

        assertTrue(messages(id).isEmpty())
        assertTrue(remote.inner.observeMessages(id).first().isEmpty())
        assertTrue(repository.observeChat(id).first()!!.ended)
        assertFalse(listed(id).isLive)
        assertEquals(ChatProblem.ENDED, refusal { repository.start("g1", you, maya, "Hi again") })
    }

    @Test
    fun aChatIsDeletedOnceEitherPersonLeavesTheGroup() = runTest {
        cacheGroups()
        syncChats()
        val id = repository.start("g1", you, maya, "Hi")

        val g1 = sampleGroups(clock).first { group -> group.id == "g1" }
        groupDao.upsertAll(listOf(g1.withoutMember(maya).toEntity()))
        runCurrent()

        assertFalse(listed(id).isLive)
        assertTrue(messages(id).isEmpty())
        assertTrue(remote.inner.observeMessages(id).first().isEmpty())
    }

    @Test
    fun blockingEndsEveryChatWithThatPerson() = runTest {
        cacheGroups()
        val id = repository.start("g1", you, maya, "Hi")

        repository.endChatsWith(you, maya)

        assertTrue(repository.observeChat(id).first()!!.ended)
        assertTrue(messages(id).isEmpty())
    }

    @Test
    fun aReportKeepsTheMessagesText() = runTest {
        cacheGroups()
        val id = repository.start("g1", you, maya, "Hi")
        remote.inner.send(repository.observeChat(id).first()!!, reply(id))
        backgroundScope.launch { repository.syncMessages(id) }
        runCurrent()

        repository.report(id, "reply", you, ReportReason.HARASSMENT)

        assertEquals(listOf(ChatMessageReport(id, "reply", you, maya, "Go away", ReportReason.HARASSMENT)), remote.inner.reports)
    }

    @Test
    fun aMessageTheServerRefusedCanBeSentAgain() = runTest {
        cacheGroups()
        remote.failNext = true
        val id = repository.start("g1", you, maya, "Hi")
        assertEquals(MessageStatus.FAILED, messages(id).single().status)

        repository.retry(messages(id).single().id)

        assertEquals(MessageStatus.SENT, messages(id).single().status)
        assertEquals(1, remote.inner.observeMessages(id).first().size)
    }

    // Nothing else deletes them on the server, so the next sync tries again.
    @Test
    fun messagesTheServerCouldntDeleteAreDeletedOnTheNextSync() = runTest {
        cacheGroups()
        val id = repository.start("g1", you, maya, "Hi")
        remote.failNextDelete = true

        repository.end(id)
        assertTrue(messages(id).isEmpty())
        assertEquals(1, remote.inner.observeMessages(id).first().size)

        syncChats()

        assertTrue(remote.inner.observeMessages(id).first().isEmpty())
    }

    private fun reply(chatId: String) = GroupMessage("reply", chatId, maya, "Maya", "Go away", clock.instant())
}

// Fails the next start, send or delete once, as if the server refused it or couldn't be reached.
private class FlakyChatRemote(val inner: FakeChatRemoteDataSource) : ChatRemoteDataSource by inner {
    var failNext = false
    var failNextDelete = false

    override suspend fun deleteMessages(chatId: String) {
        if (failNextDelete) {
            failNextDelete = false
            throw IllegalStateException("offline")
        }
        inner.deleteMessages(chatId)
    }

    override suspend fun start(chat: PrivateChat, first: GroupMessage) {
        if (failNext) {
            failNext = false
            throw IllegalStateException("refused")
        }
        inner.start(chat, first)
    }

    override suspend fun send(chat: PrivateChat, message: GroupMessage) {
        if (failNext) {
            failNext = false
            throw IllegalStateException("refused")
        }
        inner.send(chat, message)
    }
}
