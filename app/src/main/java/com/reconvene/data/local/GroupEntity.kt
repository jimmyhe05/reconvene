package com.reconvene.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.reconvene.data.model.Group
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodMode
import com.reconvene.data.model.SessionProposal
import java.time.Instant

// When the user last saw a group's chat, as the server time of its newest message then. Kept apart
// from the group, which each sync replaces.
@Entity(tableName = "group_reads")
data class GroupReadEntity(@PrimaryKey val groupId: String, val lastReadAt: Instant)

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val course: String?,
    val fromPodId: String,
    val hostUid: String,
    val members: List<PodMember>,
    val invited: List<PodMember>,
    // Room leaves an embedded object null when all of its columns are null.
    @Embedded(prefix = "handover_") val hostHandover: HandoverColumns?,
    @Embedded(prefix = "proposal_") val proposal: ProposalColumns?,
    val archivesAt: Instant,
)

data class HandoverColumns(val uid: String, val name: String)

data class ProposalColumns(
    val id: String,
    val startsAt: Instant,
    val endsAt: Instant,
    val building: String,
    val meetingPoint: String,
    val mode: PodMode,
    val byUid: String,
    val yes: List<PodMember>,
    val no: List<String>,
)

// Disbanded groups are never stored: the repository deletes them and their chat.
fun GroupEntity.toGroup() = Group(
    id = id,
    name = name,
    course = course,
    fromPodId = fromPodId,
    hostUid = hostUid,
    members = members,
    invited = invited,
    hostHandover = hostHandover?.let { columns -> PodMember(columns.uid, columns.name) },
    proposal = proposal?.let { columns ->
        SessionProposal(
            id = columns.id,
            startsAt = columns.startsAt,
            endsAt = columns.endsAt,
            building = columns.building,
            meetingPoint = columns.meetingPoint,
            mode = columns.mode,
            byUid = columns.byUid,
            yes = columns.yes,
            no = columns.no,
        )
    },
    archivesAt = archivesAt,
)

fun Group.toEntity() = GroupEntity(
    id = id,
    name = name,
    course = course,
    fromPodId = fromPodId,
    hostUid = hostUid,
    members = members,
    invited = invited,
    hostHandover = hostHandover?.let { offeredTo -> HandoverColumns(offeredTo.uid, offeredTo.name) },
    proposal = proposal?.let { saved ->
        ProposalColumns(
            id = saved.id,
            startsAt = saved.startsAt,
            endsAt = saved.endsAt,
            building = saved.building,
            meetingPoint = saved.meetingPoint,
            mode = saved.mode,
            byUid = saved.byUid,
            yes = saved.yes,
            no = saved.no,
        )
    },
    archivesAt = archivesAt,
)
