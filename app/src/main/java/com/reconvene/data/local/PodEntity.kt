package com.reconvene.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import java.time.Instant

@Entity(tableName = "pods")
data class PodEntity(
    @PrimaryKey val id: String,
    val title: String,
    val course: String?,
    val building: String,
    val meetingPoint: String,
    val startsAt: Instant,
    val endsAt: Instant,
    val capacity: Int,
    val hostUid: String,
    val hostName: String,
    val members: List<PodMember>,
    val mode: PodMode,
    val canceled: Boolean,
    val groupId: String?,
    val states: Map<String, QuickState>,
    val hostNote: String?,
    val timer: PodTimer?,
)

fun PodEntity.toPod() = Pod(
    id = id,
    title = title,
    course = course,
    building = building,
    meetingPoint = meetingPoint,
    startsAt = startsAt,
    endsAt = endsAt,
    capacity = capacity,
    hostUid = hostUid,
    hostName = hostName,
    members = members,
    mode = mode,
    canceled = canceled,
    groupId = groupId,
    states = states,
    hostNote = hostNote,
    timer = timer,
)

fun Pod.toEntity() = PodEntity(
    id = id,
    title = title,
    course = course,
    building = building,
    meetingPoint = meetingPoint,
    startsAt = startsAt,
    endsAt = endsAt,
    capacity = capacity,
    hostUid = hostUid,
    hostName = hostName,
    members = members,
    mode = mode,
    canceled = canceled,
    groupId = groupId,
    states = states,
    hostNote = hostNote,
    timer = timer,
)
