package com.reconvene.ui.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reconvene.ReconveneApplication
import com.reconvene.data.auth.AuthRepository
import com.reconvene.data.auth.actingUser
import com.reconvene.data.auth.asMember
import com.reconvene.data.model.Pod
import com.reconvene.data.repository.PodRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

data class CreatePodUiState(
    val form: CreatePodForm,
    val today: LocalDate,
    val now: Instant,
    // The form as a pod, for the preview card.
    val preview: Pod,
    // Quick start times for the form's day. They depend on the current time, so they live here, not in the screen.
    val startSlots: List<LocalTime> = emptyList(),
    // The current minute when the form's day is today, offered as Now before the quick start times.
    val startNow: LocalTime? = null,
    val errors: FormErrors = FormErrors(),
    // Goes up each time Create is tapped with something wrong, so the screen can scroll to it.
    val failedAttempts: Int = 0,
    val isSaving: Boolean = false,
    val saveFailed: Boolean = false,
    // Discover hides Create pod when signed out, so this only shows if the user signed out meanwhile.
    val signInRequired: Boolean = false,
    // The new pod's id once it's saved, so the screen can open it.
    val createdPodId: String? = null,
) {
    val isCreated: Boolean
        get() = createdPodId != null
}

class CreatePodViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val podRepository: PodRepository,
    private val clock: Clock,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ZonedDateTime.now(clock).let { now ->
            val form = savedStateHandle[FORM_KEY] ?: newPodForm(now)
            CreatePodUiState(
                form = form,
                today = now.toLocalDate(),
                now = now.toInstant(),
                preview = form.toPreviewPod(clock.zone),
                startSlots = startSlots(form.day, now),
                startNow = startNow(form.day, now),
            )
        }
    )
    val uiState: StateFlow<CreatePodUiState> = _uiState.asStateFlow()

    private var submitted = false

    // Once the user picks a day or time, a bad time shows right away, since the pickers can't stop
    // every bad pair (an end before the start, or a time already over). Other fields wait for Create.
    private var timeChanged = false

    fun updateForm(form: CreatePodForm) {
        savedStateHandle[FORM_KEY] = form
        if (!form.hasSameTimeAs(_uiState.value.form)) timeChanged = true
        val errors = validate(form)
        val now = ZonedDateTime.now(clock)
        _uiState.update { state ->
            state.copy(
                form = form,
                today = now.toLocalDate(),
                now = now.toInstant(),
                preview = form.toPreviewPod(clock.zone),
                startSlots = startSlots(form.day, now),
                startNow = startNow(form.day, now),
                errors = when {
                    submitted -> errors
                    timeChanged -> FormErrors(time = errors.time)
                    else -> FormErrors()
                },
            )
        }
    }

    // Now reads the clock when it's tapped, since the form may have sat open for a while.
    fun startAtNow() {
        val form = _uiState.value.form
        startNow(form.day, ZonedDateTime.now(clock))?.let { updateForm(form.withStartTime(it)) }
    }

    // Called when the screen comes back, since the day, the time and the quick start times go stale.
    fun refreshToday() {
        val now = ZonedDateTime.now(clock)
        _uiState.update {
            it.copy(
                today = now.toLocalDate(),
                now = now.toInstant(),
                startSlots = startSlots(it.form.day, now),
                startNow = startNow(it.form.day, now),
            )
        }
    }

    fun create() {
        val form = _uiState.value.form
        if (_uiState.value.isSaving) return
        submitted = true
        val errors = validate(form)
        if (!errors.isEmpty) {
            _uiState.update { it.copy(errors = errors, failedAttempts = it.failedAttempts + 1) }
            return
        }
        _uiState.update { it.copy(errors = errors) }

        _uiState.update { it.copy(isSaving = true, saveFailed = false, signInRequired = false) }
        viewModelScope.launch {
            val host = authRepository.actingUser().first()
            if (host == null) {
                _uiState.update { it.copy(isSaving = false, signInRequired = true) }
                return@launch
            }
            try {
                val id = UUID.randomUUID().toString()
                podRepository.createPod(form.toPod(id, host.asMember(), clock.zone))
                _uiState.update { it.copy(isSaving = false, createdPodId = id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, saveFailed = true) }
            }
        }
    }

    private fun validate(form: CreatePodForm) = form.validate(clock.instant(), clock.zone)

    companion object {
        private const val FORM_KEY = "form"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ReconveneApplication).container
                CreatePodViewModel(
                    savedStateHandle = createSavedStateHandle(),
                    podRepository = container.podRepository,
                    clock = container.clock,
                    authRepository = container.authRepository,
                )
            }
        }
    }
}
