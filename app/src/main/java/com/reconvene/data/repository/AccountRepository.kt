package com.reconvene.data.repository

import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.asMember
import com.reconvene.data.remote.AccountRemoteDataSource
import com.reconvene.data.remote.ReviewSandbox
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

interface AccountRepository {
    // True when this user started deleting their account and it didn't finish, for example because the
    // phone went offline. They can't post or join anything until they finish it.
    suspend fun isDeletionUnfinished(uid: String): Boolean

    // Deletes the user's data, then their sign-in. idToken comes from signing in again just before.
    // Throws if any step fails. Every step can be repeated, so trying again picks up where it stopped.
    suspend fun deleteAccount(uid: String, idToken: String)

    // Signs in Google Play's reviewer and fills their sandbox before the screens load it.
    suspend fun signInAsReviewer(email: String, password: String)

    // What Delete account does for a reviewer: everything they made goes and they're signed out, but the
    // sign-in stays, because the next review uses it too.
    suspend fun clearReview(uid: String)
}

class FirebaseAccountRepository(
    private val auth: AuthRepository,
    private val remote: AccountRemoteDataSource,
    private val sandbox: ReviewSandbox,
    private val pods: PodRepository,
) : AccountRepository {

    override suspend fun isDeletionUnfinished(uid: String): Boolean = remote.isDeletionStarted(uid)

    // The sign-in goes last, since the rules allow each change only to the user making it. What's
    // stored on the phone is cleared when the sign-in goes (clearWhenUserChanges).
    override suspend fun deleteAccount(uid: String, idToken: String) {
        auth.confirmUser(idToken)
        remote.startDeletion(uid)
        remote.deleteChats(uid)
        remote.deleteMessages(uid)
        remote.leaveGroups(uid)
        remote.leavePods(uid)
        remote.deleteBlocks(uid)
        auth.deleteUser()
    }

    override suspend fun signInAsReviewer(email: String, password: String) {
        val reviewer = auth.signInAsReviewer(email, password)
        try {
            sandbox.fill(reviewer.asMember())
            // Discover may have asked before the samples were there.
            pods.refresh()
        } catch (e: Exception) {
            // Refused when the account isn't listed as a reviewer. Half signed in would only confuse.
            withContext(NonCancellable) { auth.signOut() }
            throw e
        }
    }

    override suspend fun clearReview(uid: String) {
        sandbox.clear(uid)
        auth.signOut()
    }
}

// Used when the build has no Firebase settings. Nobody can sign in, so there's no account to delete.
object UnavailableAccountRepository : AccountRepository {
    override suspend fun isDeletionUnfinished(uid: String) = false
    override suspend fun deleteAccount(uid: String, idToken: String): Unit =
        throw UnsupportedOperationException("There are no accounts without Firebase")
    override suspend fun signInAsReviewer(email: String, password: String): Unit =
        throw UnsupportedOperationException("There are no accounts without Firebase")
    override suspend fun clearReview(uid: String) = Unit
}
