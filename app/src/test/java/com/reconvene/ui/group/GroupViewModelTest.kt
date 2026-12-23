package com.reconvene.ui.group

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.ReportReason
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.remote.FakePodRemoteDataSource
import com.reconvene.data.remote.GroupRemoteDataSource
import com.reconvene.data.remote.MessageSnapshot
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.data.repository.OfflineFirstPodRepository
import com.reconvene.testing.FakeChatDao
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.TestAuthRepository
import com.reconvene.ui.create.CreatePodForm
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GroupViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("America/New_York")
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 11, 17, 10, 0, 0, 0, zone).toInstant(), zone)
    private val fake = FakeGroupRemoteDataSource(clock, delayMillis = 0)
    private val remote = ControlledRemote(fake)
    private val messageDao = FakeMessageDao()
    private val podDao = GroupTestPodDao()
    private val groupDao = FakeGroupDao(messageDao)
    private var nextId = 0
    private val repository =
        OfflineFirstGroupRepository(groupDao, messageDao, podDao, remote, clock) { "new-${nextId++}" }

    // Shares the group DAO, so a chat whose group is gone shows as gone.
    private val chatRemote = FakeChatRemoteDataSource(fake, clock, delayMillis = 0)
    private val chats = OfflineFirstChatRepository(FakeChatDao(), groupDao, chatRemote, fake, clock) { "chat-${nextId++}" }

    // Shares the pod DAO, so a pod the group schedules shows up as one of its sessions.
    private val pods = OfflineFirstPodRepository(podDao, FakePodRemoteDataSource(clock), clock)

    // The sample groups are built around LOCAL_USER: a member of g1, invited to g2, host of g3.
    // The Groups tab keeps them in Room while the app runs; here the test does.
    private fun TestScope.viewModel(groupId: String): GroupViewModel {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repository.syncGroups(LOCAL_USER.uid) }
        val viewModel = GroupViewModel(groupId, repository, pods, chats, TestAuthRepository(LOCAL_USER), clock) { "proposal" }
        // uiState only updates while something collects it, as the screen does.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        return viewModel
    }

    private fun GroupViewModel.content() = uiState.value as GroupUiState.Content

    private fun texts(messages: List<GroupMessage>) = messages.map { it.text }

    private val tomorrowAt4 = CreatePodForm(
        building = "CDS",
        meetingPoint = "3rd floor commons",
        day = LocalDate.of(2026, 11, 18),
        startTime = LocalTime.of(16, 0),
        endTime = LocalTime.of(17, 30),
    )

    // As after Android restores the app straight onto this screen: nothing else is syncing groups.
    @Test
    fun theGroupScreenLoadsTheGroupAndItsVotesOnItsOwn() = runTest {
        val viewModel = GroupViewModel("g1", repository, pods, chats, TestAuthRepository(LOCAL_USER), clock) { "proposal" }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        assertEquals("Algorithms study group", viewModel.content().group.name)

        val sam = PodMember("sample-sam", "Sam")
        fake.vote(viewModel.content().group, sam, canCome = true)

        assertEquals(true, viewModel.content().group.proposal?.voteOf(sam.uid))
    }

    @Test
    fun messagesShowOldestFirst() = runTest {
        val viewModel = viewModel("g1")

        val content = viewModel.content()
        assertEquals("Algorithms study group", content.group.name)
        assertEquals(
            listOf(
                "Thanks for coming today. Same time next week?",
                "Works for me. Can someone share the practice set?",
                "Start with problems 3 and 4.",
                "I proposed a time for the next session. Vote in the plan.",
            ),
            texts(content.messages),
        )
    }

    @Test
    fun aGroupYouAreOnlyInvitedToIsGone() = runTest {
        val viewModel = viewModel("g2")

        assertEquals(GroupUiState.Gone, viewModel.uiState.value)
    }

    @Test
    fun sendAddsTheMessageAtTheEnd() = runTest {
        val viewModel = viewModel("g1")

        viewModel.send("  See you there  ")

        val last = viewModel.content().messages.last()
        assertEquals("See you there", last.text)
        assertEquals(LOCAL_USER.uid, last.authorUid)
        assertEquals(MessageStatus.SENT, last.status)
    }

    @Test
    fun aFailedSendCanBeRetried() = runTest {
        val viewModel = viewModel("g1")
        remote.failSends = true

        viewModel.send("Anyone have notes?")
        val failed = viewModel.content().messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)

        remote.failSends = false
        viewModel.retry(failed.id)

        val retried = viewModel.content().messages.last()
        assertEquals(failed.id, retried.id)
        assertEquals(MessageStatus.SENT, retried.status)
    }

    @Test
    fun blockingHidesTheirMessages() = runTest {
        val viewModel = viewModel("g1")

        viewModel.block("sample-maya")

        val content = viewModel.content()
        assertEquals(listOf("Jordan", "Sam"), content.messages.map { it.authorName })
        assertEquals(GroupNotice.BLOCKED, viewModel.notice.value)
        // Saved under the name their messages showed, for the list on Profile.
        assertEquals(listOf(PodMember("sample-maya", "Maya")), repository.observeBlockedPeople(content.viewerUid).first())
    }

    @Test
    fun reportSendsTheReasonAndConfirms() = runTest {
        val viewModel = viewModel("g1")

        viewModel.report("m3", ReportReason.SPAM)

        val report = fake.reports.single()
        assertEquals("sample-sam", report.targetUid)
        assertEquals(ReportReason.SPAM, report.reason)
        assertEquals(GroupNotice.REPORTED, viewModel.notice.value)
    }

    @Test
    fun votingYesCountsYou() = runTest {
        val viewModel = viewModel("g1")
        assertNull(viewModel.content().myVote)
        assertEquals(2, viewModel.content().yesCount)

        viewModel.vote(canCome = true)

        val content = viewModel.content()
        assertEquals(true, content.myVote)
        assertEquals(3, content.yesCount)
        assertFalse(content.isBusy)
    }

    @Test
    fun hostSchedulesOnceTwoCanCome() = runTest {
        val viewModel = viewModel("g3")
        viewModel.propose(tomorrowAt4)
        assertEquals(GroupNotice.PROPOSED, viewModel.notice.value)
        // Proposing counts the host as coming, which is one.
        assertEquals(1, viewModel.content().yesCount)
        assertFalse(viewModel.content().canSchedule)

        repository.vote("g3", PodMember("sample-noah", "Noah"), canCome = true)
        assertTrue(viewModel.content().canSchedule)
        viewModel.schedule()

        assertEquals(GroupNotice.SCHEDULED, viewModel.notice.value)
        assertNull(viewModel.content().proposal)
        val pod = requireNotNull(podDao.getById("proposal"))
        assertEquals("Deep work crew", pod.title)
        // It stays on the group's Plan as an upcoming session.
        assertEquals(listOf("proposal"), viewModel.content().sessions.map { it.id })
    }

    @Test
    fun aRefusalShowsWhy() = runTest {
        // Maya hosts g1, so LOCAL_USER can't schedule it.
        val viewModel = viewModel("g1")

        viewModel.schedule()

        assertEquals(GroupNotice.NOT_HOST, viewModel.notice.value)
        assertNotNull(viewModel.content().proposal)
    }

    @Test
    fun aMemberLeavesAndTheScreenCloses() = runTest {
        val viewModel = viewModel("g1")
        assertFalse(viewModel.closed.value)

        viewModel.leave()

        assertTrue(viewModel.closed.value)
        assertEquals(GroupUiState.Gone, viewModel.uiState.value)
    }

    @Test
    fun theHostLeavesOnlyOnceTheMemberTheyAskedAccepts() = runTest {
        val viewModel = viewModel("g3")

        viewModel.leave()
        assertEquals(GroupNotice.HOST_MUST_HAND_OVER, viewModel.notice.value)

        viewModel.offerHandover("sample-noah")
        assertEquals(GroupNotice.HANDOVER_OFFERED, viewModel.notice.value)
        assertEquals("sample-noah", viewModel.content().group.hostHandover?.uid)
        assertTrue(viewModel.content().isHost)

        repository.acceptHandover("g3", "sample-noah")

        assertEquals(GroupUiState.Gone, viewModel.uiState.value)
    }

    @Test
    fun theHostCanTakeBackTheirOffer() = runTest {
        val viewModel = viewModel("g3")
        viewModel.offerHandover("sample-noah")

        viewModel.withdrawHandover()

        assertNull(viewModel.content().group.hostHandover)
    }

    @Test
    fun aMemberAskedToTakeOverCanAcceptAndBecomesHost() = runTest {
        val viewModel = viewModel("g1")
        assertFalse(viewModel.content().handoverToYou)

        val group = viewModel.content().group
        fake.offerHandover(group, group.hostUid, group.members.first { it.uid == LOCAL_USER.uid })
        assertTrue(viewModel.content().handoverToYou)

        viewModel.acceptHandover()

        assertEquals(GroupNotice.YOU_ARE_HOST, viewModel.notice.value)
        assertTrue(viewModel.content().isHost)
        assertFalse(viewModel.content().handoverToYou)
        assertFalse(viewModel.content().group.isMember(group.hostUid))
    }

    @Test
    fun theHostDisbandsAndTheScreenCloses() = runTest {
        val viewModel = viewModel("g3")

        viewModel.disband()

        assertTrue(viewModel.closed.value)
        assertEquals(GroupUiState.Gone, viewModel.uiState.value)
    }

    @Test
    fun chatThatCantSyncStillShowsTheGroup() = runTest {
        remote.failMessageSync = true
        val viewModel = viewModel("g1")

        val content = viewModel.content()
        assertTrue(content.chatSyncFailed)
        assertTrue(content.messages.isEmpty())

        remote.failMessageSync = false
        viewModel.retrySync()

        assertFalse(viewModel.content().chatSyncFailed)
        assertEquals(4, viewModel.content().messages.size)
    }

    @Test
    fun theChatIsUnreadUntilItShowsAndAgainWhenSomeoneWrites() = runTest {
        val viewModel = viewModel("g1")
        assertTrue(viewModel.content().unreadMessages)

        viewModel.chatShown()
        assertFalse(viewModel.content().unreadMessages)

        val group = viewModel.content().group
        fake.sendMessage(GroupMessage("new", group.id, "sample-jordan", "Jordan", "Running late", clock.instant()))
        assertTrue(viewModel.content().unreadMessages)
    }

    @Test
    fun aPrivateMessageFromMayaShowsAsUnread() = runTest {
        val viewModel = viewModel("g1")
        assertTrue(viewModel.content().canMessage("sample-maya"))
        assertFalse(viewModel.content().canMessage(LOCAL_USER.uid))
        assertFalse(viewModel.content().hasUnreadChat)

        chats.start("g1", "sample-maya", LOCAL_USER.uid, "Free after class?")

        assertTrue(viewModel.content().hasUnreadChat)
        assertTrue(viewModel.content().chatWith("sample-maya")!!.unread)
    }

    @Test
    fun blockingDeletesTheirPrivateChatAndTheyCantBeMessaged() = runTest {
        val viewModel = viewModel("g1")
        chats.start("g1", LOCAL_USER.uid, "sample-maya", "Hi")

        viewModel.block("sample-maya")

        assertNull(viewModel.content().chatWith("sample-maya"))
        assertFalse(viewModel.content().canMessage("sample-maya"))
    }

    @Test
    fun anEndedChatCantBeStartedAgain() = runTest {
        val viewModel = viewModel("g1")
        val id = chats.start("g1", LOCAL_USER.uid, "sample-jordan", "Hi")

        chats.end(id)

        assertFalse(viewModel.content().canMessage("sample-jordan"))
        assertTrue(viewModel.content().canMessage("sample-sam"))
    }

    @Test
    fun noOneCanBeMessagedInAGroupThatClosed() = runTest {
        val viewModel = viewModel("g1")
        val closed = viewModel.content().copy(now = viewModel.content().group.archivesAt)

        assertFalse(closed.canMessage("sample-maya"))
    }
}

private class ControlledRemote(private val inner: GroupRemoteDataSource) : GroupRemoteDataSource by inner {
    var failSends = false
    var failMessageSync = false

    override fun observeMessages(groupId: String): Flow<MessageSnapshot> = flow {
        if (failMessageSync) throw IOException("No connection")
        inner.observeMessages(groupId).collect { emit(it) }
    }

    override suspend fun sendMessage(message: GroupMessage) {
        if (failSends) throw IOException("No connection")
        inner.sendMessage(message)
    }
}
