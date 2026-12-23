package com.reconvene.data.remote

import android.util.Log
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.reconvene.data.model.Pod
import com.reconvene.data.model.PodActionException
import com.reconvene.data.model.PodActionProblem
import com.reconvene.data.model.PodMember
import com.reconvene.data.model.PodReport
import com.reconvene.data.model.PodTimer
import com.reconvene.data.model.QuickState
import java.time.Clock
import java.util.Date
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class FirestorePodRemoteDataSource(
    private val root: FirestoreRoot,
    private val clock: Clock,
) : PodRemoteDataSource {

    private val pods get() = root.collection(PODS_COLLECTION)

    // Source.SERVER fails when offline instead of quietly answering from Firestore's own cache.
    override suspend fun fetchPods(): List<Pod> {
        val snapshot = pods
            .whereGreaterThan(PodFields.ENDS_AT, Date.from(clock.instant()))
            .get(Source.SERVER)
            .await()
        return snapshot.documents.mapNotNull { document ->
            val pod = document.data?.let { data -> podFromFirestore(document.id, data) }
            if (pod == null) {
                Log.w(TAG, "Skipped malformed pod ${document.id}")
            }
            pod
        }
    }

    // members maps uid to name, so "has a name under this uid" finds the user's pods, past ones
    // included. Firestore indexes map keys by itself, and the rules let any BU user read pods.
    override suspend fun fetchMyPods(uid: String): List<Pod> {
        val snapshot = pods
            .whereGreaterThan(FieldPath.of(PodFields.MEMBERS, uid), "")
            .get(Source.SERVER)
            .await()
        return snapshot.documents.mapNotNull { document ->
            val pod = document.data?.let { data -> podFromFirestore(document.id, data) }
            if (pod == null) {
                Log.w(TAG, "Skipped malformed pod ${document.id}")
            }
            pod
        }
    }

    // A group's pods by the groupId each scheduled pod carries; Firestore indexes it by itself.
    override suspend fun fetchGroupPods(groupId: String): List<Pod> {
        val snapshot = pods
            .whereEqualTo(PodFields.GROUP_ID, groupId)
            .get(Source.SERVER)
            .await()
        return snapshot.documents.mapNotNull { document ->
            val pod = document.data?.let { data -> podFromFirestore(document.id, data) }
            if (pod == null) {
                Log.w(TAG, "Skipped malformed pod ${document.id}")
            }
            pod
        }
    }

    // Not awaited: Firestore saves the write on the device and sends it when the network is back.
    override suspend fun createPod(pod: Pod) {
        pods.document(pod.id)
            .set(pod.toFirestore())
            .addOnFailureListener { e -> Log.w(TAG, "Firestore rejected pod ${pod.id}", e) }
    }

    // A transaction reads the server's copy first. The security rules check the same limits.
    override suspend fun joinPod(pod: Pod, member: PodMember): Pod = changePod(pod.id) { transaction, document, latest ->
        if (latest.hasMember(member.uid)) {
            latest
        } else {
            latest.joinProblem(clock.instant())?.let { problem -> throw PodActionException(problem, latest) }
            transaction.update(document, FieldPath.of(PodFields.MEMBERS, member.uid), member.name)
            latest.withMember(member)
        }
    }

    override suspend fun leavePod(pod: Pod, uid: String): Pod = changePod(pod.id) { transaction, document, latest ->
        if (latest.hostUid == uid) throw PodActionException(PodActionProblem.HOST_CANNOT_LEAVE, latest)
        if (!latest.hasMember(uid)) {
            latest
        } else {
            if (latest.states.containsKey(uid)) {
                transaction.update(
                    document,
                    FieldPath.of(PodFields.MEMBERS, uid), FieldValue.delete(),
                    FieldPath.of(PodFields.STATES, uid), FieldValue.delete(),
                )
            } else {
                transaction.update(document, FieldPath.of(PodFields.MEMBERS, uid), FieldValue.delete())
            }
            latest.withoutMember(uid)
        }
    }

    // A transaction too, so canceling fails offline like joining does, instead of the button spinning until the network is back.
    override suspend fun cancelPod(pod: Pod, uid: String): Pod = changePod(pod.id) { transaction, document, latest ->
        latest.cancelProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem, latest) }
        if (latest.canceled) {
            latest
        } else {
            transaction.update(document, PodFields.CANCELED, true)
            latest.copy(canceled = true)
        }
    }

    override fun observePod(podId: String): Flow<Pod?> = callbackFlow {
        val registration = pods.document(podId).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            // A snapshot from Firestore's own cache can be older than Room's copy, so only the server's counts.
            if (snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
            trySend(snapshot.data?.let { data -> podFromFirestore(podId, data) })
        }
        awaitClose { registration.remove() }
    }

    override suspend fun setQuickState(pod: Pod, uid: String, state: QuickState?): Pod =
        changePod(pod.id) { transaction, document, latest ->
            latest.quickStateProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem, latest) }
            transaction.update(document, FieldPath.of(PodFields.STATES, uid), state?.name ?: FieldValue.delete())
            latest.withQuickState(uid, state)
        }

    override suspend fun setHostNote(pod: Pod, uid: String, note: String?): Pod =
        changePod(pod.id) { transaction, document, latest ->
            latest.hostNoteProblem(uid, clock.instant())?.let { problem -> throw PodActionException(problem, latest) }
            transaction.update(document, PodFields.HOST_NOTE, note ?: FieldValue.delete())
            latest.withHostNote(note)
        }

    override suspend fun setTimer(pod: Pod, uid: String, timer: PodTimer?): Pod =
        changePod(pod.id) { transaction, document, latest ->
            val problem = latest.timerProblem(uid, clock.instant())
            if (problem != null) throw PodActionException(problem, latest)
            if (timer == null) {
                transaction.update(document, PodFields.TIMER, FieldValue.delete())
            } else {
                val fields = mapOf(
                    TimerFields.KIND to timer.kind.name,
                    TimerFields.MINUTES to timer.minutes.toLong(),
                    TimerFields.STARTED_AT to FieldValue.serverTimestamp(),
                )
                transaction.update(document, PodFields.TIMER, fields)
            }
            latest.withTimer(timer)
        }

    // Transactions need the network; offline this fails instead of queueing.
    // Copies the server's pod, not the phone's, because the rules compare the copy with it.
    override suspend fun reportPod(report: PodReport) {
        val reportDocument = root.collection(REPORTS_COLLECTION).document(report.documentId)
        changePod(report.pod.id) { transaction, _, latest ->
            if (!transaction.get(reportDocument).exists()) {
                transaction.set(reportDocument, report.copy(pod = latest).toNewFirestoreReport())
            }
            latest
        }
    }

    private suspend fun changePod(
        podId: String,
        change: (Transaction, DocumentReference, Pod) -> Pod,
    ): Pod {
        val document = pods.document(podId)
        try {
            return root.firestore.runTransaction { transaction ->
                val latest = transaction.get(document).data?.let { data -> podFromFirestore(podId, data) }
                    ?: throw PodActionException(PodActionProblem.NOT_FOUND)
                change(transaction, document, latest)
            }.await()
        } catch (e: Exception) {
            throw generateSequence<Throwable>(e) { error -> error.cause }.filterIsInstance<PodActionException>().firstOrNull() ?: e
        }
    }

    private companion object {
        const val TAG = "FirestorePods"
    }
}
