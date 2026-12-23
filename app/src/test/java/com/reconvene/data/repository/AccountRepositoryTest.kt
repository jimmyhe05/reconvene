package com.reconvene.data.repository

import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.DifferentAccountException
import com.reconvene.data.model.PodMember
import com.reconvene.data.remote.AccountRemoteDataSource
import com.reconvene.data.remote.FakePodRemoteDataSource
import com.reconvene.data.remote.ReviewSandbox
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.REVIEWER
import com.reconvene.testing.TERRIER
import com.reconvene.testing.TestAuthRepository
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRepositoryTest {

    private val now = Instant.parse("2026-11-16T15:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val steps = mutableListOf<String>()
    private val remote = RecordingRemote()
    private val auth = RecordingAuth()
    private val podDao = GroupTestPodDao()
    private val pods = OfflineFirstPodRepository(podDao, FakePodRemoteDataSource(clock), clock)
    private val sandbox = RecordingSandbox()
    private val repository = FirebaseAccountRepository(auth, remote, sandbox, pods)

    @Test
    fun marksTheDeletionFirstAndDeletesTheSignInLast() = runTest {
        repository.deleteAccount(TERRIER.uid, "token")

        assertEquals(listOf("confirm", "start", "chats", "messages", "groups", "pods", "blocks", "sign-in"), steps)
    }

    @Test
    fun anotherAccountDeletesNothing() {
        auth.isSameUser = false

        assertThrows(DifferentAccountException::class.java) { runTest { repository.deleteAccount(TERRIER.uid, "token") } }

        assertEquals(listOf("confirm"), steps)
    }

    @Test
    fun aFailureKeepsTheSignInSoItCanBeFinished() {
        remote.failAt = "groups"

        assertThrows(IOException::class.java) { runTest { repository.deleteAccount(TERRIER.uid, "token") } }

        assertEquals("groups", steps.last())
        assertEquals(TERRIER, auth.currentUser.value)
    }

    @Test
    fun aReviewerGetsAFilledSandboxAndKeepsTheSignInAfterDeleting() = runTest {
        repository.signInAsReviewer("review@example.com", "secret")
        assertEquals(listOf("fill reviewer"), steps)
        assertEquals(REVIEWER, auth.currentUser.value)
        assertTrue(pods.observePods().first().isNotEmpty())

        repository.clearReview(REVIEWER.uid)
        assertEquals(listOf("fill reviewer", "clear reviewer"), steps)
        assertNull(auth.currentUser.value)
    }

    @Test
    fun anAccountTheRulesRefuseIsSignedOutAgain() {
        sandbox.isRefused = true

        assertThrows(IOException::class.java) { runTest { repository.signInAsReviewer("someone@example.com", "x") } }

        assertNull(auth.currentUser.value)
    }

    private inner class RecordingSandbox : ReviewSandbox {
        var isRefused = false

        override suspend fun fill(reviewer: PodMember) {
            if (isRefused) throw IOException("refused")
            steps += "fill ${reviewer.uid}"
        }

        override suspend fun clear(uid: String) {
            steps += "clear $uid"
        }
    }

    private inner class RecordingAuth(
        private val inner: TestAuthRepository = TestAuthRepository(),
    ) : AuthRepository by inner {
        override val currentUser = inner.currentUser
        var isSameUser = true

        override suspend fun confirmUser(idToken: String) {
            steps += "confirm"
            if (!isSameUser) throw DifferentAccountException()
        }

        override suspend fun deleteUser() {
            steps += "sign-in"
            inner.deleteUser()
        }
    }

    private inner class RecordingRemote : AccountRemoteDataSource {
        var failAt: String? = null

        private fun step(name: String) {
            steps += name
            if (name == failAt) throw IOException("offline")
        }

        override suspend fun isDeletionStarted(uid: String) = "start" in steps
        override suspend fun startDeletion(uid: String) = step("start")
        override suspend fun deleteChats(uid: String) = step("chats")
        override suspend fun deleteMessages(uid: String) = step("messages")
        override suspend fun leaveGroups(uid: String) = step("groups")
        override suspend fun leavePods(uid: String) = step("pods")
        override suspend fun deleteBlocks(uid: String) = step("blocks")
    }
}
