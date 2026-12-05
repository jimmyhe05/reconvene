package com.reconvene.ui.chat

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.privateChatId
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.testing.FakeChatDao
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.TestAuthRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class PrivateChatViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("America/New_York")
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 17, 10, 0, 0, 0, zone).toInstant(), zone)

    // The sample groups are built around LOCAL_USER: a member of g1 with Maya, invited to g2.
    private val maya = "sample-maya"
    private val chatId = privateChatId("g1", LOCAL_USER.uid, maya)

    private val groupRemote = FakeGroupRemoteDataSource(clock, delayMillis = 0)
    private val chatRemote = FakeChatRemoteDataSource(groupRemote, clock, delayMillis = 0)
    private val messageDao = FakeMessageDao()
    private val groupDao = FakeGroupDao(messageDao)
    private val groups = OfflineFirstGroupRepository(groupDao, messageDao, GroupTestPodDao(), groupRemote, clock)
    private var ids = 0
    private val chats = OfflineFirstChatRepository(FakeChatDao(), groupDao, chatRemote, groupRemote, clock) { "m${++ids}" }

    private fun TestScope.viewModel(groupId: String = "g1", otherUid: String = maya): PrivateChatViewModel {
        val viewModel = PrivateChatViewModel(groupId, otherUid, chats, groups, TestAuthRepository(LOCAL_USER), clock, retryDelayMillis = 0)
        // uiState only updates while something collects it, as the screen does.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        return viewModel
    }

    private fun PrivateChatViewModel.content() = uiState.value as PrivateChatUiState.Content

    private fun texts(viewModel: PrivateChatViewModel) = viewModel.content().messages.map { message -> message.text }

    @Test
    fun aNewChatShowsWhoItsWithAndNothingYet() = runTest {
        val viewModel = viewModel()

        val content = viewModel.content()
        assertEquals("Maya", content.other.name)
        assertEquals("Algorithms study group", content.groupName)
        assertFalse(content.started)
        assertFalse(content.waitingForReply)
        assertTrue(content.messages.isEmpty())
    }

    @Test
    fun theFirstMessageStartsTheChatAndThenItWaitsForMaya() = runTest {
        val viewModel = viewModel()

        viewModel.send("Want to compare notes?")

        assertEquals(listOf("Want to compare notes?"), texts(viewModel))
        assertTrue(viewModel.content().started)
        assertTrue(viewModel.content().waitingForReply)

        viewModel.send("Hello?")
        assertEquals(ChatNotice.WAITING, viewModel.notice.value)
        assertEquals(1, texts(viewModel).size)
    }

    @Test
    fun mayasReplyShowsAndLetsTheViewerWriteAgain() = runTest {
        val viewModel = viewModel()
        viewModel.send("Want to compare notes?")

        chatRemote.send(chats.observeChat(chatId).first()!!, GroupMessage("reply", chatId, maya, "Maya", "Sure", clock.instant()))

        assertEquals(listOf("Want to compare notes?", "Sure"), texts(viewModel))
        assertFalse(viewModel.content().waitingForReply)
        // Seen, since the chat is open.
        assertFalse(chats.observeChats(LOCAL_USER.uid).first().single().unread)
    }

    @Test
    fun someoneOutsideTheGroupOrInvitedIsNotOffered() = runTest {
        assertEquals(PrivateChatUiState.Gone, viewModel(otherUid = "sample-theo").uiState.value)
        assertEquals(PrivateChatUiState.Gone, viewModel(groupId = "g2", otherUid = "sample-theo").uiState.value)
    }

    @Test
    fun endingClosesTheScreenAndTheChatIsGone() = runTest {
        val viewModel = viewModel()
        viewModel.send("Want to compare notes?")

        viewModel.end()

        assertTrue(viewModel.closed.value)
        assertEquals(PrivateChatUiState.Gone, viewModel.uiState.value)
        assertTrue(chatRemote.observeMessages(chatId).first().isEmpty())
    }

    @Test
    fun blockingEndsTheChatAndBlocksMaya() = runTest {
        val viewModel = viewModel()
        viewModel.send("Want to compare notes?")

        viewModel.block()

        assertTrue(viewModel.closed.value)
        assertEquals(setOf(maya), groups.observeBlocked(LOCAL_USER.uid).first())
        assertTrue(chats.observeChat(chatId).first()!!.ended)
    }

    @Test
    fun reportingKeepsTheMessagesText() = runTest {
        val viewModel = viewModel()
        viewModel.send("Want to compare notes?")
        chatRemote.send(chats.observeChat(chatId).first()!!, GroupMessage("reply", chatId, maya, "Maya", "Go away", clock.instant()))

        viewModel.report("reply", ReportReason.HARASSMENT)

        assertEquals(ChatNotice.REPORTED, viewModel.notice.value)
        assertEquals("Go away", chatRemote.reports.single().text)
    }
}
