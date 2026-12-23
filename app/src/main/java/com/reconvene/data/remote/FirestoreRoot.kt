package com.reconvene.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore

// Where a Google Play reviewer's pods, groups and chats live, apart from the students'.
const val REVIEW_SANDBOX = "review/sandbox"

// The top of the data the signed-in user works in: the sandbox for a reviewer, the database itself for
// everyone else. Looked up on each call, since the data sources outlive a sign-in. The rules allow each
// of them only their own side, so a mistake here is refused rather than mixing the two.
class FirestoreRoot(val firestore: FirebaseFirestore, private val isReviewer: () -> Boolean) {
    fun collection(name: String): CollectionReference =
        if (isReviewer()) firestore.document(REVIEW_SANDBOX).collection(name) else firestore.collection(name)
}
