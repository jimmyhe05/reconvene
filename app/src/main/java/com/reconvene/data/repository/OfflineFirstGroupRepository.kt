package com.reconvene.data.repository

import com.reconvene.data.local.GroupDao
import com.reconvene.data.local.GroupReadEntity
import com.reconvene.data.local.MessageDao
import com.reconvene.data.local.PodDao
import com.reconvene.data.local.toEntity
import com.reconvene.data.local.toGroup
import com.reconvene.data.local.toMessage
import com.reconvene.data.local.toPod
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupActionException
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.GroupProblem
import com.reconvene.data.model.MESSAGE_MAX
import com.reconvene.data.model.MessageReport
import com.reconvene.data.model.MessageStatus
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.ReportReason
import com.reconvene.data.model.SessionProposal
import com.reconvene.data.model.keepProblem
import com.reconvene.data.model.toNewGroup
import com.reconvene.data.remote.GroupRemoteDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.util.UUID

class OfflineFirstGroupRepository(
    private val groupDao: GroupDao,
    private val messageDao: MessageDao,
    private val podDao: PodDao,
    private val remote: GroupRemoteDataSource,
    private val clock: Clock,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : GroupRepository {

    override fun observeGroups(): Flow<List<Group>> =
        groupDao.observeAll().map { groups -> groups.map { entity -> entity.toGroup() } }

    override fun observeGroup(groupId: String): Flow<Group?> =
        groupDao.observeById(groupId).map { entity -> entity?.toGroup() }

    override fun observeMessages(groupId: String): Flow<List<GroupMessage>> =
        messageDao.observeForGroup(groupId).map { messages -> messages.map { entity -> entity.toMessage() } }

    override fun observeBlocked(uid: String): Flow<Set<String>> =
        remote.observeBlocked(uid).map { people -> people.mapTo(mutableSetOf()) { person -> person.uid } }

    override fun observeBlockedPeople(uid: String): Flow<List<PodMember>> =
        remote.observeBlocked(uid).map { people -> people.sortedBy { person -> person.name.lowercase() } }

    // Disbanded groups come from the server so the cache can drop them.
    override suspend fun syncGroups(uid: String, onSynced: () -> Unit) {
        remote.observeGroups(uid).collect { groups ->
            groupDao.replaceAll(groups.filterNot { group -> group.disbanded }.map { group -> group.toEntity() })
            onSynced()
        }
    }

    // Upserts only, so the user's failed messages, which the server never got, stay until retried.
    override suspend fun syncMessages(groupId: String) {
        remote.observeMessages(groupId).collect { snapshot ->
            messageDao.upsertAll(snapshot.messages.map { message -> message.toEntity() })
            // Older messages than the server sends go too. The phone can't tell whether one of those was
            // deleted with its author's account.
            if (snapshot.fromServer) messageDao.deleteSentExcept(groupId, snapshot.messages.map { message -> message.id })
        }
    }

    // Only server times are compared, never the phone's clock: lastReadAt is the newest sent message
    // the user had when they last looked. Without a read time, everyone else's messages are new.
    override fun observeUnreadGroupIds(uid: String): Flow<Set<String>> = combine(
        messageDao.observeNewestByAuthor(),
        groupDao.observeReads(),
        observeBlocked(uid).catch { emit(emptySet()) },
    ) { newest, reads, blocked ->
        val readAt = reads.associate { read -> read.groupId to read.lastReadAt }
        newest.filter { row ->
            val lastRead = readAt[row.groupId]
            row.authorUid != uid && row.authorUid !in blocked && (lastRead == null || row.sentAt > lastRead)
        }.mapTo(mutableSetOf()) { row -> row.groupId }
    }

    // One listener per group, started again whenever the user joins or leaves one.
    override suspend fun syncLatestMessages(uid: String) {
        groupDao.observeAll()
            .map { entities -> entities.map { entity -> entity.toGroup() }.filter { group -> group.isMember(uid) }.map { group -> group.id } }
            .distinctUntilChanged()
            .collectLatest { groupIds ->
                coroutineScope {
                    for (groupId in groupIds) {
                        launch { keepLatestMessage(groupId) }
                    }
                }
            }
    }

    // Never moves back, so an older copy of the chat can't bring back a dot.
    override suspend fun markChatRead(groupId: String) {
        val newest = messageDao.observeNewestByAuthor().first()
            .filter { row -> row.groupId == groupId }
            .maxOfOrNull { row -> row.sentAt } ?: return
        val read = groupDao.getRead(groupId)
        if (read == null || newest > read.lastReadAt) groupDao.upsertRead(GroupReadEntity(groupId, newest))
    }

    private suspend fun keepLatestMessage(groupId: String) {
        try {
            remote.observeLatestMessage(groupId).collect { message ->
                if (message != null) messageDao.upsertAll(listOf(message.toEntity()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The server refuses a group the user just left; the next sync drops it.
        }
    }

    // The group takes the pod's id. The server checks the pod again, invites whoever is in it by then,
    // and refuses a second group for the same pod.
    override suspend fun keepGroup(podId: String, uid: String, name: String): String {
        val pod = podDao.getById(podId)?.toPod() ?: throw GroupActionException(GroupProblem.NOT_FOUND)
        pod.keepProblem(uid, name, now())?.let { problem -> throw GroupActionException(problem) }
        if (groupDao.getById(podId) != null) throw GroupActionException(GroupProblem.ALREADY_KEPT)
        val saved = remote.createGroup(pod.toNewGroup(name, now()))
        groupDao.upsertAll(listOf(saved.toEntity()))
        return saved.id
    }

    override suspend fun answerInvite(groupId: String, uid: String, accept: Boolean) =
        change(groupId, uid, { cached -> cached.respondProblem(uid, now()) }) { cached -> remote.answerInvite(cached, uid, accept) }

    override suspend fun leaveGroup(groupId: String, uid: String) =
        change(groupId, uid, { cached -> cached.leaveProblem(uid, now()) }) { cached -> remote.leaveGroup(cached, uid) }

    override suspend fun offerHandover(groupId: String, uid: String, toUid: String) =
        change(groupId, uid, { cached -> cached.handoverProblem(uid, toUid, now()) }) { group ->
            remote.offerHandover(group, uid, group.members.first { person -> person.uid == toUid })
        }

    override suspend fun withdrawHandover(groupId: String, uid: String) =
        change(groupId, uid, { cached -> cached.withdrawHandoverProblem(uid, now()) }) { cached -> remote.withdrawHandover(cached, uid) }

    override suspend fun acceptHandover(groupId: String, uid: String) =
        change(groupId, uid, { cached -> cached.acceptHandoverProblem(uid, now()) }) { cached -> remote.acceptHandover(cached, uid) }

    override suspend fun disbandGroup(groupId: String, uid: String) =
        change(groupId, uid, { cached -> cached.disbandProblem(uid, now()) }) { cached -> remote.disbandGroup(cached, uid) }

    override suspend fun propose(groupId: String, proposal: SessionProposal) {
        val uid = proposal.byUid
        change(groupId, uid, { cached -> cached.proposeProblem(uid, proposal, now()) }) { group ->
            val proposer = group.members.first { person -> person.uid == uid }
            remote.propose(group, proposal.copy(yes = emptyList(), no = emptyList()).withVote(proposer, canCome = true))
        }
    }

    override suspend fun vote(groupId: String, member: PodMember, canCome: Boolean) =
        change(groupId, member.uid, { cached -> cached.voteProblem(member.uid, now()) }) { cached -> remote.vote(cached, member, canCome) }

    override suspend fun schedule(groupId: String, uid: String): Pod {
        var pod: Pod? = null
        change(groupId, uid, { cached -> cached.scheduleProblem(uid, now()) }) { group ->
            val (saved, scheduled) = remote.schedule(group, uid)
            pod = scheduled
            saved
        }
        val scheduled = requireNotNull(pod)
        podDao.upsertAll(listOf(scheduled.toEntity()))
        return scheduled
    }

    override suspend fun sendMessage(groupId: String, author: PodMember, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MESSAGE_MAX) throw GroupActionException(GroupProblem.BAD_MESSAGE)
        cachedGroup(groupId).messageProblem(author.uid, now())?.let { problem -> throw GroupActionException(problem) }
        val message = GroupMessage(
            id = newId(),
            groupId = groupId,
            authorUid = author.uid,
            authorName = author.name,
            text = trimmed,
            sentAt = now(),
            status = MessageStatus.SENDING,
        )
        messageDao.upsertAll(listOf(message.toEntity()))
        deliver(message)
    }

    // Sends the same id again, so a message the server got after all isn't doubled.
    override suspend fun retryMessage(messageId: String) {
        val message = messageDao.getById(messageId)?.toMessage() ?: return
        if (message.status != MessageStatus.FAILED) return
        messageDao.setStatus(messageId, MessageStatus.SENDING)
        deliver(message.copy(status = MessageStatus.SENDING))
    }

    // A refused or failed message is marked FAILED so the chat can offer a retry. Cancellation
    // leaves it SENDING: Firestore still has it queued, and the sync marks it sent when it lands.
    private suspend fun deliver(message: GroupMessage) {
        try {
            remote.sendMessage(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messageDao.setStatus(message.id, MessageStatus.FAILED)
            return
        }
        messageDao.setStatus(message.id, MessageStatus.SENT)
    }

    override suspend fun report(groupId: String, messageId: String, reporterUid: String, reason: ReportReason) {
        val message = messageDao.getById(messageId) ?: throw GroupActionException(GroupProblem.NOT_FOUND)
        remote.report(MessageReport(groupId, messageId, reporterUid, message.authorUid, message.text, reason))
    }

    override suspend fun block(uid: String, blocked: PodMember) = remote.block(uid, blocked)

    override suspend fun unblock(uid: String, blockedUid: String) = remote.unblock(uid, blockedUid)

    override suspend fun clear() = groupDao.clear()

    private fun now() = clock.instant()

    private suspend fun cachedGroup(groupId: String): Group =
        groupDao.getById(groupId)?.toGroup() ?: throw GroupActionException(GroupProblem.NOT_FOUND)

    // Checks the cached copy first, so a change that can't work doesn't need the network. Then saves
    // what the server answered, including its copy when it refused, so the screen shows why.
    private suspend fun change(
        groupId: String,
        uid: String,
        problem: (Group) -> GroupProblem?,
        send: suspend (Group) -> Group,
    ) {
        val group = cachedGroup(groupId)
        problem(group)?.let { problem -> throw GroupActionException(problem) }
        val saved = try {
            send(group)
        } catch (e: GroupActionException) {
            e.latest?.let { latest -> store(latest, uid) }
            throw e
        }
        store(saved, uid)
    }

    // A group the user isn't in or invited to any more, or one that was disbanded, leaves the
    // cache with its chat.
    private suspend fun store(group: Group, uid: String) {
        if (group.disbanded || (!group.isMember(uid) && !group.isInvited(uid))) {
            groupDao.deleteWithMessages(group.id)
        } else {
            groupDao.upsertAll(listOf(group.toEntity()))
        }
    }
}
