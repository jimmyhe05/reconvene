package com.reconvene.data.remote

import android.util.Log
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.reconvene.data.model.ChatMessageReport
import com.reconvene.data.model.GroupMessage
import com.reconvene.data.model.PrivateChat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

// Private chats in Firestore. Writes are plain writes and batches, not transactions, so they queue
// while offline like group chat.
class FirestoreChatRemoteDataSource(private val firestore: FirebaseFirestore) : ChatRemoteDataSource {

    private val chats get() = firestore.collection(CHATS_COLLECTION)

    private fun messages(chatId: String) = chats.document(chatId).collection(MESSAGES_COLLECTION)

    override fun observeChats(uid: String): Flow<List<PrivateChat>> = callbackFlow {
        val registration = chats.whereArrayContains(ChatFields.ACCESS, uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
            } else {
                val found = snapshot?.documents.orEmpty().mapNotNull { document ->
                    // Until the server stamps a new message, its time is the phone's estimate.
                    val chat = document.getData(ServerTimestampBehavior.ESTIMATE)
                        ?.let { data -> chatFromFirestore(document.id, data) }
                    if (chat == null) {
                        Log.w(TAG, "Skipped malformed chat ${document.id}")
                    }
                    chat
                }
                trySend(found)
            }
        }
        awaitClose { registration.remove() }
    }

    // Metadata changes are included so a message turns from sending to sent as soon as the server has it.
    override fun observeMessages(chatId: String): Flow<List<GroupMessage>> = callbackFlow {
        val registration = messages(chatId)
            .orderBy(MessageFields.SENT_AT)
            .limitToLast(MESSAGE_HISTORY)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    close(error)
                } else {
                    val found = snapshot?.documents.orEmpty().mapNotNull { document ->
                        val message = document.getData(ServerTimestampBehavior.ESTIMATE)
                            ?.let { data -> messageFromFirestore(document.id, chatId, data, document.metadata.hasPendingWrites()) }
                        if (message == null) {
                            Log.w(TAG, "Skipped malformed message ${document.id} in $chatId")
                        }
                        message
                    }
                    trySend(found)
                }
            }
        awaitClose { registration.remove() }
    }

    override suspend fun start(chat: PrivateChat, first: GroupMessage) {
        val batch = firestore.batch()
        val document = messages(chat.id).document(first.id)
        batch.set(chats.document(chat.id), chat.toNewFirestoreChat())
        batch.set(document, first.toNewFirestoreChatMessage(chat.expiresAt))
        commit(batch, document, first)
    }

    override suspend fun send(chat: PrivateChat, message: GroupMessage) {
        val batch = firestore.batch()
        val document = messages(chat.id).document(message.id)
        batch.set(document, message.toNewFirestoreChatMessage(chat.expiresAt))
        batch.update(chats.document(chat.id), chat.stampFor(message.authorUid))
        commit(batch, document, message)
    }

    // The rules refuse ending an ended chat, which is fine, so the result isn't waited for.
    override suspend fun end(chatId: String) {
        chats.document(chatId).update(ChatFields.ENDED, true)
    }

    // From the server when it can be reached, from the cache otherwise. Each delete queues; the
    // server takes them after the end that's queued before them.
    // From the server, not the phone's cache, which may not hold every message. Offline this throws, so
    // the caller tries again later.
    override suspend fun deleteMessages(chatId: String) {
        val found = messages(chatId).get(Source.SERVER).await()
        for (document in found.documents) {
            document.reference.delete()
        }
    }

    override suspend fun report(report: ChatMessageReport) {
        val document = firestore.collection(REPORTS_COLLECTION).document(report.documentId)
        firestore.runTransaction { transaction ->
            if (!transaction.get(document).exists()) transaction.set(document, report.toNewFirestoreReport())
        }.await()
    }

    // A retry of a write the server got after all is refused, since messages can't be changed and a
    // chat can't be started twice. That counts as sent.
    private suspend fun commit(batch: WriteBatch, document: DocumentReference, message: GroupMessage) {
        try {
            batch.commit().await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && isOnServer(document, message)) return
            throw e
        }
    }

    private suspend fun isOnServer(document: DocumentReference, message: GroupMessage): Boolean = try {
        document.get(Source.SERVER).await().getString(MessageFields.AUTHOR_UID) == message.authorUid
    } catch (e: FirebaseFirestoreException) {
        false
    }

    private companion object {
        const val TAG = "FirestoreChats"
        const val MESSAGE_HISTORY = 300L
    }
}
