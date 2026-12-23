package com.reconvene.testing

import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.SignedInUser
import kotlinx.coroutines.flow.MutableStateFlow

val TERRIER = SignedInUser(uid = "terrier", email = "terrier@bu.edu", displayName = "Terrier")

val REVIEWER = SignedInUser(uid = "reviewer", email = "review@example.com", displayName = "App reviewer", isReviewer = true)

class TestAuthRepository(user: SignedInUser? = TERRIER) : AuthRepository {
    override val isAvailable = true
    override val currentUser = MutableStateFlow(user)

    override suspend fun signInWithGoogleIdToken(idToken: String): SignedInUser {
        currentUser.value = TERRIER
        return TERRIER
    }

    override suspend fun signInAsReviewer(email: String, password: String): SignedInUser {
        currentUser.value = REVIEWER
        return REVIEWER
    }

    override suspend fun signOut() {
        currentUser.value = null
    }

    override suspend fun confirmUser(idToken: String) = Unit

    override suspend fun deleteUser() = signOut()
}
