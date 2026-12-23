package com.reconvene.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.reconvene.data.auth.LOCAL_USER
import com.reconvene.data.model.Group
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.newPrivateChat
import kotlinx.coroutines.tasks.await
import java.time.Clock
import java.time.Duration
import java.util.Date

// The place a Google Play reviewer tries the app in. A reviewer is alone there, so it's filled with the
// sample pods, groups and chats, whose people are made up.
interface ReviewSandbox {
    // Starts it over with fresh samples, since pods from the last review have ended by now.
    suspend fun fill(reviewer: PodMember)

    suspend fun clear(uid: String)
}

class FirestoreReviewSandbox(
    private val firestore: FirebaseFirestore,
    private val clock: Clock,
) : ReviewSandbox {

    private fun collection(name: String): CollectionReference = firestore.document(REVIEW_SANDBOX).collection(name)

    override suspend fun fill(reviewer: PodMember) {
        clear(reviewer.uid)
        val batch = firestore.batch()
        samplePods(clock).forEach { pod -> batch.set(collection(PODS_COLLECTION).document(pod.id), pod.toFirestore()) }
        val groups = sampleGroups(clock).map { group -> group.withYouAs(reviewer) }
        groups.forEach { group -> batch.set(collection(GROUPS_COLLECTION).document(group.id), group.toNewFirestoreGroup()) }
        sampleMessages(clock).map { message -> message.withYouAs(reviewer) }.forEach { message ->
            val messages = collection(GROUPS_COLLECTION).document(message.groupId).collection(MESSAGES_COLLECTION)
            batch.set(messages.document(message.id), message.toNewFirestoreMessage() + sentAt(message))
        }
        // A private chat the reviewer started and a sample person answered, so it can be written in.
        val group = groups.first()
        val other = group.members.first { member -> member.uid != reviewer.uid }
        val now = clock.instant()
        val chat = group.newPrivateChat(reviewer.uid, other.uid, now).copy(answered = true, lastMessageBy = other.uid)
        val chatDocument = collection(CHATS_COLLECTION).document(chat.id)
        batch.set(chatDocument, chat.toNewFirestoreChat())
        listOf(
            GroupMessage("c1", chat.id, reviewer.uid, reviewer.name, "Could you share your notes?", now.minus(Duration.ofMinutes(9))),
            GroupMessage("c2", chat.id, other.uid, other.name, "Sure, I'll bring them.", now.minus(Duration.ofMinutes(4))),
        ).forEach { message ->
            batch.set(
                chatDocument.collection(MESSAGES_COLLECTION).document(message.id),
                message.toNewFirestoreChatMessage(chat.expiresAt) + sentAt(message),
            )
        }
        batch.commit().await()
    }

    override suspend fun clear(uid: String) {
        val found = mutableListOf<DocumentReference>()
        for (name in listOf(GROUPS_COLLECTION, CHATS_COLLECTION)) {
            for (parent in documents(collection(name))) {
                found += documents(parent.collection(MESSAGES_COLLECTION))
                found += parent
            }
        }
        found += documents(collection(PODS_COLLECTION))
        found += documents(collection(REPORTS_COLLECTION))
        found += documents(collection(USERS_COLLECTION).document(uid).collection(BLOCKED_COLLECTION))
        for (some in found.chunked(WRITES_PER_BATCH)) {
            val batch = firestore.batch()
            some.forEach { document -> batch.delete(document) }
            batch.commit().await()
        }
    }

    private suspend fun documents(collection: CollectionReference): List<DocumentReference> =
        collection.get(Source.SERVER).await().documents.map { document -> document.reference }

    // The samples' own times, not the moment they're written.
    private fun sentAt(message: GroupMessage) = mapOf(MessageFields.SENT_AT to Date.from(message.sentAt))

    private companion object {
        const val WRITES_PER_BATCH = 400
    }
}

// The samples have a stand-in for whoever is using the app; these put a real user in that place.
internal fun Group.withYouAs(user: PodMember): Group {
    fun swap(person: PodMember) = if (person.uid == LOCAL_USER.uid) user else person
    return copy(
        hostUid = if (hostUid == LOCAL_USER.uid) user.uid else hostUid,
        members = members.map(::swap),
        invited = invited.map(::swap),
    )
}

internal fun GroupMessage.withYouAs(user: PodMember): GroupMessage =
    if (authorUid == LOCAL_USER.uid) copy(authorUid = user.uid, authorName = user.name) else this
