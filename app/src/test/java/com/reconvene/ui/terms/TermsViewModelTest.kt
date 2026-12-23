package com.reconvene.ui.terms

import com.reconvene.testing.InMemorySettings
import com.reconvene.testing.MainDispatcherRule
import com.reconvene.testing.REVIEWER
import com.reconvene.testing.TERRIER
import com.reconvene.testing.TestAuthRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TermsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = TestAuthRepository()
    private val viewModel by lazy { TermsViewModel(auth, InMemorySettings()) }

    @Test
    fun eachAccountAgreesOnce() = runTest {
        auth.currentUser.value = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.mustAccept.collect {} }
        assertFalse(viewModel.mustAccept.value)

        auth.currentUser.value = TERRIER
        assertTrue(viewModel.mustAccept.value)
        viewModel.accept()
        assertFalse(viewModel.mustAccept.value)

        auth.currentUser.value = REVIEWER
        assertTrue(viewModel.mustAccept.value)
    }

    @Test
    fun decliningSignsOut() = runTest {
        auth.currentUser.value = TERRIER
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.mustAccept.collect {} }

        viewModel.decline()

        assertNull(auth.currentUser.value)
        assertFalse(viewModel.mustAccept.value)
    }
}
