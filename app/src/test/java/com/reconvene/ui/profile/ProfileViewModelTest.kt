package com.reconvene.ui.profile

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.DifferentAccountException
import com.reconvene.data.auth.NotBuAccountException
import com.reconvene.data.auth.SignedInUser
import com.reconvene.data.model.PodMember
import com.reconvene.data.remote.FakeGroupRemoteDataSource
import com.reconvene.data.repository.AccountRepository
import com.reconvene.data.repository.OfflineFirstGroupRepository
import com.reconvene.data.settings.Appearance
import com.reconvene.data.settings.ReminderLead
import com.reconvene.testing.FakeGroupDao
import com.reconvene.testing.FakeMessageDao
import com.reconvene.testing.GroupTestPodDao
import com.reconvene.testing.InMemorySettings
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.REVIEWER
import com.reconvene.testing.TestPodRepository
import com.reconvene.testing.testPod
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val terrier = SignedInUser(uid = "u1", email = "terrier@bu.edu", displayName = "Terrier")
    private val auth = FakeAuthRepository()

    private var time = Instant.parse("2026-11-24T15:00:00Z")
    private val clock = object : Clock() {
        override fun instant(): Instant = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val groupRemote = FakeGroupRemoteDataSource(clock, delayMillis = 0)
    private val messageDao = FakeMessageDao()
    private val groups =
        OfflineFirstGroupRepository(FakeGroupDao(messageDao), messageDao, GroupTestPodDao(), groupRemote, clock) { "new" }

    private val pods = TestPodRepository()
    private val settings = InMemorySettings()
    private val account = FakeAccountRepository()
    private val ben = PodMember("ben", "Ben")

    private fun viewModel() = ProfileViewModel(auth, pods, groups, settings, account, clock, googleWebClientId = "web-client")

    @Test
    fun successfulSignInShowsTheUser() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { "token" }

        assertEquals("token", auth.lastIdToken)
        assertEquals(terrier, viewModel.uiState.value.user)
        assertFalse(viewModel.uiState.value.isSigningIn)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun nonBuAccountShowsThatError() = runTest {
        auth.signInError = NotBuAccountException()
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { "token" }

        assertNull(viewModel.uiState.value.user)
        assertEquals(SignInError.NOT_BU_ACCOUNT, viewModel.uiState.value.error)
    }

    @Test
    fun closingThePickerIsNotAnError() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { throw GetCredentialCancellationException() }

        assertNull(viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSigningIn)
    }

    @Test
    fun noBuAccountOnTheDeviceSaysToAddOne() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { throw NoCredentialException() }

        assertNull(viewModel.uiState.value.user)
        assertEquals(SignInError.NO_BU_ACCOUNT, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSigningIn)
    }

    @Test
    fun otherFailureShowsGenericErrorThatClearsOnRetry() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { throw IOException("offline") }
        assertEquals(SignInError.FAILED, viewModel.uiState.value.error)

        viewModel.signIn { "token" }
        assertNull(viewModel.uiState.value.error)
        assertEquals(terrier, viewModel.uiState.value.user)
    }

    @Test
    fun signOutClearsTheUser() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.signIn { "token" }

        viewModel.signOut()

        assertNull(viewModel.uiState.value.user)
    }

    @Test
    fun signedInShowsTheirSemesterNextPodAndBlockedCount() = runTest {
        val me = PodMember(terrier.uid, "Terrier")
        val now = clock.instant()
        val past = testPod(id = "past", startsAt = now.minusSeconds(24 * 3600), durationMinutes = 90).withMember(me)
        val next = testPod(id = "next", startsAt = now.plusSeconds(3600)).withMember(me)
        pods.cache(listOf(past, next, testPod(id = "theirs", startsAt = now.plusSeconds(600))))
        groups.block(terrier.uid, ben)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { "token" }

        val state = viewModel.uiState.value
        assertEquals(1, state.record.pods)
        assertEquals("1.5", state.record.timeInPods.hoursText())
        assertEquals("next", state.nextPod?.id)
        assertEquals(1, state.blockedCount)
    }

    @Test
    fun signedOutShowsNoRecord() = runTest {
        pods.cache(listOf(testPod(id = "next", startsAt = clock.instant().plusSeconds(3600)).withMember(PodMember(terrier.uid, "T"))))
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        assertEquals(NO_RECORD, viewModel.uiState.value.record)
        assertNull(viewModel.uiState.value.nextPod)
    }

    @Test
    fun choosingAReminderSavesIt() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        assertEquals(ReminderLead.OFF, viewModel.uiState.value.reminderLead)

        viewModel.setReminderLead(ReminderLead(40))

        assertEquals(ReminderLead(40), viewModel.uiState.value.reminderLead)
    }

    @Test
    fun choosingAnAppearanceSavesIt() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        assertEquals(Appearance.SYSTEM, viewModel.uiState.value.appearance)

        viewModel.setAppearance(Appearance.DARK)

        assertEquals(Appearance.DARK, viewModel.uiState.value.appearance)
    }

    @Test
    fun comingBackAfterAMinuteChecksTheirPodsAgain() = runTest {
        val viewModel = viewModel()
        viewModel.shown()
        assertEquals(0, pods.mineRefreshes)
        viewModel.signIn { "token" }
        assertEquals(1, pods.mineRefreshes)

        viewModel.shown()
        assertEquals(1, pods.mineRefreshes)

        time = time.plusSeconds(60)
        viewModel.shown()
        assertEquals(2, pods.mineRefreshes)
    }

    @Test
    fun deletingTheAccountSignsOutAndSaysSo() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.signIn { "token" }

        viewModel.deleteAccount { "again" }

        assertEquals(listOf(terrier.uid to "again"), account.deleted)
        assertNull(viewModel.uiState.value.user)
        assertEquals(Deletion.DONE, viewModel.uiState.value.deletion)
    }

    @Test
    fun closingThePickerDeletesNothing() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.signIn { "token" }

        viewModel.deleteAccount { throw GetCredentialCancellationException() }

        assertTrue(account.deleted.isEmpty())
        assertEquals(Deletion.NONE, viewModel.uiState.value.deletion)
    }

    @Test
    fun aFailedDeletionSaysWhyAndCanBeTriedAgain() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.signIn { "token" }

        account.error = DifferentAccountException()
        viewModel.deleteAccount { "other" }
        assertEquals(Deletion.DIFFERENT_ACCOUNT, viewModel.uiState.value.deletion)

        account.error = IOException("offline")
        viewModel.deleteAccount { "again" }
        assertEquals(Deletion.FAILED, viewModel.uiState.value.deletion)
        assertEquals(terrier, viewModel.uiState.value.user)

        account.error = null
        viewModel.deleteAccount { "again" }
        assertEquals(Deletion.DONE, viewModel.uiState.value.deletion)
    }

    @Test
    fun aDeletionThatStoppedPartwayShowsOnTheNextVisit() = runTest {
        account.isUnfinished = true
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        viewModel.signIn { "token" }

        assertEquals(Deletion.UNFINISHED, viewModel.uiState.value.deletion)
    }

    @Test
    fun aReviewerDeletesWithoutThePickerAndKeepsTheSignIn() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.signInAsReviewer(" review@example.com ", "secret")
        assertEquals(REVIEWER, viewModel.uiState.value.user)

        viewModel.deleteAccount { error("Asked for a Google account") }

        assertTrue(account.deleted.isEmpty())
        assertNull(viewModel.uiState.value.user)
        assertEquals(Deletion.REVIEW_CLEARED, viewModel.uiState.value.deletion)
    }

    @Test
    fun aRefusedReviewerIsToldAndCanTryAgain() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        account.error = IOException("refused")

        viewModel.signInAsReviewer("review@example.com", "wrong")

        assertEquals(SignInError.REVIEWER_REFUSED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSigningIn)
    }

    private inner class FakeAccountRepository : AccountRepository {
        val deleted = mutableListOf<Pair<String, String>>()
        var error: Exception? = null
        var isUnfinished = false

        override suspend fun isDeletionUnfinished(uid: String) = isUnfinished

        override suspend fun deleteAccount(uid: String, idToken: String) {
            error?.let { throw it }
            deleted += uid to idToken
            auth.deleteUser()
        }

        override suspend fun signInAsReviewer(email: String, password: String) {
            error?.let { throw it }
            auth.signInAsReviewer(email, password)
        }

        override suspend fun clearReview(uid: String) = auth.signOut()
    }

    private inner class FakeAuthRepository : AuthRepository {
        private val user = MutableStateFlow<SignedInUser?>(null)
        var signInError: Exception? = null
        var lastIdToken: String? = null

        override val isAvailable = true
        override val currentUser: StateFlow<SignedInUser?> = user

        override suspend fun signInWithGoogleIdToken(idToken: String): SignedInUser {
            lastIdToken = idToken
            signInError?.let { throw it }
            user.value = terrier
            return terrier
        }

        override suspend fun signInAsReviewer(email: String, password: String): SignedInUser {
            user.value = REVIEWER
            return REVIEWER
        }

        override suspend fun signOut() {
            user.value = null
        }

        override suspend fun confirmUser(idToken: String) = Unit

        override suspend fun deleteUser() = signOut()
    }
}
