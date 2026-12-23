package com.reconvene.data.remote

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.reconvene.data.model.DELETED_NAME
import com.reconvene.data.model.DELETED_UID
import kotlinx.coroutines.tasks.await
import java.time.Clock

// deletions/{uid} marks an account as being deleted. See the top of firebase/firestore.rules.
const val DELETIONS_COLLECTION = "deletions"
const val DELETION_STARTED_AT = "startedAt"

// Everything is read from the server, not the phone's cache, so nothing is missed. Writes are waited
// for, so offline this fails instead of looking finished.
class FirestoreAccountRemoteDataSource(
    private val firestore: FirebaseFirestore,
    private val clock: Clock,
) : AccountRemoteDataSource {

    private fun deletion(uid: String) = firestore.collection(DELETIONS_COLLECTION).document(uid)

    override suspend fun isDeletionStarted(uid: String): Boolean =
        deletion(uid).get(Source.SERVER).await().exists()

    override suspend fun startDeletion(uid: String) {
        if (isDeletionStarted(uid)) return
        deletion(uid).set(mapOf(DELETION_STARTED_AT to FieldValue.serverTimestamp())).await()
    }

    override suspend fun deleteChats(uid: String) {
        val chats = firestore.collection(CHATS_COLLECTION).whereArrayContains(ChatFields.ACCESS, uid)
        for (chat in chats.fromServer()) {
            chat.reference.update(
                FieldPath.of(ChatFields.ENDED), true,
                FieldPath.of(ChatFields.PEOPLE, uid), DELETED_NAME,
            ).await()
            deleteAll(chat.reference.collection(MESSAGES_COLLECTION))
        }
    }

    // Needs the index in firebase/firestore.indexes.json.
    override suspend fun deleteMessages(uid: String) =
        deleteAll(firestore.collectionGroup(MESSAGES_COLLECTION).whereEqualTo(MessageFields.AUTHOR_UID, uid))

    // A transaction, so a member leaving at the same moment can't be handed the group.
    override suspend fun leaveGroups(uid: String) {
        val groups = firestore.collection(GROUPS_COLLECTION).whereArrayContains(GroupFields.ACCESS, uid)
        for (found in groups.fromServer()) {
            firestore.runTransaction { transaction ->
                val latest = transaction.get(found.reference).data?.let { data -> groupFromFirestore(found.id, data) }
                if (latest == null) {
                    Log.w(TAG, "Skipped malformed group ${found.id}")
                } else {
                    val left = latest.withoutAccount(uid)
                    val changed = changedFields(latest, left).toMutableMap()
                    if (left.disbanded && !latest.disbanded) {
                        changed[GroupFields.DISBANDED_AT] = FieldValue.serverTimestamp()
                    }
                    if (changed.isNotEmpty()) transaction.update(found.reference, changed)
                }
            }.await()
        }
    }

    override suspend fun leavePods(uid: String) {
        val pods = firestore.collection(PODS_COLLECTION).whereGreaterThan(FieldPath.of(PodFields.MEMBERS, uid), "")
        for (pod in pods.fromServer()) {
            if (pod.getString(PodFields.HOST_UID) == uid) {
                leaveHostedPod(pod, uid)
            } else {
                pod.reference.update(
                    FieldPath.of(PodFields.MEMBERS, uid), FieldValue.delete(),
                    FieldPath.of(PodFields.STATES, uid), FieldValue.delete(),
                ).await()
            }
        }
    }

    // The rules want a pod that hasn't ended canceled, and one that has left as it was. They go by the
    // server's clock, so if the phone's is wrong and the first try is refused, the other one is right.
    private suspend fun leaveHostedPod(pod: DocumentSnapshot, uid: String) {
        val endsAt = instantOf(pod.get(PodFields.ENDS_AT))
        val seemsEnded = endsAt != null && endsAt <= clock.instant()
        try {
            forgetHost(pod, uid, cancel = !seemsEnded)
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            forgetHost(pod, uid, cancel = seemsEnded)
        }
    }

    private suspend fun forgetHost(pod: DocumentSnapshot, uid: String, cancel: Boolean) {
        val canceled = cancel || pod.getBoolean(PodFields.CANCELED) == true
        pod.reference.update(
            FieldPath.of(PodFields.HOST_UID), DELETED_UID,
            FieldPath.of(PodFields.HOST_NAME), DELETED_NAME,
            FieldPath.of(PodFields.MEMBERS, uid), FieldValue.delete(),
            FieldPath.of(PodFields.STATES, uid), FieldValue.delete(),
            FieldPath.of(PodFields.HOST_NOTE), FieldValue.delete(),
            FieldPath.of(PodFields.CANCELED), canceled,
        ).await()
    }

    override suspend fun deleteBlocks(uid: String) =
        deleteAll(firestore.collection(USERS_COLLECTION).document(uid).collection(BLOCKED_COLLECTION))

    // A few at a time rather than in one batch, because the rules can look up only so many documents
    // for each request.
    private suspend fun deleteAll(query: Query) {
        for (some in query.fromServer().chunked(DELETES_AT_ONCE)) {
            val deletes = some.map { document -> document.reference.delete() }
            deletes.forEach { delete -> delete.await() }
        }
    }

    private suspend fun Query.fromServer(): List<DocumentSnapshot> = get(Source.SERVER).await().documents

    private companion object {
        const val TAG = "FirestoreAccount"
        const val DELETES_AT_ONCE = 25
    }
}
