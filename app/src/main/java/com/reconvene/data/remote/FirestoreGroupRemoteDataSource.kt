package com.reconvene.data.remote

import android.util.Log
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupActionException
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.GroupProblem
import com.reconvene.data.model.MessageReport
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.SessionProposal
import com.reconvene.data.model.keepProblem
import com.reconvene.data.model.toNewGroup
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

// Groups in Firestore. Every change is a transaction that reads the server's copy, checks it with the
// same rules as the app (Group.kt), and writes only the fields that change. firebase/firestore.rules
// checks the same things again. Transactions need the network, so changes fail offline instead of
// queueing; the cached groups stay readable. Chat messages and blocks are the exception: they are
// plain writes, which queue.
class FirestoreGroupRemoteDataSource(
    private val root: FirestoreRoot,
    private val clock: Clock,
) : GroupRemoteDataSource {

    private val groups get() = root.collection(GROUPS_COLLECTION)
    private val pods get() = root.collection(PODS_COLLECTION)

    private fun messages(groupId: String) = groups.document(groupId).collection(MESSAGES_COLLECTION)

    private fun blocked(uid: String) =
        root.collection(USERS_COLLECTION).document(uid).collection(BLOCKED_COLLECTION)

    // Live while collected. Offline it answers from Firestore's own cache and catches up later. A
    // group the user left or declined drops out of the results, so the repository drops it too.
    override fun observeGroups(uid: String): Flow<List<Group>> = callbackFlow {
        val registration = groups.whereArrayContains(GroupFields.ACCESS, uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
            } else {
                val found = snapshot?.documents.orEmpty().mapNotNull { document ->
                    val group = document.data?.let { data -> groupFromFirestore(document.id, data) }
                    if (group == null) {
                        Log.w(TAG, "Skipped malformed group ${document.id}")
                    }
                    group
                }
                trySend(found)
            }
        }
        awaitClose { registration.remove() }
    }

    // From the server, not the cache. The rules refuse the read once the user isn't in the group.
    override suspend fun fetchGroup(groupId: String): Group? = try {
        val snapshot = groups.document(groupId).get(Source.SERVER).await()
        snapshot.data?.let { data -> groupFromFirestore(groupId, data) }
    } catch (e: FirebaseFirestoreException) {
        if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
        null
    }

    // Reads the pod on the server too, so the group invites whoever is in it now, and fails if the
    // pod already has a group (the group's id is the pod's).
    override suspend fun createGroup(group: Group): Group = transaction {
        val podDocument = pods.document(group.fromPodId)
        val groupDocument = groups.document(group.fromPodId)
        val pod = get(podDocument).data?.let { data -> podFromFirestore(podDocument.id, data) }
            ?: throw GroupActionException(GroupProblem.NOT_FOUND)
        if (get(groupDocument).exists()) throw GroupActionException(GroupProblem.ALREADY_KEPT)
        pod.keepProblem(group.hostUid, group.name, clock.instant())?.let { problem -> throw GroupActionException(problem) }
        val saved = pod.toNewGroup(group.name, clock.instant())
        set(groupDocument, saved.toNewFirestoreGroup())
        saved
    }

    override suspend fun answerInvite(group: Group, uid: String, accept: Boolean): Group =
        change(group.id, { latest -> latest.respondProblem(uid, clock.instant()) }) { latest -> latest.withInviteAnswered(uid, accept) }

    override suspend fun leaveGroup(group: Group, uid: String): Group =
        change(group.id, { latest -> latest.leaveProblem(uid, clock.instant()) }) { latest -> latest.withoutMember(uid) }

    override suspend fun offerHandover(group: Group, uid: String, to: PodMember): Group =
        change(group.id, { latest -> latest.handoverProblem(uid, to.uid, clock.instant()) }) { latest ->
            // The name as the group has it, which is what the rules compare against.
            latest.withHandoverOffered(latest.members.first { person -> person.uid == to.uid })
        }

    override suspend fun withdrawHandover(group: Group, uid: String): Group =
        change(group.id, { latest -> latest.withdrawHandoverProblem(uid, clock.instant()) }) { latest -> latest.withoutHandover() }

    override suspend fun acceptHandover(group: Group, uid: String): Group =
        change(group.id, { latest -> latest.acceptHandoverProblem(uid, clock.instant()) }) { latest -> latest.withHandoverAccepted() }

    // Soft: the document stays, marked disbanded with the server's time. Disbanding twice does nothing.
    override suspend fun disbandGroup(group: Group, uid: String): Group = transaction {
        val document = groups.document(group.id)
        val latest = readGroup(this, group.id)
        latest.disbandProblem(uid, clock.instant())?.let { problem -> throw GroupActionException(problem, latest) }
        if (latest.disbanded) {
            latest
        } else {
            update(document, mapOf(GroupFields.DISBANDED to true, GroupFields.DISBANDED_AT to FieldValue.serverTimestamp()))
            latest.copy(disbanded = true)
        }
    }

    // The latest messages, oldest first, live while collected. Metadata changes are included so a
    // message turns from sending to sent as soon as the server has it. Fails if the user isn't a
    // member, since the rules refuse the read.
    override fun observeMessages(groupId: String): Flow<MessageSnapshot> = callbackFlow {
        val registration = messages(groupId)
            .orderBy(MessageFields.SENT_AT)
            .limitToLast(MESSAGE_HISTORY)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    close(error)
                } else {
                    val found = snapshot?.documents.orEmpty().mapNotNull { document ->
                        // Until the server stamps a new message, its time is the phone's estimate.
                        val message = document.getData(ServerTimestampBehavior.ESTIMATE)
                            ?.let { data -> messageFromFirestore(document.id, groupId, data, document.metadata.hasPendingWrites()) }
                        if (message == null) {
                            Log.w(TAG, "Skipped malformed message ${document.id} in $groupId")
                        }
                        message
                    }
                    val completeSince = when {
                        snapshot == null || snapshot.metadata.isFromCache -> null
                        snapshot.size() < MESSAGE_HISTORY -> Instant.EPOCH
                        else -> found.firstOrNull()?.sentAt
                    }
                    trySend(MessageSnapshot(found, completeSince))
                }
            }
        awaitClose { registration.remove() }
    }

    // One document per group, so the Groups tab can watch every group cheaply. Fails like
    // observeMessages for someone who isn't a member.
    override fun observeLatestMessage(groupId: String): Flow<GroupMessage?> = callbackFlow {
        val registration = messages(groupId)
            .orderBy(MessageFields.SENT_AT)
            .limitToLast(1)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                } else {
                    val document = snapshot?.documents?.lastOrNull()
                    val data = document?.getData(ServerTimestampBehavior.ESTIMATE)
                    val message = if (document == null || data == null) {
                        null
                    } else {
                        messageFromFirestore(document.id, groupId, data, document.metadata.hasPendingWrites())
                    }
                    trySend(message)
                }
            }
        awaitClose { registration.remove() }
    }

    // A plain write, not a transaction, so it queues while offline and lands when the phone is back.
    // The task finishes only once the server has accepted or refused it.
    override suspend fun sendMessage(message: GroupMessage) {
        val document = messages(message.groupId).document(message.id)
        try {
            document.set(message.toNewFirestoreMessage()).await()
        } catch (e: FirebaseFirestoreException) {
            // Messages can't be changed, so a retry of one the server got after all is refused.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && isOnServer(document, message)) return
            throw e
        }
    }

    // Replaces any earlier proposal and its votes. The proposer counts as coming, under their name in
    // the group, which is what the rules compare against.
    override suspend fun propose(group: Group, proposal: SessionProposal): Group =
        change(group.id, { latest -> latest.proposeProblem(proposal.byUid, proposal, clock.instant()) }) { latest ->
            val proposer = latest.members.first { person -> person.uid == proposal.byUid }
            latest.withProposal(proposal.copy(yes = emptyList(), no = emptyList()).withVote(proposer, canCome = true))
        }

    override suspend fun vote(group: Group, member: PodMember, canCome: Boolean): Group =
        change(group.id, { latest -> latest.voteProblem(member.uid, clock.instant()) }) { latest ->
            latest.withVote(latest.members.first { person -> person.uid == member.uid }, canCome)
        }

    // One transaction makes the pod and clears the proposal, so a proposal is scheduled at most once.
    // The pod takes the proposal's id and is public in Discover like any other.
    override suspend fun schedule(group: Group, uid: String): Pair<Group, Pod> = transaction {
        val latest = readGroup(this, group.id)
        latest.scheduleProblem(uid, clock.instant())?.let { problem -> throw GroupActionException(problem, latest) }
        val pod = latest.scheduledPod()
        val saved = latest.withoutProposal()
        set(pods.document(pod.id), pod.toFirestore())
        update(groups.document(group.id), changedFields(latest, saved))
        saved to pod
    }

    // Live while collected, from Firestore's cache when offline, so a block hides messages at once.
    override fun observeBlocked(uid: String): Flow<List<PodMember>> = callbackFlow {
        val registration = blocked(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
            } else {
                val found = snapshot?.documents.orEmpty().mapNotNull { document ->
                    val person = document.data?.let { data -> blockedFromFirestore(document.id, data) }
                    if (person == null) {
                        Log.w(TAG, "Skipped malformed block ${document.id}")
                    }
                    person
                }
                trySend(found)
            }
        }
        awaitClose { registration.remove() }
    }

    // Reporting the same message twice does nothing the second time. Needs the network.
    override suspend fun report(report: MessageReport) = transaction {
        val document = root.collection(REPORTS_COLLECTION).document(report.documentId)
        if (!get(document).exists()) set(document, report.toNewFirestoreReport())
    }

    // Plain writes that apply on the phone at once and reach the server when they can, so they
    // don't wait for the network. The rules refuse only a malformed write, which the app doesn't make.
    override suspend fun block(uid: String, blocked: PodMember) {
        blocked(uid).document(blocked.uid).set(blocked.toNewFirestoreBlock())
    }

    override suspend fun unblock(uid: String, blockedUid: String) {
        blocked(uid).document(blockedUid).delete()
    }

    private suspend fun change(
        groupId: String,
        problem: (Group) -> GroupProblem?,
        apply: (Group) -> Group,
    ): Group = transaction {
        val latest = readGroup(this, groupId)
        problem(latest)?.let { problem -> throw GroupActionException(problem, latest) }
        val saved = apply(latest)
        val changed = changedFields(latest, saved)
        if (changed.isNotEmpty()) update(groups.document(groupId), changed)
        saved
    }

    private suspend fun isOnServer(document: DocumentReference, message: GroupMessage): Boolean = try {
        document.get(Source.SERVER).await().getString(MessageFields.AUTHOR_UID) == message.authorUid
    } catch (e: FirebaseFirestoreException) {
        false
    }

    private fun readGroup(transaction: Transaction, groupId: String): Group {
        val snapshot = transaction.get(groups.document(groupId))
        return snapshot.data?.let { data -> groupFromFirestore(groupId, data) }
            ?: throw GroupActionException(GroupProblem.NOT_FOUND)
    }

    // Firestore may wrap an exception thrown inside the transaction, so find ours again.
    private suspend fun <T> transaction(block: Transaction.() -> T): T {
        try {
            return root.firestore.runTransaction { transaction -> transaction.block() }.await()
        } catch (e: Exception) {
            throw generateSequence<Throwable>(e) { error -> error.cause }.filterIsInstance<GroupActionException>().firstOrNull() ?: e
        }
    }

    private companion object {
        const val TAG = "FirestoreGroups"

        // A semester of chat can grow long; the screen shows the latest this many.
        const val MESSAGE_HISTORY = 300L
    }
}
