package com.reconvene.data.repository

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.QuickState
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.TimerKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface PodRepository {
    fun observePods(): Flow<List<Pod>>

    // The pod with this id, or null when it isn't stored. Canceled pods still come through, so a
    // screen showing one can say what happened.
    fun observePod(podId: String): Flow<Pod?> =
        observePods().map { pods -> pods.find { pod -> pod.id == podId } }

    suspend fun refresh()

    // Saves every pod the user is in, ended ones too, so Profile can count them on a new phone.
    suspend fun refreshMine(uid: String) = refresh()

    // Saves the pods a group scheduled, so its page lists them before anyone opens Discover.
    suspend fun refreshGroupPods(groupId: String) = refresh()

    suspend fun createPod(pod: Pod)

    // These throw PodActionException when the pod can't be joined or left, and other exceptions
    // (for example offline) when the server couldn't be reached.
    suspend fun joinPod(podId: String, member: PodMember)

    suspend fun leavePod(podId: String, uid: String)

    // Only the host can cancel. A canceled pod disappears from Discover.
    suspend fun cancelPod(podId: String, uid: String)

    // Keeps the stored pod in step with the server until cancelled, so quick states and the host's
    // note show as they change. A repository with no server has nothing to follow.
    suspend fun syncPod(podId: String) = Unit

    // Like joining, these wait for the server before the stored pod changes, and throw
    // PodActionException when the user can't. null clears the state or the note.
    suspend fun setQuickState(podId: String, uid: String, state: QuickState?)

    suspend fun setHostNote(podId: String, uid: String, note: String?)

    // Only the host, while the pod is happening. Starting one replaces any timer already running.
    suspend fun startTimer(podId: String, uid: String, kind: TimerKind, minutes: Int)

    suspend fun stopTimer(podId: String, uid: String)

    // Tells us about a pod that breaks the rules. Its host isn't told.
    suspend fun reportPod(podId: String, reporterUid: String, reason: ReportReason)

    // Empties the stored pods when the user changes, so a deleted name or a reviewer's samples never show
    // for the next person.
    suspend fun clear() = Unit
}
