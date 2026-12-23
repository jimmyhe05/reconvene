package com.reconvene.testing

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import com.reconvene.data.repository.PodRepository
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

// A repository whose refresh waits until the test calls finishRefresh or failRefresh, so tests
// can see the screen while it loads.
class TestPodRepository : PodRepository {
    private val cachedPods = MutableStateFlow<List<Pod>>(emptyList())
    private val refreshResults = Channel<Result<List<Pod>>>(Channel.UNLIMITED)

    fun cache(pods: List<Pod>) {
        cachedPods.value = pods
    }

    suspend fun finishRefresh(pods: List<Pod>) = refreshResults.send(Result.success(pods))

    suspend fun failRefresh() = refreshResults.send(Result.failure(IOException("Network unavailable")))

    override fun observePods(): Flow<List<Pod>> = cachedPods

    override suspend fun refresh() {
        cachedPods.value = refreshResults.receive().getOrThrow()
    }

    // Profile's sync of the user's own pods doesn't wait on the test.
    var mineRefreshes = 0

    override suspend fun refreshMine(uid: String) {
        mineRefreshes++
    }

    override suspend fun refreshGroupPods(groupId: String) {}

    override suspend fun createPod(pod: Pod) {
        cachedPods.value += pod
    }

    val joins = mutableListOf<Pair<String, PodMember>>()
    var joinAnswer: CompletableDeferred<Unit>? = null
    var joinError: Exception? = null

    override suspend fun joinPod(podId: String, member: PodMember) {
        joinAnswer?.await()
        joinError?.let { throw it }
        joins += podId to member
    }

    override suspend fun leavePod(podId: String, uid: String) = Unit

    var cancelError: Exception? = null

    override suspend fun cancelPod(podId: String, uid: String) {
        cancelError?.let { throw it }
        cachedPods.value = cachedPods.value.map { if (it.id == podId) it.copy(canceled = true) else it }
    }

    var stateError: Exception? = null

    var timerError: Exception? = null

    // Where startTimer reads the start time.
    var timerClock: Clock = Clock.systemUTC()

    override suspend fun setQuickState(podId: String, uid: String, state: QuickState?) {
        stateError?.let { throw it }
        cachedPods.value = cachedPods.value.map { if (it.id == podId) it.withQuickState(uid, state) else it }
    }

    override suspend fun setHostNote(podId: String, uid: String, note: String?) {
        cachedPods.value = cachedPods.value.map { if (it.id == podId) it.withHostNote(note) else it }
    }

    override suspend fun startTimer(podId: String, uid: String, kind: TimerKind, minutes: Int) {
        timerError?.let { throw it }
        cachedPods.value = cachedPods.value.map { if (it.id == podId) it.withTimer(PodTimer(kind, minutes, timerClock.instant())) else it }
    }

    override suspend fun stopTimer(podId: String, uid: String) {
        timerError?.let { throw it }
        cachedPods.value = cachedPods.value.map { if (it.id == podId) it.withTimer(null) else it }
    }

    var syncs = 0

    override suspend fun syncPod(podId: String) {
        syncs++
    }

    val reports = mutableListOf<Triple<String, String, ReportReason>>()
    var reportError: Exception? = null

    override suspend fun reportPod(podId: String, reporterUid: String, reason: ReportReason) {
        reportError?.let { throw it }
        reports += Triple(podId, reporterUid, reason)
    }
}
