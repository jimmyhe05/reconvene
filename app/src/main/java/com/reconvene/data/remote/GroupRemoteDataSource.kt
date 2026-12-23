package com.reconvene.data.remote

import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.MessageReport
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.SessionProposal
import java.time.Instant
import kotlinx.coroutines.flow.Flow

// The latest messages in a chat. From completeSince on, the server has no others, so a stored one that
// isn't here was deleted with its author's account. Null when offline, when nothing can be ruled out.
data class MessageSnapshot(val messages: List<GroupMessage>, val completeSince: Instant?)

interface GroupRemoteDataSource {
    // Live lists, emitted again on every change until the collector stops. observeGroups covers
    // groups the user is in or invited to, disbanded ones included so the cache can drop them.
    fun observeGroups(uid: String): Flow<List<Group>>

    // A message the server doesn't have yet comes back as SENDING.
    fun observeMessages(groupId: String): Flow<MessageSnapshot>

    // Just the newest message, or null for an empty chat, so the Groups tab can tell what's new
    // without loading every chat.
    fun observeLatestMessage(groupId: String): Flow<GroupMessage?>

    // Who this user blocked, under the name they had when blocked.
    fun observeBlocked(uid: String): Flow<List<PodMember>>

    // The group as the server has it now, or null when it's gone or this user can't read it any more.
    // Throws when the server can't be reached.
    suspend fun fetchGroup(groupId: String): Group?

    // The changes below wait for the server, which checks them against its own copy of the group.
    // They return the group as saved, or throw GroupActionException when the server's copy
    // doesn't allow the change.
    // Refused with ALREADY_KEPT when the pod already has a group. Returns the group as saved, which
    // invites whoever is in the pod by then.
    suspend fun createGroup(group: Group): Group

    suspend fun answerInvite(group: Group, uid: String, accept: Boolean): Group

    suspend fun leaveGroup(group: Group, uid: String): Group

    suspend fun offerHandover(group: Group, uid: String, to: PodMember): Group

    suspend fun withdrawHandover(group: Group, uid: String): Group

    suspend fun acceptHandover(group: Group, uid: String): Group

    suspend fun disbandGroup(group: Group, uid: String): Group

    suspend fun propose(group: Group, proposal: SessionProposal): Group

    suspend fun vote(group: Group, member: PodMember, canCome: Boolean): Group

    // Creates the pod and clears the proposal together. Returns both as saved.
    suspend fun schedule(group: Group, uid: String): Pair<Group, Pod>

    // Returns once the server has the message. While offline it waits, and the write stays queued
    // even if the caller stops waiting.
    suspend fun sendMessage(message: GroupMessage)

    suspend fun report(report: MessageReport)

    suspend fun block(uid: String, blocked: PodMember)

    suspend fun unblock(uid: String, blockedUid: String)
}
