package com.reconvene.data.remote

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodReport
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import kotlinx.coroutines.flow.Flow

interface PodRemoteDataSource {
    // Pods that haven't ended, for Discover.
    suspend fun fetchPods(): List<Pod>

    // Every pod the user is in, ended ones too, for their record on Profile.
    suspend fun fetchMyPods(uid: String): List<Pod> = fetchPods().filter { pod -> pod.hasMember(uid) }

    // The pods a group scheduled, ended ones too, for the group's own page.
    suspend fun fetchGroupPods(groupId: String): List<Pod> = fetchPods().filter { pod -> pod.groupId == groupId }

    suspend fun createPod(pod: Pod)

    suspend fun joinPod(pod: Pod, member: PodMember): Pod

    suspend fun leavePod(pod: Pod, uid: String): Pod

    suspend fun cancelPod(pod: Pod, uid: String): Pod

    // The pod as the server changes it, while collected; null once it doesn't exist.
    fun observePod(podId: String): Flow<Pod?>

    // Like joining, these wait for the server and return the pod as it saved it, so a change the
    // rules refuse is never kept on the phone.
    suspend fun setQuickState(pod: Pod, uid: String, state: QuickState?): Pod

    suspend fun setHostNote(pod: Pod, uid: String, note: String?): Pod

    // null stops the timer. The server keeps its own clock for startedAt, so the pod returned has
    // this phone's guess until it syncs.
    suspend fun setTimer(pod: Pod, uid: String, timer: PodTimer?): Pod

    // Needs the network. Reporting the same pod twice does nothing the second time.
    suspend fun reportPod(report: PodReport)
}
