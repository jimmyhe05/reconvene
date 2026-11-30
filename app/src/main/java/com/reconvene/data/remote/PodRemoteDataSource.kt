package com.reconvene.data.remote

import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember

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
}
