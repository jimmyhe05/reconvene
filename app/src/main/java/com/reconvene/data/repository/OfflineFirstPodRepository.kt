package com.reconvene.data.repository

import com.reconvene.data.local.PodDao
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
import com.reconvene.data.model.TIMER_MINUTES_MAX
import com.reconvene.data.model.TimerKind
import com.reconvene.data.remote.PodRemoteDataSource
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class OfflineFirstPodRepository(
    private val podDao: PodDao,
    private val remote: PodRemoteDataSource,
    private val clock: Clock,
) : PodRepository {

    // Read only Room, change it to Pods
    override fun observePods(): Flow<List<Pod>> =
        podDao.observeAll().map { pods -> pods.map { entity -> entity.toPod() } }

    override fun observePod(podId: String): Flow<Pod?> =
        podDao.observeById(podId).map { entity -> entity?.toPod() }

    override suspend fun refresh() {
        podDao.upsertAll(remote.fetchPods().map { pod -> pod.toEntity() })
    }

    override suspend fun refreshMine(uid: String) {
        podDao.upsertAll(remote.fetchMyPods(uid).map { pod -> pod.toEntity() })
    }

    override suspend fun refreshGroupPods(groupId: String) {
        podDao.upsertAll(remote.fetchGroupPods(groupId).map { pod -> pod.toEntity() })
    }

    override suspend fun createPod(pod: Pod) {
        podDao.upsertAll(listOf(pod.toEntity()))
        remote.createPod(pod)
    }

    // Unlike create, joining waits for the server before Room changes, because only the server
    // knows whether the last spot is still free.
    override suspend fun joinPod(podId: String, member: PodMember) {
        val pod = cachedPod(podId)
        if (pod.hasMember(member.uid)) return
        pod.joinProblem(clock.instant())?.let { problem -> throw PodActionException(problem) }
        save { remote.joinPod(pod, member) }
    }

    override suspend fun leavePod(podId: String, uid: String) {
        val pod = cachedPod(podId)
        if (pod.hostUid == uid) throw PodActionException(PodActionProblem.HOST_CANNOT_LEAVE)
        if (!pod.hasMember(uid)) return
        save { remote.leavePod(pod, uid) }
    }

    override suspend fun cancelPod(podId: String, uid: String) {
        val pod = cachedPod(podId)
        pod.cancelProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem) }
        if (pod.canceled) return
        save { remote.cancelPod(pod, uid) }
    }

    override suspend fun syncPod(podId: String) {
        remote.observePod(podId).collect { pod ->
            pod?.let { podDao.upsertAll(listOf(it.toEntity())) }
        }
    }

    override suspend fun setQuickState(podId: String, uid: String, state: QuickState?) {
        val pod = cachedPod(podId)
        pod.quickStateProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem) }
        if (pod.states[uid] == state) return
        save { remote.setQuickState(pod, uid, state) }
    }

    override suspend fun setHostNote(podId: String, uid: String, note: String?) {
        val pod = cachedPod(podId)
        pod.hostNoteProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem) }
        val changed = pod.withHostNote(note)
        if (changed.hostNote == pod.hostNote) return
        save { remote.setHostNote(pod, uid, changed.hostNote) }
    }

    override suspend fun startTimer(podId: String, uid: String, kind: TimerKind, minutes: Int) {
        require(minutes in 1..TIMER_MINUTES_MAX) { "A timer runs 1 to $TIMER_MINUTES_MAX minutes" }
        val pod = cachedPod(podId)
        val now = clock.instant()
        val problem = pod.timerProblem(uid, now)
        if (problem != null) throw PodActionException(problem)
        save { remote.setTimer(pod, uid, PodTimer(kind, minutes, now)) }
    }

    override suspend fun stopTimer(podId: String, uid: String) {
        val pod = cachedPod(podId)
        val problem = pod.timerProblem(uid, clock.instant())
        if (problem != null) throw PodActionException(problem)
        if (pod.timer == null) return
        save { remote.setTimer(pod, uid, null) }
    }

    override suspend fun reportPod(podId: String, reporterUid: String, reason: ReportReason) =
        remote.reportPod(PodReport(cachedPod(podId), reporterUid, reason))

    private suspend fun cachedPod(podId: String): Pod =
        podDao.getById(podId)?.toPod() ?: throw PodActionException(PodActionProblem.NOT_FOUND)

    private suspend fun save(change: suspend () -> Pod) {
        val saved = try {
            change()
        } catch (e: PodActionException) { // Room first, then ViewModel shows
            e.latest?.let { latest -> podDao.upsertAll(listOf(latest.toEntity())) }
            throw e
        }
        podDao.upsertAll(listOf(saved.toEntity()))
    }

    override suspend fun clear() = podDao.deleteAll()
}
