package com.reconvene.data.repository

import com.reconvene.data.local.PodDao
import com.reconvene.data.local.PodEntity
import com.reconvene.data.local.toEntity
import com.reconvene.data.local.toPod
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodActionException
import com.reconvene.data.model.PodActionProblem
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodReport
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.remote.FakePodRemoteDataSource
import com.reconvene.data.remote.PodRemoteDataSource
import com.reconvene.testing.TEST_HOST
import com.reconvene.testing.testPod
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineFirstPodRepositoryTest {

    private val noon = Instant.parse("2026-11-10T17:00:00Z")
    private val podDao = FakePodDao()
    private val clock = Clock.fixed(noon.minusSeconds(3600), ZoneOffset.UTC)
    private val terrier = PodMember(uid = "terrier", name = "Terrier")

    private fun repository(remote: PodRemoteDataSource) = OfflineFirstPodRepository(podDao, remote, clock)

    private suspend fun cachedPod(id: String) = podDao.getById(id)!!.toPod()

    @Test
    fun refreshSavesRemotePodsForObservers() = runTest {
        val remotePods = listOf(testPod(id = "a1", startsAt = noon))
        val repository = repository(TestPodRemoteDataSource { remotePods })

        repository.refresh()

        assertEquals(remotePods, repository.observePods().first())
    }

    @Test
    fun refreshMineSavesTheUsersPodsEndedOnesToo() = runTest {
        val ended = testPod(id = "past", startsAt = noon.minusSeconds(7 * 24 * 3600)).withMember(terrier)
        val upcoming = testPod(id = "next", startsAt = noon).withMember(terrier)
        val someoneElses = testPod(id = "other", startsAt = noon)
        val repository = repository(TestPodRemoteDataSource { listOf(upcoming, someoneElses) + ended })

        repository.refreshMine(terrier.uid)

        assertEquals(setOf("past", "next"), repository.observePods().first().map { it.id }.toSet())
    }

    @Test
    fun refreshGroupPodsSavesOnlyThatGroupsPods() = runTest {
        val scheduled = testPod(id = "g-next", startsAt = noon).copy(groupId = "g1")
        val otherGroup = testPod(id = "g2-next", startsAt = noon).copy(groupId = "g2")
        val repository = repository(TestPodRemoteDataSource { listOf(scheduled, otherGroup, testPod(id = "open", startsAt = noon)) })

        repository.refreshGroupPods("g1")

        assertEquals(listOf("g-next"), repository.observePods().first().map { it.id })
    }

    @Test
    fun observedPodFollowsChangesAndIsNullWhenMissing() = runTest {
        val repository = repository(TestPodRemoteDataSource { emptyList() })
        val pod = testPod(id = "a1", startsAt = noon)

        assertEquals(null, repository.observePod("a1").first())

        podDao.upsertAll(listOf(pod.toEntity()))
        assertEquals(pod, repository.observePod("a1").first())

        podDao.upsertAll(listOf(pod.copy(canceled = true).toEntity()))
        assertEquals(true, repository.observePod("a1").first()?.canceled)
        assertEquals(null, repository.observePod("other").first())
    }

    @Test
    fun failedRefreshKeepsCachedPods() = runTest {
        podDao.upsertAll(listOf(testPod(id = "cached", startsAt = noon).toEntity()))
        val repository = repository(TestPodRemoteDataSource { throw IOException("Network unavailable") })

        val result = runCatching { repository.refresh() }

        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(listOf("cached"), repository.observePods().first().map { it.id })
    }

    // Opening a pod's details refreshes, so the sample data must not undo a join made on Discover.
    @Test
    fun sampleDataKeepsAJoinAcrossRefreshes() = runTest {
        val repository = repository(FakePodRemoteDataSource(clock))
        repository.refresh()

        repository.joinPod("a1", terrier)
        repository.refresh()

        assertTrue(cachedPod("a1").hasMember(terrier.uid))
    }

    @Test
    fun createdPodShowsUpForObserversAndSurvivesRefresh() = runTest {
        val remotePods = listOf(testPod(id = "remote", startsAt = noon))
        val repository = repository(TestPodRemoteDataSource { remotePods })

        repository.createPod(testPod(id = "mine", startsAt = noon.plusSeconds(3600)))
        repository.refresh()

        assertEquals(listOf("remote", "mine"), repository.observePods().first().map { it.id })
    }

    @Test
    fun aReportSendsTheStoredPodAndWhoReportedIt() = runTest {
        val pod = testPod(id = "a1", startsAt = noon)
        val remote = TestPodRemoteDataSource { listOf(pod) }
        val repository = repository(remote)
        repository.refresh()

        repository.reportPod("a1", "ana", ReportReason.UNSAFE_MEETUP)

        assertEquals(listOf(PodReport(pod, "ana", ReportReason.UNSAFE_MEETUP)), remote.reports)
    }

    @Test
    fun createdPodIsSavedLocallyAndSentToRemote() = runTest {
        val remote = TestPodRemoteDataSource { emptyList() }
        val repository = repository(remote)
        val pod = testPod(id = "mine", startsAt = noon)

        repository.createPod(pod)

        assertEquals(listOf(pod), repository.observePods().first())
        assertEquals(listOf(pod), remote.created)
    }

    @Test
    fun joiningSavesThePodTheServerReturns() = runTest {
        val remote = TestPodRemoteDataSource { emptyList() }
        podDao.upsertAll(listOf(testPod(id = "a1", startsAt = noon).toEntity()))

        repository(remote).joinPod("a1", terrier)

        assertEquals(listOf(TEST_HOST, terrier), cachedPod("a1").members)
        assertEquals(1, remote.joins)
    }

    @Test
    fun joiningAFullPodFailsWithoutAskingTheServer() = runTest {
        val remote = TestPodRemoteDataSource { emptyList() }
        podDao.upsertAll(listOf(testPod(id = "a1", startsAt = noon, capacity = 2, members = 2).toEntity()))

        val error = runCatching { repository(remote).joinPod("a1", terrier) }.exceptionOrNull()

        assertEquals(PodActionProblem.FULL, (error as PodActionException).problem)
        assertEquals(0, remote.joins)
    }

    @Test
    fun serverRefusalSavesTheServersCopy() = runTest {
        val filledUp = testPod(id = "a1", startsAt = noon, capacity = 2, members = 2)
        val remote = TestPodRemoteDataSource { emptyList() }
        remote.refuseJoin = PodActionException(PodActionProblem.FULL, latest = filledUp)
        podDao.upsertAll(listOf(testPod(id = "a1", startsAt = noon, capacity = 2).toEntity()))

        val error = runCatching { repository(remote).joinPod("a1", terrier) }.exceptionOrNull()

        assertEquals(PodActionProblem.FULL, (error as PodActionException).problem)
        assertEquals(filledUp, cachedPod("a1"))
    }

    @Test
    fun offlineJoinLeavesThePodAsItWas() = runTest {
        val pod = testPod(id = "a1", startsAt = noon)
        val remote = TestPodRemoteDataSource { emptyList() }
        remote.refuseJoin = IOException("Network unavailable")
        podDao.upsertAll(listOf(pod.toEntity()))

        val error = runCatching { repository(remote).joinPod("a1", terrier) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(pod, cachedPod("a1"))
    }

    @Test
    fun leavingRemovesTheMemberButTheHostCannotLeave() = runTest {
        val remote = TestPodRemoteDataSource { emptyList() }
        podDao.upsertAll(listOf(testPod(id = "a1", startsAt = noon).withMember(terrier).toEntity()))
        val repository = repository(remote)

        repository.leavePod("a1", terrier.uid)
        assertEquals(listOf(TEST_HOST), cachedPod("a1").members)

        val error = runCatching { repository.leavePod("a1", TEST_HOST.uid) }.exceptionOrNull()
        assertEquals(PodActionProblem.HOST_CANNOT_LEAVE, (error as PodActionException).problem)
    }

    @Test
    fun onlyTheHostCanCancel() = runTest {
        val remote = TestPodRemoteDataSource { emptyList() }
        podDao.upsertAll(listOf(testPod(id = "a1", startsAt = noon).withMember(terrier).toEntity()))
        val repository = repository(remote)

        val error = runCatching { repository.cancelPod("a1", terrier.uid) }.exceptionOrNull()
        assertEquals(PodActionProblem.NOT_HOST, (error as PodActionException).problem)
        assertEquals(0, remote.cancels)

        repository.cancelPod("a1", TEST_HOST.uid)
        assertTrue(cachedPod("a1").canceled)
        assertEquals(1, remote.cancels)
    }

    @Test
    fun aMemberSetsTheirQuickStateInRoomAtOnceAndOnTheServer() = runTest {
        val remote = TestPodRemoteDataSource { listOf(testPod(id = "a1", startsAt = noon)) }
        val repository = repository(remote)
        repository.refresh()

        repository.setQuickState("a1", TEST_HOST.uid, QuickState.LATE)
        assertEquals(QuickState.LATE, cachedPod("a1").stateOf(TEST_HOST.uid))

        repository.setQuickState("a1", TEST_HOST.uid, null)
        assertEquals(null, cachedPod("a1").stateOf(TEST_HOST.uid))
        assertEquals(listOf(TEST_HOST.uid to QuickState.LATE, TEST_HOST.uid to null), remote.states)
    }

    @Test
    fun aStateOrNoteTheServerRefusesIsNotKept() = runTest {
        val pod = testPod(id = "a1", startsAt = noon)
        val remote = TestPodRemoteDataSource { listOf(pod) }
        val repository = repository(remote)
        repository.refresh()
        val ended = pod.copy(endsAt = noon.minusSeconds(60))
        remote.refuseChange = PodActionException(PodActionProblem.CLOSED, ended)

        val stateError = runCatching { repository.setQuickState("a1", TEST_HOST.uid, QuickState.HERE) }.exceptionOrNull()
        val noteError = runCatching { repository.setHostNote("a1", TEST_HOST.uid, "Back room") }.exceptionOrNull()

        assertEquals(PodActionProblem.CLOSED, (stateError as PodActionException).problem)
        assertEquals(PodActionProblem.CLOSED, (noteError as PodActionException).problem)
        assertEquals(null, cachedPod("a1").stateOf(TEST_HOST.uid))
        assertEquals(null, cachedPod("a1").hostNote)
        assertEquals(ended.endsAt, cachedPod("a1").endsAt)
    }

    @Test
    fun someoneNotGoingCantSetAState() = runTest {
        val remote = TestPodRemoteDataSource { listOf(testPod(id = "a1", startsAt = noon)) }
        val repository = repository(remote)
        repository.refresh()

        val error = runCatching { repository.setQuickState("a1", terrier.uid, QuickState.HERE) }.exceptionOrNull()

        assertEquals(PodActionProblem.NOT_MEMBER, (error as PodActionException).problem)
        assertTrue(remote.states.isEmpty())
    }

    @Test
    fun onlyTheHostWritesTheNoteTrimmedAndBlankClearsIt() = runTest {
        val remote = TestPodRemoteDataSource { listOf(testPod(id = "a1", startsAt = noon, members = 2)) }
        val repository = repository(remote)
        repository.refresh()

        val error = runCatching { repository.setHostNote("a1", "member-1", "Hi") }.exceptionOrNull()
        assertEquals(PodActionProblem.NOT_HOST, (error as PodActionException).problem)

        repository.setHostNote("a1", TEST_HOST.uid, "  Window table  ")
        assertEquals("Window table", cachedPod("a1").hostNote)

        repository.setHostNote("a1", TEST_HOST.uid, " ")
        assertEquals(null, cachedPod("a1").hostNote)
        assertEquals(listOf("Window table", null), remote.notes)
    }

    @Test
    fun theHostStartsAndStopsTheTimerWhileThePodIsOn() = runTest {
        val now = clock.instant()
        val remote = TestPodRemoteDataSource { listOf(testPod(id = "a1", startsAt = now.minusSeconds(600), members = 2)) }
        val repository = repository(remote)
        repository.refresh()

        repository.startTimer("a1", TEST_HOST.uid, TimerKind.FOCUS, 25)
        assertEquals(PodTimer(TimerKind.FOCUS, 25, now), cachedPod("a1").timer)

        repository.stopTimer("a1", TEST_HOST.uid)
        assertEquals(null, cachedPod("a1").timer)

        // Stopping when nothing is running doesn't ask the server.
        repository.stopTimer("a1", TEST_HOST.uid)
        assertEquals(listOf(PodTimer(TimerKind.FOCUS, 25, now), null), remote.timers)
    }

    @Test
    fun theTimerIsOnlyTheHostsAndOnlyWhileThePodIsOn() = runTest {
        val now = clock.instant()
        val remote = TestPodRemoteDataSource {
            listOf(testPod(id = "on", startsAt = now.minusSeconds(600), members = 2), testPod(id = "later", startsAt = noon))
        }
        val repository = repository(remote)
        repository.refresh()

        val notHost = runCatching { repository.startTimer("on", "member-1", TimerKind.FOCUS, 25) }.exceptionOrNull()
        val notYet = runCatching { repository.startTimer("later", TEST_HOST.uid, TimerKind.BREAK, 5) }.exceptionOrNull()
        val tooLong = runCatching { repository.startTimer("on", TEST_HOST.uid, TimerKind.FOCUS, 121) }.exceptionOrNull()

        assertEquals(PodActionProblem.NOT_HOST, (notHost as PodActionException).problem)
        assertEquals(PodActionProblem.CLOSED, (notYet as PodActionException).problem)
        assertTrue(tooLong is IllegalArgumentException)
        assertTrue(remote.timers.isEmpty())
    }

    @Test
    fun aTimerTheServerRefusesIsNotKept() = runTest {
        val pod = testPod(id = "a1", startsAt = clock.instant().minusSeconds(600))
        val remote = TestPodRemoteDataSource { listOf(pod) }
        val repository = repository(remote)
        repository.refresh()
        remote.refuseChange = PodActionException(PodActionProblem.CLOSED, pod.copy(canceled = true))

        val error = runCatching { repository.startTimer("a1", TEST_HOST.uid, TimerKind.FOCUS, 25) }.exceptionOrNull()

        assertEquals(PodActionProblem.CLOSED, (error as PodActionException).problem)
        assertEquals(null, cachedPod("a1").timer)
        assertTrue(cachedPod("a1").canceled)
    }

    @Test
    fun syncCopiesEachServerChangeIntoRoom() = runTest {
        val pod = testPod(id = "a1", startsAt = noon, members = 2)
        val remote = TestPodRemoteDataSource { listOf(pod) }
        val repository = repository(remote)
        remote.live.value = pod.withQuickState("member-1", QuickState.HERE)

        val sync = backgroundScope.launch { repository.syncPod("a1") }
        testScheduler.runCurrent()
        assertEquals(QuickState.HERE, cachedPod("a1").stateOf("member-1"))

        remote.live.value = pod.withHostNote("Back room")
        testScheduler.runCurrent()
        assertEquals("Back room", cachedPod("a1").hostNote)
        sync.cancel()
    }
}

private class TestPodRemoteDataSource(private val fetch: () -> List<Pod>) : PodRemoteDataSource {
    val created = mutableListOf<Pod>()
    var joins = 0
    var refuseJoin: Exception? = null

    override suspend fun fetchPods(): List<Pod> = fetch()

    override suspend fun createPod(pod: Pod) {
        created += pod
    }

    override suspend fun joinPod(pod: Pod, member: PodMember): Pod {
        joins++
        refuseJoin?.let { throw it }
        return pod.withMember(member)
    }

    override suspend fun leavePod(pod: Pod, uid: String): Pod = pod.withoutMember(uid)

    var cancels = 0

    override suspend fun cancelPod(pod: Pod, uid: String): Pod {
        cancels++
        return pod.copy(canceled = true)
    }

    val live = MutableStateFlow<Pod?>(null)

    override fun observePod(podId: String): Flow<Pod?> = live

    val states = mutableListOf<Pair<String, QuickState?>>()
    var refuseChange: Exception? = null

    override suspend fun setQuickState(pod: Pod, uid: String, state: QuickState?): Pod {
        refuseChange?.let { throw it }
        states += uid to state
        return pod.withQuickState(uid, state)
    }

    val notes = mutableListOf<String?>()

    override suspend fun setHostNote(pod: Pod, uid: String, note: String?): Pod {
        refuseChange?.let { throw it }
        notes += note
        return pod.withHostNote(note)
    }

    val timers = mutableListOf<PodTimer?>()

    override suspend fun setTimer(pod: Pod, uid: String, timer: PodTimer?): Pod {
        refuseChange?.let { throw it }
        timers += timer
        return pod.withTimer(timer)
    }

    val reports = mutableListOf<PodReport>()

    override suspend fun reportPod(report: PodReport) {
        reports += report
    }
}

private class FakePodDao : PodDao {
    private val rows = MutableStateFlow<Map<String, PodEntity>>(emptyMap())

    override fun observeAll(): Flow<List<PodEntity>> =
        rows.map { pods -> pods.values.sortedBy { it.startsAt } }

    override suspend fun getById(id: String): PodEntity? = rows.value[id]

    override fun observeById(id: String): Flow<PodEntity?> = rows.map { it[id] }

    override suspend fun upsertAll(pods: List<PodEntity>) {
        rows.update { current -> current + pods.associateBy { it.id } }
    }

    override suspend fun deleteAll() {
        rows.value = emptyMap()
    }
}
