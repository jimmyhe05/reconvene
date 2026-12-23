package com.reconvene.ui.terms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reconvene.ReconveneApplication
import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.settings.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Whether the signed-in user still has to agree to the terms. Signed out, there's nothing to post.
class TermsViewModel(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    // False until the phone has been asked, so the dialog doesn't flash for people who already agreed.
    @OptIn(ExperimentalCoroutinesApi::class)
    val mustAccept: StateFlow<Boolean> = authRepository.currentUser
        .flatMapLatest { user ->
            if (user == null) flowOf(false) else settingsRepository.hasAcceptedTerms(user.uid).map { accepted -> !accepted }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialValue = false)

    fun accept() {
        viewModelScope.launch {
            authRepository.currentUser.first()?.let { user -> settingsRepository.acceptTerms(user.uid) }
        }
    }

    fun decline() {
        viewModelScope.launch { authRepository.signOut() }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ReconveneApplication).container
                TermsViewModel(container.authRepository, container.settingsRepository)
            }
        }
    }
}
