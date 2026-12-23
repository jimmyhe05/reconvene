package com.reconvene.ui.pod

import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.local.toEntity
import com.reconvene.data.model.Group
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodActionException
import com.reconvene.data.model.PodActionProblem
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.model.toNewGroup
import com.reconvene.data.remote.FakeChatRemoteDataSource
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.remote.GroupRemoteDataSource
import com.reconvene.data.repository.OfflineFirstChatRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.testing.FakeChatDao
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.TERRIER
import com.reconvene.testing.TestAuthRepository
import com.reconvene.testing.TestPodRepository
import com.reconvene.testing.testPod
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PodDetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 11, 16, 14, 0, 0, 0, zone).toInstant()
    private val clock = Clock.fixed(now, zone)
    private val repository = TestPodRepository()
    private val auth = TestAuthRepository()
    private val pod = testPod(id = "a1", startsAt = now.plus(Duration.ofMinutes(30)))

    // Groups read the pod from Room, so a pod the host keeps is stored there too.
    private val groupPodDao = GroupTestPodDao()
    private val messageDao = FakeMessageDao()
    private val groupDao = FakeGroupDao(messageDao)
    private val groupRemote = FailingCreateRemote(FakeGroupRemoteDataSource(clock, delayMillis = 300))
    private val groupRepository =
        OfflineFirstGroupRepository(groupDao, messageDao, groupPodDao, groupRemote, clock) { "kept" }

    private val chats =
        OfflineFirstChatRepository(FakeChatDao(), groupDao, FakeChatRemoteDataSource(FakeGroupRemoteDataSource(clock), clock), groupRemote, clock)

    // Terrier hosts it, Maya joined, and it started 10 minutes ago.
    private val running = pod.copy(
        startsAt = now.minus(Duration.ofMinutes(10)),
        endsAt = now.plus(Duration.ofMinutes(50)),
        hostUid = TERRIER.uid,
        hostName = "Terrier",
        members = listOf(PodMember(TERRIER.uid, "Terrier"), PodMember("maya", "Maya")),
    )

    private fun viewModel() = PodDetailViewModel("a1", repository, groupRepository, chats, auth, clock)

    @Test
    fun aPodYouJustCreatedIsConfirmedOnce() = runTest {
        repository.cache(listOf(pod))
        val viewModel = PodDetailViewModel("a1", repository, groupRepository, chats, auth, clock, justCreated = true)
        watch(viewModel)

        assertEquals(PodMessage.CREATED, viewModel.message.value)
        viewModel.messageShown()
        assertEquals(null, viewModel.message.value)
    }

    @Test
    fun reportingAPodThanksYouOrSaysItFailed() = runTest {
        repository.cache(listOf(pod))
        val viewModel = viewModel()
        watch(viewModel)

        viewModel.report(ReportReason.SPAM)
        advanceUntilIdle()
        assertEquals(listOf(Triple("a1", TERRIER.uid, ReportReason.SPAM)), repository.reports)
        assertEquals(PodMessage.REPORTED, viewModel.message.value)

        repository.reportError = IOException("offline")
        viewModel.report(ReportReason.OTHER)
        advanceUntilIdle()
        assertEquals(PodMessage.FAILED, viewModel.message.value)
    }

    @Test
    fun blockingSomeoneGoingSavesTheirNameAndMarksThem() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)
        fun content() = viewModel.uiState.value as PodDetailUiState.Content
        assertEquals(true, content().canBlock("maya"))
        assertEquals(false, content().canBlock(TERRIER.uid))

        viewModel.block("maya")
        advanceUntilIdle()

        assertEquals(listOf(PodMember("maya", "Maya")), groupRepository.observeBlockedPeople(TERRIER.uid).first())
        assertEquals(PodMessage.BLOCKED, viewModel.message.value)
        assertEquals(setOf("maya"), content().blocked)
        assertEquals(false, content().canBlock("maya"))
    }

    @Test
    fun theHostCantReportTheirOwnPod() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)

        assertEquals(false, (viewModel.uiState.value as PodDetailUiState.Content).canReport)
    }

    @Test
    fun theWalkingTimeFromDiscoverShowsWithThePod() = runTest {
        repository.cache(listOf(pod))
        val viewModel = PodDetailViewModel("a1", repository, groupRepository, chats, auth, clock, walkMinutes = 6)
        watch(viewModel)

        assertEquals(6, (viewModel.uiState.value as PodDetailUiState.Content).walkMinutes)
    }

    @Test
    fun aPodAGroupScheduledNamesTheGroupOnlyToItsMembers() = runTest {
        repository.cache(listOf(pod.copy(groupId = "g1")))
        // The sample groups are built around LOCAL_USER, who is in g1; Terrier isn't.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { groupRepository.syncGroups(LOCAL_USER.uid) }
        val member = PodDetailViewModel("a1", repository, groupRepository, chats, TestAuthRepository(LOCAL_USER), clock)
        watch(member)
        val outsider = viewModel()
        watch(outsider)

        assertEquals(FromGroup("g1", "Algorithms study group"), (member.uiState.value as PodDetailUiState.Content).fromGroup)
        assertEquals(FromGroup("g1", null), (outsider.uiState.value as PodDetailUiState.Content).fromGroup)
    }

    private suspend fun store(pod: Pod) {
        repository.cache(listOf(pod))
        groupPodDao.upsertAll(listOf(pod.toEntity()))
    }

    private fun PodDetailViewModel.keep() = (uiState.value as PodDetailUiState.Content).keep

    private fun TestScope.keepOptionFor(pod: Pod): KeepOption {
        repository.cache(listOf(pod))
        val viewModel = viewModel()
        watch(viewModel)
        return viewModel.keep()
    }

    // uiState only updates while something collects it, as the screen does.
    private fun TestScope.watch(viewModel: PodDetailViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    @Test
    fun storedPodShowsAtOnceWhileTheRefreshRuns() = runTest {
        repository.cache(listOf(pod))
        val viewModel = viewModel()
        watch(viewModel)

        assertEquals(PodDetailUiState.Content(pod, now, TERRIER.uid), viewModel.uiState.value)
    }

    @Test
    fun missingPodLoadsUntilTheRefreshThenIsGone() = runTest {
        val viewModel = viewModel()
        watch(viewModel)
        assertEquals(PodDetailUiState.Loading, viewModel.uiState.value)

        repository.finishRefresh(emptyList())

        assertEquals(PodDetailUiState.Gone(), viewModel.uiState.value)
    }

    @Test
    fun failedRefreshWithoutAStoredPodCanBeRetried() = runTest {
        val viewModel = viewModel()
        watch(viewModel)

        repository.failRefresh()
        assertEquals(PodDetailUiState.Error, viewModel.uiState.value)

        viewModel.retry()
        assertEquals(PodDetailUiState.Loading, viewModel.uiState.value)
        repository.finishRefresh(listOf(pod))
        assertEquals(PodDetailUiState.Content(pod, now, TERRIER.uid), viewModel.uiState.value)
    }

    @Test
    fun cancelingYourPodShowsThatYouCanceledIt() = runTest {
        repository.cache(listOf(pod.copy(hostUid = TERRIER.uid)))
        val viewModel = viewModel()
        watch(viewModel)

        viewModel.cancel()

        assertEquals(PodDetailUiState.Gone(canceledByYou = true), viewModel.uiState.value)
        assertEquals(PodMessage.CANCELED, viewModel.message.value)
    }

    @Test
    fun podCanceledBySomeoneElseIsGone() = runTest {
        repository.cache(listOf(pod.copy(canceled = true)))
        val viewModel = viewModel()
        watch(viewModel)

        assertEquals(PodDetailUiState.Gone(canceledByYou = false), viewModel.uiState.value)
    }

    @Test
    fun joinIsBusyUntilTheServerAnswers() = runTest {
        repository.cache(listOf(pod))
        val viewModel = viewModel()
        watch(viewModel)
        val answer = CompletableDeferred<Unit>()
        repository.joinAnswer = answer

        viewModel.join()
        assertEquals(true, (viewModel.uiState.value as PodDetailUiState.Content).isBusy)

        answer.complete(Unit)
        assertEquals(false, (viewModel.uiState.value as PodDetailUiState.Content).isBusy)
        assertEquals(listOf("a1" to PodMember(TERRIER.uid, "Terrier")), repository.joins)
    }

    @Test
    fun refusedJoinShowsWhy() = runTest {
        repository.cache(listOf(pod))
        val viewModel = viewModel()
        watch(viewModel)
        repository.joinError = PodActionException(PodActionProblem.FULL)

        viewModel.join()

        assertEquals(PodMessage.FULL, viewModel.message.value)
    }

    @Test
    fun theScreenFollowsThePodWhileItIsOpen() = runTest {
        repository.cache(listOf(pod))
        viewModel()
        advanceUntilIdle()

        assertEquals(1, repository.syncs)
    }

    @Test
    fun someoneGoingMarksThemselvesHereAndTapsAgainToClear() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)
        val content = { viewModel.uiState.value as PodDetailUiState.Content }
        assertEquals(true, content().canSetQuickState)

        viewModel.setQuickState(QuickState.HERE)
        assertEquals(QuickState.HERE, content().myState)

        viewModel.setQuickState(null)
        assertEquals(null, content().myState)
        assertEquals(null, viewModel.message.value)
    }

    @Test
    fun aRefusedStateSaysWhy() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)
        repository.stateError = PodActionException(PodActionProblem.CLOSED)

        viewModel.setQuickState(QuickState.LATE)

        assertEquals(PodMessage.CLOSED, viewModel.message.value)
    }

    @Test
    fun theHostsNoteIsSavedAndConfirmed() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)
        assertEquals(true, (viewModel.uiState.value as PodDetailUiState.Content).canEditNote)

        viewModel.setHostNote(" Window table ")

        assertEquals("Window table", (viewModel.uiState.value as PodDetailUiState.Content).pod.hostNote)
        assertEquals(PodMessage.NOTE_SAVED, viewModel.message.value)
    }

    @Test
    fun theHostStartsAndStopsTheTimerWithoutAMessage() = runTest {
        repository.cache(listOf(running))
        repository.timerClock = clock
        val viewModel = viewModel()
        watch(viewModel)
        val content = { viewModel.uiState.value as PodDetailUiState.Content }
        assertEquals(true, content().showsTimer)
        assertEquals(true, content().canRunTimer)

        viewModel.startTimer(TimerKind.FOCUS, 25)
        assertEquals(PodTimer(TimerKind.FOCUS, 25, now), content().pod.timer)

        viewModel.stopTimer()
        assertEquals(null, content().pod.timer)
        assertEquals(null, viewModel.message.value)
    }

    @Test
    fun someoneGoingSeesTheTimerButOnlyTheHostRunsItAndOnlyWhileOn() = runTest {
        repository.cache(listOf(running.copy(hostUid = "maya", hostName = "Maya")))
        val viewModel = viewModel()
        watch(viewModel)
        val guest = viewModel.uiState.value as PodDetailUiState.Content

        assertEquals(true, guest.showsTimer)
        assertEquals(false, guest.canRunTimer)

        val later = guest.copy(pod = running.copy(startsAt = now.plus(Duration.ofMinutes(5))))
        assertEquals(false, later.showsTimer)
        assertEquals(false, later.canRunTimer)
    }

    @Test
    fun aRefusedTimerSaysWhy() = runTest {
        repository.cache(listOf(running))
        val viewModel = viewModel()
        watch(viewModel)
        repository.timerError = PodActionException(PodActionProblem.CLOSED)

        viewModel.startTimer(TimerKind.BREAK, 5)

        assertEquals(PodMessage.CLOSED, viewModel.message.value)
    }

    @Test
    fun theHostCanKeepARunningPodWithSomeoneToInvite() = runTest {
        assertEquals(KeepOption.AVAILABLE, keepOptionFor(running))
    }

    @Test
    fun keepIsHiddenBeforeTheStartForGuestsAndWhenTheHostIsAlone() = runTest {
        assertEquals(KeepOption.HIDDEN, keepOptionFor(running.copy(startsAt = now.plus(Duration.ofMinutes(5)))))
        assertEquals(KeepOption.HIDDEN, keepOptionFor(running.copy(hostUid = "maya", hostName = "Maya")))
        assertEquals(KeepOption.HIDDEN, keepOptionFor(running.copy(members = running.members.take(1))))
    }

    @Test
    fun keepingCreatesTheGroupAndHidesTheOption() = runTest {
        store(running)
        val viewModel = viewModel()
        watch(viewModel)

        viewModel.keep("CS 501 crew")
        assertEquals(KeepOption.KEEPING, viewModel.keep())

        advanceUntilIdle()
        assertEquals(KeepOption.HIDDEN, viewModel.keep())
        assertEquals(PodMessage.GROUP_KEPT, viewModel.message.value)
        val group: Group = groupRepository.observeGroups().first().single()
        assertEquals("CS 501 crew", group.name)
        assertEquals("a1", group.fromPodId)
        assertEquals(listOf("maya"), group.invited.map { it.uid })
    }

    @Test
    fun aFailedKeepSaysSoAndCanBeTriedAgain() = runTest {
        store(running)
        groupRemote.failCreate = true
        val viewModel = viewModel()
        watch(viewModel)

        viewModel.keep("CS 501 crew")
        advanceUntilIdle()

        assertEquals(PodMessage.FAILED, viewModel.message.value)
        assertEquals(KeepOption.AVAILABLE, viewModel.keep())
    }

    @Test
    fun aKeepTheServerRefusesSaysThePodCantBeKept() = runTest {
        store(running)
        // Kept already, from another phone or before a handover, so it isn't cached here.
        groupRemote.createGroup(running.toNewGroup("Earlier", now))
        val viewModel = viewModel()
        watch(viewModel)

        viewModel.keep("CS 501 crew")
        advanceUntilIdle()

        assertEquals(PodMessage.CANT_KEEP, viewModel.message.value)
    }
}

// The fake group server, plus a switch to make creating a group fail the way an offline write would.
private class FailingCreateRemote(private val inner: GroupRemoteDataSource) : GroupRemoteDataSource by inner {
    var failCreate = false

    override suspend fun createGroup(group: Group): Group {
        if (failCreate) throw IOException("No connection")
        return inner.createGroup(group)
    }
}
