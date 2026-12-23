package com.reconvene.data.auth

import com.reconvene.data.model.MEMBER_NAME_MAX
import com.reconvene.data.model.PodMember
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class SignedInUser(
    val uid: String,
    val email: String,
    val displayName: String?,
    // Google Play's review account, which works in its own sandbox (ReviewSandbox.kt).
    val isReviewer: Boolean = false,
)

class NotBuAccountException : Exception("Only verified @bu.edu Google accounts can sign in")

class DifferentAccountException : Exception("That isn't the signed-in account")

interface AuthRepository {
    // False when the build has no Firebase settings, so there is nothing to sign in to.
    val isAvailable: Boolean

    // The signed-in BU user, or null. Emits again on sign-in and sign-out.
    val currentUser: Flow<SignedInUser?>

    suspend fun signInWithGoogleIdToken(idToken: String): SignedInUser

    // The only sign-in with a password. The rules allow it nothing unless the account is listed as a
    // reviewer in the Firebase console.
    suspend fun signInAsReviewer(email: String, password: String): SignedInUser

    suspend fun signOut()

    // Checks that the person holding the phone is the signed-in user, which Firebase wants just before
    // deleting an account. Throws DifferentAccountException for anyone else's token.
    suspend fun confirmUser(idToken: String)

    // Deletes the sign-in itself, which also signs out.
    suspend fun deleteUser()
}

const val BU_EMAIL_DOMAIN = "bu.edu"

// The account picker only offers bu.edu accounts, but that is a convenience, not a check.
// This runs on the token Firebase verified. Firestore rules repeat it on the server.
fun isAllowedBuEmail(email: String?, emailVerified: Boolean): Boolean =
    emailVerified && email != null && email.lowercase().endsWith("@$BU_EMAIL_DOMAIN")

// Used when the build has no Firebase settings (CI, a clean checkout).
object UnavailableAuthRepository : AuthRepository {
    override val isAvailable = false
    override val currentUser: Flow<SignedInUser?> = flowOf(null)
    override suspend fun signInWithGoogleIdToken(idToken: String): SignedInUser =
        throw UnsupportedOperationException("Sign-in needs the Firebase settings in local.properties")
    override suspend fun signInAsReviewer(email: String, password: String): SignedInUser =
        throw UnsupportedOperationException("Sign-in needs the Firebase settings in local.properties")
    override suspend fun signOut() = Unit
    override suspend fun confirmUser(idToken: String) = Unit
    override suspend fun deleteUser() = Unit
}

// When no Firebase:
val LOCAL_USER = SignedInUser(uid = "local-user", email = "", displayName = "You")

// Who creates and joins pods: the signed-in BU user, LOCAL_USER without Firebase, or null when signed out.
fun AuthRepository.actingUser(): Flow<SignedInUser?> = if (isAvailable) currentUser else flowOf(LOCAL_USER)

// How the user appears on a pod
fun SignedInUser.asMember(): PodMember {
    val trimmed = displayName?.trim()
    val name = if (trimmed != null && trimmed.isNotEmpty()) trimmed else email.substringBefore('@')
    return PodMember(uid = uid, name = name.take(MEMBER_NAME_MAX))
}
