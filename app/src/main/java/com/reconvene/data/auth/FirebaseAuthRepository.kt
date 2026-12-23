package com.reconvene.data.auth

import android.util.Log
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await

class FirebaseAuthRepository(private val auth: FirebaseAuth) : AuthRepository {

    override val isAvailable = true

    override val currentUser: Flow<SignedInUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth -> trySend(firebaseAuth.currentUser?.toSignedInUser()) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged()

    override suspend fun signInWithGoogleIdToken(idToken: String): SignedInUser {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val user = try {
            auth.signInWithCredential(credential).await().user
        } catch (e: Exception) {
            Log.w(TAG, "Firebase sign-in failed", e)
            throw e
        }
        val signedIn = user?.toSignedInUser()
        if (signedIn == null) {
            Log.w(TAG, "Rejected a non-BU account")
            auth.signOut()
            throw NotBuAccountException()
        }
        return signedIn
    }

    override suspend fun signInAsReviewer(email: String, password: String): SignedInUser {
        val signedIn = auth.signInWithEmailAndPassword(email, password).await().user?.toSignedInUser()
        if (signedIn == null) {
            auth.signOut()
            throw IllegalStateException("Not a review account")
        }
        return signedIn
    }

    override suspend fun signOut() {
        auth.signOut()
    }

    override suspend fun confirmUser(idToken: String) {
        val user = checkNotNull(auth.currentUser) { "Nobody is signed in" }
        try {
            user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            if (e.errorCode == USER_MISMATCH) throw DifferentAccountException()
            throw e
        } catch (e: FirebaseAuthInvalidUserException) {
            // Another BU account that never signed in here.
            throw DifferentAccountException()
        }
    }

    override suspend fun deleteUser() {
        checkNotNull(auth.currentUser) { "Nobody is signed in" }.delete().await()
    }

    // Null for anyone who isn't a verified BU user or a reviewer, so a stray session never counts as
    // signed in.
    private fun FirebaseUser.toSignedInUser(): SignedInUser? {
        val email = email
        if (email != null && isReviewer()) return SignedInUser(uid, email, REVIEWER_NAME, isReviewer = true)
        if (!isAllowedBuEmail(email, isEmailVerified) || email == null) return null
        return SignedInUser(uid = uid, email = email, displayName = displayName)
    }

    private companion object {
        const val TAG = "FirebaseAuth"
        const val REVIEWER_NAME = "App reviewer"
        const val USER_MISMATCH = "ERROR_USER_MISMATCH"
    }
}

// Students only ever sign in with Google, so a password means a reviewer.
fun FirebaseUser.isReviewer(): Boolean =
    !isAllowedBuEmail(email, isEmailVerified) && providerData.any { info -> info.providerId == EmailAuthProvider.PROVIDER_ID }
